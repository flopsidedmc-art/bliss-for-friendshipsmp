package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Life as in Chapter 3 (LifePower, LifeMath): the routing, radii, max-health effects, the passives, and the Vortex's drain. */
class LifeTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    private static String section(String s, String from, String to) {
        int a = s.indexOf(from);
        assertTrue(a >= 0, from);
        int b = s.indexOf(to, a + from.length());
        return s.substring(a, b < 0 ? s.length() : b);
    }

    @Test void theControls() {
        assertEquals(LifeMath.Action.DRAINER, LifeMath.route(true, false, false), "left-click: Heart Drainer");
        assertEquals(LifeMath.Action.NONE, LifeMath.route(true, false, true), "a left-click on someone is a hit: Heart Lock (B16)");
        assertEquals(LifeMath.Action.PRECINCT, LifeMath.route(false, true, true), "right-click an entity: Privilege Precinct");
        assertEquals(LifeMath.Action.CIRCLE, LifeMath.route(false, true, false), "right-click anywhere else: Life Circle");
        assertEquals(LifeMath.Action.NONE, LifeMath.route(false, false, false));
    }

    @Test void theRadiiByEnergy() {
        assertEquals(3, LifeMath.drainerRadius(3, 5), 1e-9);
        assertEquals(2.5, LifeMath.drainerRadius(3, 4), 1e-9);
        assertEquals(2.5, LifeMath.drainerRadius(3, 3), 1e-9);
        assertEquals(1.5, LifeMath.drainerRadius(3, 2), 1e-9);
        assertEquals(1.5, LifeMath.drainerRadius(3, 1), 1e-9);
        assertEquals(3.5, LifeMath.circleRadius(3.5, 5), 1e-9);
        assertEquals(3.5, LifeMath.circleRadius(3.5, 4), 1e-9);
        assertEquals(2.5, LifeMath.circleRadius(3.5, 3), 1e-9);
        assertEquals(2.5, LifeMath.circleRadius(3.5, 2), 1e-9);
        assertEquals(1.5, LifeMath.circleRadius(3.5, 1), 1e-9);
        assertEquals(4, LifeMath.precinctRadius(4, 3), 1e-9);
        assertEquals(2, LifeMath.precinctRadius(4, 2), 1e-9);
        assertEquals(6, LifeMath.drainerRadius(6, 5), 1e-9, "the config scales them");
    }

    @Test void maxHealthGoesOnTopAndComesBack() {
        assertEquals(-4, LifeMath.clampAmount(20, -4, 2), 1e-9, "Heart Drainer: 2 hearts off (S4: Chapter 3's 2 x2)");
        assertEquals(-4, LifeMath.clampAmount(40, -4, 2), 1e-9, "on top of whatever the max is (a 40 HP player keeps 36)");
        assertEquals(-2, LifeMath.clampAmount(4, -4, 2), 1e-9, "never below 1 heart");
        assertEquals(0, LifeMath.clampAmount(2, -8, 2), 1e-9);
        assertEquals(10, LifeMath.clampAmount(20, 10, 2), 1e-9, "Privilege Precinct: +5 hearts");
        assertEquals(-6, LifeMath.lockAmount(14, 20), 1e-9, "Heart Lock: the max is the health they have now");
        assertEquals(0, LifeMath.lockAmount(20, 20), 1e-9, "full health: held where it is");
        assertTrue(LifeMath.lockable(20, 6) && !LifeMath.lockable(6, 6), "Chapter 3: only above 3 hearts");
        assertEquals(8, LifeMath.circleAmount(true, 8, 8), 1e-9);
        assertEquals(-8, LifeMath.circleAmount(false, 8, 8), 1e-9);
    }

    @Test void theCircleHoldsSteadilyAndLeavesTheLockedAlone() {
        assertTrue(LifeMath.circleTakes(false, false, false, false));
        assertFalse(LifeMath.circleTakes(true, false, false, false), "not the caster");
        assertFalse(LifeMath.circleTakes(false, true, false, false), "not someone heart-locked (Chapter 3)");
        assertFalse(LifeMath.circleTakes(false, false, true, false), "not someone drained (Chapter 3's lifeblessed)");
        assertFalse(LifeMath.circleTakes(false, false, false, true), "not someone another circle has");
        LifeMath.Timers t = new LifeMath.Timers();
        UUID a = UUID.randomUUID();
        t.give(a, "drain", 60_000);
        t.give(a, "drain", 70_000);
        assertFalse(t.due(a, "drain", 69_999), "a refresh, never a second one");
        assertTrue(t.due(a, "drain", 70_000));
        t.give(a, "lock", 20_000);
        assertEquals(Set.of("drain", "lock"), t.kinds(a));
        assertTrue(t.take(a, "drain") && !t.take(a, "drain"), "taken off once");
        assertTrue(t.take(a, "lock"));
        assertTrue(t.ids().isEmpty(), "nothing kept for them");
    }

    @Test void theEffectsAreKeyedUnsavedModifiersTakenOffEveryWay() throws Exception {
        String p = read("LifePower.java");
        assertTrue(p.contains("a.removeModifier(k);") && p.contains("a.addTransientModifier(new AttributeModifier(k, amt, AttributeModifier.Operation.ADD_NUMBER));"),
                "one keyed modifier a kind, replaced not added, never saved (S4, B21)");
        assertFalse(p.contains("setBaseValue") || read("GemListener.java").contains("setBaseValue"), "nobody's own max health is ever set");
        for (String h : new String[] {"public void onDeath(", "public void onRespawn(", "public void onQuit(", "public void onJoin("}) {
            int i = p.indexOf(h);
            assertTrue(i >= 0 && p.substring(i, i + 200).contains("clearAll("), h);
        }
        String plugin = read("SoulboundGemsPlugin.java");
        assertTrue(plugin.contains("life.start()") && plugin.contains("life.shutdown()"));
        assertFalse(Files.exists(Path.of("src/main/java/dev/soulbound/LifeBlessing.java")), "the old blessing is gone");
    }

    @Test void theDrainerHitsEveryoneAtOnce() throws Exception {
        String d = section(read("LifePower.java"), "void heartDrainer(Player p, int energy) {", "/** A hit (Tier 2");
        assertTrue(d.contains("for (Entity en : p.getNearbyEntities(r, r, r))") && !d.contains("runTaskLater"), "all at once (B6), nothing waits a minute per target");
        assertTrue(d.contains("gl().isTrusted(p, o)"), "never your friends");
        assertTrue(d.contains("apply(v, DRAIN, -amount, ms)"));
        String lock = section(read("LifePower.java"), "public void onHeartLock(", "// -----");
        assertTrue(lock.contains("gl().cooldownStart(p, \"heartdrainer\", \"heartlock\", energy);"), "one cooldown with Heart Drainer");
        assertTrue(lock.contains("chat().ally(p, GEM)"));
        assertTrue(lock.contains("clear(v, CIRCLE);"), "a circle lets go of the locked");
    }

    @Test void theRouting() throws Exception {
        String gl = read("GemListener.java");
        String r = section(gl, "if (type == GemType.LIFE) {\n            if (plugin.life() == null) return;", "// Flux routing");
        assertTrue(r.contains("if (left) { if (!aimingAtEntity(p)) plugin.life().heartDrainer(p, energy); return; }"), "B16");
        assertTrue(r.contains("plugin.chat().needTier2(p, \"life\", \"&#FE04B4\")"));
        assertTrue(gl.contains("plugin.life().rightClick(p, e.getRightClicked(), gems.getEnergy(inHand));"), "Privilege Precinct on an entity");
        assertTrue(gl.contains("if (p.isSneaking()) return; // sneak + right-click is Green Thumb (LifePower)"), "the Vortex leaves Green Thumb alone");
        assertTrue(gl.contains("if (gtype == GemType.LIFE) return; // Heart Lock and Radiant Fist: LifePower"));
        for (String gone : new String[] {"useHeartDrainer", "useCircleOfLife", "lockHearts", "heartOrig", "onLifeEat", "onLifeAbsorption", "PotionEffectType.REGENERATION, 100, 0, true"})
            assertFalse(gl.contains(gone), gone + " is gone (L1)");
    }

    @Test void thePassives() {
        assertFalse(LifeMath.greenThumb(1));
        assertTrue(LifeMath.greenThumb(2));
        assertFalse(LifeMath.foodPassive(2));
        assertTrue(LifeMath.foodPassive(3) && LifeMath.unbreakingPassive(3));
        assertFalse(LifeMath.witherImmune(3));
        assertTrue(LifeMath.witherImmune(4));
        assertFalse(LifeMath.radiantFist(4));
        assertTrue(LifeMath.radiantFist(5));
        assertEquals(6f, LifeMath.bonusSaturation(4f, 1), 1e-6, "Tier 1: half as much again");
        assertEquals(8f, LifeMath.bonusSaturation(4f, 2), 1e-6, "Tier 2: double");
        assertEquals(20f, LifeMath.bonusSaturation(15f, 2), 1e-6, "never above 20");
        assertEquals(1, LifeMath.absorptionAmplifier(false), "a golden apple: Absorption II");
        assertEquals(4, LifeMath.absorptionAmplifier(true), "an enchanted one: V");
        for (String m : new String[] {"GRASS_BLOCK", "SAND", "GRAVEL", "MOSS_BLOCK"}) assertFalse(LifeMath.greenThumbBlock(m), m);
        assertTrue(LifeMath.greenThumbBlock("WHEAT") && LifeMath.greenThumbBlock("OAK_SAPLING"));
        for (String u : new String[] {"ZOMBIE", "SKELETON", "WITHER", "PHANTOM", "ZOMBIFIED_PIGLIN", "DROWNED"}) assertTrue(LifeMath.undead(u), u);
        assertFalse(LifeMath.undead("CREEPER") || LifeMath.undead("PLAYER"));
        assertEquals(10, LifeMath.radiant(5, 2), 1e-9);
        assertEquals(7.5, LifeMath.radiant(5, 1), 1e-9);
        assertEquals(3, LifeMath.unbreaking(2, 0));
        assertEquals(3, LifeMath.unbreaking(2, 2));
        assertEquals(0, LifeMath.unbreaking(2, 3), "already there");
        assertEquals(1, LifeMath.unbreaking(1, 0));
        assertEquals(0, LifeMath.unbreaking(1, 1));
        assertTrue(LifeMath.armour("DIAMOND_HELMET") && LifeMath.armour("TURTLE_HELMET") && LifeMath.armour("NETHERITE_BOOTS"));
        assertFalse(LifeMath.armour("ELYTRA") || LifeMath.armour("DIAMOND_SWORD"));
    }

    @Test void theDrainFilter() {
        for (String m : new String[] {"GRASS_BLOCK", "DIRT", "PODZOL", "MOSS_BLOCK", "SAND", "STONE", "OAK_LOG", "BIRCH_LOG"})
            assertTrue(LandMath.eligible(m, false, false), m);
        assertTrue(LandMath.eligible("OAK_LEAVES", false, false), "natural leaves (they vanish)");
        assertFalse(LandMath.eligible("OAK_LEAVES", false, true), "placed leaves stay");
        for (String m : new String[] {"CHEST", "WHITE_BED", "OAK_DOOR", "REDSTONE_WIRE", "OAK_SIGN", "WHITE_BANNER", "PLAYER_HEAD",
                "BEDROCK", "OAK_PLANKS", "FARMLAND", "DIAMOND_ORE"}) assertFalse(LandMath.eligible(m, false, false), m);
        assertFalse(LandMath.eligible("DIRT", true, false), "anything with a block entity");
        for (String m : new String[] {"SHORT_GRASS", "FERN", "POPPY", "DANDELION", "WHEAT", "CARROTS", "POTATOES", "BEETROOTS", "TALL_GRASS", "SUNFLOWER"})
            assertTrue(LandMath.lifePlant(m), m + " withers");
        assertTrue(LandMath.tallPlant("TALL_GRASS") && LandMath.tallPlant("ROSE_BUSH"), "both halves go together");
        assertFalse(LandMath.lifePlant("TORCH"));
    }

    @Test void theVortexWorksAnywhereAndTheDrainIsSafe() throws Exception {
        String gl = read("GemListener.java");
        int i = gl.indexOf("private void useVitalityVortex(");
        String v = gl.substring(i, gl.indexOf("\n    }\n", i));
        assertFalse(v.contains("not enough nature") || v.contains("cdClear"), "it always works");
        assertTrue(v.contains("RESISTANCE") && v.contains("REGENERATION") && v.contains("ABSORPTION"), "and always gives its buffs");
        String d = read("VortexDrain.java");
        assertTrue(d.contains("LandWorks.holdsLiquid("), "a block holding back water or lava is never touched");
        assertTrue(d.contains("dead == Material.GRAVEL && !b.getRelative(BlockFace.DOWN).getType().isSolid()"), "nothing it places can fall");
        assertTrue(d.contains("works.restoreOne(j, e)") && d.contains("works.candidate("), "the shared restore and filter (with Crisp)");
        assertTrue(d.contains("\"vortex\", w,") && d.contains(", false, restoreAt)"), "its blocks drop their dead version when broken");
    }

    @Test void theConfig() {
        YamlConfiguration c = config();
        assertEquals(4, c.getInt("life.heart-drainer.max-health"));
        assertEquals(60, c.getInt("life.heart-drainer.seconds"));
        assertEquals(20, c.getInt("life.heart-lock.seconds"));
        assertEquals(30, c.getInt("life.life-circle.seconds"));
        assertEquals(8, c.getInt("life.life-circle.trusted-max-health"));
        assertEquals(10, c.getInt("life.privilege-precinct.caster-max-health"));
        assertEquals(8, c.getInt("life.privilege-precinct.ally-max-health"));
        assertEquals(90, c.getInt("life.privilege-precinct.seconds"));
        assertFalse(c.contains("life.circle-of-life") || c.contains("life.food"), "the blessing and the old food bonus are gone");
        assertTrue(c.getBoolean("life.vitality-vortex.drain"));
        assertEquals(5, c.getInt("life.vitality-vortex.drain-radius"));
        assertEquals(0.45, c.getDouble("life.vitality-vortex.drain-chance"));
        assertEquals(30, c.getInt("life.vitality-vortex.restore-after-seconds"));
        assertEquals(Set.of("DEAD_TUBE_CORAL_BLOCK", "DEAD_BRAIN_CORAL_BLOCK", "DEAD_BUBBLE_CORAL_BLOCK", "DEAD_FIRE_CORAL_BLOCK",
                "DEAD_HORN_CORAL_BLOCK", "ANDESITE", "TUFF", "GRAVEL", "COARSE_DIRT", "COBBLESTONE"),
                c.getConfigurationSection("life.vitality-vortex.dead-blocks").getKeys(false));
        assertEquals("BLOCK_AMETHYST_BLOCK_CHIME", c.getString("sounds.life.blessing.event"));
        assertEquals("BLOCK_AZALEA_LEAVES_PLACE", c.getString("sounds.life.regrow.event"));
        assertFalse(c.contains("sounds.life.siphon"), "the dead Siphon is gone");
        assertEquals(60, c.getInt("cooldowns.vortex"), "the Vortex keeps its 60 s");
        assertEquals(120, c.getInt("cooldowns.heartdrainer"));
        assertEquals(120, c.getInt("cooldowns.heartlock"));
        assertEquals(180, c.getInt("cooldowns.circle"));
        assertEquals(180, c.getInt("cooldowns.precinct"));
    }

    @Test void theMigrationKeepsYourVortexAndTheLoreIsRebuilt() throws Exception {
        String s = read("SoulboundGemsPlugin.java");
        assertTrue(s.contains("if (version < 26) {") && s.contains("c.set(\"balance-version\", 26);") && s.contains("if (version >= 26) return;"));
        assertTrue(s.contains("c.set(\"life.vitality-vortex.\" + en.getKey(), en.getValue());"), "your Vortex settings stay");
        String gm = read("GemManager.java");
        assertTrue(gm.contains("LORE_VERSION = 23;"));
        assertTrue(gm.contains("PRIVILEGE PRECINCT") && gm.contains("LIFE CIRCLE") && gm.contains("HEART LOCK"));
    }
}
