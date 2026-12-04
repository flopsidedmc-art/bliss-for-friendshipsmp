package dev.soulbound;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Every gem's particles as Chapter 3 draws them (C3Fx and each gem's use of it). */
class ParticleParityTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    @Test
    void ringPointsAreChapter3s() {
        // floor(2 pi r / spacing): e.g. a Heart Drainer ring of 3 at 0.1, a Crisp ring of 5 at 0.5, the campfire's 5.5 at 0.3
        assertEquals(188, C3Fx.points(3, 0.1, 1));
        assertEquals(62, C3Fx.points(5, 0.5, 1));
        assertEquals(115, C3Fx.points(5.5, 0.3, 1));
        assertEquals(31, C3Fx.points(1, 0.2, 1), "no cap: every ring gets all its points");
        assertEquals(94, C3Fx.points(3, 0.1, 0.5), "a lower budget thins them");
        assertEquals(188, C3Fx.points(3, 0.1, 4), "and a higher one never adds any");
        assertEquals(0, C3Fx.points(0, 0.1, 1));
    }

    @Test
    void linePointsAreOneEveryTenth() {
        assertEquals(50, C3Fx.linePoints(5, 1));
        assertEquals(25, C3Fx.linePoints(5, 0.5));
        assertEquals(0, C3Fx.linePoints(0, 1));
    }

    @Test
    void everyGemUsesChapter3sShapes() throws Exception {
        assertTrue(read("FirePower.java").contains("C3Fx.ring(at.clone().add(0, 0.2, 0), r, 0.5, new Particle.DustOptions(ORANGE, 1f), Particle.FLAME"), "CrispCircle");
        assertTrue(read("FirePower.java").contains("C3Fx.dustRing2(c.block.getLocation().add(0.5, 0, 0.5), ORANGE, 0.4, c.radius"), "the campfire ring");
        assertTrue(read("FirePower.java").contains("runTaskTimer(plugin, this::campRings, 5L, 5L)"), "redrawn every 0.25 s");
        assertTrue(read("AstraPower.java").contains("C3Fx.dustRing2(at, PURPLE, 1 + i"), "domeparticles");
        assertTrue(read("AstraPower.java").contains("180 * budget()"), "soul capture's 180 dust");
        assertFalse(read("AstraPower.java").contains("Color.WHITE : PURPLE"), "Phasing draws nothing");
        assertTrue(read("LifePower.java").contains("C3Fx.ring(at, r, 0.1, new Particle.DustOptions(DEEP, 1f), Particle.SMOKE"), "LifeCircle");
        assertTrue(read("LifePower.java").contains("C3Fx.line(plugin, p, v, PINK, 1f, 20"), "LifeLine on Heart Lock");
        assertTrue(read("GemListener.java").contains("plugin.life().vortexRings(c)"), "VortexCircle");
        assertTrue(read("PuffPower.java").contains("C3Fx.line(plugin, p, v, WHITE, 1.2f, 20"), "puffLine");
        assertTrue(read("PuffPower.java").contains("double last = 0.5 + 0.5 * steps;"), "PuffCirclelast is 0.5 wider");
        assertTrue(read("WealthPower.java").contains("C3Fx.line(plugin, p, v, GREEN, 1f, 20"), "WealthLine");
        assertTrue(read("StrengthPower.java").contains("C3Fx.line(plugin, p, v, RED, 1f"), "strengthline");
        assertTrue(read("SpeedPower.java").contains("C3Fx.ring(at, r, 0.1, new Particle.DustOptions(YELLOW, 1f), Particle.HAPPY_VILLAGER"), "SpeedCircleEXP");
        assertTrue(read("SpeedPower.java").contains("Particle.CLOUD, c.clone().add(dir.multiply(0.1)), 0,"), "thunderStep's clouds fly outwards");
        assertTrue(read("FluxPower.java").contains("C3Fx.degreeRing(at, r, new Particle.DustOptions(CYAN, 0.9f)"), "FluxCircleReal");
        assertTrue(read("FluxPower.java").contains("arc(p.getLocation().add(0, 0.8, 0), v.getLocation().add(0, 0.8, 0))"), "groundLine 0.8 up");
        assertTrue(read("PedestalRitual.java").contains("if (++seconds % 5 == 0 && running() && count > 0) ambience();"), "revival.sk's smoke");
    }
}
