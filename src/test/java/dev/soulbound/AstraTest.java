package dev.soulbound;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static dev.soulbound.AstraMath.Action.*;
import static org.junit.jupiter.api.Assertions.*;

/** Astra as in Chapter 3 (A1-A5): the controls, Phasing, the dagger fan, the souls, the cooldowns, and every way out of spectator. */
class AstraTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    @Test void controlRouting() {
        assertEquals(DAGGERS, AstraMath.route(true, false, false), "left-click: Phantom Daggers");
        assertEquals(DAGGERS, AstraMath.route(true, false, true), "left-click at someone is still the daggers' click (a hit is Unbounded)");
        assertEquals(VOID, AstraMath.route(false, true, true), "right-click an entity: Astral Void (A5)");
        assertEquals(PROJECTION, AstraMath.route(false, true, false), "right-click anywhere else: Astral Projection (A4)");
        assertEquals(NONE, AstraMath.route(false, false, true));
    }

    @Test void phasingChances() {
        assertEquals(0.05, AstraMath.phaseChance(1, 0.05, 0.10), "Tier 1: 5%");
        assertEquals(0.10, AstraMath.phaseChance(2, 0.05, 0.10), "Tier 2: 10%");
        YamlConfiguration c = config();
        assertEquals(0.05, c.getDouble("astra.phasing.chance-tier1"));
        assertEquals(0.10, c.getDouble("astra.phasing.chance-tier2"));
        assertEquals(10, c.getInt("astra.phasing.vanish-ticks"), "Chapter 3: hidden 10 ticks");
    }

    @Test void theFanIsInFrontAsChapterThree() {
        double[][] want = {{0, 2}, {-1.1, 1.5}, {1.1, 1.5}, {-1.8, 0.5}, {1.8, 0.5}}; // {right, forward}: Dagger1..Dagger5
        for (int i = 0; i < AstraMath.DAGGERS; i++) {
            double[] s = AstraMath.fanSlot(i);
            assertEquals(want[i][0], s[0], 1e-9, "dagger " + (i + 1) + " left/right");
            assertEquals(want[i][1], s[2], 1e-9, "dagger " + (i + 1) + " in front");
            assertTrue(s[2] > 0, "in front of you (A2), not behind");
        }
        assertArrayEquals(new int[] {4, 2, 0, 1, 3}, AstraMath.THROW_ORDER, "5, 3, 1, 2, 4: right to left");
        // facing +Z (yaw 0) the middle one is at +Z; facing -X (yaw 90) at -X
        Vector south = AstraMath.turned(AstraMath.fanSlot(0), 0f), west = AstraMath.turned(AstraMath.fanSlot(0), 90f);
        assertTrue(south.getZ() > 1.9 && Math.abs(south.getX()) < 1e-9);
        assertTrue(west.getX() < -1.9 && Math.abs(west.getZ()) < 1e-9);
    }

    @Test void theDaggersBarAndTheirDisableStacks() {
        assertEquals(1.0, AstraMath.barLeft(1000, 1000, 50_000), 1e-9);
        assertEquals(0.5, AstraMath.barLeft(1000, 26_000, 50_000), 1e-9);
        assertEquals(0.0, AstraMath.barLeft(1000, 51_000, 50_000), 1e-9, "50 s: unused, they go");
        assertEquals(20_000, AstraMath.stackedUntil(null, 10_000, 10_000), "no disable yet: 10 s from now");
        assertEquals(35_000, AstraMath.stackedUntil(25_000L, 10_000, 10_000), "a second hit adds 10 s to what's left");
        assertEquals(20_000, AstraMath.stackedUntil(5_000L, 10_000, 10_000), "an old one that ran out doesn't count");
    }

    @Test void projectionAndUnboundedCooldownsAndHaunting() {
        assertEquals("projection-hit", AstraMath.projectionCooldownKey(SpectatorSessions.End.BODY_HIT));
        assertEquals("projection-spook", AstraMath.projectionCooldownKey(SpectatorSessions.End.SPOOK));
        assertEquals("projection-return", AstraMath.projectionCooldownKey(SpectatorSessions.End.RETURN));
        assertEquals("projection-return", AstraMath.projectionCooldownKey(SpectatorSessions.End.TIME_UP));
        for (SpectatorSessions.End e : List.of(SpectatorSessions.End.SNEAK, SpectatorSessions.End.TIME_UP, SpectatorSessions.End.HOST_HIT, SpectatorSessions.End.TARGET_GONE))
            assertTrue(AstraMath.haunts(e), e.name());
        for (SpectatorSessions.End e : List.of(SpectatorSessions.End.DEATH, SpectatorSessions.End.LOGOUT, SpectatorSessions.End.EVENT,
                SpectatorSessions.End.HOST_EVENT, SpectatorSessions.End.DISABLE))
            assertFalse(AstraMath.haunts(e), e.name());
        assertFalse(AstraMath.overTime(0, 10_000_000, 0), "A4: 0 is no limit");
        assertTrue(AstraMath.overTime(0, 30_000, 30));
        assertFalse(AstraMath.overTime(0, 29_999, 30));
    }

    @Test void soulCaptureKeepsTheNewestTwo() {
        List<String> s = AstraMath.capture(List.of(), "ZOMBIE", 2);
        s = AstraMath.capture(s, "COW", 2);
        s = AstraMath.capture(s, "SPIDER", 2);
        assertEquals(List.of("COW", "SPIDER"), s, "the last 2");
        assertEquals("SPIDER", AstraMath.newest(s), "released newest first");
        assertNull(AstraMath.newest(List.of()));
        assertEquals(s, AstraMath.split(AstraMath.join(s)), "saved on the player and back");
        assertTrue(AstraMath.split(null).isEmpty());
    }

    @Test void theProjectionLeash() {
        Vector body = new Vector(0, 64, 0);
        assertNull(AstraMath.clamp(body, new Vector(30, 70, 30), 50), "within the border: left alone");
        Vector back = AstraMath.clamp(body, new Vector(60, 64, 0), 50);
        assertNotNull(back, "past the 100-wide border: pulled back");
        assertEquals(49.5, back.distance(body), 1e-9);
    }

    @Test void everyEndRestoresTheGameModeOnce() {
        for (SpectatorSessions.Kind kind : SpectatorSessions.Kind.values()) for (SpectatorSessions.End why : SpectatorSessions.End.values()) {
            SpectatorSessions s = new SpectatorSessions();
            UUID id = UUID.randomUUID();
            Location home = new Location(null, 10, 64, 10, 90f, 10f);
            assertTrue(s.start(id, kind, GameMode.SURVIVAL, home, 0));
            assertFalse(s.start(id, kind, GameMode.ADVENTURE, home, 0), "no stacking: the first game mode is the one kept");
            SpectatorSessions.Session out = s.end(id, why);
            assertNotNull(out, kind + " " + why);
            assertEquals(GameMode.SURVIVAL, out.mode(), kind + " " + why + ": the old game mode comes back");
            assertNull(s.end(id, why), "only once");
            Location to = SpectatorSessions.where(out, why, new Location(null, 1, 64, 1), new Location(null, 2, 64, 2));
            if (why == SpectatorSessions.End.DEATH || why == SpectatorSessions.End.EVENT) assertNull(to);
            else if (kind == SpectatorSessions.Kind.PROJECTION) assertEquals(home, to, "projection: always back to the body's spot");
            else assertNotNull(to);
        }
    }

    @Test void unboundedComesOutOnThem() {
        SpectatorSessions.Session u = new SpectatorSessions.Session(SpectatorSessions.Kind.UNBOUNDED, GameMode.SURVIVAL,
                new Location(null, 0, 64, 0), 0);
        Location on = new Location(null, 5, 64, 4), last = new Location(null, 5, 64, 5);
        assertEquals(on, SpectatorSessions.where(u, SpectatorSessions.End.HOST_HIT, on, last), "Chapter 3: on them");
        assertEquals(on, SpectatorSessions.where(u, SpectatorSessions.End.SNEAK, on, last));
        assertEquals(last, SpectatorSessions.where(u, SpectatorSessions.End.TARGET_GONE, null, last), "they died or left: where they were");
        assertEquals(u.home(), SpectatorSessions.where(u, SpectatorSessions.End.HOST_EVENT, on, last), "never into a Pantheon arena");
    }

    @Test void everyWayOutIsWired() throws Exception {
        String a = read("AstralSpectate.java");
        for (String path : new String[] {"End.LOGOUT", "End.DEATH", "End.WORLD_CHANGE", "End.DISABLE", "End.SNEAK", "End.TIME_UP",
                "End.BODY_HIT", "End.TARGET_GONE", "End.MODE_CHANGED", "End.RETURN", "End.SPOOK", "End.HOST_HIT"})
            assertTrue(a.contains("SpectatorSessions." + path), path);
        assertTrue(a.contains("p.setGameMode(s.mode())"), "end() puts the old game mode back");
        assertTrue(a.contains("if (mode == GameMode.SPECTATOR) mode = GameMode.SURVIVAL;"), "a restore record never leaves anyone in spectator");
        assertTrue(a.contains("p.setWorldBorder(before);"), "the personal border goes");
        assertTrue(a.contains("plugin.astra().projectionEnded(p, why)") && a.contains("plugin.astra().unboundedEnded(p, why)"), "the cooldowns on the way out");
        assertFalse(a.contains("p.damage(raw"), "a hit on the body pulls you back; it no longer hurts you (Chapter 3)");
        String plugin = read("SoulboundGemsPlugin.java");
        int d = plugin.indexOf("public void onDisable()");
        assertTrue(plugin.substring(d, d + 300).contains("astral.shutdown()") && plugin.substring(d, d + 400).contains("astra.shutdown()"));
    }

    @Test void theWiring() throws Exception {
        String g = read("GemListener.java"), ap = read("AstraPower.java");
        assertTrue(g.contains("plugin.astra().daggersClick(p, energy)") && g.contains("plugin.astra().drift(p, energy)"));
        assertTrue(g.contains("plugin.astra().rightClick(p, e.getRightClicked(), gems.getEnergy(inHand))"), "Void on an entity");
        assertFalse(g.contains("useDimensionalDrift") || g.contains("private void phase("), "the old Astra code is gone from the listener");
        // the refusals come before any cooldown is spent
        assertTrue(ap.indexOf("if (plugin.eventRefuses(p, \"drift\")) return;") < ap.indexOf("gl().cooldownStartFlat(p, \"drift\""));
        assertTrue(ap.contains("if (plugin.eventRefuses(p, \"unbounded\")) return;") && ap.contains("if (plugin.inPantheonEvent(host))"));
        assertTrue(ap.contains("if (plugin.eventRefuses(p, \"projection\")) return;"));
        assertTrue(ap.contains("gl().cooldownStart(p, \"daggers\", \"unbounded\", energyOf(p));"), "Unbounded shares the daggers' cooldown");
        assertTrue(ap.contains("gl().cooldownStart(p, \"projection\", \"void\", energy);"), "Void shares Projection's");
        assertTrue(ap.contains("gl().isTrusted(caster, o)") && ap.contains("gl().isTrusted(p, o)"), "never your own side");
        assertTrue(ap.contains("gl().stackGemDisable(o,"), "the daggers' disable stacks");
        assertTrue(ap.contains("if (gl().aimingAtEntity(p)) return; // B16"), "a left-click on someone is a hit (Unbounded)");
    }

    @Test void theConfigAndCooldowns() throws Exception {
        YamlConfiguration c = config();
        assertEquals(90, c.getInt("cooldowns.daggers"));
        assertEquals(275, c.getInt("cooldowns.daggers-unused"));
        assertEquals(270, c.getInt("cooldowns.unbounded"));
        assertEquals(225, c.getInt("cooldowns.projection"));
        assertEquals(120, c.getInt("cooldowns.projection-return"));
        assertEquals(150, c.getInt("cooldowns.projection-spook"));
        assertEquals(150, c.getInt("cooldowns.projection-hit"));
        assertEquals(150, c.getInt("cooldowns.void"));
        assertEquals(40, c.getInt("cooldowns.drift"));
        assertEquals(35, c.getInt("cooldowns.drift-early"));
        assertEquals(2.5, c.getDouble("astra.daggers.damage"));
        assertEquals(10, c.getInt("astra.daggers.disable-seconds"));
        assertEquals(50, c.getInt("astra.daggers.unused-seconds"));
        assertEquals(15, c.getInt("astra.unbounded.seconds"));
        assertEquals(25, c.getInt("astra.unbounded.haunt-seconds"), "A3: 25 s in the code and the message");
        assertEquals(0, c.getInt("astra.projection.max-seconds"), "A4: no limit by default");
        assertEquals(100, c.getInt("astra.projection.border-size"));
        assertEquals(7, c.getInt("astra.void.radius"));
        assertEquals(120, c.getInt("astra.void.seconds"));
        assertEquals(2, c.getInt("astra.souls.max-stored"));
        assertFalse(c.contains("astra.projection.max-tags") || c.contains("astra.dagger-speed"), "the old settings are gone");
        String g = read("GemListener.java");
        for (String k : List.of("case \"daggers-unused\" -> 275;", "case \"unbounded\" -> 270;", "case \"projection\" -> 225;",
                "case \"projection-return\" -> 120;", "case \"projection-spook\", \"projection-hit\" -> 150;", "case \"void\" -> 150;"))
            assertTrue(g.contains(k), k);
        String m = read("SoulboundGemsPlugin.java");
        assertTrue(m.contains("if (version < 25) {"), "migration 25 (later ones build on it)");
        assertTrue(m.contains("c.set(\"cooldowns.projection\", 225)") && m.contains("c.set(\"cooldowns.drift\", 40)"));
        assertTrue(read("AstraPower.java").contains("\"haunted\"") && c.getString("sounds.astra.haunt.event") != null);
    }

    @Test void theLore() throws Exception {
        String m = read("GemManager.java");
        assertTrue(m.contains("§7— §f🔪 §7UNBOUNDED §4🤼 §8[Hit a player]"));
        assertTrue(m.contains("§7— §f👻 §fASTRAL VOID §a🤼 §8[Right-click an entity]"));
        assertTrue(m.contains("; 22: Astra"), "the lore is rebuilt for Astra (22, or a later rebuild)");
    }
}
