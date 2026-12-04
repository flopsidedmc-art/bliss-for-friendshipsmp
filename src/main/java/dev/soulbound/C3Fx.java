package dev.soulbound;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

/**
 * Chapter 3's particle rings and lines. Rings are drawn exactly as its Skript draws them: floor(2 pi r / spacing) points, point i at
 * i * 360 / n degrees, one particle each, no offset, no speed, forced (seen from afar). particles.budget below 1 thins
 * them the way Chapter 3's "less" setting does (fewer points round the same ring).
 */
final class C3Fx {
    private C3Fx() {}

    /** How many points Chapter 3 puts on a ring (budget 1 is its "default" particle level). */
    static int points(double radius, double spacing, double budget) {
        if (radius <= 0 || spacing <= 0) return 0;
        return (int) Math.floor(2 * Math.PI * radius / spacing * Math.min(1, Math.max(0.1, budget)));
    }

    /** dustparticlering2: dust (size 1.3) {@code h} above {@code at}, 0.3 apart (functions: Astral Void's dome, the Cozy Campfire). */
    static void dustRing2(Location at, Color colour, double h, double radius, double budget) {
        ring(at.clone().add(0, h, 0), radius, 0.3, new Particle.DustOptions(colour, 1.3f), null, budget);
    }

    /** A ring of {@code dust} (null: none) with one {@code also} particle (null: none) on each point. */
    static void ring(Location centre, double radius, double spacing, Particle.DustOptions dust, Particle also, double budget) {
        World w = centre.getWorld();
        if (w == null) return;
        int n = points(radius, spacing, budget);
        for (int i = 1; i <= n; i++) {
            double a = Math.toRadians(i * 360.0 / n);
            Location l = centre.clone().add(Math.cos(a) * radius, 0, Math.sin(a) * radius);
            if (dust != null) w.spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, dust, true);
            if (also != null) w.spawnParticle(also, l, 1, 0, 0, 0, 0, null, true);
        }
    }

    /**
     * LifeCircleReal / FluxCircleReal: a point on every whole degree (360, however wide) of {@code dust}, with a green
     * sparkle on each. Budget below 1 takes every other degree.
     */
    static void degreeRing(Location at, double r, Particle.DustOptions dust, double budget) {
        World w = at.getWorld();
        if (w == null) return;
        int step = budget >= 1 ? 1 : 2;
        for (int deg = 1; deg <= 360; deg += step) {
            double a = Math.toRadians(deg);
            Location l = at.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r);
            w.spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, dust, true);
            w.spawnParticle(Particle.HAPPY_VILLAGER, l, 1, 0, 0, 0, 0, null, true);
        }
    }

    /** How many points a Chapter 3 line puts down over {@code distance} (one every 0.1; budget thins them). */
    static int linePoints(double distance, double budget) {
        if (distance <= 0) return 0;
        return (int) Math.floor(distance / 0.1 * Math.min(1, Math.max(0.1, budget)));
    }

    /**
     * puffLine, WealthLine, LifeLine, fluxLine, strengthline: {@code times} times, 3 ticks apart, from 0.7 under your
     * head towards their head, a point every 0.1 for as far as their feet are: dust and a smoke on each.
     */
    static void line(Plugin plugin, Player p, LivingEntity v, Color colour, float size, int times, double budget) {
        Particle.DustOptions dust = new Particle.DustOptions(colour, size);
        for (int i = 0; i < times; i++) {
            plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || !v.isValid() || !v.getWorld().equals(p.getWorld())) return;
                Location at = p.getEyeLocation().subtract(0, 0.7, 0);
                Vector dir = v.getEyeLocation().toVector().subtract(p.getEyeLocation().toVector());
                if (dir.lengthSquared() < 1e-6) return;
                double dist = Math.min(64, at.distance(v.getLocation()));
                int n = linePoints(dist, budget);
                dir.normalize().multiply(dist / Math.max(1, n)); // 0.1 at budget 1, as Chapter 3
                for (int k = 0; k < n; k++, at.add(dir)) {
                    p.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust, true);
                    p.getWorld().spawnParticle(Particle.SMOKE, at, 1, 0, 0, 0, 0, null, true);
                }
            }, i * 3L);
        }
    }
}
