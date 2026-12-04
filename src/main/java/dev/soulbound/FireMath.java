package dev.soulbound;

import java.util.LinkedHashMap;
import java.util.Map;

/** Fire as in Chapter 3: the Fireball's bands, the charge, Cozy Campfire's radius, the smelting tables. Pure, for FireTest. */
final class FireMath {
    private FireMath() {}

    /** The charge each second: 2.77% (36 s to full), 4.66% standing on a fire block (21.5 s). */
    static double chargeStep(boolean onFireBlock) { return onFireBlock ? 4.66 : 2.77; }

    /** Explosion power by charge (0-100): 3, 3.5, 4, 4.5, 5, 5.5, 6, 7.5, then 8 from 80%. */
    static float power(double percent) {
        float[] p = {3f, 3.5f, 4f, 4.5f, 5f, 5.5f, 6f, 7.5f, 8f, 8f};
        return p[band(percent)];
    }

    /** True damage in HP by charge: Chapter 3's 1.5, 2, 2.5, 3, 3.5, 4, 4, 4.5, 5, 5.5 hearts. */
    static double trueDamage(double percent) {
        double[] hearts = {1.5, 2, 2.5, 3, 3.5, 4, 4, 4.5, 5, 5.5};
        return hearts[band(percent)] * 2;
    }

    private static int band(double percent) { return (int) Math.max(0, Math.min(9, Math.floor(percent / 10))); }

    /** Cozy Campfire's radius: 5.5 / 5 / 4 / 3 / 2 at energy 5+ / 4 / 3 / 2 / 1. */
    static double cozyRadius(int energy) {
        return energy > 4 ? 5.5 : energy == 4 ? 5 : energy == 3 ? 4 : energy == 2 ? 3 : 2;
    }

    /** Autosmelt (every 15 s, energy 5+): what the inventory turns into (F2). */
    static Map<String, String> inventoryDefaults() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("raw_iron", "iron_ingot");
        m.put("raw_gold", "gold_ingot");
        m.put("raw_copper", "copper_ingot");
        m.put("mutton", "cooked_mutton");
        m.put("beef", "cooked_beef");
        m.put("porkchop", "cooked_porkchop");
        m.put("sand", "glass");
        m.put("ancient_debris", "netherite_scrap");
        return m;
    }

    /** What Crisp smelts as it drops inside the area (B12: Chapter 3's intended drop smelting). */
    static Map<String, String> crispDefaults() {
        Map<String, String> m = new LinkedHashMap<>(inventoryDefaults());
        m.put("cobblestone", "stone");
        m.put("cobbled_deepslate", "deepslate");
        return m;
    }

    /** One table lookup, any case. */
    static String result(Map<String, String> table, String material) {
        return material == null ? null : table.get(material.toLowerCase(java.util.Locale.ROOT));
    }
}
