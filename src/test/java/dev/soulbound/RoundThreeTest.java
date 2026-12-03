package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Round 3 and the two bugs: Thunderstep's 5-block path, Dash damage, and Blur clones that can't break a hit. */
class RoundThreeTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    /** Floor at y 63 (top 64) plus {@code extra}. */
    private static ThunderstepMath.Solid world(ThunderstepMath.Solid extra) {
        return (x, y, z) -> {
            double e = extra.top(x, y, z);
            if (!Double.isNaN(e)) return e;
            return y <= 63 ? y + 1 : Double.NaN;
        };
    }

    private static final ThunderstepMath.Solid OPEN = world((x, y, z) -> Double.NaN);

    // ------------------------------------------------------------------ Thunderstep

    @Test void openGroundIsTheFullFiveBlocks() {
        double[] r = ThunderstepMath.path(0.5, 64, 0.5, 1, 0, 5, OPEN);
        assertEquals(5.0, r[0], 1e-9);
        assertEquals(64.0, r[1], 1e-9, "same height");
    }

    @Test void aWallAtThreeBlocksStopsBeforeIt() {
        ThunderstepMath.Solid wall = world((x, y, z) -> x == 3 && (y == 64 || y == 65) ? y + 1 : Double.NaN); // 2 high
        double d = ThunderstepMath.path(0.5, 64, 0.5, 1, 0, 5, wall)[0];
        assertTrue(d >= 2.0 && d < 2.5, "stops in front of the wall at x 3, got " + d);
        ThunderstepMath.Solid tall = world((x, y, z) -> x == 3 && y >= 64 && y <= 70 ? y + 1 : Double.NaN);
        assertTrue(ThunderstepMath.path(0.5, 64, 0.5, 1, 0, 5, tall)[0] < 2.5);
    }

    @Test void slabsStairsAndCarpetAreTheFullDistance() {
        ThunderstepMath.Solid slabs = world((x, y, z) -> y == 64 ? 64.5 : Double.NaN); // a floor of bottom slabs
        assertEquals(5.0, ThunderstepMath.path(0.5, 64.5, 0.5, 1, 0, 5, slabs)[0], 1e-9, "standing on slabs");
        ThunderstepMath.Solid carpet = world((x, y, z) -> y == 64 ? 64.0625 : Double.NaN);
        assertEquals(5.0, ThunderstepMath.path(0.5, 64.0625, 0.5, 1, 0, 5, carpet)[0], 1e-9, "standing on carpet");
        ThunderstepMath.Solid stairs = world((x, y, z) -> y == 64 ? 65 : Double.NaN); // a stairs block's box is the full block
        double[] r = ThunderstepMath.path(0.5, 65, 0.5, 1, 0, 5, stairs);
        assertEquals(5.0, r[0], 1e-9, "on top of a row of stairs");
        ThunderstepMath.Solid path = world((x, y, z) -> x == 0 && y == 63 ? 63.9375 : Double.NaN); // a dirt path edge, then grass
        double[] p = ThunderstepMath.path(0.5, 63.9375, 0.5, 1, 0, 5, path);
        assertEquals(5.0, p[0], 1e-9, "the 1/16 step from a dirt path onto grass (the round 2 cause)");
        assertEquals(64.0, p[1], 1e-9);
    }

    @Test void itStepsUpOneBlockButNotTwo() {
        ThunderstepMath.Solid step = world((x, y, z) -> x >= 2 && y == 64 ? 65 : Double.NaN); // a 1-block rise
        double[] r = ThunderstepMath.path(0.5, 64, 0.5, 1, 0, 5, step);
        assertEquals(5.0, r[0], 1e-9);
        assertEquals(65.0, r[1], 1e-9, "on top of it");
        ThunderstepMath.Solid low = world((x, y, z) -> x == 2 && y == 64 ? 65 : x == 2 && y == 66 ? 67 : Double.NaN); // step under a low ceiling
        assertTrue(ThunderstepMath.path(0.5, 64, 0.5, 1, 0, 5, low)[0] < 1.5, "no room on top: stops");
    }

    @Test void thunderstepConfigAndSwapKept() throws Exception {
        assertEquals(5.0, YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")).getDouble("abilities.thunderstep.dash-distance"));
        String g = read("GemListener.java");
        assertTrue(g.contains("Player o = aimPlayerWithin(p, 10.0);") && g.contains("o.teleport(mine)"), "the swap is unchanged");
    }

    // ------------------------------------------------------------------ Dash

    @Test void dashIsTwoHeartsThroughProtectionFour() throws Exception {
        YamlConfiguration c = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        double contact = c.getDouble("abilities.dash.contact-damage"), mult = c.getDouble("ability-damage.multiplier");
        assertEquals(3.7, contact, 1e-9);
        double raw = contact * mult; // armour-piercing (indirect magic): only Protection reduces it
        double protIV = raw * (1 - 16 * 0.04); // 4 pieces of Protection IV: EPF 16, 64% less
        assertEquals(4.0, protIV, 0.05, "2 hearts through Protection IV diamond");
        assertEquals(11.1, raw, 1e-9, "5.5 hearts with no Protection");
        assertTrue(read("GemListener.java").contains("c.getDouble(\"abilities.dash.contact-damage\", 3.7)"));
        String m = read("SoulboundGemsPlugin.java");
        assertTrue(m.contains("if (c.getDouble(\"abilities.dash.contact-damage\", 3.7) == 4.0) { c.set(\"abilities.dash.contact-damage\", 3.7);"), "4.0 moves to 3.7 once");
        assertTrue(m.contains("if (version < 13) {"), "the version 13 move is kept (later versions build on it)");
    }

    // ------------------------------------------------------------------ Blur clones never break the hit

    @Test void aCloneThatFailsToSpawnNeverThrows() {
        StringBuilder log = new StringBuilder();
        assertNull(BlurClones.safely("mannequin", () -> { throw new IllegalStateException("bad profile"); }, log::append));
        assertTrue(log.toString().contains("Blur clone (mannequin) couldn't spawn") && log.toString().contains("bad profile"), "one log line with the cause");
        assertNull(BlurClones.safely("citizens", () -> { throw new NoClassDefFoundError("net/citizensnpcs/api/CitizensAPI"); }, s -> { }),
                "even an Error (a missing class) only cancels the clone");
        assertNull(BlurClones.safely("fallback", () -> null, s -> { }));
    }

    @Test void theCloneTypes() throws Exception {
        String b = read("BlurClones.java");
        assertTrue(b.contains("getString(\"abilities.blur.clone-type\", \"citizens\")"));
        assertTrue(b.contains("if (c == null) c = safely(\"fallback\", () -> standClone(owner, at), l -> logFail(\"fallback\", l));"), "any failure: the armour stand");
        assertTrue(b.contains("a.setArms(true)") && b.contains("Material.PLAYER_HEAD"), "arms and your head");
        String cz = read("CitizensClone.java");
        assertTrue(cz.contains("createInMemoryNPCRegistry") && cz.contains("NPC.Metadata.SHOULD_SAVE, false"), "never saved to Citizens' files");
        assertTrue(cz.contains("setSkinPersistent"), "your own skin, no lookup");
        assertTrue(Files.readString(Path.of("src/main/resources/plugin.yml")).contains("softdepend: [Citizens]"), "optional");
    }
}
