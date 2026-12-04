package dev.soulbound;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * Flux as in Chapter 3 (flux.sk, beams.sk): the watt bank, the kinetic charge (0-200%), Overcharge, the Energy Beam's
 * bands, Ground and Kinetic Burst's true damage, Conduction's damage bank, Flow State and Kinetic Overdrive's points.
 * The parts FluxPower needs no server for (FluxTest). Chapter 3 counts health and damage in hearts; everything here is
 * in HP (1 heart = 2 HP), so its 0.8-heart hit bonus is 1.6 HP here.
 */
final class FluxMath {
    private FluxMath() {}

    /** Charge is a percentage: 100 is full, Overcharge goes on to MAX. */
    static final double FULL = 100, MAX = 200;

    // ------------------------------------------------------------------ the watt bank

    /** The bank as a percentage of a full bank ({@code maxWatts}, 2,000,000 in Chapter 3). One formula everywhere (B22). */
    static double bankPercent(double watts, double maxWatts) {
        return maxWatts <= 0 ? 0 : Math.max(0, watts) / maxWatts * 100.0;
    }

    /** Watts one item is worth in the Watt Deposit (flux.watts.deposit, by material name); 0: it isn't taken. */
    static long depositWatts(String material, Map<String, Long> table) {
        Long w = table.get(material.toLowerCase(Locale.ROOT));
        return w == null ? 0 : Math.max(0, w);
    }

    /** How many of {@code amount} items (each worth {@code each}) go in: items go in while the bank is below full. */
    static int itemsTaken(double watts, long each, int amount, double maxWatts) {
        if (each <= 0 || amount <= 0) return 0;
        double room = maxWatts - watts;
        if (room <= 0) return 0;
        return (int) Math.min(amount, (long) Math.ceil(room / each));
    }

    /** Deposited watts never take the bank past full. */
    static double deposit(double watts, double add, double maxWatts) { return Math.min(maxWatts, Math.max(0, watts) + Math.max(0, add)); }

    // ------------------------------------------------------------------ charging (Q)

    /** What one second of charging did. */
    enum Step { CHARGED, RAN_OUT, OVERCHARGE }

    record Charge(double charge, double watts, Step step) {}

    /**
     * One second of charging: {@code rate}% moves from the bank into the charge. Already above 100%: Overcharge takes over
     * instead. A bank with less than one step left goes in whole and charging stops ("you ran out of watts").
     */
    static Charge charge(double charge, double watts, double maxWatts, double rate) {
        double bank = bankPercent(watts, maxWatts);
        if (bank > rate) {
            if (charge > FULL) return new Charge(charge, watts, Step.OVERCHARGE);
            return new Charge(charge + rate, Math.max(0, watts - rate / 100.0 * maxWatts), Step.CHARGED);
        }
        return new Charge(charge + bank, 0, Step.RAN_OUT);
    }

    /** Q: charging needs some watts in the bank ("You don't have enough energy to charge!"). */
    static boolean canCharge(double watts) { return watts > 0; }

    // ------------------------------------------------------------------ Overcharge

    record Over(double charge, double damage, boolean jumped) {}

    /**
     * One Overcharge step (every 1.5 s once the 5 s warning is over): below {@code jumpAt} the charge climbs {@code step}
     * and hurts you {@code stepDamage} once it's past 101%; at {@code jumpAt} or above it jumps to 200% and hurts you
     * {@code fullDamage} (and keeps doing so every step until you fire).
     */
    static Over overcharge(double charge, double step, double jumpAt, double stepDamage, double fullDamage) {
        double c = charge, dmg = 0;
        if (c < jumpAt) {
            c += step;
            if (c > FULL + 1) dmg += stepDamage;
        }
        if (c >= jumpAt) return new Over(MAX, dmg + fullDamage, true);
        return new Over(c, dmg, false);
    }

    // ------------------------------------------------------------------ the Energy Beam

    /** The beam by charge: how it looks, how long it winds up, and the 100-200% band that costs an energy instead. */
    enum Band { EMPTY, LOW, MID, HIGH, OVERLOAD, FULL }

    static Band band(double charge) {
        if (charge <= 0.005) return Band.EMPTY;
        if (charge <= 41) return Band.LOW;
        if (charge <= 65) return Band.MID;
        if (charge <= 100.1) return Band.HIGH;
        if (charge < 199.99) return Band.OVERLOAD;
        return Band.FULL;
    }

    /**
     * How the beam looks, by Chapter 3's finer charge bands (beams.sk). Up to 56% it is a tube of end-rod rings
     * ({@code ringPoints} round it every {@code ringStep} blocks) followed by {@code bursts} expanding dust cones every
     * {@code burstGap} ticks. From 56% it is a thick cyan-to-white core with an end-rod line, a sonic-boom line and
     * {@code swirls} end-rod strands, swept again at each of {@code sweeps} (ticks after it leaves). At 200% a pulsing
     * cone of sonic booms rides it too, and every sweep hits.
     */
    enum Look {
        ZERO(8, 0.4, 6, 3, false, new int[] {0}, 0),
        SPARK(8, 0.4, 6, 3, false, new int[] {0}, 0),
        FLICKER(12, 0.4, 6, 3, false, new int[] {0}, 0),
        BOLT(6, 0.2, 5, 5, false, new int[] {0}, 0),
        ARC(8, 0.8, 8, 3, false, new int[] {0}, 0),
        SURGE(6, 0.8, 8, 3, false, new int[] {0}, 0),
        BEAM(0, 0, 0, 0, true, new int[] {0, 16, 34}, 1),
        BEAM_PLUS(0, 0, 0, 0, true, new int[] {0, 10, 26, 44}, 1),
        RAY(0, 0, 0, 0, true, new int[] {0, 10, 26, 44, 52, 60}, 2),
        RAY_PLUS(0, 0, 0, 0, true, new int[] {0, 10, 26, 44, 52, 60}, 3),
        MAX(0, 0, 0, 0, true, new int[] {0, 10, 24, 36, 50, 62, 76}, 4);

        final int ringPoints, bursts, burstGap, swirls;
        final double ringStep;
        final boolean core;
        private final int[] sweeps;

        Look(int ringPoints, double ringStep, int bursts, int burstGap, boolean core, int[] sweeps, int swirls) {
            this.ringPoints = ringPoints; this.ringStep = ringStep; this.bursts = bursts; this.burstGap = burstGap;
            this.core = core; this.sweeps = sweeps; this.swirls = swirls;
        }

        /** Ticks after the beam leaves at which it is drawn again. */
        int[] sweeps() { return sweeps.clone(); }

        /** How many of those sweeps hit: only the 200% beam hits on every one (Chapter 3 calls its damage line each time). */
        int hittingSweeps() { return this == MAX ? sweeps.length : 1; }
    }

    /** The look for this charge; null between 100 and 200% (no beam: an energy is lost instead). */
    static Look look(double charge) {
        if (charge <= 0.005) return Look.ZERO;
        if (charge <= 5) return Look.SPARK;
        if (charge <= 11) return Look.FLICKER;
        if (charge <= 20) return Look.BOLT;
        if (charge <= 41) return Look.ARC;
        if (charge <= 56) return Look.SURGE;
        if (charge <= 65) return Look.BEAM;
        if (charge <= 76) return Look.BEAM_PLUS;
        if (charge <= 85) return Look.RAY;
        if (charge <= 100.1) return Look.RAY_PLUS;
        if (charge < 199.99) return null;
        return Look.MAX;
    }

    /**
     * How far a point is from the beam: from {@code start} along the unit {@code dir} for {@code len} blocks. The beam hits
     * everything within flux.beam.radius of its line at once, as Chapter 3's damage lines do (no travel time).
     */
    static double distanceToBeam(double[] start, double[] dir, double len, double[] point) {
        double t = 0;
        for (int i = 0; i < 3; i++) t += (point[i] - start[i]) * dir[i];
        t = Math.max(0, Math.min(len, t));
        double d = 0;
        for (int i = 0; i < 3; i++) { double k = point[i] - (start[i] + dir[i] * t); d += k * k; }
        return Math.sqrt(d);
    }

    /** The expanding dust cone's radius {@code d} blocks along: 0.3 at the start, 2.6 from 9 blocks on. */
    static double coneRadius(double d) { return 0.3 + 2.3 * Math.min(1.0, Math.max(0, d) / 9.0); }

    /** The 200% beam's pulsing sonic-boom cone: radius 5 narrowing to 2.8 and back every 6.6 blocks. */
    static double pulseRadius(double d) {
        double phase = (Math.max(0, d) % 6.6) / 6.6; // 0..1
        return 5.0 - 2.2 * Math.sin(Math.PI * phase);
    }

    /** "11=10" lines (charge up to 11%: 10 blocks), as flux.beam.range-bands has them. Bad lines are skipped. */
    static NavigableMap<Double, Double> bands(List<String> lines) {
        NavigableMap<Double, Double> out = new TreeMap<>();
        for (String l : lines) {
            String[] kv = l.split("=");
            if (kv.length != 2) continue;
            try { out.put(Double.parseDouble(kv[0].trim()), Double.parseDouble(kv[1].trim())); } catch (NumberFormatException ignored) {}
        }
        return out;
    }

    /** How far the beam goes at this charge: the first band at or above it (the last band past the end). */
    static double range(double charge, NavigableMap<Double, Double> bands) {
        if (bands.isEmpty()) return 0;
        Map.Entry<Double, Double> e = bands.ceilingEntry(charge);
        return (e == null ? bands.lastEntry() : e).getValue();
    }

    /** The beam hit: charge% of the victim's current health (before armour). */
    static double beamDamage(double health, double charge) { return Math.max(0, health) * Math.max(0, charge) / 100.0; }

    /** Armour durability each piece loses (and a trusted player's gains back): charge + 44. */
    static int shred(double charge, double base) { return (int) Math.round(Math.max(0, charge) + base); }

    /** A piece's damage value after the shred (positive) or the repair (negative), within 0 and max - 1. */
    static int wear(int damage, int amount, int maxDurability) { return Math.max(0, Math.min(Math.max(0, maxDurability - 1), damage + amount)); }

    // ------------------------------------------------------------------ Ground, Kinetic Burst (true damage)

    /** Ground: half the charge as a % of the victim's current health, true damage. */
    static double groundDamage(double health, double charge) { return Math.max(0, health) * Math.max(0, charge) / 100.0 / 2.0; }

    /** Kinetic Burst: (bank x 5)% of each victim's current health, halved, true damage. */
    static double burstDamage(double health, double bankHearts, double percentPerHeart) {
        return Math.max(0, health) * Math.max(0, bankHearts) * percentPerHeart / 100.0 / 2.0;
    }

    /** Conduction: a third of the damage you take, in hearts, for Kinetic Burst. */
    static double banked(double finalDamageHp, double divisor) { return divisor <= 0 ? 0 : Math.max(0, finalDamageHp) / 2.0 / divisor; }

    /** Conduction's bank: each part of it runs out on its own after a while. */
    static final class Bank {
        private final Deque<double[]> parts = new ArrayDeque<>(); // {amount, expires at (ms)}

        void add(double amount, long nowMs, long lifeMs) { if (amount > 0) parts.addLast(new double[] {amount, nowMs + lifeMs}); }

        double total(long nowMs) {
            parts.removeIf(p -> p[1] <= nowMs);
            double t = 0;
            for (double[] p : parts) t += p[0];
            return t;
        }

        /** Spent: all of it, so nothing runs out later (Chapter 3's later expiry went below zero). */
        void clear() { parts.clear(); }
    }

    // ------------------------------------------------------------------ Flow State

    /** Movement: every 100 units (half a unit per move) is +10% speed, up to 20 steps (+200%). */
    static int flowStep(double units) { return (int) Math.min(20, Math.floor(Math.max(0, units) / 100.0)); }

    /** Mining: more than 5 blocks in a row is Haste I, more than 10 Haste II ... more than 50 Haste X. 0: none. */
    static int flowHaste(int blocks) { return blocks > 5 ? Math.min(10, (blocks - 1) / 5) : 0; }

    /**
     * Hits in a row: hits 1-3 add the first bonus, 4-6 the second ... 13-14 the fifth, 15 and on the last
     * (Chapter 3: +0.8, 0.9, 1.0, 1.1, 1.2, 1.5 hearts).
     */
    static double flowHitBonus(int hits, List<Double> bonuses) {
        if (hits <= 0 || bonuses.isEmpty()) return 0;
        int i = hits >= 15 ? 5 : Math.min(4, (hits - 1) / 3);
        return bonuses.get(Math.min(i, bonuses.size() - 1));
    }

    // ------------------------------------------------------------------ Kinetic Overdrive

    /** Your next hit with this many ATTACK points: x1.1 at 3, x1.2 at 6, x1.3 at 9, x1.4 at 12, x1.5 at 15 and on. */
    static double attackMultiplier(int points) {
        if (points >= 15) return 1.5;
        if (points >= 12) return 1.4;
        if (points >= 9) return 1.3;
        if (points >= 6) return 1.2;
        if (points >= 3) return 1.1;
        return 1.0;
    }

    /** The point counts that send the ATTACK message. */
    static boolean attackMilestone(int points) { return points > 0 && points <= 15 && points % 3 == 0; }

    /** MINING points: every 5th (up to 25) gives Haste of that level (1-5). 0: no change. */
    static int miningHaste(int points) { return points > 0 && points <= 25 && points % 5 == 0 ? points / 5 : 0; }

    /** How far Overdrive marks from you: Chapter 3's rings end at 4 blocks at energy 4 and up, 3 below. */
    static double overdriveRadius(int energy, double full, double low) { return energy >= 4 ? full : low; }

    // ------------------------------------------------------------------ text

    /** "17352", "0.87", "100": at most two decimals, no trailing zeros (Chapter 3's Format). */
    static String fmt(double v) {
        BigDecimal b = BigDecimal.valueOf(v).setScale(2, RoundingMode.HALF_UP).stripTrailingZeros();
        return b.scale() < 0 ? b.setScale(0).toPlainString() : b.toPlainString();
    }

    /** "&#03EAFF" hex colours and "&" codes as § codes. */
    static String colour(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '&' && i + 1 < s.length() && s.charAt(i + 1) == '#' && isHex(s, i + 2)) {
                out.append("§x");
                for (int k = 0; k < 6; k++) out.append('§').append(Character.toLowerCase(s.charAt(i + 2 + k)));
                i += 7;
            } else if (ch == '&' && i + 1 < s.length() && "0123456789abcdefklmnorABCDEFKLMNOR".indexOf(s.charAt(i + 1)) >= 0) {
                out.append('§').append(Character.toLowerCase(s.charAt(i + 1)));
                i++;
            } else out.append(ch);
        }
        return out.toString();
    }

    private static boolean isHex(String s, int from) {
        if (from + 6 > s.length()) return false;
        for (int k = 0; k < 6; k++) if (Character.digit(s.charAt(from + k), 16) < 0) return false;
        return true;
    }

    /** "1:05" or "35s": a cooldown as Chapter 3's messages show it. */
    static String time(long ms) {
        long s = (long) Math.ceil(Math.max(0, ms) / 1000.0);
        return s >= 60 ? (s / 60) + ":" + String.format(Locale.ROOT, "%02d", s % 60) : s + "s";
    }
}
