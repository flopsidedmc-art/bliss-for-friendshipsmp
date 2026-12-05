package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Supply drops: tiers by weight, what goes in a crate, where it falls, and the wiring. */
class SupplyDropTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of(f)); }

    @Test
    void tiersComeUpByWeight() {
        Map<String, Double> w = new LinkedHashMap<>();
        w.put("common", 60.0);
        w.put("rare", 30.0);
        w.put("legendary", 10.0);
        Random rnd = new Random(7);
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (int i = 0; i < 10_000; i++) seen.merge(SupplyMath.pickTier(w, rnd), 1, Integer::sum);
        assertEquals(6000, seen.get("common"), 300);
        assertEquals(3000, seen.get("rare"), 300);
        assertEquals(1000, seen.get("legendary"), 200);
        w.put("rare", 0.0);
        for (int i = 0; i < 2000; i++) assertNotEquals("rare", SupplyMath.pickTier(w, rnd), "weight 0: never");
        assertNull(SupplyMath.pickTier(Map.of("a", 0.0), rnd));
    }

    @Test
    void aCrateHoldsBetweenMinAndMaxDifferentEntries() {
        Random rnd = new Random(3);
        for (int i = 0; i < 500; i++) {
            int n = SupplyMath.rolls(4, 7, 14, 27, rnd);
            assertTrue(n >= 4 && n <= 7);
            List<Integer> picks = SupplyMath.pick(14, n, rnd), slots = SupplyMath.slots(27, n, rnd);
            assertEquals(n, new HashSet<>(picks).size(), "each entry at most once");
            assertEquals(n, new HashSet<>(slots).size(), "each slot at most once");
            for (int s : slots) assertTrue(s >= 0 && s < 27);
        }
        assertEquals(2, SupplyMath.rolls(4, 7, 2, 27, rnd), "never more than the pool");
        assertEquals(0, SupplyMath.rolls(4, 7, 0, 27, rnd), "an empty pool: an empty crate");
        int n = SupplyMath.rolls(7, 4, 20, 27, rnd);
        assertTrue(n >= 4 && n <= 7, "min and max either way round");
    }

    @Test
    void whereAndWhen() {
        Random rnd = new Random(11);
        for (int i = 0; i < 500; i++) {
            int[] s = SupplyMath.spot(100, -50, 150, 1000, rnd);
            double d = Math.hypot(s[0] - 100, s[1] + 50);
            assertTrue(d >= 148 && d <= 1002, "between min and max from the centre: " + d);
        }
        assertEquals(125, SupplyMath.rounded(137, 25));
        assertEquals(-150, SupplyMath.rounded(-142, 25));
        assertEquals(137, SupplyMath.rounded(137, 1), "1: exact");
        assertEquals(144.0, SupplyMath.height(150, 64, 6, 20), 1e-9, "6 blocks a second");
        assertEquals(64.0, SupplyMath.height(150, 64, 6, 100_000), 1e-9, "never under the ground");
        assertEquals("0:07", SupplyMath.clock(6_200));
        assertEquals("1:30", SupplyMath.clock(90_000));
        long next = SupplyMath.nextAuto(0, 45, 10, rnd);
        assertTrue(next >= 35 * 60_000L && next <= 55 * 60_000L);
        assertEquals(60_000L, SupplyMath.nextAuto(0, 0, 0, rnd), "never under a minute");
    }

    @Test
    void config() {
        YamlConfiguration c = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        assertTrue(c.getBoolean("supply-drops.auto.enabled"));
        assertEquals(List.of("common", "rare", "legendary"), List.copyOf(c.getConfigurationSection("supply-drops.tiers").getKeys(false)));
        for (String t : List.of("common", "rare", "legendary")) {
            assertTrue(c.getDouble("supply-drops.tiers." + t + ".weight") > 0);
            assertNotNull(c.getString("supply-drops.tiers." + t + ".colour"));
        }
        for (String snd : List.of("incoming", "land", "locked", "open", "break"))
            assertTrue(c.isConfigurationSection("sounds.supply." + snd), "sounds.supply." + snd);
    }

    @Test
    void thePackHasTheCratesAndTheChatEmoji() throws Exception {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile("resource-pack/Solstice-SMP-Pack.zip")) {
            for (String t : List.of("common", "rare", "legendary"))
                for (String suffix : List.of("", "_open")) {
                    assertNotNull(z.getEntry("assets/blissgems/items/supply/crate_" + t + suffix + ".json"), t + suffix);
                    assertNotNull(z.getEntry("assets/blissgems/models/item/supply/crate_" + t + suffix + ".json"), t + suffix);
                }
            assertNotNull(z.getEntry("assets/blissgems/items/supply/parachute.json"));
            assertNotNull(z.getEntry("assets/blissgems/textures/item/supply/legendary_side.png.mcmeta"), "the rune pulses");
            String font = new String(z.getInputStream(z.getEntry("assets/minecraft/font/default.json")).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            com.google.gson.JsonArray providers = com.google.gson.JsonParser.parseString(font).getAsJsonObject().getAsJsonArray("providers");
            int unifont = -1, crystal = -1;
            for (int i = 0; i < providers.size(); i++) {
                com.google.gson.JsonObject o = providers.get(i).getAsJsonObject();
                if ("minecraft:include/unifont".equals(o.has("id") ? o.get("id").getAsString() : null)) unifont = i;
                if (o.has("chars") && o.getAsJsonArray("chars").get(0).getAsString().equals("\uD83D\uDD2E")) crystal = i;
                if (o.has("file") && o.get("file").getAsString().startsWith("blissgems:font/emoji/"))
                    assertNotNull(z.getEntry("assets/blissgems/textures/" + o.get("file").getAsString().substring("blissgems:".length())), o.toString());
            }
            assertTrue(crystal >= 0 && crystal < unifont, "the 🔮 glyph comes before unifont, so it wins");
        }
    }

    @Test
    void wiring() throws Exception {
        String sd = read("src/main/java/dev/soulbound/SupplyDrops.java");
        assertTrue(sd.contains("en.setPersistent(false);"), "the crate's entities are never saved with the chunk");
        assertTrue(sd.contains("if (!TAKING.contains(a)) e.setCancelled(true);"), "nothing goes into a crate");
        assertTrue(sd.contains("if (e.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) e.setCancelled(true);"), "no shift-click in");
        assertTrue(sd.contains("plugin.land().protectedSpot(top)"), "never on protected land");
        assertTrue(sd.contains("loot.put(ed.tier, pool);"), "the editor saves the pool");
        String main = read("src/main/java/dev/soulbound/SoulboundGemsPlugin.java");
        assertTrue(main.contains("supply.start();") && main.contains("supply.shutdown();"));
        assertTrue(read("src/main/java/dev/soulbound/BlissCommand.java").contains("case \"supplydrop\" -> {"));
    }
}
