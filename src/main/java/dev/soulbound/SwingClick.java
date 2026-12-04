package dev.soulbound;

import io.papermc.paper.event.player.PlayerArmSwingEvent;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.BlockFace;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ExperienceOrb;
import org.bukkit.entity.Item;
import org.bukkit.entity.Marker;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.util.RayTraceResult;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The left-click Paper swallows: a swing whose ray (block reach) meets an entity fires no left-click, even when that
 * entity is past attack reach, so the swing neither hits nor uses a power. This gives that swing its left-click
 * (ClickMath.swallowedLeftClick), so every gem's left-click power works with a mob or player a few blocks off.
 */
final class SwingClick implements Listener {
    /** The last tick each player clicked, hit or clicked an entity. */
    private final Map<UUID, Integer> lastInput = new HashMap<>();

    private void input(Player p) { lastInput.put(p.getUniqueId(), Bukkit.getCurrentTick()); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(PlayerInteractEvent e) { if (e.getAction() != Action.PHYSICAL) input(e.getPlayer()); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onEntityClick(PlayerInteractEntityEvent e) { input(e.getPlayer()); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHit(EntityDamageByEntityEvent e) { if (e.getDamager() instanceof Player p) input(p); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { lastInput.remove(e.getPlayer().getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSwing(PlayerArmSwingEvent e) {
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.SPECTATOR) return;
        Integer last = lastInput.get(p.getUniqueId());
        int since = last == null ? Integer.MAX_VALUE : Bukkit.getCurrentTick() - last;
        boolean main = e.getHand() == EquipmentSlot.HAND;
        if (!main || since <= ClickMath.SWING_WINDOW) return; // the cheap checks before the ray
        Double d = rayEntityDistance(p);
        if (!ClickMath.swallowedLeftClick(main, since, d, reach(p))) return;
        input(p);
        Bukkit.getPluginManager().callEvent(new PlayerInteractEvent(p, Action.LEFT_CLICK_AIR, p.getInventory().getItemInMainHand(),
                null, BlockFace.SELF, EquipmentSlot.HAND));
    }

    /** Paper's swing ray (block reach, 0.1 wide): the distance to the entity it meets first, or null for a block or nothing. */
    private Double rayEntityDistance(Player p) {
        Location eye = p.getEyeLocation();
        RayTraceResult r = p.getWorld().rayTrace(eye, eye.getDirection(), blockReach(p), FluidCollisionMode.NEVER, false, 0.1,
                en -> pickable(p, en));
        if (r == null || r.getHitEntity() == null) return null;
        return r.getHitPosition().distance(eye.toVector());
    }

    /** What the server's ray would stop at: not you, your vehicle, spectators or things nobody can click. */
    private static boolean pickable(Player p, Entity en) {
        if (en.equals(p) || en.getPassengers().contains(p) || en instanceof Item || en instanceof ExperienceOrb) return false;
        if (en instanceof Display || en instanceof Marker || en instanceof AreaEffectCloud || en instanceof Projectile) return false;
        if (en instanceof ArmorStand a && a.isMarker()) return false;
        return !(en instanceof Player o && o.getGameMode() == GameMode.SPECTATOR);
    }

    static double reach(Player p) { return ClickMath.reach(attr(p, Attribute.ENTITY_INTERACTION_RANGE)); }

    private static double blockReach(Player p) {
        Double v = attr(p, Attribute.BLOCK_INTERACTION_RANGE);
        return v == null || v <= 0 ? 4.5 : v;
    }

    private static Double attr(Player p, Attribute a) {
        AttributeInstance i = p.getAttribute(a);
        return i == null ? null : i.getValue();
    }
}
