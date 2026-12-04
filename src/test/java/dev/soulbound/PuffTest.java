package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Puff as in Chapter 3 (P1-P3): the bow enchants, Double Jump, both Breezy Bashes and Dash. */
class PuffTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    @Test void powerAndPunchByTierAndEnergy() {
        assertEquals(5, PuffMath.power(2, 5));
        assertEquals(4, PuffMath.power(2, 4));
        assertEquals(0, PuffMath.power(2, 3));
        assertEquals(3, PuffMath.power(1, 10));
        assertEquals(2, PuffMath.power(1, 4));
        assertEquals(2, PuffMath.punch(2, 4));
        assertEquals(1, PuffMath.punch(2, 3));
        assertEquals(1, PuffMath.punch(1, 5), "Tier 1: Punch I at most");
        assertEquals(0, PuffMath.punch(1, 2));
    }

    @Test void groupBashRadiusByEnergy() {
        assertEquals(4, PuffMath.bashRadius(4, 5));
        assertEquals(3.5, PuffMath.bashRadius(4, 4));
        assertEquals(2.5, PuffMath.bashRadius(4, 3));
        assertEquals(2.5, PuffMath.bashRadius(4, 2));
        assertEquals(1.5, PuffMath.bashRadius(4, 1));
        assertEquals(8, PuffMath.bashRadius(8, 5), "the config scales it");
    }

    @Test void dashVelocity() {
        double[] flat = PuffMath.dashVelocity(1, 0, 0, 0f, true, 3.5);
        assertArrayEquals(new double[] {3.5, 0.35, 0}, flat, 1e-9, "on the ground: a low skim");
        double[] up = PuffMath.dashVelocity(0, 0.7, 0.7, -45f, true, 3.5);
        assertEquals(2.85, up[1], 1e-9, "looking up: 2.85");
        double[] air = PuffMath.dashVelocity(0, -0.5, 0.86, 30f, false, 3.5);
        assertEquals(-1.75, air[1], 1e-9, "in the air looking down: your look as it is");
    }

    @Test void thePowersFollowChapterThree() throws Exception {
        String f = read("PuffPower.java");
        assertTrue(f.contains("hit.add(en.getUniqueId()); // B5: each of them once"), "B5");
        assertTrue(f.contains("double hp = le instanceof Player ? players : mobs;") && f.contains("plugin.flux().trueHit(le, hp, p)"), "2 HP true to players, 2.5 to mobs");
        assertTrue(f.contains("gl().cooldownStart(p, \"bash\", \"bash\", energy);"), "one cooldown for both Breezy Bashes (S3)");
        assertTrue(f.contains("if (v instanceof Player o && gl().isTrusted(p, o)) { chat().ally(p, GEM); return; }"), "the hit spares allies");
        assertFalse(f.substring(f.indexOf("void breezyGroup("), f.indexOf("// ---", f.indexOf("void breezyGroup("))).contains("damage"), "P2: the group version does no damage");
        assertTrue(f.contains("gl().cooldownStart(p, \"doublejump\", energy, 120_000); // in the air: not again until you land"));
        assertTrue(f.contains("if (p.isOnline()) gl().cooldownStart(p, \"doublejump\", energy); // Chapter 3: 5 s from landing"));
        String g = read("GemListener.java");
        assertTrue(g.contains("if (left) { if (!aimingAtEntity(p)) plugin.puff().breezyGroup(p, energy); return; }"), "B16");
        assertTrue(g.contains("if (right) plugin.puff().dash(p, energy);"));
        assertTrue(g.contains("plugin.puff().passives(p, tier, energy);"));
        for (String gone : List.of("puffCombos", "useWindBlast", "useBreezyHit", "useDash(", "dashContact", "\"bash-hit\""))
            assertFalse(g.contains(gone), gone + " is gone (P3: no combo float)");
        assertTrue(read("GemManager.java").contains("§7— §f☁ §fBREEZY BASH §4🤼 §8[Left-click]"), "the lore");
        assertFalse(read("GemManager.java").contains("Combo §8[5 quick hits"), "P3");
        assertTrue(read("SoulboundGemsPlugin.java").contains("if (version < 24) {"), "migration 24");
    }

    @Test void theConfig() {
        YamlConfiguration c = config();
        assertEquals(75, c.getInt("cooldowns.bash"));
        assertEquals(45, c.getInt("cooldowns.dash"));
        assertEquals(5, c.getInt("cooldowns.doublejump"));
        assertEquals(3.5, c.getDouble("puff.dash.speed"));
        assertEquals(40, c.getInt("puff.dash.contact-ticks"));
        assertEquals(2, c.getInt("puff.dash.player-damage"));
        assertEquals(2.5, c.getDouble("puff.dash.mob-damage"));
        assertEquals(6, c.getInt("puff.breezy-bash.up"));
        assertEquals(9, c.getInt("puff.breezy-bash.down"));
        assertEquals(4, c.getInt("puff.breezy-bash.radius"));
        assertEquals(1.8, c.getDouble("puff.double-jump.up"));
        assertFalse(c.contains("abilities.dash") || c.contains("abilities.breezy-bash") || c.contains("puff.combo"), "the old settings are gone");
        for (String k : List.of("double-jump", "bash", "bash-group", "bash-affected", "bash-cooldown", "dash", "dash-cooldown"))
            assertTrue(c.isString("puff.messages." + k), k);
    }
}
