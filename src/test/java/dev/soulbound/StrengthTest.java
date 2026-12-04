package dev.soulbound;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Strength as in Chapter 3 (ST1-ST3): Sharpness by energy, Frailer and Nullify's shared cooldown, Chad Strength's crits, Bounty. */
class StrengthTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }
    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    private static String section(String s, String from, String to) {
        int a = s.indexOf(from);
        assertTrue(a >= 0, from);
        int b = s.indexOf(to, a + from.length());
        return s.substring(a, b < 0 ? s.length() : b);
    }

    @Test void sharpnessByTierAndEnergy() {
        int[] t2 = new int[7], t1 = new int[7];
        for (int e = 0; e <= 6; e++) { t2[e] = StrengthMath.sharpness(2, e); t1[e] = StrengthMath.sharpness(1, e); }
        assertArrayEquals(new int[] {0, 0, 0, 3, 4, 5, 5}, t2, "Tier 2: III at 3 up to V at 5+, none below");
        assertArrayEquals(new int[] {0, 1, 1, 1, 2, 2, 2}, t1, "Tier 1: II from 4, else I");
        assertTrue(StrengthPower.weapon(Material.DIAMOND_SWORD) && StrengthPower.weapon(Material.NETHERITE_AXE));
        assertFalse(StrengthPower.weapon(Material.DIAMOND_PICKAXE), "a pickaxe isn't an axe");
    }

    @Test void passivesWholeInventoryNoBloodthorns() throws Exception {
        String s = section(read("StrengthPower.java"), "void passives(Player p, int tier, int energy) {", "/** Swords and axes");
        assertTrue(s.contains("PotionEffectType.STRENGTH, ticks, 0"), "Strength I at both tiers");
        assertTrue(s.contains("p.getInventory().getContents()"), "every sword and axe you carry");
        String g = read("GemListener.java");
        assertFalse(g.contains("missing * 0.6"), "ST1: Bloodthorns stays off, as in Bliss");
        assertFalse(read("GemManager.java").contains("— Bloodthorns"));
        assertFalse(config().contains("passives.strength-level"));
    }

    @Test void nullifyRadiusScalesWithEnergy() {
        assertEquals(5, StrengthMath.nullifyRadius(5, 5), 1e-9);
        assertEquals(4.5, StrengthMath.nullifyRadius(5, 4), 1e-9);
        assertEquals(3.5, StrengthMath.nullifyRadius(5, 3), 1e-9);
        assertEquals(10, StrengthMath.nullifyRadius(10, 6), 1e-9, "scaled from the configured radius");
    }

    @Test void chadCountsCritsThenDoubles() {
        StrengthMath.Chad c = new StrengthMath.Chad(Long.MAX_VALUE, 3);
        assertFalse(c.hit(false), "a plain hit doesn't charge it");
        assertFalse(c.hit(true));
        assertFalse(c.hit(true));
        assertFalse(c.hit(true));
        assertTrue(c.charged(), "three crits: charged (all three dots red)");
        assertTrue(c.hit(false), "the next hit deals double, crit or not");
        assertFalse(c.charged(), "and it starts again");
        StrengthMath.Chad g = new StrengthMath.Chad(Long.MAX_VALUE, 8);
        for (int i = 0; i < 8; i++) assertFalse(g.hit(true));
        assertTrue(g.hit(true), "the group version: the 9th after 8 crits");
    }

    @Test void frailerAndNullifyShareOneCooldown() throws Exception {
        String sp = read("StrengthPower.java");
        String fr = section(sp, "public void onFrailer(EntityDamageByEntityEvent e) {", "/** Left-click (not on anyone)");
        assertTrue(fr.contains("EntityDamageEvent.DamageCause.ENTITY_ATTACK") && fr.contains("gl().abilityHitting()"), "a real melee hit");
        assertTrue(fr.contains("chat().ally(p, GEM)"), "never on an ally");
        assertTrue(fr.contains("gl().cooldownStart(p, \"frailer\", \"frailer\", energy)"));
        assertTrue(fr.contains("clearEffects(v)") && fr.contains("PotionEffectType.WEAKNESS"), "every effect cleared, then Weakness");
        assertTrue(fr.contains("bar(o, \"Frailer\""), "the victim's boss bar");
        String nu = section(sp, "void nullify(Player p, int energy) {", "private static void clearEffects(");
        assertTrue(nu.contains("gl().cooldownLeft(p, \"frailer\")") && nu.contains("gl().cooldownStart(p, \"frailer\", \"nullify\", energy)"), "S3: one cooldown");
        assertTrue(nu.contains("potionBlock.put(") && nu.contains("bar(o, \"Nullify\", block)"), "no potions for 30 s");
        assertTrue(sp.contains("Material.SPLASH_POTION") && sp.contains("Material.LINGERING_POTION") && sp.contains("Material.POTION"));
        YamlConfiguration c = config();
        assertEquals(90, c.getInt("cooldowns.frailer"));
        assertEquals(120, c.getInt("cooldowns.nullify"));
        assertEquals(20, c.getInt("strength.frailer.weakness-seconds"));
        assertEquals(5, c.getDouble("strength.nullify.radius"), 1e-9);
        assertEquals(30, c.getInt("strength.nullify.potion-block-seconds"));
        String g = read("GemListener.java");
        assertTrue(g.contains("if (left) { if (!aimingAtEntity(p)) plugin.strength().nullify(p, energy); return; } // B16: a hit is Frailer"));
        assertTrue(g.contains("hudEntry(icon(type, \"left\"), cdRemain(p, \"frailer\"), false)"), "the HUD shows the shared one");
    }

    @Test void chadStrengthBothVersions() throws Exception {
        String sp = read("StrengthPower.java");
        assertTrue(sp.contains("c.hit(e.isCritical())") && sp.contains("e.setDamage(e.getDamage() * 2)"));
        assertTrue(read("GemListener.java").contains("plugin.strength().chad(p, gems.getEnergy(inHand), e.getRightClicked())"));
        YamlConfiguration c = config();
        assertEquals(150, c.getInt("cooldowns.chad"));
        assertEquals(60, c.getInt("strength.chad.seconds"));
        assertEquals(3, c.getInt("strength.chad.crits"));
        assertEquals(8, c.getInt("strength.chad.group-crits"));
        assertEquals(4, c.getInt("strength.chad.group-radius"));
    }

    @Test void bountyReturnsEveryItem() throws Exception {
        String b = section(read("BountyHunt.java"), "private void offer(Player p, OfferHolder h, List<ItemStack> items) {", "/** \"3 minutes\"");
        assertTrue(b.contains("giveBack(p, items); // ST2"), "B17: the items come back");
        assertTrue(b.contains("You're already hunting them."), "no endless extending with the same items");
        assertEquals(180, config().getInt("cooldowns.bounty"));
    }

    @Test void messagesLoreAndMigration() throws Exception {
        YamlConfiguration c = config();
        for (String k : List.of("frailer", "frailer-affected", "frailer-cooldown", "nullify", "nullify-affected", "nullify-cooldown", "chad", "chad-group", "chad-cooldown"))
            assertNotNull(c.getString("strength.messages." + k), k);
        String m = read("GemManager.java");
        assertTrue(m.contains("FRAILER §4🧑 §8[Hit]") && m.contains("CHAD STRENGTH §4🤼 §8[Right-click an entity]"));
        String p = read("SoulboundGemsPlugin.java");
        assertTrue(p.contains("if (c.getInt(\"cooldowns.chad\", 150) == 120) { c.set(\"cooldowns.chad\", 150);"));
        assertTrue(p.contains("if (c.getInt(\"cooldowns.bounty\", 180) == 35) { c.set(\"cooldowns.bounty\", 180);"));
    }
}
