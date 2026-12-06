package dev.soulbound;

import org.bukkit.Material;
import org.bukkit.entity.EntityType;

/** The click-input rules (SwingClick, GemListener), the parts that need no server (ClickTest). */
final class ClickMath {
    private ClickMath() {}

    /** How many ticks back a click, hit or entity click still explains a swing (the packets can land a tick apart). */
    static final int SWING_WINDOW = 1;

    /**
     * Paper fires no left-click at all when a swing's ray (block reach, 4.5) meets an entity, even one past attack reach
     * (3), so that swing would hit nothing and use no power. It is a real left-click when: it's the main hand, nothing
     * else (a click, a hit, an entity click) came within {@link #SWING_WINDOW} ticks, and the first thing on the ray is
     * an entity out of reach ({@code entityDistance}; null when it's a block, or nothing at all).
     */
    static boolean swallowedLeftClick(boolean mainHand, int ticksSinceInput, Double entityDistance, double reach) {
        if (!mainHand || ticksSinceInput <= SWING_WINDOW) return false;
        return entityDistance != null && entityDistance > reach;
    }

    /**
     * The gems whose Tier 2 main-hand left-click is a power: Fire's Fireball, Wealth's Item Lock, Speed's Blur, Puff's
     * group Breezy Bash, Astra's daggers, Life's Heart Drainer, Flux's beam (Strength's Nullify is routed before this).
     * Any other gem's left-click is just a swing.
     */
    static boolean leftClickPower(GemType type) {
        if (type == null) return false;
        return switch (type) {
            case STRENGTH, FIRE, WEALTH, SPEED, PUFF, ASTRA, LIFE, FLUX -> true;
            default -> false;
        };
    }

    /**
     * One right-click on a mob can reach us twice (the entity click, then a right-click in the air in the same or the
     * next tick): the second is the same click when it comes within {@link #SWING_WINDOW} ticks of the first.
     */
    static boolean sameClick(Integer lastTick, int tick) { return lastTick != null && tick - lastTick >= 0 && tick - lastTick <= SWING_WINDOW; }

    /**
     * A block the client's crosshair stops at but you can walk and see through (a cobweb, grass, a flower): a click on
     * it with a mob or player in reach behind it was meant for them (GemListener.throughPassable).
     */
    static boolean seeThrough(boolean passable, boolean air) { return passable && !air; }

    /** The player's attack reach: the entity interaction range attribute, or vanilla's 3 when there's none. */
    static double reach(Double attribute) { return attribute == null || attribute <= 0 ? 3.0 : attribute; }

    /**
     * A gem item that vanilla would take from your hand on a right-click of this entity: a mythic's magenta dye on a
     * sheep or a pet's collar, the Auratus' gold ingot on a piglin, any amethyst shard on an allay.
     */
    static boolean entityTakes(EntityType type, Material item) {
        if (type == null || item == null) return false;
        return switch (item) {
            case MAGENTA_DYE -> type == EntityType.SHEEP || type == EntityType.WOLF || type == EntityType.CAT;
            case GOLD_INGOT -> type == EntityType.PIGLIN;
            case AMETHYST_SHARD -> type == EntityType.ALLAY;
            default -> false;
        };
    }

    /** A gem's magenta dye would dye a sign (and be used up) on a right-click of it. */
    static boolean signTakes(Material block, Material item) {
        return item == Material.MAGENTA_DYE && block != null && block.name().endsWith("SIGN");
    }
}
