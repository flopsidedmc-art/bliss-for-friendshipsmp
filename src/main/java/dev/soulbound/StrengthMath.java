package dev.soulbound;

/** Strength as in Chapter 3: Sharpness by tier and energy, Nullify's radius, Chad Strength's crit counter. Pure, for StrengthTest. */
final class StrengthMath {
    private StrengthMath() {}

    /** Sharpness on every sword and axe in your inventory: T1 2 (energy above 3) or 1; T2 5/4/3 at above 4/4/3, none below. */
    static int sharpness(int tier, int energy) {
        if (tier >= 2) return energy > 4 ? 5 : energy == 4 ? 4 : energy == 3 ? 3 : 0;
        return energy > 3 ? 2 : energy > 0 ? 1 : 0;
    }

    /** Nullify's radius: Chapter 3's 5 / 4.5 / 3.5 / 2.5 / 1.5 at energy 5+ / 4 / 3 / 2 / 1, scaled from the configured 5. */
    static double nullifyRadius(double full, int energy) {
        double r = energy > 4 ? 5 : energy == 4 ? 4.5 : energy == 3 ? 3.5 : energy == 2 ? 2.5 : 1.5;
        return full * r / 5.0;
    }

    /**
     * Chad Strength's counter. Chapter 3 counts your critical hits ("hit is critical" is a condition in Skript): after
     * {@code need} of them (3 alone, 8 in the group version) your next hit deals double, and the count starts again.
     */
    static final class Chad {
        final long until;
        final int need;
        int crits;

        Chad(long until, int need) { this.until = until; this.need = Math.max(1, need); }

        /** One of your hits: returns true when this one deals double. */
        boolean hit(boolean critical) {
            if (crits >= need) { crits = 0; return true; }
            if (critical) crits++;
            return false;
        }

        boolean charged() { return crits >= need; }
    }
}
