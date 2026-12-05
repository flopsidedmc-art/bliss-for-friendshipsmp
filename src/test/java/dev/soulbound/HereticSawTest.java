package dev.soulbound;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** The Spore: two Bloodsaws fired within 0.15 s make its fountain at your feet, spend both charges and throw nothing. */
class HereticSawTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of(f)); }

    @Test
    void onlyASecondThrowInTheWindowMakesTheFountain() {
        assertTrue(HereticSaws.fountain(true, true), "a saw still waiting and the other charge ready");
        assertFalse(HereticSaws.fountain(false, true), "the first click only queues a saw");
        assertFalse(HereticSaws.fountain(true, false), "no second charge: the first saw still flies");
        assertFalse(HereticSaws.fountain(false, false));
    }

    @Test
    void wiring() throws Exception {
        String m = read("src/main/java/dev/soulbound/MythicListener.java");
        assertFalse(m.contains("registerBloodsawHit"), "saw hits no longer make the Spore");
        assertFalse(m.contains("spore-window-ms"));
        assertTrue(m.contains("HereticSaws.fountain(waiting != null, slot >= 0)"));
        assertTrue(m.contains("waiting.cancel();"), "the waiting saw never flies");
        assertTrue(m.contains("spawnSpore(p.getUniqueId(), p.getLocation());"), "at your feet");
        assertTrue(m.contains("pendingSaw.remove(e.getPlayer().getUniqueId())") || m.contains("pendingSaw.remove(id)"),
                "a quit cancels the waiting saw");
        String cfg = read("src/main/resources/config.yml");
        assertTrue(cfg.contains("double-fire-ticks: 3"), "0.15 s");
        assertFalse(cfg.contains("spore-window-ms"));
    }
}
