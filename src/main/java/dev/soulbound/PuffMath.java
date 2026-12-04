package dev.soulbound;

/** Puff as in Chapter 3 (PuffPower), and Double Jump's flight trick (GemListener): the parts that need no server (PuffTest). */
final class PuffMath {
    private PuffMath() {}

    // ------------------------------------------------------------------ the bow enchants (bliss.sk)

    /** Power on every bow: Tier 2 V / IV at energy 5+ / 4; Tier 1 III / II. Below that, none. */
    static int power(int tier, int energy) {
        if (energy > 4) return tier >= 2 ? 5 : 3;
        if (energy > 3) return tier >= 2 ? 4 : 2;
        return 0;
    }

    /** Punch on every bow: Tier 2 II at energy 4+, else I from energy 3; Tier 1 I from energy 3. */
    static int punch(int tier, int energy) {
        if (tier >= 2 && energy > 3) return 2;
        return energy > 2 ? 1 : 0;
    }

    // ------------------------------------------------------------------ the powers

    /** The group Breezy Bash's radius: 4 at energy 5+ ({@code full}), then 3.5 / 2.5 / 2.5 / 1.5 (scaled with {@code full}). */
    static double bashRadius(double full, int energy) {
        double r = energy > 4 ? 4 : energy == 4 ? 3.5 : energy >= 2 ? 2.5 : 1.5;
        return r * full / 4;
    }

    /**
     * Dash (P1): your look x {@code speed}; looking up (pitch -15 or higher up) the rise is 2.85; otherwise, standing on
     * something solid, a low 0.35 so you skim along instead of ploughing into the ground.
     */
    static double[] dashVelocity(double dx, double dy, double dz, float pitch, boolean onSolid, double speed) {
        double[] v = {dx * speed, dy * speed, dz * speed};
        if (pitch <= -15) v[1] = 2.85;
        else if (onSolid) v[1] = 0.35;
        return v;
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
