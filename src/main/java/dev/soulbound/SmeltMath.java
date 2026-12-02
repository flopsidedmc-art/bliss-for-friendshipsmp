package dev.soulbound;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Fire's autosmelt (fire.autosmelt.items), the part that needs no server (FireSmeltTest): what each drop becomes. */
final class SmeltMath {
    private SmeltMath() {}

    /** The shipped table: raw ores (deepslate ores drop the same raw ore), ancient debris, sand, cobble. Logs stay logs. */
    static Map<String, String> defaults() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("raw_iron", "iron_ingot");
        m.put("raw_gold", "gold_ingot");
        m.put("raw_copper", "copper_ingot");
        m.put("ancient_debris", "netherite_scrap");
        m.put("sand", "glass");
        m.put("red_sand", "glass");
        m.put("cobblestone", "stone");
        m.put("cobbled_deepslate", "deepslate");
        return m;
    }

    /** What a dropped item (by its material name) smelts into, or null if it isn't in the table. */
    static String result(Map<String, String> table, String material) {
        if (material == null || table == null) return null;
        return table.get(material.toLowerCase(Locale.ROOT));
    }
}
