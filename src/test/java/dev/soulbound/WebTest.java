package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Powers work from inside a cobweb: clicks reach the mob or player behind it. Webs still hold you: nothing breaks them. */
class WebTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    @Test
    void aClickOnAWebWasMeantForWhatsBehindIt() throws Exception {
        assertTrue(ClickMath.seeThrough(true, false), "a cobweb, grass, a flower");
        assertFalse(ClickMath.seeThrough(false, false), "a solid block stays a block click");
        assertFalse(ClickMath.seeThrough(true, true), "air");
        String gl = read("GemListener.java");
        assertTrue(gl.contains("if (gems.isGem(inHand) && throughPassable(e, p, left)) return;"));
        assertTrue(gl.indexOf("throughPassable(e, p, left)") < gl.indexOf("plugin.mythics().handleInteract(e);\n            return;\n        }\n        if (!gems.isGem(inHand))"),
                "before the gem's own left- and right-click powers, mythics included");
        assertTrue(gl.contains("if (left) p.attack(target);"), "a left-click is your hit: the hit powers land");
        assertTrue(gl.contains("else onEntityInteract(new PlayerInteractEntityEvent(p, target, EquipmentSlot.HAND));"), "a right-click is the entity click");
        assertTrue(gl.contains("e.setCancelled(true); // no mining the web"), "and the web isn't mined (Relay and Auratus see the cancel)");
    }

    @Test
    void websStayATrap() throws Exception {
        for (String f : List.of("PuffPower.java", "SpeedPower.java", "AstraPower.java", "FluxPower.java", "MythicListener.java",
                "AuratusGem.java", "GoldGem.java", "EdgeMoves.java", "RevenantMace.java", "GemListener.java"))
            assertFalse(read(f).contains("throughWebs("), f + ": no power breaks a web");
    }

    @Test
    void config() {
        YamlConfiguration c = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        assertTrue(c.getBoolean("abilities.through-webs"));
        assertFalse(c.contains("abilities.cut-webs"));
        assertFalse(c.contains("abilities.web-blocks"));
    }
}
