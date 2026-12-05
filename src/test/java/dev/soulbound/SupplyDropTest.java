package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

/** Supply drops: what goes in a crate, where it falls, the pack's crate and chat emoji, and the wiring. */
class SupplyDropTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of(f)); }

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
        assertFalse(c.contains("supply-drops.tiers"), "one crate, no tiers");
        assertEquals("supply_drop", c.getString("supply-drops.model"));
        assertEquals("supply_drop_parachute", c.getString("supply-drops.parachute-model"));
        assertNotNull(c.getString("supply-drops.colour"));
        assertTrue(c.getInt("supply-drops.items-min") <= c.getInt("supply-drops.items-max"));
        assertTrue(c.getString("supply-drops.messages.incoming").contains("{name}"));
        for (String snd : List.of("incoming", "land", "locked", "open", "break"))
            assertTrue(c.isConfigurationSection("sounds.supply." + snd), "sounds.supply." + snd);
    }

    /** The crate and parachute are the pack's own (supply_drop, supply_drop_parachute), and so is every chat emoji. */
    @Test
    void thePackHasTheCrateAndTheChatEmoji() throws Exception {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile("resource-pack/Solstice-SMP-Pack.zip")) {
            for (String m : List.of("supply_drop", "supply_drop_parachute")) {
                assertNotNull(z.getEntry("assets/blissgems/items/" + m + ".json"), m);
                assertNotNull(z.getEntry("assets/blissgems/models/item/" + m + ".json"), m);
            }
            assertNull(z.getEntry("assets/blissgems/items/supply/crate_common.json"), "the old tiered crates are gone");
            String font = new String(z.getInputStream(z.getEntry("assets/minecraft/font/default.json")).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            com.google.gson.JsonArray providers = com.google.gson.JsonParser.parseString(font).getAsJsonObject().getAsJsonArray("providers");
            int unifont = -1, crystal = -1;
            java.util.Map<String, String> files = new java.util.HashMap<>();
            for (int i = 0; i < providers.size(); i++) {
                com.google.gson.JsonObject o = providers.get(i).getAsJsonObject();
                if ("minecraft:include/unifont".equals(o.has("id") ? o.get("id").getAsString() : null)) unifont = i;
                if (!o.has("file")) continue;
                String ch = o.getAsJsonArray("chars").get(0).getAsString(), f = o.get("file").getAsString();
                files.putIfAbsent(ch, f);
                if (ch.equals("\uD83D\uDD2E")) crystal = i;
                String ns = f.substring(0, f.indexOf(':')), path = f.substring(f.indexOf(':') + 1);
                assertNotNull(z.getEntry("assets/" + ns + "/textures/" + path), o.toString());
            }
            assertTrue(crystal >= 0 && crystal < unifont, "the 🔮 glyph comes before unifont, so it wins");
            assertEquals("blissgems:gems/icons/tier2.png", files.get("\uD83D\uDD2E"), "🔮 is the pack's Tier 2 crystal");
            assertEquals("blissgems:gems/icons/tier1.png", files.get("\uD83D\uDD3A"), "🔺 is the pack's Tier 1 crystal");
            assertEquals("blissgems:gems/icons/puff_arrow.png", files.get("⏫"), "Dash: the action bar's own arrow");
            assertEquals("blissgems:gems/icons/speed_injection.png", files.get("\uD83C\uDFAF"), "Blur");
            assertEquals("blissgems:gems/icons/flux_domain.png", files.get("\uD83C\uDF00"), "Kinetic Overdrive");
        }
    }

    @Test
    void wiring() throws Exception {
        String sd = read("src/main/java/dev/soulbound/SupplyDrops.java");
        assertTrue(sd.contains("en.setPersistent(false);"), "the crate's entities are never saved with the chunk");
        assertTrue(sd.contains("if (!TAKING.contains(a)) e.setCancelled(true);"), "nothing goes into a crate");
        assertTrue(sd.contains("if (e.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) e.setCancelled(true);"), "no shift-click in");
        assertTrue(sd.contains("plugin.land().protectedSpot(top)"), "never on protected land");
        String main = read("src/main/java/dev/soulbound/SoulboundGemsPlugin.java");
        assertTrue(main.contains("supply.start();") && main.contains("supply.shutdown();"));
        assertTrue(sd.contains("loot = pool;"), "the editor saves the pool");
        assertTrue(sd.contains("y.isConfigurationSection(\"loot\")"), "a tiered supplydrops.yml keeps its gear");
        assertTrue(read("src/main/java/dev/soulbound/BlissCommand.java").contains("case \"supplydrop\" -> {"));
    }
}
