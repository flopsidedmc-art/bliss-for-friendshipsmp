package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Life: no free Absorption, no permanent Saturation; food gives bonus saturation, golden food absorption one level higher. */
class LifeFoodTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    private static String section(String s, String from, String to) {
        int a = s.indexOf(from);
        assertTrue(a >= 0, from);
        int b = s.indexOf(to, a + from.length());
        return s.substring(a, b < 0 ? s.length() : b);
    }

    @Test void thePassiveGivesNothingForFree() throws Exception {
        String g = read("GemListener.java");
        String life = section(g, "case LIFE:", "case PUFF:");
        assertFalse(life.contains("PotionEffectType.SATURATION"), "no permanent Saturation");
        assertFalse(life.contains("PotionEffectType.ABSORPTION"), "no free Absorption");
        assertTrue(life.contains("PotionEffectType.REGENERATION"), "the regen stays");
        assertTrue(life.contains("p.removePotionEffect(PotionEffectType.WITHER);"), "wither immune stays");
        assertFalse(g.contains("lastHurt") || read("LifeMath.java").contains("absorptionDue"), "the refill timer is gone");
    }

    @Test void foodBoostsSaturation() {
        assertEquals(9f, LifeMath.fedSaturation(5f, 4), 1e-6);
        assertEquals(20f, LifeMath.fedSaturation(18f, 4), 1e-6, "never above a full bar");
        assertEquals(20f, LifeMath.fedSaturation(20f, 4), 1e-6);
        assertEquals(7f, LifeMath.fedSaturation(7f, -3), 1e-6, "a negative bonus never takes any away");
        assertEquals(4.0, config().getDouble("life.food.bonus-saturation"));
    }

    @Test void theEatHandler() throws Exception {
        String g = read("GemListener.java");
        assertTrue(g.contains("@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)\n    public void onLifeEat(PlayerItemConsumeEvent e) {"),
                "only food actually eaten");
        String eat = section(g, "public void onLifeEat(PlayerItemConsumeEvent e) {", "/** Flux Tireless");
        assertTrue(eat.contains("if (!food.isEdible()) return;"), "food only (not potions or milk)");
        assertTrue(eat.contains("gems.getType(gem) != GemType.LIFE || !EnergyStage.allowsPassives(gems.getEnergy(gem)) || isGemDisabled(p)"),
                "a Life gem with passives on, like the rest of the kit");
        assertTrue(eat.contains("p.setSaturation(LifeMath.fedSaturation(p.getSaturation(), bonus));"));
        assertTrue(eat.contains("food == Material.GOLDEN_CARROT && carrotTicks > 0")
                && eat.contains("new PotionEffect(PotionEffectType.ABSORPTION, carrotTicks, 0)"), "a golden carrot: Absorption I");
        assertEquals(120, config().getInt("life.food.golden-carrot-absorption-seconds"));
        // golden apples: their own Absorption comes one level higher (cause FOOD), the plugin's is never raised again
        String boost = section(g, "public void onLifeAbsorption(EntityPotionEffectEvent e) {", "/**");
        assertTrue(boost.contains("got.getAmplifier() + 1") && boost.contains("EntityPotionEffectEvent.Cause.PLUGIN"));
    }

    @Test void theOldKeyIsMigratedAndTheLoreSaysSo() throws Exception {
        assertFalse(config().contains("life.absorption"));
        String s = read("SoulboundGemsPlugin.java");
        assertTrue(s.contains("// 17: Life's free Absorption refill is gone"));
        assertTrue(s.contains("if (version < 17 && c.contains(\"life.absorption\", true)) { c.set(\"life.absorption\", null);"));
        String gm = read("GemManager.java");
        assertTrue(gm.contains("\"§7— Bonus Saturation §8[any food]\"") && gm.contains("\"§7— Bonus Absorption §8[golden food]\""));
        java.util.regex.Matcher lv = java.util.regex.Pattern.compile("LORE_VERSION = (\\d+)").matcher(gm);
        assertTrue(lv.find() && Integer.parseInt(lv.group(1)) >= 15, "old Life gems' lore is rebuilt once (15, or a later rebuild)");
        assertFalse(read("GemType.java").contains("Absorption 2 over time"));
    }
}
