package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Off-hand abilities need a held right-click (AbilityHold): its timing, letting go, and the clicks it ignores. */
class HoldTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    /** A hold simulated tick by tick: the client repeats the click every {@code every} ticks until {@code releaseAt}. */
    private static int[] run(int holdTicks, int releaseTicks, int every, int releaseAt, int ticks) {
        int start = 0, last = 0, fires = 0, firedAt = -1;
        boolean fired = false, gone = false;
        for (int t = 0; t <= ticks && !gone; t++) {
            if (t > 0 && t < releaseAt && t % every == 0) last = t;
            switch (HoldMath.state(start, last, t, holdTicks, releaseTicks, fired)) {
                case FIRE -> { fired = true; fires++; firedAt = t; }
                case RELEASED -> gone = true;
                default -> { }
            }
        }
        return new int[] {fires, firedAt};
    }

    @Test void firesOnceAt15NotBeforeNotTwice() {
        int[] held = run(15, 6, 4, 1000, 200);
        assertEquals(1, held[0], "held for 10 s: one ability, not one every 15 ticks");
        assertEquals(15, held[1], "exactly at hold-ticks");
        assertEquals(HoldMath.State.CHARGING, HoldMath.state(0, 12, 14, 15, 6, false), "not before");
        assertEquals(HoldMath.State.DONE, HoldMath.state(0, 40, 41, 15, 6, true), "still held after firing: nothing more");
    }

    @Test void lettingGoEarlyCancelsAndCostsNothing() throws Exception {
        assertEquals(0, run(15, 6, 4, 1, 100)[0], "a tap: nothing");
        assertEquals(0, run(15, 6, 4, 9, 100)[0], "let go halfway: nothing");
        assertEquals(HoldMath.State.RELEASED, HoldMath.state(0, 8, 15, 15, 6, false), "no click for 7 ticks is a let-go, even at 15");
        String g = read("AbilityHold.java");
        int a = g.indexOf("case RELEASED -> cancel(");
        assertTrue(a > 0 && !g.substring(a, a + 80).contains("fire."), "a let-go never fires");
        String d = read("GemListener.java");
        assertTrue(d.contains("abilityHold().click(p, off, e.getClickedBlock());"), "a click only starts or keeps a hold");
        assertTrue(d.contains("new AbilityHold(plugin, (p, off) -> handleOffhandRightClick(p, off, Action.RIGHT_CLICK_AIR, null))"),
                "the cooldown is only started by the ability itself, once the hold is full");
    }

    @Test void somethingElseNeverStartsAHold() {
        assertTrue(HoldMath.ignored(true, false, false, false, false), "eating, drinking, a bow, a shield, a trident ...");
        assertTrue(HoldMath.ignored(false, true, false, false, false), "placing a block");
        assertTrue(HoldMath.ignored(false, false, true, false, false), "an item already in use");
        assertTrue(HoldMath.ignored(false, false, false, true, false), "a door, a chest, a button");
        assertTrue(HoldMath.ignored(false, false, false, false, true), "a right-click on an entity");
        assertFalse(HoldMath.ignored(false, false, false, false, false), "a plain right-click with the gem in the off hand");
    }

    private static YamlConfiguration c0() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    @Test void theBarAndTheConfig() throws Exception {
        String hold = read("AbilityHold.java");
        String show = hold.substring(hold.indexOf("private void show(Player p, Hold h) {"), hold.indexOf("private static Color colorOf("));
        assertFalse(show.contains("sendActionBar") || show.contains("GemSounds") || show.contains("holdActionBar"),
                "no bar filling on the action bar and no sound while it fills, only the particles");
        assertTrue(show.contains("Particle.DUST"));
        assertFalse(hold.contains("sendActionBar"), "a let-go doesn't blank the gem HUD either");
        assertFalse(c0().contains("sounds.general.hold-charge"), "the sound is gone from the config");
        assertTrue(read("SoulboundGemsPlugin.java").contains("c.set(\"sounds.general.hold-charge\", null)"), "and from old configs once");
        assertEquals(1.0, HoldMath.progress(0, 30, 15));
        YamlConfiguration c = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        assertEquals(15, c.getInt("abilities.hold-ticks"));
        assertEquals(6, c.getInt("abilities.hold-release-ticks"));
        assertFalse(c.getBoolean("abilities.hold-cancel-on-hit"));
        assertTrue(c.isConfigurationSection("abilities.hold-ticks-per-gem"));
        String t = read("GemType.java");
        for (String s : new String[] {"Crisp [Hold right-click (off hand)]", "Thunder Step [Hold right-click (off hand)]", "Pockets [Hold right-click (off hand)]",
                "Kinetic Burst [Hold right-click (off hand)]", "Dimensional Drift [Hold right-click (off hand)]", "Vitality Vortex [Hold right-click (off hand)]",
                "Bounty Hunter [Hold right-click (off hand)]", "Double Jump [double-tap space, or hold right-click (off hand)]"}) assertTrue(t.contains(s), s);
    }

    @org.junit.jupiter.api.Test void anEntityClickNeverBlocksHoldsForGood() throws Exception {
        String h = java.nio.file.Files.readString(java.nio.file.Path.of("src/main/java/dev/soulbound/AbilityHold.java"));
        org.junit.jupiter.api.Assertions.assertFalse(h.contains("tick++"), "no counter that stops when nobody holds");
        org.junit.jupiter.api.Assertions.assertTrue(h.contains("entityClicks.put(e.getPlayer().getUniqueId(), Bukkit.getCurrentTick());"));
        org.junit.jupiter.api.Assertions.assertTrue(h.contains("void click(Player p, ItemStack off, Block clicked) {\n        tick = Bukkit.getCurrentTick();\n        entityClicks.values().removeIf(t -> tick - t > 2);"),
                "an old entity click is forgotten before a new hold is judged");
    }
}
