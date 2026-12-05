package dev.soulbound;

import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Speed as in Chapter 3 (SP1-SP4): the passives by energy, Thunder Step, Blur's four strikes, both Speedy Storms. */
class SpeedTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }
    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    private static String section(String s, String from, String to) {
        int a = s.indexOf(from);
        assertTrue(a >= 0, from);
        int b = s.indexOf(to, a + from.length());
        return s.substring(a, b < 0 ? s.length() : b);
    }

    // ------------------------------------------------------------------ passives (S2: Chapter 3's thresholds)

    @Test void efficiencyAndSoulSpeedByTierAndEnergy() {
        assertArrayEquals(new int[] {0, 0, 2, 3, 4, 5, 5}, levels(2, true), "Tier 2 Efficiency: II at 2 up to V at 5+");
        assertArrayEquals(new int[] {0, 0, 1, 2, 2, 2, 2}, levels(1, true), "Tier 1 Efficiency: I at 2, II above");
        assertArrayEquals(new int[] {0, 0, 0, 1, 2, 3, 3}, levels(2, false), "Tier 2 Soul Speed: I at 3 up to III at 5+");
        assertArrayEquals(new int[] {0, 0, 0, 1, 1, 1, 1}, levels(1, false), "Tier 1 Soul Speed: I from 3");
    }

    private static int[] levels(int tier, boolean eff) {
        int[] out = new int[7];
        for (int e = 0; e <= 6; e++) out[e] = eff ? SpeedMath.efficiency(tier, e) : SpeedMath.soulSpeed(tier, e);
        return out;
    }

    @Test void passivesAsChapterThree() throws Exception {
        String s = section(read("SpeedPower.java"), "void passives(Player p, int tier, int energy, boolean offhand) {", "// ------------------------------------------------------------------ Thunder Step");
        assertTrue(s.contains("PotionEffectType.SPEED, ticks, t2 ? 1 : 0"), "Speed II at Tier 2");
        assertTrue(s.contains("if (energy > 3) // SP2: with any boots"), "Dolphin's Grace from energy 4, any boots");
        assertTrue(s.contains("for (ItemStack it : p.getInventory().getContents())"), "the whole inventory, not just the hands");
        assertTrue(s.contains("Enchantment.DEPTH_STRIDER"), "the swim trail skips Depth Strider boots");
        assertTrue(read("GemListener.java").contains("plugin.speed().passives(p, tier, energy, gem == p.getInventory().getItemInOffHand())"));
        assertFalse(config().contains("passives.speed-level"), "the level comes from the tier now");
    }

    // ------------------------------------------------------------------ Thunder Step (SP3)

    @Test void thunderStepSwapsOrPushes() throws Exception {
        String t = section(read("SpeedPower.java"), "void thunderStep(Player p, int energy) {", "/** Chapter 3 swaps with any entity");
        assertTrue(t.indexOf("plugin.eventRefuses(p, \"thunderstep\")") < t.indexOf("gl().cooldownStart(p, \"thunderstep\", energy)"), "an event refusal costs no cooldown");
        assertTrue(t.contains("p.getTargetEntity(Math.max(1, cfgI(\"thunder-step.target-range\", 20)))"));
        assertTrue(t.contains("target.teleport(mine);") && t.contains("p.teleport(to);"), "a swap");
        assertTrue(t.contains("multiply(cfg(\"thunder-step.push\", 1.5))"), "or a push");
        assertFalse(t.contains("8000") || t.contains("hit"), "SP3: no Chapter 1-2 cooldown cut on a hit");
        String sw = section(read("SpeedPower.java"), "private boolean swappable(Entity e) {", "/** A ring of cloud");
        assertTrue(sw.contains("!plugin.inPantheonEvent(o)") && sw.contains("GameMode.SPECTATOR") && sw.contains("isClone(e)"));
        YamlConfiguration c = config();
        assertEquals(20, c.getInt("speed.thunder-step.target-range"));
        assertEquals(1.5, c.getDouble("speed.thunder-step.push"), 1e-9);
        assertEquals(33, c.getInt("cooldowns.thunderstep"));
        assertTrue(read("GemListener.java").contains("plugin.speed().thunderStep(p, energy)"), "the off hand's held right-click");
    }

    // ------------------------------------------------------------------ Blur (SP1)

    @Test void blurSpotsAreChapterThrees() {
        Location v = new Location(null, 0, 64, 0, 0, 0); // facing south (+z)
        Location left = SpeedMath.around(v, SpeedMath.BLUR_SPOTS[0]);
        assertEquals(3, left.getX(), 1e-9, "facing south, 3 to the left is +x");
        assertEquals(0, left.getZ(), 1e-9);
        Location front = SpeedMath.around(v, SpeedMath.BLUR_SPOTS[2]);
        assertEquals(3, front.getZ(), 1e-9, "3 in front");
        assertEquals(-2, front.getX(), 1e-9, "and 2 to the right");
        Location behind = SpeedMath.around(v, SpeedMath.BLUR_SPOTS[3]);
        assertEquals(-3, behind.getZ(), 1e-9);
        assertEquals(65, behind.getY(), 1e-9, "1 up");
        for (double[] spot : SpeedMath.BLUR_SPOTS) {
            Location at = SpeedMath.around(v, spot);
            org.bukkit.util.Vector look = at.getDirection(), to = v.toVector().subtract(at.toVector()).normalize();
            assertEquals(1.0, look.dot(to), 1e-6, "each clone faces the target");
        }
    }

    @Test void blurDamageIsFinal() {
        assertArrayEquals(new double[] {2, 2, 3, 2}, SpeedMath.blurDamage(null), 1e-9, "1, 1, 1.5 and 1 hearts");
        assertArrayEquals(new double[] {4, 2, 3, 2}, SpeedMath.blurDamage(List.of(4.0)), 1e-9);
        assertArrayEquals(new double[] {0, 2, 3, 2}, SpeedMath.blurDamage(List.of(-1.0)), 1e-9, "never negative");
        assertEquals(List.of(2.0, 2.0, 3.0, 2.0), config().getDoubleList("speed.blur.damage"));
    }

    @Test void blurArmsThenStrikesFourTimes() throws Exception {
        String sp = read("SpeedPower.java");
        String arm = section(sp, "void armBlur(Player p, int energy) {", "boolean blurArmed(");
        assertTrue(arm.contains("cfg(\"blur.armed-seconds\", 5)") && arm.contains("\"blur-unarmed\""), "armed 5 s, then told it's gone");
        String hit = section(sp, "public void onBlurHit(EntityDamageByEntityEvent e) {", "// ------------------------------------------------------------------ Speedy Storm");
        assertTrue(hit.contains("EntityDamageEvent.DamageCause.ENTITY_ATTACK") && hit.contains("gl().abilityHitting()"), "a real melee hit only");
        assertTrue(hit.contains("gl().isTrusted(p, o)) { chat().ally(p, GEM); return; } // stays armed"), "never on an ally");
        assertTrue(hit.contains("gl().cooldownStart(p, \"blur\", energy)"), "the cooldown starts on the hit");
        assertTrue(hit.contains("gl().blurClones().strikeAt(p, v, at,"), "a clone per strike (Citizens, armour stand fallback)");
        assertTrue(hit.contains("gl().beamHit(v, dmg[k], p)"), "final damage, credited to you");
        assertTrue(hit.contains("chat().tagDeath(v, p,"), "the death message");
        {
            String g = read("GemListener.java");
            assertTrue(g.contains("if (left) { if (!aimingAtEntity(p)) plugin.speed().armBlur(p, energy); return; }"), "left-click arms it");
            assertTrue(ClickMath.leftClickPower(GemType.SPEED), "and the left-click filter lets Speed through (ClickTest)");
            assertFalse(g.contains("useBlur("), "the old clone-per-hit Blur is gone");
        }
        assertEquals(90, config().getInt("cooldowns.blur"));
        assertEquals(5, config().getInt("speed.blur.armed-seconds"));
    }

    @Test void theClonesAreOnlyAnEffectAndNeverLinger() throws Exception {
        String b = read("BlurClones.java");
        for (String s : List.of("setInvulnerable(true)", "setSilent(true)", "setCollidable(false)", "Team.OptionStatus.NEVER",
                "c.setPersistent(false)", "MannequinBody.available()", "ArmorStand.class")) assertTrue(b.contains(s), s);
        String at = section(b, "void strikeAt(Player owner, LivingEntity target, Location at, int lifeTicks) {", "/** Gone with the bolt");
        assertFalse(at.contains("strikeLightning"), "no bolt on a Blur clone");
        assertTrue(at.contains("vanish(id, c), Math.max(2, lifeTicks)"));
        String g = read("GemListener.java");
        for (String s : List.of("onBlurCloneHurt(", "onBlurCloneShot(", "onBlurCloneTarget(", "e.getDrops().clear()",
                "blurClones.removeOwner(e.getEntity().getUniqueId())", "if (blurClones != null) blurClones.removeAll();")) assertTrue(g.contains(s), s);
        assertEquals("citizens", config().getString("abilities.blur.clone-type"));
        assertEquals("citizens", BlurMath.cloneType(null, true, false));
        assertEquals("fallback", BlurMath.cloneType("citizens", false, true), "Citizens missing: the armour stand");
        assertEquals("mannequin", BlurMath.cloneType("Mannequin", false, true));
    }

    // ------------------------------------------------------------------ Speedy Storm (SP4)

    @Test void theLightningStorm() throws Exception {
        String sp = read("SpeedPower.java");
        assertTrue(sp.contains("plugin.eventRefuses(p, \"speedy-storm\")"));
        String struck = section(sp, "public void onStruck(", "@EventHandler");
        assertTrue(struck.contains("PotionEffectType.SPEED") && struck.contains(", 5, true"), "Speed VI for the caster");
        assertTrue(struck.contains("gl().isTrusted("), "trusted players are never hurt");
        assertTrue(struck.contains("plugin.flux().stun(v,"), "everyone else is stunned");
        assertTrue(sp.contains("public void onIgnite(") && sp.contains("BlockIgniteEvent.IgniteCause.LIGHTNING"), "no fires");
        assertTrue(sp.contains("public void onCombust("), "nobody set alight");
        YamlConfiguration c = config();
        assertEquals(20, c.getInt("speed.storm.seconds"));
        assertEquals(3, c.getInt("speed.storm.stun-seconds"));
        assertEquals(150, c.getInt("cooldowns.storm"));
        assertFalse(c.contains("abilities.storm"), "the old cursor strike and its charges are gone");
    }

    @Test void theGroupStorm() throws Exception {
        String sp = read("SpeedPower.java");
        assertTrue(sp.contains("AttributeModifier.Operation.ADD_NUMBER") && sp.contains("cfg(\"storm.attack-speed\", 6) - 4"), "attack speed 6");
        assertTrue(read("GemListener.java").contains("plugin.speed().storm(p, gems.getEnergy(inHand), e.getRightClicked())"), "right-click an entity");
        assertEquals(4, config().getInt("speed.storm.group-radius"));
        assertEquals(30, config().getInt("speed.storm.group-seconds"));
    }

    // ------------------------------------------------------------------ chat, lore, migration

    @Test void chapterThreeMessages() throws Exception {
        YamlConfiguration c = config();
        for (String k : List.of("thunderstep", "thunderstep-cooldown", "blur-armed", "blur-unarmed", "blur-used", "blur-affected", "blur-cooldown",
                "storm", "storm-group", "storm-cooldown")) assertNotNull(c.getString("speed.messages." + k), k);
        assertEquals("&f🎯&#FEFD17Blur Unreadied, You took too long", c.getString("speed.messages.blur-unarmed"), "B19 fixed");
        String chat = read("GemChat.java");
        assertTrue(chat.contains("now - last < 1000"), "the cooldown line at most once a second");
        assertTrue(chat.contains("Component.translatable(t.format"), "the death message keeps its names apart");
    }

    @Test void loreNamesAndMigration() throws Exception {
        String m = read("GemManager.java");
        assertTrue(m.contains("§f§lBECOME A BLUR") && m.contains("§7— §eThunder Step") && m.contains("SPEEDY STORM §4🤼"));
        assertTrue(m.matches("(?s).*LORE_VERSION = (1[7-9]|[2-9][0-9]);.*"), "17: Speed (or later)");
        assertEquals("Thunder Step", GemNames.DEFAULTS.get(GemType.SPEED).get("thunderstep"));
        String p = read("SoulboundGemsPlugin.java");
        assertTrue(p.contains("if (c.getInt(\"cooldowns.thunderstep\", 33) == 15) { c.set(\"cooldowns.thunderstep\", 33);"));
        assertTrue(p.contains("if (c.getInt(\"cooldowns.storm\", 150) == 120) { c.set(\"cooldowns.storm\", 150);"));
        assertTrue(p.contains("if (version < 20) { // Speed as Chapter 3 had it"));
    }
}
