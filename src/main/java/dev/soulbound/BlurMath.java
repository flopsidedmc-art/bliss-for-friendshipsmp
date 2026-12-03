package dev.soulbound;

/** Speed's Blur (BlurClones), the parts that need no server (BlurTest): the trigger, where a clone stands, its facing. */
final class BlurMath {
    private BlurMath() {}

    /**
     * Where each clone stands, as an angle from the target's front (facing whoever is Blurring them): the first on
     * their left, the second on their right, the third behind them; more (if blur.max-clones allows) fill the gaps.
     */
    private static final double[] ANGLES = {90, -90, 180, 135, -135, 45, -45};

    /**
     * Blur triggers on a melee hit (never a clone's own hit) while a Tier 2 Speed gem whose energy allows powers is in
     * either hand; the per-hit cooldown and the clone limit are checked after.
     */
    static boolean triggers(boolean melee, boolean cloneHit, boolean tier2, boolean powers) {
        return melee && !cloneHit && tier2 && powers;
    }

    /**
     * Which clone a hit gets: citizens while Citizens is enabled, mannequin where Mannequins exist, else (and for
     * "fallback") the armour stand. Citizens configured but missing: the armour stand.
     */
    static String cloneType(String configured, boolean citizensEnabled, boolean mannequinAvailable) {
        String c = configured == null ? "citizens" : configured.trim().toLowerCase(java.util.Locale.ROOT);
        if (c.equals("citizens") && citizensEnabled) return "citizens";
        if (c.equals("mannequin") && mannequinAvailable) return "mannequin";
        return "fallback";
    }

    /** abilities.blur.trigger: "main-hand" (the default: the gem itself in your main hand) or "either-hand". */
    static boolean handOk(String trigger, boolean gemInMainHand) {
        return gemInMainHand || "either-hand".equalsIgnoreCase(trigger == null ? "" : trigger.trim());
    }

    /**
     * Clone {@code i}'s spot, {@code dist} blocks from the target, given the target's front ({@code fx}, {@code fz},
     * a flat unit vector). Returns {x, z} offsets from the target.
     */
    static double[] slot(int i, double fx, double fz, double dist) {
        double a = Math.toRadians(ANGLES[Math.floorMod(i, ANGLES.length)]);
        double x = fx * Math.cos(a) + fz * Math.sin(a), z = -fx * Math.sin(a) + fz * Math.cos(a);
        return new double[] {x * dist, z * dist};
    }

    /** Yaw (Minecraft degrees) to look from (x1, z1) at (x2, z2). */
    static float yaw(double x1, double z1, double x2, double z2) {
        return (float) Math.toDegrees(Math.atan2(-(x2 - x1), z2 - z1));
    }
}
