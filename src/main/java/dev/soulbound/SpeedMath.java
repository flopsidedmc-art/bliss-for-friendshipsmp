package dev.soulbound;

import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.List;

/** Speed as in Chapter 3: the passives' levels by energy and Blur's four clone spots. Pure, for SpeedTest. */
final class SpeedMath {
    private SpeedMath() {}

    /** Efficiency on every digging tool in your inventory: T1 2 (energy above 2) or 1 (at 2); T2 5/4/3/2 at above 4/4/3/2. */
    static int efficiency(int tier, int energy) {
        if (tier >= 2) return energy > 4 ? 5 : energy == 4 ? 4 : energy == 3 ? 3 : energy == 2 ? 2 : 0;
        return energy > 2 ? 2 : energy == 2 ? 1 : 0;
    }

    /** Soul Speed on your boots: T1 1 (energy above 2); T2 3/2/1 at above 4/4/3. */
    static int soulSpeed(int tier, int energy) {
        if (tier >= 2) return energy > 4 ? 3 : energy == 4 ? 2 : energy == 3 ? 1 : 0;
        return energy > 2 ? 1 : 0;
    }

    /**
     * Blur's clones, by the victim's facing: {right, up, forward, knockback, knock up}. Chapter 3: 3 left; 3 right and 1
     * up; 3 in front and 2 right; 3 behind, 1 left and 1 up.
     */
    static final double[][] BLUR_SPOTS = {
            {-3, 0, 0, 0.4, 0.6},
            {3, 1, 0, 0.4, 0},
            {2, 0, 3, 0.6, 0.3},
            {-1, 1, -3, 0.4, 0}};

    /** The four strikes' damage in HP: Chapter 3's 1, 1, 1.5 and 1 hearts (speed.blur.damage). */
    static double[] blurDamage(List<Double> configured) {
        double[] d = {2, 2, 3, 2};
        if (configured != null) for (int i = 0; i < Math.min(4, configured.size()); i++) d[i] = Math.max(0, configured.get(i));
        return d;
    }

    /** A spot round {@code victim} by its facing (right, up, forward), turned to face it. */
    static Location around(Location victim, double[] spot) {
        Vector fwd = victim.getDirection().setY(0);
        if (fwd.lengthSquared() < 1e-6) fwd = new Vector(0, 0, 1);
        fwd.normalize();
        Vector right = new Vector(-fwd.getZ(), 0, fwd.getX());
        Location at = victim.clone().add(right.multiply(spot[0])).add(0, spot[1], 0).add(fwd.clone().multiply(spot[2]));
        at.setDirection(victim.toVector().subtract(at.toVector()));
        return at;
    }
}
