package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Balance 2: the keys the code reads exist in the shipped config, with the new numbers. */
class BalanceConfigTest {
    private static final YamlConfiguration CFG = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));

    @Test void balanceKeys() {
        assertTrue(CFG.getBoolean("ability-damage.pierce-armor", false));
        assertEquals(7.0, CFG.getDouble("mythics.heretic.bloodsaws.damage"));
        assertEquals(11.0, CFG.getDouble("mythics.heretic.bloodlinking.damage"));
        assertEquals(5.0, CFG.getDouble("astra.daggers.damage")); // true damage (Chapter 3: 2.5 hearts)
        assertEquals(List.of(2.0, 2.0, 3.0, 2.0), CFG.getDoubleList("speed.blur.damage")); // Chapter 3's Blur strikes
        assertFalse(CFG.contains("balance-version"), "the migration writes this; shipping it would skip the migration");
    }

    @Test void codeReadsTheSameKeys() throws Exception {
        String gl = Files.readString(Path.of("src/main/java/dev/soulbound/GemListener.java"));
        assertTrue(gl.contains("\"ability-damage.pierce-armor\""));
        assertTrue(Files.readString(Path.of("src/main/java/dev/soulbound/AstraPower.java")).contains("cfg(\"daggers.damage\", 5.0)"));
        // The Auratus stays tuned with armour: its hits go through abilityHit, which doesn't pierce.
        assertTrue(gl.contains("abilityDamage(victim, base, source, false);"));
    }
}
