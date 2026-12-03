package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Speed's Blur: the trigger (either hand), one lightning clone per hit, where it stands, its hit and its short life. */
class BlurTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static String section(String s, String from, String to) {
        int a = s.indexOf(from);
        assertTrue(a >= 0, from);
        int b = s.indexOf(to, a + from.length());
        return s.substring(a, b < 0 ? s.length() : b);
    }

    // ------------------------------------------------------------------ the trigger

    @Test void triggersOnAMeleeHitWithTheGemInTheMainHand() throws Exception {
        assertTrue(BlurMath.triggers(true, false, true, true));
        assertFalse(BlurMath.triggers(false, false, true, true), "not a projectile or ability hit");
        assertFalse(BlurMath.triggers(true, true, true, true), "a clone's own hit never brings another clone");
        assertFalse(BlurMath.triggers(true, false, false, true), "Tier 2 only");
        assertFalse(BlurMath.triggers(true, false, true, false), "energy must allow powers");
        String g = read("GemListener.java");
        String trig = section(g, "// Blur T2: a melee hit with the Tier 2 Speed gem in the main hand", "return;");
        assertTrue(trig.contains("BlurMath.handOk(plugin.getConfig().getString(\"abilities.blur.trigger\", \"main-hand\"), inMain)"));
        assertTrue(trig.contains("BlurMath.triggers(melee, abilityHits > 0, gems.getTier(gem) >= 2"));
        assertTrue(BlurMath.handOk("main-hand", true));
        assertFalse(BlurMath.handOk("main-hand", false), "a sword hit with the gem in the off hand: no clone");
        assertTrue(BlurMath.handOk("either-hand", false), "the option kept for later");
        assertFalse(BlurMath.handOk(null, false), "the default is main-hand");
    }

    @Test void onePerCooldownAndNeverMoreThanTheMax() throws Exception {
        String b = section(read("GemListener.java"), "private void useBlur(Player p, LivingEntity victim) {", "/** Puff's hit combo");
        assertTrue(b.contains("cdRemain(p, \"blur\") > 0 || blurClones().count(p.getUniqueId()) >= Math.max(1, c.getInt(\"abilities.blur.max-clones\", 3))"));
        assertTrue(b.contains("cdStart(p, \"blur\", Math.max(0, c.getInt(\"abilities.blur.clone-cooldown-ticks\", 10)) * 50L);"));
        assertFalse(read("GemListener.java").contains("blurRuns"), "the old following run is gone");
    }

    @Test void theClonesHitIsADiamondSwordWithArmourCounting() throws Exception {
        String b = section(read("GemListener.java"), "private void useBlur(Player p, LivingEntity victim) {", "/** Puff's hit combo");
        assertTrue(b.contains("c.getDouble(\"abilities.blur.clone-damage\", 7.0)"));
        assertTrue(b.contains("abilityHits++;") && b.contains("gemAbilityHits++;"), "an ability hit: the cap and Broken apply");
        assertTrue(b.contains("t.damage(dmg, owner);"), "credited to you, armour counting (not piercing), no crit");
        assertFalse(b.contains("piercing("));
    }

    @Test void leftThenRightThenBehind() {
        // the target faces north (-z), toward the caster
        double fx = 0, fz = -1;
        double[] left = BlurMath.slot(0, fx, fz, 1.2), right = BlurMath.slot(1, fx, fz, 1.2), behind = BlurMath.slot(2, fx, fz, 1.2);
        assertArrayEquals(new double[] {-1.2, 0}, left, 1e-9, "facing north, left is west");
        assertArrayEquals(new double[] {1.2, 0}, right, 1e-9, "right is east");
        assertArrayEquals(new double[] {0, 1.2}, behind, 1e-9, "behind is south, away from the caster");
    }

    @Test void slotsTurnWithTheTarget() {
        double s = Math.sqrt(0.5);
        for (int i = 0; i < 3; i++) {
            double[] o = BlurMath.slot(i, s, s, 1.2);
            assertEquals(1.2, Math.hypot(o[0], o[1]), 1e-9, "about 1.2 blocks away");
        }
        double[] behind = BlurMath.slot(2, s, s, 1.2);
        assertEquals(-s * 1.2, behind[0], 1e-9);
        assertEquals(-s * 1.2, behind[1], 1e-9);
    }

    @Test void clonesFaceTheTarget() {
        assertEquals(0f, BlurMath.yaw(0, 0, 0, 5), 1e-4, "south");
        assertEquals(180f, Math.abs(BlurMath.yaw(0, 0, 0, -5)), 1e-4, "north");
        assertEquals(-90f, BlurMath.yaw(0, 0, 5, 0), 1e-4, "east");
        assertEquals(90f, BlurMath.yaw(0, 0, -5, 0), 1e-4, "west");
    }

    // ------------------------------------------------------------------ the clone

    @Test void lightningSwingVanish() throws Exception {
        String b = read("BlurClones.java");
        String strike = section(b, "void strike(Player owner, LivingEntity target, int lifeTicks, int swingTicks, Runnable onSwing) {", "/** Gone with the bolt");
        assertTrue(strike.contains("strikeLightningEffect(at)"), "a cosmetic bolt: no fire, no damage");
        assertTrue(strike.contains("try { swing(c); } catch (Throwable t)") && strike.contains("onSwing.run();"), "its hit lands with the swing, even if the swing fails");
        assertTrue(strike.contains("runTaskLater(plugin, () -> vanish(id, c), Math.max(2, lifeTicks))"), "gone after clone-ticks");
        assertTrue(section(b, "private void vanish(", "/** Every clone").contains("Particle.ELECTRIC_SPARK"), "yellow sparks");
        String dress = section(b, "static void dress(LivingEntity c, Player p) {", "private static ItemStack copy(");
        assertTrue(dress.contains("new ItemStack(Material.DIAMOND_SWORD)"), "an unenchanted diamond sword, whatever you hit with");
        assertTrue(dress.contains("eq.setDropChance(s, 0f)"), "never dropped");
    }

    @Test void theClonesAreOnlyAnEffectAndNeverLinger() throws Exception {
        String b = read("BlurClones.java");
        for (String s : List.of("setInvulnerable(true)", "setSilent(true)", "setCollidable(false)", "Team.OptionStatus.NEVER",
                "t.color(NamedTextColor.YELLOW)", "c.setPersistent(false)", "MannequinBody.available()", "ArmorStand.class")) assertTrue(b.contains(s), s);
        String g = read("GemListener.java");
        for (String s : List.of("onBlurCloneHurt(", "onBlurCloneShot(", "onBlurCloneTarget(", "e.getDrops().clear()",
                "if (blurClones != null) blurClones.removeOwner(p.getUniqueId()); // no clones left behind", // logout
                "blurClones.removeOwner(e.getEntity().getUniqueId())", // death
                "blurClones.removeOwner(e.getPlayer().getUniqueId())", // world change
                "if (blurClones != null) blurClones.removeAll();")) assertTrue(g.contains(s), s); // plugin disable
    }

    @Test void theConfigAndLore() throws Exception {
        YamlConfiguration c = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        assertEquals(7.0, c.getDouble("abilities.blur.clone-damage"), 1e-9);
        assertEquals(10, c.getInt("abilities.blur.clone-cooldown-ticks"));
        assertEquals(8, c.getInt("abilities.blur.clone-ticks"));
        assertEquals(3, c.getInt("abilities.blur.max-clones"));
        assertFalse(c.contains("abilities.blur.combo-window-seconds"), "no run any more");
        assertFalse(c.contains("cooldowns.blur"), "the 15 s cooldown is gone");
        assertTrue(read("GemType.java").contains("Blur [Hit with the gem in your main hand]: each hit summons a lightning clone that strikes with your weapon"));
        assertEquals("main-hand", c.getString("abilities.blur.trigger"));
        assertEquals("citizens", c.getString("abilities.blur.clone-type"), "a Citizens NPC by default (the armour stand without Citizens)");
        String m = read("SoulboundGemsPlugin.java");
        assertTrue(m.contains("c.set(\"abilities.blur.clone-damage\", 7.0)") && m.contains("\"cooldowns.blur\""), "old configs move once");
    }
}
