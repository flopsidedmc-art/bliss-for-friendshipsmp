package dev.soulbound;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** Wealth as in Chapter 3: which enchants Amplification raises, which blocks are ores, which kinds get the auto-enchants. Pure, for WealthTest. */
final class WealthMath {
    private WealthMath() {}

    /**
     * Amplification (wealth.sk): +1 only from these levels up (most are the vanilla maximum), e.g. Sharpness 3-5 -> 4-6,
     * Protection 3-4 -> 4-5, Power 4-5 -> 5-6, Efficiency 5 -> 6, Mending 1 -> 2. Anything not listed is left alone.
     */
    static final Map<String, Integer> AMP_FROM = amp();

    private static Map<String, Integer> amp() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("sharpness", 3); m.put("unbreaking", 3); m.put("mending", 1); m.put("protection", 3);
        m.put("projectile_protection", 4); m.put("fire_protection", 4); m.put("blast_protection", 4);
        m.put("looting", 3); m.put("sweeping_edge", 3); m.put("fire_aspect", 2); m.put("depth_strider", 3);
        m.put("feather_falling", 4); m.put("swift_sneak", 3); m.put("soul_speed", 3); m.put("respiration", 3);
        m.put("aqua_affinity", 1); m.put("thorns", 3); m.put("efficiency", 5); m.put("fortune", 3); m.put("silk_touch", 1);
        m.put("power", 4); m.put("infinity", 1); m.put("flame", 1); m.put("multishot", 1); m.put("punch", 2);
        m.put("quick_charge", 3); m.put("lure", 3); m.put("luck_of_the_sea", 3); m.put("loyalty", 3); m.put("impaling", 5);
        m.put("riptide", 3); m.put("channeling", 1); m.put("piercing", 4);
        return m;
    }

    /** The level an enchant has while amplified ({@code key} without the namespace). */
    static int amplified(String key, int level) {
        Integer from = AMP_FROM.get(key);
        return from != null && level >= from ? level + 1 : level;
    }

    /** "any ore" for Bonus Ores and Rich Rush: every *_ORE (nether gold and quartz too), never ancient debris. */
    static boolean ore(String material) { return material != null && material.endsWith("_ORE"); }

    /** Rich Rush's double loot skips players and mobs that carry chests or items (mules, donkeys, llamas, foxes). */
    static boolean doubleLoot(String entityType) {
        return !Set.of("PLAYER", "MULE", "DONKEY", "LLAMA", "TRADER_LLAMA", "FOX").contains(entityType);
    }

    /** Mending goes on tools, swords and armour (a Tier 1 gem in your main hand: shields and elytra too). */
    static boolean mendable(String material, boolean shieldsToo) {
        if (material.endsWith("_PICKAXE") || material.endsWith("_AXE") || material.endsWith("_SHOVEL") || material.endsWith("_HOE")
                || material.endsWith("_SWORD") || material.endsWith("_HELMET") || material.endsWith("_CHESTPLATE")
                || material.endsWith("_LEGGINGS") || material.endsWith("_BOOTS")) return true;
        return shieldsToo && (material.equals("SHIELD") || material.equals("ELYTRA"));
    }

    /** Fortune III goes on pickaxes and axes. */
    static boolean fortuneTool(String material) { return material.endsWith("_PICKAXE") || material.endsWith("_AXE"); }
}
