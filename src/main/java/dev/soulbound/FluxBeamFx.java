package dev.soulbound;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.TreeMap;

/**
 * The Energy Beam's look, after Chapter 3's beams.sk: a tube of end-rod rings and expanding dust cones up to 56%, then a
 * thick cyan-to-white core with an end-rod line, a sonic-boom line and swirling end-rod strands, swept again and again;
 * at 200% a pulsing cone of sonic booms as well. Chapter 3 drew thousands of particles in one tick; here every beam
 * goes through a {@link Painter} that draws at most {@code particles.budget} x 120 a tick and carries the rest over.
 * Looks only: FluxPower does the hitting.
 */
final class FluxBeamFx {
    static final Color CYAN = Color.fromRGB(94, 215, 255), WHITE = Color.fromRGB(255, 255, 255);
    private final SoulboundGemsPlugin plugin;

    FluxBeamFx(SoulboundGemsPlugin plugin) { this.plugin = plugin; }

    /** Particles a beam may draw in one tick. */
    int cap() { return (int) Math.max(10, Math.round(120 * plugin.getConfig().getDouble("particles.budget", 1.0))); }

    /**
     * Draws a frame queue: each job draws some particles (its weight); a tick runs jobs until the cap, and the rest move
     * to the next tick ahead of that tick's own. Pure bookkeeping, so FluxTest can run it without a server.
     */
    static final class Painter {
        private record Job(int weight, Runnable draw) {}
        private final TreeMap<Integer, Deque<Job>> frames = new TreeMap<>();
        private final int cap;
        private int tick;

        Painter(int cap) { this.cap = Math.max(1, cap); }

        /** Draws {@code draw} (about {@code weight} particles) {@code at} ticks from the start. */
        void at(int at, int weight, Runnable draw) {
            frames.computeIfAbsent(Math.max(tick, at), k -> new ArrayDeque<>()).addLast(new Job(Math.max(1, weight), draw));
        }

        /** One tick; returns the particles drawn. */
        int tick() {
            Deque<Job> now = frames.remove(tick);
            int drawn = 0;
            if (now != null) {
                while (!now.isEmpty() && (drawn == 0 || drawn + now.peekFirst().weight <= cap)) {
                    Job j = now.pollFirst();
                    j.draw.run();
                    drawn += j.weight;
                }
                if (!now.isEmpty()) {
                    Deque<Job> next = frames.remove(tick + 1);
                    if (next != null) now.addAll(next);
                    frames.put(tick + 1, now);
                }
            }
            tick++;
            return drawn;
        }

        boolean done() { return frames.isEmpty(); }

        BukkitRunnable runnable() {
            return new BukkitRunnable() {
                @Override public void run() { tick(); if (done()) cancel(); }
            };
        }
    }

    /** Two unit vectors at right angles to {@code dir} and to each other: the plane the rings are drawn in. */
    static Vector[] basis(Vector dir) {
        Vector d = dir.clone().normalize();
        Vector up = Math.abs(d.getY()) > 0.95 ? new Vector(1, 0, 0) : new Vector(0, 1, 0);
        Vector a = d.clone().crossProduct(up).normalize();
        Vector b = a.clone().crossProduct(d).normalize();
        return new Vector[] {a, b};
    }

    private static Location point(Location start, Vector dir, Vector[] ab, double along, double r, double deg) {
        double t = Math.toRadians(deg);
        return start.clone().add(dir.clone().multiply(along))
                .add(ab[0].clone().multiply(Math.cos(t) * r)).add(ab[1].clone().multiply(Math.sin(t) * r));
    }

    /** The whole beam: every sweep of its look, and the bursts or swirls that follow. */
    void draw(Location start, Vector dir, double range, FluxMath.Look look) {
        World w = start.getWorld();
        if (w == null || look == null) return;
        Vector d = dir.clone().normalize();
        Vector[] ab = basis(d);
        Painter p = new Painter(cap());
        if (!look.core) {
            tube(p, w, start, d, ab, range, look);
            for (int i = 0; i < look.bursts; i++) cone(p, w, start, d, ab, range, i * look.burstGap + 1, i * 5);
        } else {
            int[] sweeps = look.sweeps();
            for (int k = 0; k < sweeps.length; k++) {
                core(p, w, start, d, range, look, sweeps[k]);
                for (int s = 0; s < look.swirls; s++) swirl(p, w, start, d, ab, range, sweeps[k], 120 + 75 * s + 30 * k);
            }
            sonic(p, w, start, d, Math.min(range, 70), sweeps[sweeps.length - 1] + 10);
            if (look == FluxMath.Look.MAX) pulseCone(p, w, start, d, ab, range, sweeps[sweeps.length - 1] + 10);
        }
        p.runnable().runTaskTimer(plugin, 0L, 1L);
    }

    /** Up to 56%: rings of end rods round the line, all at once (Chapter 3's energyboom651/659/654/607/609). */
    private void tube(Painter p, World w, Location start, Vector d, Vector[] ab, double range, FluxMath.Look look) {
        int n = Math.max(1, look.ringPoints);
        for (double x = 0; x <= range; x += look.ringStep) {
            final double along = x;
            p.at(0, n, () -> {
                for (int i = 0; i < n; i++)
                    w.spawnParticle(Particle.END_ROD, point(start, d, ab, along, 0.3, i * 360.0 / n + 30), 1, 0.1, 0.1, 0.1, 0, null, true);
            });
        }
    }

    /** One expanding cyan-to-white dust cone along the beam, rings 0.8 apart, turning 5 degrees a ring. */
    private void cone(Painter p, World w, Location start, Vector d, Vector[] ab, double range, int at, double turn) {
        Particle.DustTransition dust = new Particle.DustTransition(CYAN, WHITE, 1f);
        int ring = 0;
        for (double x = 0; x <= range; x += 0.8, ring++) {
            final double along = x, spin = turn + ring * 5;
            p.at(at + (int) (x / 8), 12, () -> {
                double r = FluxMath.coneRadius(along);
                for (int i = 0; i < 12; i++)
                    w.spawnParticle(Particle.DUST_COLOR_TRANSITION, point(start, d, ab, along, r, spin + i * 30), 1, 0.15, 0.15, 0.15, 0, dust, true);
            });
        }
    }

    /** From 56%: the thick core and the end-rod line, at once (energyboom314/3144/31444 and 315/3155; 312/313 at 200%). */
    private void core(Painter p, World w, Location start, Vector d, double range, FluxMath.Look look, int at) {
        boolean max = look == FluxMath.Look.MAX;
        Particle.DustTransition dust = new Particle.DustTransition(CYAN, WHITE, max ? 4f : 2.5f);
        double spread = max ? 1.2 : 0.5;
        for (double x = 0; x <= range; x += 1.0) {
            final double along = x;
            p.at(at, 4, () -> {
                Location l = start.clone().add(d.clone().multiply(along));
                w.spawnParticle(Particle.DUST_COLOR_TRANSITION, l, 3, spread, spread, spread, 0, dust, true);
                w.spawnParticle(Particle.END_ROD, l, 1, 0.05, 0.05, 0.05, 0.03, null, true);
            });
        }
    }

    /** A wobbling pair of end-rod strands that runs down the beam at 1.8 blocks a tick (energyboom316-318, 500-513). */
    private void swirl(Painter p, World w, Location start, Vector d, Vector[] ab, double range, int at, double angle) {
        double r = 1.5;
        int step = 0;
        for (double x = 0; x <= range; x += 0.3, step++) {
            r += step % 6 < 4 ? -0.11 : 0.21; // in 4, out 2: Chapter 3's wobble
            final double along = x, rad = Math.max(0.2, r);
            p.at(at + step / 6, 2, () -> {
                w.spawnParticle(Particle.END_ROD, point(start, d, ab, along, rad, angle), 1, 0, 0, 0, 0, null, true);
                w.spawnParticle(Particle.END_ROD, point(start, d, ab, along, rad, angle + 220), 1, 0, 0, 0, 0, null, true);
            });
        }
    }

    /** Sonic booms every half block, two blocks a tick, for as long as the beam lasts (energyboom1002). */
    private void sonic(Painter p, World w, Location start, Vector d, double len, int lastTick) {
        int t = 0;
        for (double x = 0; x <= len && t <= lastTick; x += 2.0, t++) {
            final double along = x;
            p.at(t, 1, () -> w.spawnParticle(Particle.SONIC_BOOM, start.clone().add(d.clone().multiply(along)), 1, 0, 0, 0, 0, null, true));
        }
    }

    /** 200%: rings of eight sonic booms that narrow and widen as they run down the beam (energyboom1001). */
    private void pulseCone(Painter p, World w, Location start, Vector d, Vector[] ab, double range, int lastTick) {
        int ring = 0;
        for (double x = 0; x <= range; x += 0.9, ring++) {
            int t = ring / 3;
            if (t > lastTick) break;
            final double along = x;
            p.at(t, 8, () -> {
                double r = FluxMath.pulseRadius(along);
                for (int i = 0; i < 8; i++)
                    w.spawnParticle(Particle.SONIC_BOOM, point(start, d, ab, along, r, 30 + i * 45), 1, 0, 0, 0, 0, null, true);
            });
        }
    }

    /** For tests: how many particles a look would draw over a given range, and over how many ticks, with this cap. */
    static Map<String, Integer> plan(FluxMath.Look look, double range, int cap) {
        Painter p = new Painter(cap);
        int[] count = {0};
        Runnable none = () -> count[0]++;
        if (!look.core) {
            for (double x = 0; x <= range; x += look.ringStep) p.at(0, look.ringPoints, none);
            for (int i = 0; i < look.bursts; i++) for (double x = 0; x <= range; x += 0.8) p.at(i * look.burstGap + 1 + (int) (x / 8), 12, none);
        } else {
            for (int s : look.sweeps()) for (double x = 0; x <= range; x += 1.0) p.at(s, 4, none);
        }
        int ticks = 0, peak = 0;
        while (!p.done() && ticks < 10_000) { peak = Math.max(peak, p.tick()); ticks++; }
        return Map.of("jobs", count[0], "ticks", ticks, "peak", peak);
    }
}
