package dev.soulbound;

import org.bukkit.Location;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Speed: the passives' levels by energy (Chapter 3), and Blur's replicas and bolts. Pure, for SpeedTest. */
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

    /** How many replicas the {@code hit}-th uninterrupted hit of a Blur brings: one more each hit, up to {@code max} (0: no cap). */
    static int replicas(int hit, int max) {
        int n = Math.max(1, hit);
        return max > 0 ? Math.min(n, max) : n;
    }

    /** A hit that counts for Blur: a melee hit, or a sweep from one (cause names, so SpeedTest needs no server). */
    static boolean blurHit(String cause) {
        return "ENTITY_ATTACK".equals(cause) || "ENTITY_SWEEP_ATTACK".equals(cause);
    }

    /** A swing at this attack charge (0-1, Paper's getAttackCooldown) or more is a full-charge swing for Blur. */
    static final float FULL_CHARGE = 0.9f;

    static boolean fullCharge(float charge) { return charge >= FULL_CHARGE; }

    /** Your swing at your Blur target clears a replica's frames only when the replica hit last and the swing is full. */
    static boolean clearReplicaFrames(boolean replicaLast, float charge) { return replicaLast && fullCharge(charge); }

    /** A hit counts for Blur only if this tick's swing was a full-charge one (its sweep too: same tick). */
    static boolean countedSwing(Integer fullSwingTick, int tick) { return fullSwingTick != null && fullSwingTick == tick; }

    /** The tick (after your hit) the last of {@code n} replicas strikes, {@code gapTicks} apart from +1. */
    static int streamEnd(int n, int gapTicks) { return n <= 0 ? 0 : 1 + (n - 1) * Math.max(1, gapTicks); }

    /** One replica's hit: {@code fraction} of your hit's raw damage (speed.blur.replica-damage, half by default), never negative. */
    static double replicaDamage(double hit, double fraction) {
        return Math.max(0, hit) * Math.max(0, fraction);
    }

    /** speed.blur.thunder: "victim" (one bolt on the target each hit, the default), "replicas" (one on every replica), or "off". */
    static String thunderMode(String configured) {
        String t = configured == null ? "victim" : configured.trim().toLowerCase(java.util.Locale.ROOT);
        return t.equals("replicas") || t.equals("off") || t.equals("false") ? (t.equals("false") ? "off" : t) : "victim";
    }

    /**
     * Blur's {@code n} replicas round the victim, {@code distance} out at its height, spaced evenly round it with the
     * caster's own side left clear (the caster is the gap); each turned to face the victim.
     */
    static Location[] replicaSpots(Location victim, Location caster, int n, double distance) {
        Vector toCaster = caster.toVector().subtract(victim.toVector()).setY(0);
        double base = toCaster.lengthSquared() < 1e-6 ? 0 : Math.atan2(toCaster.getZ(), toCaster.getX());
        Location[] out = new Location[Math.max(0, n)];
        for (int i = 0; i < out.length; i++) {
            double a = base + 2 * Math.PI * (i + 1) / (out.length + 1);
            Location at = victim.clone().add(Math.cos(a) * distance, 0, Math.sin(a) * distance);
            at.setDirection(victim.toVector().subtract(at.toVector()));
            out[i] = at;
        }
        return out;
    }

    /**
     * The yellow bolt from the caster to a replica: the ends exact, every point between (one each {@code segment}
     * blocks) pushed off the straight line by up to {@code jag}, in a random direction across it.
     */
    static List<Vector> jagged(Vector a, Vector b, double segment, double jag, Random r) {
        Vector d = b.clone().subtract(a);
        double len = d.length();
        int n = Math.max(2, (int) Math.ceil(len / Math.max(0.1, segment)));
        Vector dir = len < 1e-6 ? new Vector(0, 1, 0) : d.clone().multiply(1 / len);
        Vector p1 = (Math.abs(dir.getY()) > 0.9 ? new Vector(1, 0, 0) : new Vector(0, 1, 0)).crossProduct(dir).normalize();
        Vector p2 = dir.clone().crossProduct(p1).normalize();
        List<Vector> pts = new ArrayList<>();
        pts.add(a.clone());
        for (int i = 1; i < n; i++) {
            double t = r.nextDouble() * 2 * Math.PI, m = jag * (0.4 + 0.6 * r.nextDouble());
            pts.add(a.clone().add(d.clone().multiply((double) i / n))
                    .add(p1.clone().multiply(Math.cos(t) * m)).add(p2.clone().multiply(Math.sin(t) * m)));
        }
        pts.add(b.clone());
        return pts;
    }
}
