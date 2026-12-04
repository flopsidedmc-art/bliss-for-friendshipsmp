package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Wealth as in Chapter 3 (W1-W3), and Amplification: who's buffed, no stacking, and the buff always coming off. */
class WealthTest {
    private static final UUID ME = UUID.randomUUID(), FRIEND = UUID.randomUUID(), STRANGER = UUID.randomUUID(), FAR_FRIEND = UUID.randomUUID();

    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    // ------------------------------------------------------------------ who

    @Test void youAndTrustedPlayersInTheRadius() {
        List<UUID> t = AmpMath.targets(ME, List.of(
                new AmpMath.Near(FRIEND, 5 * 5, true),
                new AmpMath.Near(STRANGER, 3 * 3, false),
                new AmpMath.Near(FAR_FRIEND, 9 * 9, true)), 8);
        assertEquals(List.of(ME, FRIEND), t, "the caster and the trusted friend 5 blocks away; not the stranger, not a friend 9 away");
        assertEquals(List.of(ME), AmpMath.targets(ME, List.of(), 8), "alone: just you");
        assertEquals(List.of(ME, FRIEND), AmpMath.targets(ME, List.of(new AmpMath.Near(FRIEND, 64, true)), 8), "exactly 8 blocks counts");
        assertEquals(List.of(ME), AmpMath.targets(ME, List.of(new AmpMath.Near(ME, 0, true)), 8), "never twice");
    }

    // ------------------------------------------------------------------ the levels

    @Test void plusOneAndBackAgain() {
        assertEquals(6, AmpMath.boosted(5), "Sharpness V acts like VI");
        assertEquals(5, AmpMath.restored(6, 5), "and goes back afterwards");
        assertEquals(10, AmpMath.boosted(10), "never past 10, as before");
        assertEquals(10, AmpMath.restored(10, 10), "nothing was added, nothing comes off");
        assertEquals(5, AmpMath.restored(5, 5), "already back: stays");
        assertEquals(6, AmpMath.restored(7, 5), "raised during the buff: only the +1 comes off");
        assertEquals(3, AmpMath.restored(3, 5), "lowered during the buff: left as it is");
    }

    @Test void buffsNeverStack() throws Exception {
        assertEquals(31_000, AmpMath.refreshed(1_000, 30_000), "casting again refreshes the time");
        assertEquals(31_000, AmpMath.refreshed(1_000, 30_000), "and never adds to it");
        String a = read("Amplification.java");
        assertTrue(a.contains("if (pdc.has(kOrig, PersistentDataType.STRING)) continue; // never stacks"), "an item already buffed isn't buffed again");
        assertTrue(a.contains("until.put(id, end); // a second cast only refreshes the time"));
    }

    @Test void theRecordRoundTrips() {
        Map<String, Integer> m = new LinkedHashMap<>();
        m.put("minecraft:sharpness", 5);
        m.put("minecraft:unbreaking", 3);
        String s = AmpMath.encode(m);
        assertEquals("minecraft:sharpness=5;minecraft:unbreaking=3", s);
        assertEquals(m, AmpMath.decode(s));
        assertTrue(AmpMath.decode("").isEmpty());
        assertTrue(AmpMath.decode("junk;minecraft:x=oops").isEmpty(), "a broken record is ignored");
    }

    // ------------------------------------------------------------------ always removed

    @Test void theBuffAlwaysComesOff() throws Exception {
        String a = read("Amplification.java");
        for (String s : List.of("public void onQuit(PlayerQuitEvent e) { restorePlayer(e.getPlayer()); }", // logout
                "for (ItemStack s : e.getDrops()) restore(s);", // death
                "if (left <= 0) {\n                restorePlayer(p);", // the time ends
                "if (p.isOnline() && !buffed(p)) restorePlayer(p);", // a restart or crash
                "for (Player p : Bukkit.getOnlinePlayers()) restorePlayer(p);", // plugin disable
                "public void onDrop(", "public void onPickup(", "public void onOpen(", "public void onClose(")) assertTrue(a.contains(s), s);
        assertTrue(read("SoulboundGemsPlugin.java").contains("amplification.shutdown()"));
        String g = read("GemListener.java");
        assertFalse(g.contains("revertEnchantBoost") || g.contains("BoostRecord"), "the old slot-based boost (which could stick) is gone");
    }

    // ------------------------------------------------------------------ Chapter 3's Wealth (W1-W3)

    @Test void amplificationRaisesOnlyTheTopLevels() {
        assertEquals(6, WealthMath.amplified("sharpness", 5));
        assertEquals(4, WealthMath.amplified("sharpness", 3));
        assertEquals(2, WealthMath.amplified("sharpness", 2), "below Chapter 3's list: unchanged");
        assertEquals(5, WealthMath.amplified("protection", 4));
        assertEquals(6, WealthMath.amplified("efficiency", 5));
        assertEquals(4, WealthMath.amplified("efficiency", 4), "only Efficiency V");
        assertEquals(2, WealthMath.amplified("mending", 1));
        assertEquals(4, WealthMath.amplified("fortune", 3));
        assertEquals(6, WealthMath.amplified("power", 5));
        assertEquals(1, WealthMath.amplified("vanishing_curse", 1), "not on the list");
        assertEquals(33, WealthMath.AMP_FROM.size(), "Chapter 3's whole table");
        assertEquals(5, AmpMath.restored(6, 5), "and it comes back off as before");
    }

    @Test void theMaterials() {
        assertTrue(WealthMath.ore("DEEPSLATE_DIAMOND_ORE"));
        assertTrue(WealthMath.ore("NETHER_GOLD_ORE"));
        assertTrue(WealthMath.ore("NETHER_QUARTZ_ORE"));
        assertFalse(WealthMath.ore("ANCIENT_DEBRIS"), "debris is Double Debris'");
        assertFalse(WealthMath.ore("RAW_IRON_BLOCK"));
        assertFalse(WealthMath.doubleLoot("PLAYER"));
        assertFalse(WealthMath.doubleLoot("DONKEY"), "chest mobs would duplicate what they carry");
        assertFalse(WealthMath.doubleLoot("FOX"));
        assertTrue(WealthMath.doubleLoot("ZOMBIE"));
        assertTrue(WealthMath.mendable("NETHERITE_PICKAXE", false));
        assertTrue(WealthMath.mendable("IRON_BOOTS", false));
        assertFalse(WealthMath.mendable("SHIELD", false));
        assertTrue(WealthMath.mendable("ELYTRA", true), "Tier 1 in the main hand");
        assertTrue(WealthMath.fortuneTool("DIAMOND_AXE") && WealthMath.fortuneTool("DIAMOND_PICKAXE"));
        assertFalse(WealthMath.fortuneTool("DIAMOND_SHOVEL"));
    }

    @Test void theControls() throws Exception {
        String g = read("GemListener.java");
        int w = g.indexOf("if (type == GemType.WEALTH) {");
        String wealth = g.substring(w, w + 500);
        assertTrue(wealth.contains("if (aimingAtEntity(p)) return;"), "B16: a hit is Unfortune; a right-click at an entity is Amplification");
        assertTrue(wealth.contains("if (left) plugin.wealth().itemLock(p, energy);") && wealth.contains("else plugin.wealth().richRush(p, energy);"));
        assertTrue(g.contains("plugin.wealth().amplification(p, gems.getEnergy(inHand), e.getRightClicked()); // Chapter 3: right-click an entity"));
        for (String gone : List.of("castAmplification", "useItemLock", "useRichRush", "unfortunateUntil", "onDebrisSmelt", "oreCount"))
            assertFalse(g.contains(gone), gone + " is gone");
        String wp = read("WealthPower.java");
        assertTrue(wp.contains("gl().cooldownStart(p, \"unfortunate\", \"itemlock\", energy);") && wp.contains("gl().cooldownStart(p, \"unfortunate\", \"unfortunate\", energy);"), "S3: one cooldown");
        assertTrue(wp.contains("gl().cooldownStart(p, \"richrush\", \"amp\", energy);") && wp.contains("gl().cooldownStart(p, \"richrush\", \"richrush\", energy);"), "and the other");
        assertTrue(wp.contains("if (v instanceof Player o && gl().isTrusted(p, o)) { chat().ally(p, GEM); return; } // W3"), "W3: Unfortune spares trusted players");
        assertTrue(wp.contains("|| gl().isTrusted(p, o)) continue;"), "W3: so does Item Lock");
        assertTrue(wp.contains("if (p.getInventory().getItemInMainHand().getEnchantmentLevel(Enchantment.SILK_TOUCH) > 0) return;"), "B9: Silk Touch never doubles");
        assertTrue(wp.contains("if (energy <= 2) return;"), "the enchants from energy 3");
        assertTrue(wp.contains("e.setAmount(e.getAmount() * 2)"), "Extra EXP");
        assertTrue(wp.contains("if (!e.isCritical() && !p.isSprinting()) return;"), "Durability Chip: crits and sprint hits");
        assertTrue(read("GemType.java").contains("Amplification [Right-click an entity]"), "the guide");
        assertTrue(read("GemManager.java").contains("§f💸 §aAMPLIFICATION §4🤼 §8[Right-click an entity]"), "the lore");
        assertTrue(read("SoulboundGemsPlugin.java").contains("if (version < 23) {"), "migration 23");
    }

    @Test void theConfig() {
        YamlConfiguration c = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        assertEquals(2.5, c.getDouble("wealth.amplification.radius"));
        assertEquals(50, c.getInt("wealth.amplification.seconds"));
        assertEquals(40, c.getInt("wealth.unfortunate.seconds"));
        assertEquals(0.33, c.getDouble("wealth.unfortunate.chance"));
        assertEquals(2, c.getInt("wealth.itemlock.radius"));
        assertEquals(30, c.getInt("wealth.itemlock.seconds"));
        assertEquals(5, c.getInt("wealth.richrush.minutes"));
        assertEquals(0.25, c.getDouble("wealth.bonus-ores.chance"));
        assertEquals(180, c.getInt("cooldowns.amp"));
        assertEquals(600, c.getInt("cooldowns.richrush"));
        assertEquals(70, c.getInt("cooldowns.unfortunate"));
        assertEquals(70, c.getInt("cooldowns.itemlock"));
        assertEquals(0, c.getInt("cooldowns.pockets"));
        for (String k : List.of("unfortunate", "unfortunate-affected", "unfortunate-cooldown", "itemlock", "itemlock-affected", "itemlock-cooldown",
                "richrush", "richrush-cooldown", "amplification", "amplification-affected", "amplification-cooldown"))
            assertTrue(c.isString("wealth.messages." + k), k);
    }
}
