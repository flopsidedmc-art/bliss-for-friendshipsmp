package dev.soulbound;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The Fireball's blast breaks and burns nothing in a keep-out area, by the same rule as the Edge's slash (EdgeBreak). */
class FireballKeepOutTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    @Test
    void aFireballInAKeepOutAreaBreaksAndBurnsNothing() {
        LandKeepOut k = new LandKeepOut();
        k.box(LandKeepOut.Box.of("world", 0, 60, 0, 10, 70, 10));
        // the blast's block list, filtered as onFireballBlocks does: NEVER (protected or unbreakable) stays standing
        List<int[]> blown = new ArrayList<>();
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) blown.add(new int[] {x, 64, z});
        blown.removeIf(b -> EdgeMath.cut(false, false, k.contains("world", b[0], b[1], b[2])) == EdgeMath.Cut.NEVER);
        for (int[] b : blown) assertFalse(k.contains("world", b[0], b[1], b[2]), "nothing inside the area is broken");
        assertEquals(49 - 16, blown.size(), "outside it, the blast breaks as usual");
        assertEquals(EdgeMath.Cut.NEVER, EdgeMath.cut(false, EdgeMath.unbreakable("BEDROCK", -1), false), "nor anything the Edge refuses");
        assertTrue(k.contains("world", 5, 65, 5), "a fire spot inside the area is off limits");
    }

    @Test
    void wiredOnlyWhileTheFireballsBlastResolves() throws Exception {
        String f = read("FirePower.java");
        assertTrue(f.contains("public void onFireballBlocks(org.bukkit.event.entity.EntityExplodeEvent e) {\n        if (blast != null) e.blockList().removeIf(b -> EdgeBreak.cut(plugin, b) == EdgeMath.Cut.NEVER);"));
        assertTrue(f.contains("public void onFireballBlocksNoOwner(org.bukkit.event.block.BlockExplodeEvent e) {\n        if (blast != null) e.blockList().removeIf(b -> EdgeBreak.cut(plugin, b) == EdgeMath.Cut.NEVER);"),
                "with no owner online the blast is a block's");
        String fire = f.substring(f.indexOf("public void onFireballFire(org.bukkit.event.block.BlockIgniteEvent e) {"));
        assertTrue(fire.contains("if (blast == null) return;") && fire.contains("EdgeBreak.offLimits(plugin, b) || EdgeBreak.offLimits(plugin, b.getRelative(BlockFace.DOWN))) e.setCancelled(true);"),
                "no fire set in (or on) a keep-out area");
        String e = read("EdgeBreak.java");
        assertTrue(e.contains("return EdgeMath.cut(pass, EdgeMath.unbreakable(m.name(), m.getHardness()), offLimits(plugin, b));"), "one rule for the slash and the Fireball");
        assertTrue(e.contains("plugin.land().protectedSpot(b) || plugin.land().owns(b)"));
        assertTrue(f.contains("gl().asAbility(false, () -> w.createExplosion(at, (float) cfg(\"meteor.power\", 1.85), false, false, caster));"), "meteors still break nothing");
    }
}
