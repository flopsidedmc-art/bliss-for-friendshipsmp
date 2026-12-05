package dev.soulbound;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Supply drops (SupplyDrops), the parts that need no server (SupplyDropTest). */
final class SupplyMath {
    private SupplyMath() {}

    /** A tier by weight: {@code weights} in order, a weight of 0 or less never comes up. Null when none can. */
    static String pickTier(Map<String, Double> weights, Random rnd) {
        double total = 0;
        for (double w : weights.values()) if (w > 0) total += w;
        if (total <= 0) return null;
        double roll = rnd.nextDouble() * total;
        String last = null;
        for (Map.Entry<String, Double> e : weights.entrySet()) {
            if (e.getValue() <= 0) continue;
            last = e.getKey();
            roll -= e.getValue();
            if (roll < 0) return e.getKey();
        }
        return last;
    }

    /** How many items a crate holds: between min and max (either way round), never more than the pool or the crate. */
    static int rolls(int min, int max, int pool, int slots, Random rnd) {
        int lo = Math.max(0, Math.min(min, max)), hi = Math.max(min, max);
        int n = lo + (hi > lo ? rnd.nextInt(hi - lo + 1) : 0);
        return Math.max(0, Math.min(n, Math.min(pool, slots)));
    }

    /** Which pool entries go in: {@code n} different ones (an item placed twice in the editor can come up twice). */
    static List<Integer> pick(int pool, int n, Random rnd) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < pool; i++) all.add(i);
        Collections.shuffle(all, rnd);
        return new ArrayList<>(all.subList(0, Math.max(0, Math.min(n, pool))));
    }

    /** Where in the crate they land: {@code n} different slots of {@code size}, scattered like a real chest. */
    static List<Integer> slots(int size, int n, Random rnd) { return pick(size, n, rnd); }

    /** A spot round the centre: a random direction, between min and max blocks out. */
    static int[] spot(double cx, double cz, double min, double max, Random rnd) {
        double lo = Math.max(0, Math.min(min, max)), hi = Math.max(min, max);
        double a = rnd.nextDouble() * Math.PI * 2, d = lo + rnd.nextDouble() * (hi - lo);
        return new int[] {(int) Math.floor(cx + Math.cos(a) * d), (int) Math.floor(cz + Math.sin(a) * d)};
    }

    /** The coordinates the announcement gives: rounded to the nearest {@code step} (1 or less: exact). */
    static int rounded(int v, int step) { return step <= 1 ? v : Math.round(v / (float) step) * step; }

    /** The crate's height after {@code ticks} of falling from {@code top} towards {@code ground}, at blocks a second. */
    static double height(double top, double ground, double speed, long ticks) {
        return Math.max(ground, top - Math.max(0, speed) * ticks / 20.0);
    }

    /** "0:07", "1:30": a countdown on the crate's label. */
    static String clock(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    /** The next automatic drop, in ms: every {@code minutes}, give or take {@code jitter} (never under a minute). */
    static long nextAuto(long now, double minutes, double jitter, Random rnd) {
        double j = jitter <= 0 ? 0 : (rnd.nextDouble() * 2 - 1) * jitter;
        return now + (long) (Math.max(1.0, minutes + j) * 60_000L);
    }
}
