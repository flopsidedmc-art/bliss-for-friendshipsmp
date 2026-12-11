package dev.soulbound;

import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;

/**
 * What the Shrine slash and the drill do to a block (EdgeMath.cut): air and liquids are passed through; unbreakable
 * blocks and protected spots are never broken (the land keep-out: land.protected boxes, the spawn radius, Pantheon
 * arena points, running capture points, Rift areas, the finale arena; plus the repair Pedestal, Halo reliquaries and
 * land a gem has changed for a while); anything else breaks with its drops as if mined with the right tool (a
 * pickaxe for stone and ores, a shovel for dirt, an axe for wood, a hoe for leaves; else the sword), Fortune or Silk
 * Touch only if the Edge itself has them. Containers drop what's in them.
 */
final class EdgeBreak {
    private EdgeBreak() {}

    static EdgeMath.Cut cut(SoulboundGemsPlugin plugin, Block b) {
        Material m = b.getType();
        boolean pass = m.isAir() || b.isLiquid() || m == Material.WATER || m == Material.LAVA || m == Material.BUBBLE_COLUMN;
        return EdgeMath.cut(pass, EdgeMath.unbreakable(m.name(), m.getHardness()), offLimits(plugin, b));
    }

    /**
     * Off limits to every power that changes the world (the slash, the drill, the Fireball): a keep-out area
     * (LandWorks.protectedSpot: land.protected, spawn, arenas, capture points, Rift, the finale), land a gem changed for a
     * while, the repair Pedestal, a Halo reliquary.
     */
    static boolean offLimits(SoulboundGemsPlugin plugin, Block b) {
        return plugin.land() != null && (plugin.land().protectedSpot(b) || plugin.land().owns(b))
                || plugin.pedestal() != null && plugin.pedestal().isPart(b)
                || plugin.halo() != null && plugin.halo().isShrine(b);
    }

    /** The right netherite tool for this block, with the Edge's own Fortune or Silk Touch (nothing else). */
    static ItemStack toolFor(Block b, ItemStack edge) {
        Material m = b.getType();
        EdgeMath.Tool t = EdgeMath.tool(Tag.MINEABLE_PICKAXE.isTagged(m), Tag.MINEABLE_AXE.isTagged(m), Tag.MINEABLE_SHOVEL.isTagged(m), Tag.MINEABLE_HOE.isTagged(m));
        ItemStack tool = new ItemStack(switch (t) {
            case PICKAXE -> Material.NETHERITE_PICKAXE;
            case AXE -> Material.NETHERITE_AXE;
            case SHOVEL -> Material.NETHERITE_SHOVEL;
            case HOE -> Material.NETHERITE_HOE;
            case SWORD -> Material.NETHERITE_SWORD;
        });
        if (edge != null) {
            int fortune = edge.getEnchantmentLevel(Enchantment.FORTUNE), silk = edge.getEnchantmentLevel(Enchantment.SILK_TOUCH);
            if (fortune > 0) tool.addUnsafeEnchantment(Enchantment.FORTUNE, fortune);
            if (silk > 0) tool.addUnsafeEnchantment(Enchantment.SILK_TOUCH, silk);
        }
        return tool;
    }

    /** Breaks it with its drops and the normal break particles. */
    static void breakIt(Block b, ItemStack edge) {
        b.breakNaturally(toolFor(b, edge), true, true);
    }
}
