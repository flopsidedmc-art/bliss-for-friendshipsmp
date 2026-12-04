package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** The mythic action bars as Rar's mythics.sk drew them: "🤟² Ready | 5s  🤌 Ready". */
class MythicHudTest {
    @Test void statusesAreRarsWords() {
        assertEquals("§aReady", HudStatus.mythicStatus(0, false));
        assertEquals("§b5s", HudStatus.mythicStatus(4_200, false));
        assertEquals("§b1m 5s", HudStatus.mythicStatus(65_000, false));
        assertEquals("§e…", HudStatus.mythicStatus(9_000, true));
    }

    @Test void eachChargeHasItsOwnTimerSplitByABar() {
        assertEquals("§aReady §f| §b5s", HudStatus.mythicSlots(new long[] {0, 5_000}, false));
        assertEquals("§b3s §f| §b8s", HudStatus.mythicSlots(new long[] {3_000, 8_000}, false));
        assertEquals(1, HudStatus.ready(new long[] {0, 5_000}));
        assertEquals(2, HudStatus.ready(new long[] {0, 0}));
        assertEquals("§f🤌 §aReady", HudStatus.mythicEntry("🤌", 0, false));
    }

    @Test void chargesKnowEachSlot() {
        Charges c = new Charges(2);
        assertTrue(c.use(1_000, 10_000));
        assertEquals(10_000, c.remain(0, 1_000) + c.remain(1, 1_000));
        assertEquals(0, c.remain(5, 1_000));
    }

    @Test void heretAuratusAndRelayUseIt() throws Exception {
        String dir = "src/main/java/dev/soulbound/";
        assertTrue(Files.readString(Path.of(dir + "MythicListener.java")).contains("MythicHud.charges(plugin, GLYPH_BLOODSAWS"));
        assertTrue(Files.readString(Path.of(dir + "AuratusGem.java")).contains("MythicHud.charges(plugin, GLYPH_PERFORATORS"));
        assertTrue(Files.readString(Path.of(dir + "RelayGem.java")).contains("MythicHud.charges(plugin,rewindGlyph()"));
        YamlConfiguration c = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        assertEquals(5, c.getInt("mythics.hud.count-overlap"));
    }
}
