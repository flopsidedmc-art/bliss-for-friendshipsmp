package dev.soulbound;

import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** Astra as in Chapter 3 (AstraPower, AstralSpectate), the parts that need no server (AstraTest). */
final class AstraMath {
    private AstraMath() {}

    enum Action { DAGGERS, PROJECTION, VOID, NONE }

    /**
     * Tier 2, gem in the main hand (astra.sk). Left-click: Daggers. Right-click an entity: Astral Void. Right-click
     * anywhere else: Astral Projection. (A hit on a player is Unbounded, AstraPower.onUnbounded; the off hand's
     * right-click is Dimensional Drift, or with sneaking, Soul Capture's release.)
     */
    static Action route(boolean left, boolean right, boolean onEntity) {
        if (left) return Action.DAGGERS;
        if (!right) return Action.NONE;
        return onEntity ? Action.VOID : Action.PROJECTION;
    }

    // ------------------------------------------------------------------ Phasing

    /** Chapter 3: 10% of hits at Tier 2, 5% at Tier 1 (the Astra gem anywhere in your inventory). */
    static double phaseChance(int tier, double tier1, double tier2) { return tier >= 2 ? tier2 : tier1; }

    // ------------------------------------------------------------------ daggers (A2: the fan in front, as Chapter 3)

    static final int DAGGERS = 5;

    /**
     * Where dagger {@code i} (Chapter 3's Dagger1..Dagger5) hovers, relative to your feet and facing: {right, up,
     * forward} blocks. 1: 2 in front; 2 and 3: 1.5 in front, 1.1 left and right; 4 and 5: 0.5 in front, 1.8 left and right.
     */
    static double[] fanSlot(int i) {
        double up = 1.45; // Chapter 3's armour stands stood 0.1 below your feet with the dagger on their heads
        return switch (Math.max(0, Math.min(DAGGERS - 1, i))) {
            case 0 -> new double[] {0, up, 2};
            case 1 -> new double[] {-1.1, up, 1.5};
            case 2 -> new double[] {1.1, up, 1.5};
            case 3 -> new double[] {-1.8, up, 0.5};
            default -> new double[] {1.8, up, 0.5};
        };
    }

    /** The order they fly (Chapter 3): the far right, the near right, the middle, the near left, the far left. */
    static final int[] THROW_ORDER = {4, 2, 0, 1, 3};

    /** A fan's offset turned to the yaw you face (Minecraft yaw: 0 = +Z, 90 = -X). */
    static Vector turned(double[] local, float yaw) {
        double r = Math.toRadians(yaw);
        Vector fwd = new Vector(-Math.sin(r), 0, Math.cos(r));
        Vector right = new Vector(-fwd.getZ(), 0, fwd.getX());
        return right.multiply(local[0]).add(new Vector(0, local[1], 0)).add(fwd.multiply(local[2]));
    }

    /** The boss bar: full when they appear, empty {@code unusedMs} later (Chapter 3: 50 s), whatever you throw. */
    static double barLeft(long summonedAt, long now, long unusedMs) {
        if (unusedMs <= 0) return 0;
        return Math.max(0, Math.min(1, 1 - (double) (now - summonedAt) / unusedMs));
    }

    /** A dagger's gem disable adds to what's left (Chapter 3: "add 10 to {-Disabled}"): they stack. */
    static long stackedUntil(Long currentUntil, long now, long addMs) {
        long base = currentUntil == null || currentUntil < now ? now : currentUntil;
        return base + addMs;
    }

    // ------------------------------------------------------------------ Astral Projection

    /** How Astral Projection ended (AstralSpectate.End) picks the cooldown it leaves (Chapter 3). */
    static String projectionCooldownKey(SpectatorSessions.End why) {
        return switch (why) {
            case BODY_HIT -> "projection-hit"; // your body was hit: 2:30
            case SPOOK -> "projection-spook"; // you spooked someone: 2:30
            default -> "projection-return"; // a left-click back (or any other way out): 2:00
        };
    }

    /**
     * The leash: a spot further than {@code max} from the body is pulled back onto the edge (half a block inside, so
     * you aren't pulled every tick). Within reach: null (leave them be). Chapter 3's border is 100 wide, so 50.
     */
    static Vector clamp(Vector body, Vector at, double max) {
        Vector d = at.clone().subtract(body);
        double len = d.length();
        if (len <= max || len < 1e-9) return null;
        return body.clone().add(d.multiply(Math.max(0, max - 0.5) / len));
    }

    /** astra.projection.max-seconds: 0 (the default) is Chapter 3's no limit (A4). */
    static boolean overTime(long startedAt, long now, double maxSeconds) {
        return maxSeconds > 0 && now - startedAt >= (long) (maxSeconds * 1000);
    }

    // ------------------------------------------------------------------ Unbounded

    /** Ways out of Unbounded that haunt the players round you (A3): not a death, logout, event or plugin stop. */
    static boolean haunts(SpectatorSessions.End why) {
        return switch (why) {
            case SNEAK, TIME_UP, HOST_HIT, TARGET_GONE -> true;
            default -> false;
        };
    }

    // ------------------------------------------------------------------ Soul Capture (A1)

    /** A soul stored: the newest goes last, and only the last {@code max} (2) are kept. */
    static List<String> capture(List<String> stored, String type, int max) {
        List<String> out = new ArrayList<>(stored);
        out.add(type);
        while (out.size() > Math.max(1, max)) out.remove(0);
        return out;
    }

    /** The one a release lets out: the newest. Null when there's none. */
    static String newest(List<String> stored) { return stored.isEmpty() ? null : stored.get(stored.size() - 1); }

    /** "ZOMBIE,COW" in the player's data, both ways. */
    static String join(List<String> stored) { return String.join(",", stored); }

    static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String t : s.split(",")) if (!t.isBlank()) out.add(t.trim());
        return out;
    }
}
