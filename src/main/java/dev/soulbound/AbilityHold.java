package dev.soulbound;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The gems' off-hand abilities (Crisp, Thunderstep, Pockets, Vitality Vortex, Dimensional Drift, the Bounty board,
 * Kinetic Burst, Double Jump's off-hand trigger) fire only after right-click is held with the gem in the off hand for
 * abilities.hold-ticks (15; abilities.hold-ticks-per-gem.&lt;gem&gt; overrides it). While it fills: only a few
 * gem-coloured particles at the off hand (no action-bar bar and no sound: the gem HUD stays as it is). Letting go early, a
 * hotbar change, the gem leaving the off hand (or a hit, with abilities.hold-cancel-on-hit) cancels it: nothing is
 * spent. Full: the ability fires once; holding on doesn't repeat it. Right-clicks that are really something else
 * (HoldMath.ignored) never start or fill one. Main-hand powers are untouched.
 */
final class AbilityHold implements Listener {
    /** The ability itself, once the hold is full (GemListener's off-hand dispatch, with its cooldown and checks). */
    interface Fire { void fire(Player p, ItemStack offGem); }

    private static final Set<Material> USABLE = EnumSet.noneOf(Material.class);
    static {
        for (String n : new String[] {"BOW", "CROSSBOW", "SHIELD", "TRIDENT", "SPYGLASS", "GOAT_HORN", "POTION", "SPLASH_POTION",
                "LINGERING_POTION", "MILK_BUCKET", "ENDER_PEARL", "ENDER_EYE", "SNOWBALL", "EGG", "WIND_CHARGE", "FISHING_ROD",
                "BUCKET", "WATER_BUCKET", "LAVA_BUCKET", "POWDER_SNOW_BUCKET", "FLINT_AND_STEEL", "FIRE_CHARGE", "BONE_MEAL",
                "EXPERIENCE_BOTTLE", "FIREWORK_ROCKET", "LEAD", "NAME_TAG", "SADDLE", "BRUSH", "MACE", "WRITABLE_BOOK",
                "WRITTEN_BOOK", "ARMOR_STAND", "ITEM_FRAME", "GLOW_ITEM_FRAME", "PAINTING", "CARROT_ON_A_STICK",
                "WARPED_FUNGUS_ON_A_STICK", "TOTEM_OF_UNDYING", "BUNDLE"}) {
            Material m = Material.matchMaterial(n);
            if (m != null) USABLE.add(m);
        }
    }

    private static final class Hold {
        int start, last, slot;
        GemType type;
        boolean fired;
    }

    private final SoulboundGemsPlugin plugin;
    private final Fire fire;
    private final Map<UUID, Hold> holds = new HashMap<>();
    private final Map<UUID, Integer> entityClicks = new HashMap<>(); // a click on an entity: the right-click that follows is that, not a hold
    private BukkitTask task;
    /**
     * The server's tick, read fresh each time (never a counter of our own: one that only ran while someone held left an
     * entity click "1 tick ago" for ever, so every later hold by that player was ignored until they relogged).
     */
    private int tick;

    AbilityHold(SoulboundGemsPlugin plugin, Fire fire) {
        this.plugin = plugin;
        this.fire = fire;
    }

    private int holdTicks(GemType t) {
        var c = plugin.getConfig();
        int base = c.getInt("abilities.hold-ticks", 15);
        return Math.max(1, c.getInt("abilities.hold-ticks-per-gem." + t.name().toLowerCase(java.util.Locale.ROOT), base));
    }

    private int releaseTicks() { return Math.max(1, plugin.getConfig().getInt("abilities.hold-release-ticks", 6)); }

    /** An item in the main hand that does its own thing on right-click (eat, drink, shoot, block, throw, pour, ...). */
    static boolean usable(ItemStack main) {
        if (main == null || main.getType().isAir()) return false;
        return main.getType().isEdible() || USABLE.contains(main.getType()) || main.getType().name().endsWith("_SPAWN_EGG")
                || main.getType().name().endsWith("_BOAT") || main.getType().name().endsWith("_MINECART");
    }

    /** A right-click with a gem in the off hand: starts or keeps a hold (or is ignored, HoldMath.ignored). */
    void click(Player p, ItemStack off, Block clicked) {
        tick = Bukkit.getCurrentTick();
        entityClicks.values().removeIf(t -> tick - t > 2);
        ItemStack main = p.getInventory().getItemInMainHand();
        Integer ent = entityClicks.get(p.getUniqueId());
        boolean ignored = HoldMath.ignored(usable(main),
                clicked != null && main != null && main.getType().isBlock() && !main.getType().isAir(),
                p.isHandRaised() || p.isBlocking(),
                clicked != null && clicked.getType().isInteractable() && !p.isSneaking(),
                ent != null && tick - ent <= 1);
        if (ignored) return;
        GemType type = plugin.gems().getType(off);
        if (type == null) return;
        Hold h = holds.get(p.getUniqueId());
        if (h != null && h.type == type && h.slot == p.getInventory().getHeldItemSlot()) { h.last = tick; return; } // still held
        h = new Hold();
        h.start = tick;
        h.last = tick;
        h.slot = p.getInventory().getHeldItemSlot();
        h.type = type;
        holds.put(p.getUniqueId(), h);
        if (task == null) task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    private void tick() {
        tick = Bukkit.getCurrentTick();
        entityClicks.values().removeIf(t -> tick - t > 2);
        for (var en : new HashMap<>(holds).entrySet()) {
            Player p = Bukkit.getPlayer(en.getKey());
            Hold h = en.getValue();
            ItemStack off = p == null ? null : p.getInventory().getItemInOffHand();
            if (p == null || p.isDead() || !plugin.gems().isGem(off) || plugin.gems().getType(off) != h.type
                    || p.getInventory().getHeldItemSlot() != h.slot) { cancel(en.getKey(), p, false); continue; }
            int need = holdTicks(h.type);
            switch (HoldMath.state(h.start, h.last, tick, need, releaseTicks(), h.fired)) {
                case RELEASED -> cancel(en.getKey(), p, !h.fired);
                case DONE -> { }
                case CHARGING -> show(p, h);
                case FIRE -> {
                    h.fired = true;
                    fire.fire(p, off);
                }
            }
        }
        if (holds.isEmpty() && task != null) { task.cancel(); task = null; }
    }

    /** While it fills: a few particles in the gem's colour at the off hand (no action-bar bar, no sound). */
    private void show(Player p, Hold h) {
        String color = h.type.tint();
        Vector side = p.getLocation().getDirection().setY(0).normalize().rotateAroundY(Math.PI / 2).multiply(0.4); // the left side (off hand)
        Location at = p.getLocation().add(0, 1.0, 0).add(side);
        p.getWorld().spawnParticle(Particle.DUST, at, 2, 0.08, 0.08, 0.08, 0, new Particle.DustOptions(colorOf(color), 0.7f));
    }

    private static Color colorOf(String legacy) {
        net.kyori.adventure.text.format.TextColor c = LegacyComponentSerializer.legacySection().deserialize(legacy + "x").color();
        return c == null ? Color.WHITE : Color.fromRGB(c.value());
    }

    /** Let go (or broken off): nothing is spent. */
    private void cancel(UUID id, Player p, boolean early) {
        holds.remove(id);
    }

    void cancel(Player p) { cancel(p.getUniqueId(), p, true); }

    boolean holding(Player p) { return holds.containsKey(p.getUniqueId()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEntityClick(PlayerInteractEntityEvent e) {
        entityClicks.put(e.getPlayer().getUniqueId(), Bukkit.getCurrentTick());
        if (holds.containsKey(e.getPlayer().getUniqueId())) cancel(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSlot(PlayerItemHeldEvent e) { if (holds.containsKey(e.getPlayer().getUniqueId())) cancel(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSwap(PlayerSwapHandItemsEvent e) { if (holds.containsKey(e.getPlayer().getUniqueId())) cancel(e.getPlayer()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && holds.containsKey(p.getUniqueId()) && plugin.getConfig().getBoolean("abilities.hold-cancel-on-hit", false)) cancel(p);
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) { holds.remove(e.getPlayer().getUniqueId()); entityClicks.remove(e.getPlayer().getUniqueId()); }

    @EventHandler public void onDeath(PlayerDeathEvent e) { holds.remove(e.getEntity().getUniqueId()); }

    @EventHandler public void onWorld(PlayerChangedWorldEvent e) { holds.remove(e.getPlayer().getUniqueId()); }

    void shutdown() {
        holds.clear();
        if (task != null) { task.cancel(); task = null; }
    }
}
