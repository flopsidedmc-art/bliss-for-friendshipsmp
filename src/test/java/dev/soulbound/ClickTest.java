package dev.soulbound;

import org.bukkit.Material;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Every click input: the swing Paper gives no left-click, B16 at attack reach, and gem items vanilla would take. */
class ClickTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    @Test
    void aSwingAtAMobPastReachIsALeftClick() {
        assertTrue(ClickMath.swallowedLeftClick(true, 10, 3.8, 3.0), "a mob 3.8 blocks off: no hit, so it's a click");
        assertTrue(ClickMath.swallowedLeftClick(true, Integer.MAX_VALUE, 4.4, 3.0), "never clicked before");
    }

    @Test
    void aSwingThatIsSomethingElseIsNot() {
        assertFalse(ClickMath.swallowedLeftClick(true, 10, 2.5, 3.0), "in reach: that swing was a hit");
        assertFalse(ClickMath.swallowedLeftClick(true, 10, null, 3.0), "a block or nothing: Paper fired its own click");
        assertFalse(ClickMath.swallowedLeftClick(false, 10, 3.8, 3.0), "the off hand never left-clicks");
        assertFalse(ClickMath.swallowedLeftClick(true, 0, 3.8, 3.0), "a click or hit this tick explains the swing");
        assertFalse(ClickMath.swallowedLeftClick(true, ClickMath.SWING_WINDOW, 3.8, 3.0), "or the tick before");
        assertTrue(ClickMath.swallowedLeftClick(true, ClickMath.SWING_WINDOW + 1, 3.8, 3.0));
    }

    @Test
    void reachIsTheAttributeOrVanillas() {
        assertEquals(3.0, ClickMath.reach(null));
        assertEquals(3.0, ClickMath.reach(0.0));
        assertEquals(5.0, ClickMath.reach(5.0), "a longer reach (creative, an attribute) counts");
        assertFalse(ClickMath.swallowedLeftClick(true, 10, 3.8, 5.0), "with reach 5 that mob is a hit");
    }

    @Test
    void gemItemsVanillaWouldTakeStayInHand() {
        assertTrue(ClickMath.entityTakes(EntityType.SHEEP, Material.MAGENTA_DYE));
        assertTrue(ClickMath.entityTakes(EntityType.WOLF, Material.MAGENTA_DYE));
        assertTrue(ClickMath.entityTakes(EntityType.CAT, Material.MAGENTA_DYE));
        assertTrue(ClickMath.entityTakes(EntityType.PIGLIN, Material.GOLD_INGOT));
        assertTrue(ClickMath.entityTakes(EntityType.ALLAY, Material.AMETHYST_SHARD));
        assertFalse(ClickMath.entityTakes(EntityType.VILLAGER, Material.AMETHYST_SHARD));
        assertFalse(ClickMath.entityTakes(EntityType.SHEEP, Material.PRISMARINE_SHARD));
        assertTrue(ClickMath.signTakes(Material.OAK_SIGN, Material.MAGENTA_DYE));
        assertTrue(ClickMath.signTakes(Material.CHERRY_WALL_HANGING_SIGN, Material.MAGENTA_DYE));
        assertFalse(ClickMath.signTakes(Material.OAK_SIGN, Material.AMETHYST_SHARD));
        assertFalse(ClickMath.signTakes(Material.STONE, Material.MAGENTA_DYE));
    }

    @Test
    void wiring() throws Exception {
        String main = read("SoulboundGemsPlugin.java"), gl = read("GemListener.java"), swing = read("SwingClick.java");
        assertTrue(main.contains("registerEvents(new SwingClick(), this)"));
        assertTrue(swing.contains("Action.LEFT_CLICK_AIR"), "the swallowed swing becomes a real left-click event");
        assertTrue(gl.contains("boolean aimingAtEntity(Player p) { return entityInReach(p) != null; }"), "B16 at attack reach, not 4");
        assertFalse(gl.contains("getTargetEntity(3)") || gl.contains("getTargetEntity(4)"), "no fixed ranges left");
        assertFalse(read("WealthPower.java").contains("getTargetEntity(4)"));
        assertTrue(gl.contains("ClickMath.entityTakes(en.getType(), hand.getType())"));
        assertTrue(gl.contains("ClickMath.signTakes("));
    }

    /** Blur never armed: the left-click filter left Speed off, so a Speed left-click stopped before its routing. */
    @Test
    void everyTierTwoLeftClickPowerGetsItsClick() throws Exception {
        for (GemType t : new GemType[]{GemType.STRENGTH, GemType.FIRE, GemType.WEALTH, GemType.SPEED, GemType.PUFF,
                GemType.ASTRA, GemType.LIFE, GemType.FLUX})
            assertTrue(ClickMath.leftClickPower(t), t + " has a left-click power");
        assertFalse(ClickMath.leftClickPower(null));
        String gl = read("GemListener.java");
        assertTrue(gl.contains("if (left && !ClickMath.leftClickPower(type)) return;"));
        assertTrue(gl.indexOf("if (left && !ClickMath.leftClickPower(type)) return;") < gl.indexOf("plugin.speed().armBlur(p, energy)"),
                "the filter comes first, and Speed passes it");
    }

    /** Kinetic Overdrive: the entity click or, failing that, a right-click with a mob under the crosshair; never both. */
    @Test
    void overdriveFiresOncePerRightClick() throws Exception {
        assertTrue(ClickMath.sameClick(100, 100), "the same tick");
        assertTrue(ClickMath.sameClick(100, 101), "the packets a tick apart");
        assertFalse(ClickMath.sameClick(100, 104), "the next click (held right-click repeats every 4 ticks)");
        assertFalse(ClickMath.sameClick(null, 100), "the first click");
        assertFalse(ClickMath.sameClick(200, 100), "a tick counter from before a reload");
        String gl = read("GemListener.java");
        assertTrue(gl.contains("plugin.flux().overdrive(p, at, energy);"), "the crosshair fallback in onInteract");
        assertTrue(gl.contains("plugin.flux().overdrive(p, (LivingEntity) e.getRightClicked(), gems.getEnergy(inHand));"), "the entity click");
        assertTrue(read("FluxPower.java").contains("if (ClickMath.sameClick(overdriveTick.put(p.getUniqueId(), tick), tick)) return;"));
    }
}
