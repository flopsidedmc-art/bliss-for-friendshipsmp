package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Speedy Storm's strike where you aim: stacking Slowness I to III, no wind charges, never you or your trusted players. */
class StormTest {
    @Test void slownessStacksToThree() {
        assertEquals(0, StormMath.stackedSlowness(-1, 3), "none: Slowness I");
        assertEquals(1, StormMath.stackedSlowness(0, 3), "I: II");
        assertEquals(2, StormMath.stackedSlowness(1, 3), "II: III");
        assertEquals(2, StormMath.stackedSlowness(2, 3), "never past III");
        assertEquals(2, StormMath.stackedSlowness(4, 3), "a stronger slowness from elsewhere is brought to the cap");
        assertEquals(0, StormMath.stackedSlowness(0, 1), "max-slowness 1: always I");
    }

    @Test void theStrike() throws Exception {
        String g = Files.readString(Path.of("src/main/java/dev/soulbound/GemListener.java"));
        int a = g.indexOf("private void stormCursorStrike(Player p) {");
        String b = g.substring(a, g.indexOf("/**", a));
        assertTrue(g.contains("private void useSpeedyStorm(Player p, int energy) {\n        stormCursorStrike(p);"), "once per cast");
        assertFalse(g.contains("SpeedStorm") || g.contains("stormTick("), "only the aimed strike: no storm following you");
        assertTrue(b.contains("p.getTargetBlockExact("), "where you aim");
        assertTrue(b.contains("isTrusted(p, o)") && b.contains("o.getUniqueId().equals(p.getUniqueId())"), "never you or your trusted players");
        assertTrue(b.contains("o.setCooldown(Material.WIND_CHARGE,"), "no wind charges");
        assertTrue(b.contains("particleBolt(at)"), "drawn in particles: no world-wide thunder");
        YamlConfiguration c = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        assertEquals(30, c.getInt("abilities.storm.cursor.range"));
        assertEquals(3, c.getInt("abilities.storm.cursor.radius"));
        assertEquals(6, c.getInt("abilities.storm.cursor.seconds"));
        assertEquals(3, c.getInt("abilities.storm.cursor.max-slowness"));
        assertEquals(3, c.getInt("abilities.storm.charges"), "unchanged");
    }
}
