package dev.soulbound;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Life as in Chapter 3 (LifePower), the parts that need no server (LifeTest). Chapter 3 counted hearts: here it's HP (S4). */
final class LifeMath {
    private LifeMath() {}

    enum Action { DRAINER, CIRCLE, PRECINCT, NONE }

    /**
     * Tier 2, gem in the main hand (life.sk). Left-click, not on anyone: Heart Drainer (a hit is Heart Lock, B16).
     * Right-click an entity: Privilege Precinct. Right-click anywhere else: Life Circle.
     */
    static Action route(boolean left, boolean right, boolean onEntity) {
        if (left) return onEntity ? Action.NONE : Action.DRAINER;
        if (!right) return Action.NONE;
        return onEntity ? Action.PRECINCT : Action.CIRCLE;
    }

    // ------------------------------------------------------------------ the radii (by energy, as Chapter 3)

    /** Heart Drainer: 3 at energy 5+, 2.5 at 4 and 3, 1.5 below. {@code full} scales them (the config's 3). */
    static double drainerRadius(double full, int energy) {
        double r = energy > 4 ? 3 : energy >= 3 ? 2.5 : 1.5;
        return r * full / 3;
    }

    /** Life Circle: 3.5 at energy 4+, 2.5 at 3 and 2, 1.5 at 1. {@code full} scales them (the config's 3.5). */
    static double circleRadius(double full, int energy) {
        double r = energy >= 4 ? 3.5 : energy >= 2 ? 2.5 : 1.5;
        return r * full / 3.5;
    }

    /** Privilege Precinct: 4 round the target at energy 3+, 2 below. {@code full} scales them (the config's 4). */
    static double precinctRadius(double full, int energy) {
        double r = energy >= 3 ? 4 : 2;
        return r * full / 4;
    }

    // ------------------------------------------------------------------ max health (S4: Chapter 3's hearts x2)

    /** Heart Lock takes only a victim above this max (Chapter 3: more than 3 hearts, so 6 HP). */
    static boolean lockable(double max, double minMax) { return max > minMax; }

    /** Heart Lock: the change that brings the max down to the health they have now (never up). */
    static double lockAmount(double health, double max) { return Math.min(0, health - max); }

    /**
     * A max-health change, on top of whatever the max is now (without this effect), kept so the max never drops below
     * {@code floor} (1 heart). Taking the modifier off gives the previous max back (B21).
     */
    static double clampAmount(double maxWithout, double amount, double floor) {
        if (maxWithout + amount >= floor) return amount;
        return Math.min(0, floor - maxWithout);
    }

    /** Life Circle: +8 HP to a trusted player inside, -8 HP to anyone else inside (S4: Chapter 3's 4 hearts). */
    static double circleAmount(boolean trusted, double bonus, double malus) { return trusted ? bonus : -malus; }

    /**
     * Who a Life Circle touches on each pass: not you, not someone heart-locked, not someone a Heart Drainer or another
     * caster's circle already has (Chapter 3's "lifeblessed"). The ones it already has stay as they are (B20: steady).
     */
    static boolean circleTakes(boolean caster, boolean locked, boolean drained, boolean otherCircle) {
        return !caster && !locked && !drained && !otherCircle;
    }

    /** The timers of every max-health effect (one per kind per entity): the newest refresh wins, never stacking. */
    static final class Timers {
        private final Map<UUID, Map<String, Long>> until = new HashMap<>();

        void give(UUID id, String kind, long endsAt) { until.computeIfAbsent(id, k -> new HashMap<>()).put(kind, endsAt); }

        boolean has(UUID id, String kind) {
            Map<String, Long> m = until.get(id);
            return m != null && m.containsKey(kind);
        }

        /** Time's up for this one. */
        boolean due(UUID id, String kind, long now) {
            Map<String, Long> m = until.get(id);
            Long u = m == null ? null : m.get(kind);
            return u != null && now >= u;
        }

        /** Off; true if it was there. */
        boolean take(UUID id, String kind) {
            Map<String, Long> m = until.get(id);
            if (m == null || m.remove(kind) == null) return false;
            if (m.isEmpty()) until.remove(id);
            return true;
        }

        Set<UUID> ids() { return until.keySet(); }

        Set<String> kinds(UUID id) { return until.getOrDefault(id, Map.of()).keySet(); }
    }

    // ------------------------------------------------------------------ passives (life.sk, bliss.sk; S2: Chapter 3's energy)

    /** Bonus Saturation and Bonus Absorption: off hand, energy 3+. */
    static boolean foodPassive(int energy) { return energy > 2; }

    /** Green Thumb: off hand, energy 2+. */
    static boolean greenThumb(int energy) { return energy > 1; }

    /** Radiant Fist: off hand, energy 5+. */
    static boolean radiantFist(int energy) { return energy > 4; }

    /** Wither Immune: either hand, energy 4+. */
    static boolean witherImmune(int energy) { return energy > 3; }

    /** Armour Unbreaking: either hand, energy 3+. */
    static boolean unbreakingPassive(int energy) { return energy > 2; }

    /** Bonus Saturation (any food but golden apples): Tier 1 half as much again, Tier 2 double, never above 20. */
    static float bonusSaturation(float now, int tier) {
        float more = tier >= 2 ? now : now / 2;
        return Math.min(20f, now + Math.max(0, more));
    }

    /** Bonus Absorption: a golden apple gives Absorption II, an enchanted one V (amplifiers 1 and 4), for a minute. */
    static int absorptionAmplifier(boolean enchanted) { return enchanted ? 4 : 1; }

    /** Green Thumb bonemeals any block but these (Chapter 3: they'd spread grass and flowers everywhere). */
    static boolean greenThumbBlock(String material) {
        return switch (material) {
            case "GRASS_BLOCK", "SAND", "GRAVEL", "MOSS_BLOCK" -> false;
            default -> true;
        };
    }

    /** Radiant Fist's undead (Chapter 3's list). */
    static boolean undead(String entityType) {
        return switch (entityType) {
            case "WITHER_SKELETON", "WITHER", "ZOMBIE", "STRAY", "HUSK", "DROWNED", "PHANTOM", "SKELETON", "ZOGLIN",
                    "ZOMBIE_VILLAGER", "ZOMBIFIED_PIGLIN" -> true;
            default -> false;
        };
    }

    /** Radiant Fist: the damage on an undead, x2 at Tier 2, x1.5 at Tier 1. */
    static double radiant(double damage, int tier) { return damage * (tier >= 2 ? 2 : 1.5); }

    /** Armour Unbreaking: the level an armour piece is raised to, or 0 to leave it (Tier 2: III; Tier 1: I if none). */
    static int unbreaking(int tier, int current) {
        int want = tier >= 2 ? 3 : 1;
        return current < want ? want : 0;
    }

    /** Armour, as Chapter 3's "any helmet / chestplate / leggings / boots". */
    static boolean armour(String material) {
        return material.endsWith("_HELMET") || material.endsWith("_CHESTPLATE") || material.endsWith("_LEGGINGS") || material.endsWith("_BOOTS");
    }
}
