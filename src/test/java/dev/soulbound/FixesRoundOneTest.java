package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Fixes from testing, round 1: Astra's daggers and settings, Strength's visuals, Puff's hit cooldown, /bliss and /blissop. */
class FixesRoundOneTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    @Test void theDaggersFollowOnTheirOwnTick() throws Exception {
        String a = read("AstraPower.java");
        assertTrue(a.contains("task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);"), "every tick, not the 10-tick gem tick");
        assertTrue(a.contains("if (ticks % 2 == 0) follow(p, v, false);"), "every 2 of its own ticks, whatever the server's tick count");
        assertFalse(a.contains("Bukkit.getCurrentTick() % 2 == 0"));
    }

    @Test void astraSettings() throws Exception {
        assertEquals(225, config().getInt("cooldowns.projection"), "Chapter 3's 3:45 (it was 60)");
        assertTrue(read("GemListener.java").contains("case \"projection\" -> 225;"));
        assertFalse(read("AstralSpectate.java").contains("unboundedExit("));
        assertEquals("BLOCK_AMETHYST_BLOCK_CHIME", config().getString("sounds.astra.daggers-summon.event"));
        assertNotEquals("BLOCK_AMETHYST_BLOCK_RESONATE", config().getString("sounds.astra.daggers-summon.event"), "that's the Aegis' sound");
    }

    @Test void onlyFinishedCommands() throws Exception {
        assertEquals(List.of("upgrader", "trader", "repairkit", "energybottle", "revive", "eobsidian"), BlissCommand.ITEMS, "only items that do something (the revive: the restoration ritual)");
        String b = read("BlissCommand.java");
        for (String gone : List.of("createSpiritDagger()", "createRemote()", "createTotemToken()", "createFragment()", "createRevivalItem()"))
            assertFalse(b.contains(gone), gone);
        assertEquals(List.of("info", "withdraw", "track", "trust"), BlissCommand.PLAYER_SUBS, "what players without op see");
        assertTrue(b.contains("if (!admin && !PLAYER_SUBS.contains(sub)) return List.of();"), "admin commands are hidden from them");
        assertTrue(b.contains("if (!s.hasPermission(\"bliss.admin\")) return; // admin commands stay hidden"), "in the help too");
        assertTrue(b.contains("case \"give\" -> {\n                if (!s.hasPermission(\"bliss.admin\"))"), "running an admin one still needs the permission");
        String o = read("BlissOpCommand.java");
        for (String gone : List.of("\"assessment\"", "\"energy\"", "\"test\"", "\"gold\"")) assertFalse(o.contains(gone), gone);
        for (String kept : List.of("\"give\"", "\"mythic\"", "\"progression\"", "\"border\"", "\"stalker\"", "\"pris\"", "\"mace\"", "\"reloadconfig\""))
            assertTrue(o.contains(kept), kept);
        String yml = Files.readString(Path.of("src/main/resources/plugin.yml"));
        assertFalse(yml.contains("<reload|edge|energy|give|border>"), "the old /blissop usage");
    }
}
