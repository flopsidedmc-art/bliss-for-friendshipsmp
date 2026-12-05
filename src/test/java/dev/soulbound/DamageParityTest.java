package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Every gem's damage as Chapter 3 had it: its hearts, here in HP (x2). */
class DamageParityTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }
    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    @Test
    void chapter3sHearts() throws Exception {
        YamlConfiguration c = config();
        assertEquals(4.0, c.getDouble("puff.dash.player-damage"), "Dash: 2 hearts");
        assertEquals(5.0, c.getDouble("puff.dash.mob-damage"), "2.5 hearts");
        assertEquals(5.0, c.getDouble("astra.daggers.damage"), "daggerDMG(2.5)");
        assertEquals(1.0, c.getDouble("flux.shock.damage"), "Shocking Chance: half a heart");
        assertArrayEquals(new Object[]{1.6, 1.8, 2.0, 2.2, 2.4, 3.0}, c.getDoubleList("flux.flow.hit-bonus").toArray(), "0.8 ... 1.5 hearts");
        assertEquals(2.0, c.getDouble("flux.overcharge.step-damage"));
        assertEquals(10.0, c.getDouble("flux.overcharge.full-damage"));
        assertEquals(3.0, c.getDouble("fire.crisp.mob-damage"), "1.5 hearts");
        assertEquals(1.85, c.getDouble("fire.meteor.power"));
        assertEquals(java.util.List.of(2.0, 2.0, 3.0, 2.0), c.getDoubleList("speed.blur.damage"), "Blur: 1, 1, 1.5, 1 hearts");
        assertEquals(3, c.getInt("strength.chad.crits"));
        assertEquals(8, c.getInt("strength.chad.group-crits"));
        assertEquals(3.0, FireMath.trueDamage(0), 1e-9, "the fireball: 1.5 hearts at the least");
        assertTrue(read("FireMath.java").contains("{1.5, 2, 2.5, 3, 3.5, 4, 4, 4.5, 5, 5.5}"));
        assertTrue(read("PuffPower.java").contains("cfg(\"dash.player-damage\", 4), mobs = cfg(\"dash.mob-damage\", 5)"));
    }

    @Test
    void brokenIsHalfAsMuchAgainOnEveryHit() throws Exception {
        assertEquals(6.0, BrokenMath.damage(4, 1.5, 0), 1e-9, "a 2-heart hit is 3 hearts");
        String g = read("GemListener.java");
        assertTrue(g.contains("if (plugin.getConfig().getBoolean(\"energy.broken.all-damage\", true)) {"));
        assertTrue(g.contains("getDouble(\"energy.broken.damage-multiplier\", 1.5)"));
    }

    @Test
    void strengthTracksNobodyByItself() throws Exception {
        String g = read("GemListener.java");
        assertFalse(g.contains("proximityHint"), "holding Strength never finds the nearest player (only a Bounty Hunter hunt tracks)");
        assertFalse(g.contains("victim nearby") || g.contains("Someone is watching"));
        assertFalse(g.contains("trackAlertUntil"), "nobody's action bar is hidden for it");
    }

    @Test
    void oldServersGetTheNewNumbersOnce() throws Exception {
        String s = read("SoulboundGemsPlugin.java");
        assertTrue(s.contains("if (version >= 27) return;") && s.contains("c.set(\"balance-version\", 27);"));
        assertTrue(s.contains("if (c.getDouble(\"puff.dash.player-damage\", 4) == 2)"), "only the old default changes");
        assertTrue(s.contains("if (c.getDouble(\"astra.daggers.damage\", 5) == 2.5)"));
        assertTrue(s.contains("c.set(\"energy.broken.ability-damage-multiplier\", null);"));
        assertTrue(s.contains("if (old != 2.0) { c.set(\"energy.broken.damage-multiplier\", old); c.set(\"energy.broken.all-damage\", false); }"),
                "a multiplier someone set stays, on abilities as before");
    }
}
