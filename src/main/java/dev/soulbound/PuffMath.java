package dev.soulbound;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Puff's Dash, Breezy Bash wind blast and hit combo (GemListener), the parts that need no server (PuffTest). */
final class PuffMath {
    private PuffMath() {}

    // ------------------------------------------------------------------ Dash

    /** Vanilla air physics for a player: sideways speed x0.91 a tick; up and down, v' = (v - 0.08) x 0.98. */
    static final double AIR_DRAG = 0.91, GRAVITY = 0.08, FALL_DRAG = 0.98;
    /** On the ground the first tick also has the block's friction: 0.6 x 0.91 for most blocks. */
    static final double GROUND_DRAG = 0.6 * AIR_DRAG;

    /**
     * Where the dash ends, from where it starts: {@code distance} blocks along the look, never more than maxRise up,
     * and from the ground never down into it (looking down there, it goes level).
     */
    static double[] dashTarget(double dx, double dy, double dz, double distance, double maxRise, boolean onGround) {
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-9) return new double[] {0, 0, 0};
        double y = Math.min(dy / len * distance, Math.max(0, maxRise));
        if (onGround) y = Math.max(0, y);
        return new double[] {dx / len * distance, y, dz / len * distance};
    }

    /**
     * The ONE velocity that carries a player in the air {@code rx, ry, rz} blocks in {@code ticks} ticks, drag and
     * gravity included, so the client flies it itself with nothing re-set each tick. Sideways it's the first term of a
     * x0.91 series; up and down, the start speed whose sum over the ticks (falling toward -3.92) is {@code ry}.
     */
    static double[] dashImpulse(double rx, double ry, double rz, int ticks) {
        int n = Math.max(1, ticks);
        double h = Math.sqrt(rx * rx + rz * rz);
        double hs = h * (1 - AIR_DRAG) / (1 - Math.pow(AIR_DRAG, n));
        double settle = GRAVITY * FALL_DRAG / (1 - FALL_DRAG); // 3.92: the falling speed it all tends to
        double vy = (ry + settle * n) * (1 - FALL_DRAG) / (1 - Math.pow(FALL_DRAG, n)) - settle;
        return h < 1e-9 ? new double[] {0, vy, 0} : new double[] {rx / h * hs, vy, rz / h * hs};
    }

    /**
     * A dash started on the ground loses speed to the ground's friction on its first tick. The one top-up a tick in:
     * the impulse for what's left (the target less that first tick's move) over the ticks left.
     */
    static double[] dashTopUp(double[] target, double[] impulse, int ticks) {
        return dashImpulse(target[0] - impulse[0], target[1] - impulse[1], target[2] - impulse[2], Math.max(1, ticks - 1));
    }

    /**
     * The dash is over once it has covered its distance, risen max-rise blocks, or flown its planned ticks (a wall
     * simply stops you there). Then it stops: no momentum carries you on, and never further up.
     */
    static boolean dashOver(double travelled, double distance, double risen, double maxRise, int tick, int plannedTicks) {
        return travelled >= distance || risen >= maxRise || tick >= plannedTicks;
    }

    /** Boxes {minX, minY, minZ, maxX, maxY, maxZ}: do they touch? */
    static boolean touching(double[] a, double[] b) {
        return a[0] <= b[3] && a[3] >= b[0] && a[1] <= b[4] && a[4] >= b[1] && a[2] <= b[5] && a[5] >= b[2];
    }

    /** Beyond this many blocks in one tick it's a teleport (a pearl, /tp, a portal), not the dash: only where you are counts. */
    static final double SWEEP_MAX = 12;

    /**
     * Did your hitbox, moving in a straight line from {@code from} to {@code to} since last tick, touch {@code other}?
     * Checked every quarter block along the way, so a fast dash can't skip past someone, and only what your box really
     * passed through counts. (The old check used one box around both places: on a diagonal or a lag-spike jump that
     * box was blocks wide and hurt people beside the path.)
     */
    static boolean sweptTouch(double[] from, double[] to, double[] other) {
        double dx = to[0] - from[0], dy = to[1] - from[1], dz = to[2] - from[2];
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len > SWEEP_MAX) return touching(to, other);
        int steps = (int) Math.ceil(len / 0.25);
        for (int i = 0; i <= steps; i++) {
            double t = steps == 0 ? 0 : (double) i / steps;
            double[] b = {from[0] + dx * t, from[1] + dy * t, from[2] + dz * t, from[3] + dx * t, from[4] + dy * t, from[5] + dz * t};
            if (touching(b, other)) return true;
        }
        return false;
    }

    /** At most one dash hit per target per {@code gapTicks}. */
    static boolean contactReady(Long lastHitTick, long nowTick, int gapTicks) { return lastHitTick == null || nowTick - lastHitTick >= gapTicks; }

    // ------------------------------------------------------------------ Breezy Bash: the wind blast

    /**
     * The shove on someone {@code dx, dz} from you (flat), {@code radius} the blast's reach: straight away from you,
     * {@code push} sideways and {@code up} upward at point blank, falling to 40% at the edge. Nothing outside the radius.
     * Returns {vx, vy, vz}.
     */
    static double[] repel(double dx, double dz, double radius, double push, double up) {
        double d = Math.sqrt(dx * dx + dz * dz);
        if (d > radius) return new double[] {0, 0, 0};
        double k = falloff(d, radius);
        double nx = d < 1e-6 ? 1 : dx / d, nz = d < 1e-6 ? 0 : dz / d;
        return new double[] {nx * push * k, up * k, nz * push * k};
    }

    /** 1 at point blank, 0.4 at the edge: stronger the closer they are. */
    static double falloff(double d, double radius) { return radius <= 0 ? 0 : 0.4 + 0.6 * (1 - Math.min(1, Math.max(0, d) / radius)); }

    // ------------------------------------------------------------------ the hit combo

    /**
     * The hit combo: {@code hits} melee hits in a row on the same target, each within {@code windowMs} of the last,
     * levitate them; then that target can't be combo-levitated again for {@code cooldownMs}. Being hit by them resets it.
     */
    static final class Combo {
        private UUID target;
        private int count;
        private long last;
        private final Map<UUID, Long> immuneUntil = new HashMap<>();

        /** A melee hit on {@code victim}: true if this one completes the combo (levitate them now). */
        boolean hit(UUID victim, long now, int hits, long windowMs, long cooldownMs) {
            if (!victim.equals(target) || now - last > windowMs) { target = victim; count = 0; }
            count++;
            last = now;
            if (count < hits) return false;
            count = 0;
            Long until = immuneUntil.get(victim);
            if (until != null && until > now) return false;
            immuneUntil.put(victim, now + cooldownMs);
            immuneUntil.values().removeIf(u -> u <= now - 60_000);
            return true;
        }

        /** They hit you: your combo starts over. */
        void reset() { target = null; count = 0; }

        /** Someone hit you: if it's who you're comboing, it starts over. */
        void hitBy(UUID who) { if (who != null && who.equals(target)) reset(); }

        int count() { return count; }
    }

    // ------------------------------------------------------------------ Double Jump's flight trick

    /**
     * Double Jump is detected with allowFlight (a double-tap of space asks to start flying; Puff cancels that and
     * jumps instead). Puff keeps its allowFlight on only while all of this holds: survival or adventure, Puff in
     * either hand, its energy allows powers, the gem isn't disabled, no event blocks double-jump, and the jump is off
     * cooldown. Anything else and it goes off at once.
     */
    static boolean flightWanted(boolean survivalLike, boolean puffHeld, boolean powers, boolean disabled, boolean blocked, boolean ready) {
        return survivalLike && puffHeld && powers && !disabled && !blocked && ready;
    }

    /** Turned on only on the ground, and never over someone else's flight (/fly, an admin, another plugin). */
    static boolean grantNow(boolean wanted, boolean onGround, boolean allowFlightAlready) {
        return wanted && onGround && !allowFlightAlready;
    }
}
