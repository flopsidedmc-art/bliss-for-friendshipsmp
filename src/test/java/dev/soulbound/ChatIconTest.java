package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The chat lines show the pack's art: the reader's tier crystal (🔮 Tier 2, 🔺 Tier 1) and each power's own icon. */
class ChatIconTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    @Test
    void aTierOneHolderSeesTheTierOneCrystal() {
        assertEquals(1, GemChat.crystalTier("thunderstep", 1), "your own Tier 1 ability");
        assertEquals(2, GemChat.crystalTier("thunderstep", 2));
        assertEquals(2, GemChat.crystalTier("blur-used", null), "no gem of that kind: Tier 2");
        assertEquals(2, GemChat.crystalTier("blur-affected", 1), "someone else's power keeps 🔮");
        assertEquals(2, GemChat.crystalTier("spooked-by", 1));
        assertEquals("§e🔺 Hi", GemChat.crystal("§e🔮 Hi", 1));
        assertEquals("§e🔮 Hi", GemChat.crystal("§e🔮 Hi", 2));
        assertEquals(BlissPackVisuals.tier1Glyph(), "🔺");
        assertEquals(BlissPackVisuals.tier2Glyph(), "🔮");
    }

    @Test
    void everyGemLineGoesThroughTheTierSwap() throws Exception {
        String chat = read("GemChat.java");
        assertTrue(chat.contains("p.sendMessage(forTier(p, gem, key, line(gem, key, def, pairs)));"));
        String flux = read("FluxPower.java");
        for (String k : List.of("\"watts\"", "\"ran-out\"", "\"burst\"")) assertTrue(flux.contains("tier(p, " + k + ","), k);
        assertTrue(flux.contains("p.sendMessage(tier(p, key, GemNames.tx(msg(key, def)"), "the cooldown lines");
    }

    /** Each power named in its own lines shows its icon, after &f so the icon keeps its colours. */
    @Test
    void thePowersCarryTheirIcons() {
        YamlConfiguration c = config();
        String[][] want = {
                {"speed.messages.blur-used", "&f🎯"}, {"speed.messages.blur-cooldown", "&f🎯"},
                {"flux.messages.overdrive", "&f🌀"}, {"flux.messages.overdrive-cooldown", "&f🌀"},
                {"flux.messages.beam-cooldown", "&f☄"}, {"flux.messages.ground-used", "&f☄"},
                {"fire.messages.fireball", "&f🧨"}, {"fire.messages.meteor", "&f🧨"},
                {"wealth.messages.amplification", "&f💸"}, {"strength.messages.chad", "&f👊"},
                {"puff.messages.dash", "&f⏫"},
        };
        for (String[] w : want) assertTrue(String.valueOf(c.getString(w[0])).contains(w[1]), w[0]);
        assertFalse(c.saveToString().contains("&8💘"), "a dark code would turn the pack's pink heart black");
    }

    @Test
    void oldDefaultsMoveToTheNewOnes() throws Exception {
        YamlConfiguration c = config();
        assertTrue(SoulboundGemsPlugin.ICON_MESSAGES_28.length >= 20);
        for (String[] m : SoulboundGemsPlugin.ICON_MESSAGES_28) {
            assertNotNull(c.getString(m[0]), m[0] + " ships");
            assertNotEquals(m[1], c.getString(m[0]), m[0] + " changed");
        }
        String main = read("SoulboundGemsPlugin.java");
        assertTrue(main.contains("if (m[1].equals(c.getString(m[0]))"), "only a line still on its old default");
    }

    /** The Java defaults say what config.yml says (the line a server without the key gets). */
    @Test
    void javaDefaultsMatchTheConfig() throws Exception {
        assertTrue(read("SpeedPower.java").contains("You have used &f🎯\" + C + \"Blur"));
        assertTrue(read("FluxPower.java").contains("You have activated &f🌀&#03EAFFKinetic Overdrive!"));
        assertTrue(read("AstraPower.java").contains("\"&f🔪\" + G + \"Phantom Daggers"));
        assertTrue(read("AstraPower.java").contains("activated &f👻&#c7c7c7Astral Projection"));
        assertTrue(read("GemManager.java").contains("§f\\uA423 §4BLOODSAWS"), "the pack's bloodsaws icon in the lore");
    }
}
