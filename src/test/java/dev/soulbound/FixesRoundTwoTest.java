package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Fixes from the practice server, round 2: Life's absorption and regen, autosmelt, the campfire, Thunderstep, Drift. */
class FixesRoundTwoTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    // ------------------------------------------------------------------ 1. Life

    @Test void absorptionRefillsOnlyWhenGoneAndOutOfCombat() {
        long refill = 15_000;
        assertTrue(LifeMath.absorptionDue(0, 20_000, refill), "all gone, 20 s quiet: back");
        assertFalse(LifeMath.absorptionDue(0, 3_000, refill), "all gone but hurt 3 s ago: never during a fight");
        assertFalse(LifeMath.absorptionDue(2.0, 60_000, refill), "some yellow hearts left: not refilled");
        assertTrue(LifeMath.absorptionDue(0, Long.MAX_VALUE / 2, refill), "never hurt yet (first time holding it)");
        assertEquals(15, config().getInt("life.absorption.refill-after-seconds"));
    }

    @Test void lifeRegenerationHealsOnItsOwnRhythm() {
        // The old passive re-added Regeneration I (80 ticks) every 2 ticks: the countdown never reached a heal.
        assertEquals(0, LifeMath.heals(80, 2, 0, 400, false), "the bug: no heal at all");
        // Now: re-added only as it runs out, so vanilla's 1 HP every 50 ticks is kept.
        int n = LifeMath.heals(100, 2, 0, 400, true);
        assertTrue(n >= 7 && n <= 9, "about 8 heals in 400 ticks, got " + n);
        assertFalse(LifeMath.regenDue(true, 1, 3), "a stronger regeneration (a campfire) is left alone");
        assertTrue(LifeMath.regenDue(false, 0, 0));
        assertFalse(LifeMath.regenDue(true, 0, 60), "not while it still runs");
    }

    // ------------------------------------------------------------------ 3. the Cozy Campfire

    @Test void campfireRegenHealsTheWholeTime() throws Exception {
        assertEquals(0, LifeMath.heals(60, 2, 1, 1200, false), "the bug: Regeneration II re-added every 2 ticks never healed");
        int n = LifeMath.heals(GemListener.CAMPFIRE_REGEN_TICKS, 20, 1, 1200, false);
        assertTrue(n >= 55, "about one heal a second for the minute it burns, got " + n);
        String g = read("GemListener.java");
        assertTrue(g.contains("boolean pulse = now - camp.lastPulse >= 1000;"), "refreshed once a second");
        assertTrue(g.contains("if (pulse) o.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, CAMPFIRE_REGEN_TICKS, 1, true, false, false));"),
                "Regeneration II for the owner and trusted players");
        assertTrue(g.contains("o.setFireTicks(Math.max(o.getFireTicks(), 60));"), "enemies keep burning");
    }

    // ------------------------------------------------------------------ 2. autosmelt

    @Test void autosmeltTable() throws Exception {
        Map<String, String> d = SmeltMath.defaults();
        assertEquals("iron_ingot", SmeltMath.result(d, "RAW_IRON"), "iron ore and deepslate iron ore both drop raw iron");
        assertEquals("gold_ingot", SmeltMath.result(d, "RAW_GOLD"));
        assertEquals("copper_ingot", SmeltMath.result(d, "RAW_COPPER"));
        assertEquals("netherite_scrap", SmeltMath.result(d, "ANCIENT_DEBRIS"));
        assertEquals("glass", SmeltMath.result(d, "SAND"));
        assertEquals("glass", SmeltMath.result(d, "RED_SAND"));
        assertEquals("stone", SmeltMath.result(d, "COBBLESTONE"));
        assertEquals("deepslate", SmeltMath.result(d, "COBBLED_DEEPSLATE"));
        assertNull(SmeltMath.result(d, "OAK_LOG"), "logs stay logs");
        assertNull(SmeltMath.result(d, "IRON_ORE"), "Silk Touch: the ore block is left as it is");
        var sec = config().getConfigurationSection("fire.autosmelt.items");
        assertEquals(d.keySet(), sec.getKeys(false), "the config ships the same table");
        for (String k : d.keySet()) assertEquals(d.get(k), sec.getString(k), k);
        String g = read("GemListener.java");
        assertTrue(g.contains("public void onAutoSmelt(org.bukkit.event.block.BlockDropItemEvent e) {"), "the drops as they really fall");
        assertTrue(g.contains("item.setItemStack(new ItemStack(m, s.getAmount()));"), "the count is kept: Fortune still counts");
    }

    // ------------------------------------------------------------------ 5. Thunderstep

    /** A test world: a floor at y 63 (top 64), plus whatever {@code extra} says. */
    private static ThunderstepMath.Solid world(ThunderstepMath.Solid extra) {
        return (x, y, z) -> {
            double e = extra.top(x, y, z);
            if (!Double.isNaN(e)) return e;
            return y <= 63 ? y + 1 : Double.NaN;
        };
    }

    @Test void thunderstepGoesTheFullWayInTheOpenAndThroughGrass() {
        ThunderstepMath.Solid open = world((x, y, z) -> Double.NaN);
        assertEquals(3.0, ThunderstepMath.reach(0.5, 64, 0.5, 1, 0, 3, open), 1e-9, "the floor you stand on isn't a wall");
        ThunderstepMath.Solid grass = world((x, y, z) -> Double.NaN); // grass, flowers and thin snow are NaN (solidTop)
        assertEquals(3.0, ThunderstepMath.reach(0.5, 64, 0.5, 0, 1, 3, grass), 1e-9);
        ThunderstepMath.Solid slab = world((x, y, z) -> x == 0 && y == 64 && z == 0 ? 64.5 : Double.NaN);
        assertEquals(3.0, ThunderstepMath.reach(0.5, 64.5, 0.5, 1, 0, 3, slab), 1e-9, "standing on a slab: the block you're in isn't a wall");
    }

    @Test void thunderstepStopsBeforeAWall() {
        ThunderstepMath.Solid wall = world((x, y, z) -> x == 2 && (y == 64 || y == 65) ? y + 1 : Double.NaN);
        double d = ThunderstepMath.reach(0.5, 64, 0.5, 1, 0, 3, wall);
        assertTrue(d >= 1.0 && d < 1.5, "stops just before the wall at x 2, got " + d);
        ThunderstepMath.Solid head = world((x, y, z) -> x == 2 && y == 65 ? 66 : Double.NaN);
        assertTrue(ThunderstepMath.reach(0.5, 64, 0.5, 1, 0, 3, head) < 1.5, "a block at head height stops it too");
        assertEquals(0, ThunderstepMath.reach(0.5, 64, 0.5, 0, 0, 3, wall), 1e-9, "looking straight up or down: no flat direction");
    }

    @Test void thunderstepSwapsAndDashes() throws Exception {
        String g = read("GemListener.java");
        int a = g.indexOf("private void useThunderstep(Player p, int energy) {");
        String t = g.substring(a, g.indexOf("static Location thunderstepTarget(", a));
        assertTrue(t.contains("aimPlayerWithin(p, 10.0)"), "swap with the player you aim at within 10 blocks");
        assertTrue(t.contains("o.teleport(mine)") && t.contains("p.teleport(theirs)"));
        assertTrue(t.contains("!plugin.inPantheonEvent(o)"), "never someone in an event");
        assertTrue(t.contains("PotionEffectType.SPEED, 100, 3"), "otherwise a dash with Speed IV for 5 s");
        assertTrue(g.contains("Vector dir = from.getDirection().setY(0);"), "level, whatever your pitch (the cause: looking down hit the ground)");
        assertTrue(g.contains("if (b.isPassable() || b.getType() == Material.SNOW) return Double.NaN;"), "grass, flowers and snow layers pass");
    }

    // ------------------------------------------------------------------ 6. Drift

    @Test void driftCoolsDown45Seconds() throws Exception {
        assertEquals(45, config().getInt("cooldowns.drift"));
        assertTrue(read("GemListener.java").contains("cdStart(p, \"drift\", Math.max(0, plugin.getConfig().getInt(\"cooldowns.drift\", 45)) * 1000L);"),
                "read from the config (it was a fixed 15 s, which the config menu's setting never changed)");
        assertTrue(read("SoulboundGemsPlugin.java").contains("if (c.getInt(\"cooldowns.drift\", 45) == 15) { c.set(\"cooldowns.drift\", 45);"), "15 moves to 45 once");
    }
}
