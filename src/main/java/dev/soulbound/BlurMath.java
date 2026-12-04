package dev.soulbound;

/** Speed's Blur clones (BlurClones), the parts that need no server (BlurTest): which clone, its facing. */
final class BlurMath {
    private BlurMath() {}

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

    /** Yaw (Minecraft degrees) to look from (x1, z1) at (x2, z2). */
    static float yaw(double x1, double z1, double x2, double z2) {
        return (float) Math.toDegrees(Math.atan2(-(x2 - x1), z2 - z1));
    }
}
