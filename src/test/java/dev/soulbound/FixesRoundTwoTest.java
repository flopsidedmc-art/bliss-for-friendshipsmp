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

    // 2 (autosmelt) and 3 (the Cozy Campfire) are Chapter 3's now: FireTest.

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

    // ------------------------------------------------------------------ 6. Drift

    @Test void driftCoolsDownFromTheConfig() throws Exception {
        assertEquals(40, config().getInt("cooldowns.drift"), "Chapter 3: 40 s (it was 45)");
        assertTrue(read("AstraPower.java").contains("gl().cooldownStartFlat(p, \"drift\", Math.max(0, plugin.getConfig().getInt(\"cooldowns.drift\", 40)) * 1000L);"),
                "read from the config (it was a fixed 15 s, which the config menu's setting never changed)");
        assertTrue(read("SoulboundGemsPlugin.java").contains("if (c.getInt(\"cooldowns.drift\", 45) == 15) { c.set(\"cooldowns.drift\", 45);"), "15 moves to 45 once");
        assertTrue(read("SoulboundGemsPlugin.java").contains("if (c.getInt(\"cooldowns.drift\", 40) == 45) { c.set(\"cooldowns.drift\", 40);"), "then 45 to 40 (Astra parity)");
    }
}
