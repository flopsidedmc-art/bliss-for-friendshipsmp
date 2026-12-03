package dev.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.ItemDespawnEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlotGroup;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Prismatic Edge (prismatic-edge: in config.yml; EdgeTest): a netherite greatsword (item model
 * blissgems:prismatic_edge) with three abilities and an ultimate, all paid from Prism mana shown on the XP bar.
 *   Passive: +1.5 reach while in the main hand (an attribute on the item itself), and a reach indicator only you see.
 *   Every hit: a high sweep and a grey arc around you.
 *   Movement: the air dash (EdgeMoves). Damage: the Shrine slash (ShrineSlash). Defence: the parry (EdgeMoves).
 *   Ultimate: the Prismatic Drill (EdgeDrill), READY at full mana with the drill off its own cooldown (on the Edge).
 * Any number of Edges may exist. Each drops on death like any item, never goes into a container, and on the ground
 * can't be destroyed, never despawns and comes back from the void.
 */
public class PrismaticEdge implements Listener {

    public static final String KEY = "prismatic-edge";
    static final String SECTION = "prismatic-edge.";

    private final SoulboundGemsPlugin plugin;
    private final NamespacedKey keyEdge, keyCharge, keyDrillAt, keyState, keyReach, keyBlockReach;
    private final Set<UUID> readyNow = new HashSet<>(); // players whose Edge is READY right now (the chime fires once per readiness)

    private final Map<UUID, Double> mana = new HashMap<>();
    private final Set<UUID> barShown = new HashSet<>();
    private final Map<UUID, Long> fxTick = new HashMap<>(); // one hit effect per tick (a sweep hits several)
    final EdgeMoves moves;
    final ShrineSlash slash;
    final EdgeDrill drill;
    private BukkitTask task;
    private long tick;

    public PrismaticEdge(SoulboundGemsPlugin plugin) {
        this.plugin = plugin;
        this.keyEdge = new NamespacedKey(plugin, "prismatic"); // as before: anything that recognised an Edge still does
        this.keyCharge = new NamespacedKey(plugin, "prismatic_charge"); // the old 20-hit charge: stripped when restyled
        this.keyDrillAt = new NamespacedKey(plugin, "prismatic_drill_at"); // when this Edge's drill is off cooldown (epoch ms)
        this.keyState = new NamespacedKey(plugin, "prismatic_state"); // what the name and glint show now (rewritten only on change)
        this.keyReach = new NamespacedKey(plugin, "prismatic_reach");
        this.keyBlockReach = new NamespacedKey(plugin, "prismatic_block_reach");
        moves = new EdgeMoves(plugin, this);
        slash = new ShrineSlash(plugin, this);
        drill = new EdgeDrill(plugin, this);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    SoulboundGemsPlugin plugin() { return plugin; }

    double cfg(String k, double d) { return plugin.getConfig().getDouble(SECTION + k, d); }

    boolean cfgB(String k, boolean d) { return plugin.getConfig().getBoolean(SECTION + k, d); }

    // ------------------------------------------------------------------ the item

    public boolean isEdge(ItemStack item) {
        return item != null && item.hasItemMeta() && item.getItemMeta().getPersistentDataContainer().has(keyEdge, PersistentDataType.BYTE);
    }

    boolean holds(Player p) { return p != null && isEdge(p.getInventory().getItemInMainHand()); }

    /** A new Edge (any number may exist). */
    public ItemStack createEdge() {
        ItemStack sword = new ItemStack(Material.NETHERITE_SWORD);
        ItemMeta m = sword.getItemMeta();
        m.getPersistentDataContainer().set(keyEdge, PersistentDataType.BYTE, (byte) 1);
        sword.setItemMeta(m);
        style(sword, "");
        return sword;
    }

    // ------------------------------------------------------------------ the drill: READY, its cooldown

    long cooldownMs() { return (long) (Math.max(0, cfg("drill.cooldown-seconds", 45)) * 1000); }

    /** How long this Edge's drill is still cooling down (0 when it's off cooldown). */
    long cooldownLeft(ItemStack it) {
        if (!isEdge(it)) return 0;
        long at = it.getItemMeta().getPersistentDataContainer().getOrDefault(keyDrillAt, PersistentDataType.LONG, 0L);
        return Math.max(0, at - System.currentTimeMillis());
    }

    /** The drill has ended: this Edge's cooldown starts now (on the item, so passing it on or a restart doesn't skip it). */
    void startCooldown(ItemStack it) {
        if (!isEdge(it)) return;
        ItemMeta m = it.getItemMeta();
        m.getPersistentDataContainer().set(keyDrillAt, PersistentDataType.LONG, System.currentTimeMillis() + cooldownMs());
        it.setItemMeta(m);
    }

    /** READY: full mana and this Edge's drill off cooldown. */
    boolean drillReady(Player p, ItemStack it) {
        return isEdge(it) && EdgeMath.drillReady(mana(p), max(), cooldownLeft(it));
    }

    /**
     * Brings every Edge the player carries up to date (the name and glint), rewriting an item only when what it shows
     * changed (at most once a second for the countdown). The READY chime and burst fire once each time the Edge in
     * their main hand becomes ready, never again while it stays ready.
     */
    void refresh(Player p) {
        ItemStack[] c = p.getInventory().getContents();
        for (ItemStack it : c) {
            if (!isEdge(it)) continue;
            String want = EdgeMath.state(drillReady(p, it), cooldownLeft(it));
            String now = it.getItemMeta().getPersistentDataContainer().get(keyState, PersistentDataType.STRING);
            if (!want.equals(now)) style(it, want);
        }
        boolean ready = drillReady(p, p.getInventory().getItemInMainHand());
        if (EdgeMath.rising(readyNow.contains(p.getUniqueId()), ready)) {
            GemSounds.playTo(plugin, "prismatic-edge.ready", p);
            Location at = p.getLocation().add(0, 1, 0);
            for (int i = 0; i < 24; i++) p.getWorld().spawnParticle(Particle.DUST, at, 1, 0.6, 0.6, 0.6, 0, dust(EdgeMath.rainbow(i), 1.2f));
        }
        if (ready) readyNow.add(p.getUniqueId()); else readyNow.remove(p.getUniqueId());
    }

    /** As it should look on its own (on the ground, before a holder's mana is known). */
    void style(ItemStack it) {
        if (isEdge(it)) style(it, EdgeMath.state(false, cooldownLeft(it)));
    }

    /**
     * The look for a state (EdgeMath.state: "ready", "cd:<seconds>" or ""): item model, the rainbow name with
     * (ʀᴇᴀᴅʏ) or the cooldown's seconds, the lore, the reach (on the item, main hand only, with the sword's own damage
     * and speed kept), unbreakable, fire-proof on the ground, and the glint only while READY.
     */
    void style(ItemStack it, String state) {
        if (!isEdge(it)) return;
        ItemMeta m = it.getItemMeta();
        boolean ready = "ready".equals(state);
        m.getPersistentDataContainer().remove(keyCharge); // the old 20-hit charge
        m.getPersistentDataContainer().set(keyState, PersistentDataType.STRING, state);
        m.setItemModel(new NamespacedKey("blissgems", "prismatic_edge"));
        Component name = rainbowName("ᴘʀɪꜱᴍᴀᴛɪᴄ ᴇᴅɢᴇ");
        String suffix = EdgeMath.nameSuffix(state);
        if (!suffix.isEmpty()) name = name.append(Component.text(suffix, ready ? NamedTextColor.WHITE : NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        m.displayName(name);
        double reach = cfg("reach.bonus", 1.5);
        m.lore(List.of(
                line("+" + trim(reach) + " reach", NamedTextColor.AQUA),
                line("ᴍᴏᴠᴇᴍᴇɴᴛ · Air Dash: in the air, double-tap W, A, S or D", NamedTextColor.GRAY),
                line("ᴅᴀᴍᴀɢᴇ · Shrine Slash: double left-click a block", NamedTextColor.GRAY),
                line("ᴅᴇꜰᴇɴᴄᴇ · Parry: right-click as a hit comes", NamedTextColor.GRAY),
                line("ᴜʟᴛɪᴍᴀᴛᴇ · Prismatic Drill [full mana: backstep, then double left-click · " + trim(cooldownMs() / 1000.0) + "s]", NamedTextColor.GRAY),
                line("Prism mana shows on your XP bar", NamedTextColor.DARK_GRAY)));
        m.setUnbreakable(true);
        m.setAttributeModifiers(null);
        m.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(NamespacedKey.minecraft("base_attack_damage"), 7.0,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND)); // a netherite sword's own 8
        m.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(NamespacedKey.minecraft("base_attack_speed"), -2.4,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND)); // and its 1.6 speed
        m.addAttributeModifier(Attribute.ENTITY_INTERACTION_RANGE, new AttributeModifier(keyReach, reach,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        if (cfgB("reach.blocks", true)) m.addAttributeModifier(Attribute.BLOCK_INTERACTION_RANGE, new AttributeModifier(keyBlockReach, reach,
                AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE);
        m.setEnchantmentGlintOverride(ready); // the shimmer only ever means READY
        m.setDamageResistant(org.bukkit.tag.DamageTypeTags.IS_FIRE); // on the ground it floats on lava and never burns
        it.setItemMeta(m);
    }

    private static String trim(double d) { return d == Math.rint(d) ? String.valueOf((int) d) : String.valueOf(d); }

    private static Component line(String text, NamedTextColor c) { return Component.text(text, c).decoration(TextDecoration.ITALIC, false); }

    static Component rainbowName(String text) {
        TextComponent.Builder b = Component.text();
        int n = text.length();
        for (int i = 0; i < n; i++) {
            float t = n <= 1 ? 0 : i / (float) (n - 1);
            int c = java.awt.Color.HSBtoRGB(t * 0.83f, 0.55f, 1f) & 0xFFFFFF;
            b.append(Component.text(text.charAt(i), TextColor.color(c)).decoration(TextDecoration.ITALIC, false));
        }
        return b.build();
    }

    /** /blissop pris. */
    public void give(Player player) {
        for (ItemStack left : player.getInventory().addItem(createEdge()).values()) player.getWorld().dropItemNaturally(player.getLocation(), left);
        player.sendMessage(Component.text("Prismatic Edge granted.", NamedTextColor.LIGHT_PURPLE));
    }

    // ------------------------------------------------------------------ restyled when it's seen

    /** Every Edge the player carries, up to date (Edges from before restyle themselves here). */
    void scan(Player p) { refresh(p); }

    private void scanSoon(Player p) { Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline()) scan(p); }); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        mana.put(e.getPlayer().getUniqueId(), max()); // full on join
        scanSoon(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onHeld(PlayerItemHeldEvent e) {
        ItemStack it = e.getPlayer().getInventory().getItem(e.getNewSlot());
        if (isEdge(it)) scanSoon(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) { if (e.getPlayer() instanceof Player p) scanSoon(p); }

    /** Picked up: announced to everyone. Mobs never take it. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!isEdge(e.getItem().getItemStack())) return;
        if (!(e.getEntity() instanceof Player p)) { e.setCancelled(true); return; }
        Bukkit.broadcast(Component.text(plugin.shownName(p) + " now holds the ", NamedTextColor.GRAY).append(rainbowName("Prismatic Edge")));
        scanSoon(p);
    }

    // ------------------------------------------------------------------ never in a container

    private static boolean isBundle(ItemStack it) { return it != null && it.getItemMeta() instanceof org.bukkit.inventory.meta.BundleMeta; }

    /** Not into any container, workstation or bundle, however it's moved (a click, a number key, shift, the offhand key). */
    @EventHandler(priority = EventPriority.LOW)
    public void onStore(InventoryClickEvent e) {
        if (e.getClickedInventory() == null || !(e.getWhoClicked() instanceof Player p)) return;
        Inventory topInv = e.getView().getTopInventory();
        if (GemListener.pluginMenu(topInv)) return;
        ItemStack cur = e.getCurrentItem(), cursor = e.getCursor();
        boolean bundle = isBundle(cursor) && isEdge(cur) || isBundle(cur) && isEdge(cursor);
        InventoryType top = topInv.getType();
        boolean guarded = top != InventoryType.CRAFTING && top != InventoryType.PLAYER && top != InventoryType.CREATIVE
                && top != InventoryType.ENCHANTING && top != InventoryType.ANVIL; // it may be enchanted (it never shimmers for that)
        boolean into = false;
        if (guarded && e.getClickedInventory().equals(topInv)) {
            into = isEdge(cur) || isEdge(cursor)
                    || e.getHotbarButton() >= 0 && isEdge(p.getInventory().getItem(e.getHotbarButton()))
                    || e.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND && isEdge(p.getInventory().getItemInOffHand());
        } else if (guarded && e.isShiftClick()) {
            into = isEdge(cur);
        } else if (top == InventoryType.CRAFTING && e.getClickedInventory().equals(topInv)) {
            into = isEdge(cursor) || isEdge(cur); // the 2x2 crafting grid
        }
        if (!into && !bundle) return;
        e.setCancelled(true);
        p.sendActionBar(Component.text("The Prismatic Edge stays in your inventory", NamedTextColor.RED));
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onStoreDrag(InventoryDragEvent e) {
        if (!isEdge(e.getOldCursor())) return;
        Inventory topInv = e.getView().getTopInventory();
        InventoryType t = topInv.getType();
        if (GemListener.pluginMenu(topInv) || t == InventoryType.PLAYER || t == InventoryType.CREATIVE || t == InventoryType.ENCHANTING || t == InventoryType.ANVIL) return;
        for (int raw : e.getRawSlots()) if (raw < topInv.getSize()) { e.setCancelled(true); return; }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onToEntity(PlayerInteractEntityEvent e) {
        if (!(e.getRightClicked() instanceof org.bukkit.entity.ItemFrame || e.getRightClicked() instanceof org.bukkit.entity.Allay)) return;
        ItemStack hand = e.getHand() == org.bukkit.inventory.EquipmentSlot.OFF_HAND ? e.getPlayer().getInventory().getItemInOffHand() : e.getPlayer().getInventory().getItemInMainHand();
        if (isEdge(hand)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onToStand(org.bukkit.event.player.PlayerArmorStandManipulateEvent e) { if (isEdge(e.getPlayerItem())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.LOW)
    public void onToBlock(PlayerInteractEvent e) {
        if (e.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null
                && GemListener.handInBlock(e.getClickedBlock().getType()) && isEdge(e.getItem())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onHopper(InventoryPickupItemEvent e) { if (isEdge(e.getItem().getItemStack())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.LOW)
    public void onHopperMove(InventoryMoveItemEvent e) { if (isEdge(e.getItem())) e.setCancelled(true); }

    // ------------------------------------------------------------------ on the ground: no lava, fire, cactus, explosions, despawn or void

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(ItemSpawnEvent e) {
        ItemStack it = e.getEntity().getItemStack();
        if (!isEdge(it)) return;
        Item item = e.getEntity();
        item.setUnlimitedLifetime(true);
        item.setInvulnerable(true);
        style(it);
        item.setItemStack(it);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDespawn(ItemDespawnEvent e) { if (isEdge(e.getEntity().getItemStack())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onItemHurt(EntityDamageEvent e) { if (e.getEntity() instanceof Item it && isEdge(it.getItemStack())) e.setCancelled(true); }

    /** Fallen out of the world: back at that world's spawn. */
    @EventHandler
    public void onVoid(EntityRemoveEvent e) {
        if (!(e.getEntity() instanceof Item it) || !isEdge(it.getItemStack()) || e.getCause() != EntityRemoveEvent.Cause.OUT_OF_WORLD) return;
        ItemStack copy = it.getItemStack().clone();
        World w = it.getWorld();
        if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, () -> w.dropItem(w.getSpawnLocation(), copy));
    }

    // ------------------------------------------------------------------ death: it drops like any item

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        for (ItemStack it : e.getDrops()) style(it); // dropped: no READY shimmer (that's the holder's mana)
        drill.end(p, false);
        moves.forget(p.getUniqueId());
        readyNow.remove(p.getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        if (barShown.remove(id)) e.getPlayer().sendExperienceChange(e.getPlayer().getExp(), e.getPlayer().getLevel());
        mana.remove(id);
        fxTick.remove(id);
        readyNow.remove(id);
        drill.end(e.getPlayer(), false);
        moves.forget(id);
        slash.forget(id);
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        drill.end(e.getPlayer(), false);
        moves.forget(e.getPlayer().getUniqueId());
    }

    // ------------------------------------------------------------------ mana and the XP bar

    double max() { return Math.max(1, cfg("mana.max", 100)); }

    double mana(Player p) { return mana.getOrDefault(p.getUniqueId(), max()); }

    /** Pays {@code cost} if there's enough; otherwise the soft "not ready" tick and false. */
    boolean spend(Player p, double cost) {
        double m = mana(p);
        if (!EdgeMath.canPay(m, cost)) { GemSounds.playTo(plugin, "prismatic-edge.no-mana", p); return false; }
        mana.put(p.getUniqueId(), EdgeMath.pay(m, cost));
        refresh(p); // below full: the shimmer goes off at once
        return true;
    }

    void refund(Player p, double amount) { mana.put(p.getUniqueId(), EdgeMath.refund(mana(p), amount, max())); refresh(p); }

    void empty(Player p) { mana.put(p.getUniqueId(), 0.0); refresh(p); }

    boolean full(Player p) { return mana(p) >= max() - 1e-9; }

    private void tick() {
        tick++;
        double perTick = cfg("mana.regen-per-second", 10) / 20.0, max = max();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            Double m = mana.get(id);
            if (m != null && m < max) {
                mana.put(id, Math.min(max, m + perTick));
                if (m + perTick >= max) refresh(p); // full: READY the moment it is (if the drill is off cooldown)
            }
            if (tick % 20 == 0) refresh(p); // the countdown, and the cooldown running out
            boolean holding = holds(p) && p.getGameMode() != GameMode.SPECTATOR;
            if (holding) {
                // The bar's fill is the mana; the level number stays your real one (a display only, sent to you alone).
                if (tick % 2 == 0 || !barShown.contains(id)) p.sendExperienceChange(EdgeMath.barFill(mana(p), max), p.getLevel());
                barShown.add(id);
                if (tick % 2 == 0 && cfgB("reach.indicator", true)) indicator(p);
            } else if (barShown.remove(id)) {
                p.sendExperienceChange(p.getExp(), p.getLevel()); // the real bar back
            }
            if (p.isOnGround()) moves.landed(p);
        }
    }

    // ------------------------------------------------------------------ the reach indicator (you alone)

    private static Particle.DustOptions dust(int rgb, float size) { return new Particle.DustOptions(Color.fromRGB(rgb), size); }

    /** A thin white-and-rainbow arc at your full reach, chest high, and a dot where your look meets your reach (or what it hits first). */
    private void indicator(Player p) {
        AttributeInstance a = p.getAttribute(Attribute.ENTITY_INTERACTION_RANGE);
        double reach = a == null ? 3 + cfg("reach.bonus", 1.5) : a.getValue();
        Location eye = p.getEyeLocation();
        double chest = eye.getY() - 0.5;
        int scroll = (int) (tick / 4);
        double[][] arc = EdgeMath.flatArc(eye.getX(), eye.getZ(), eye.getYaw(), reach, 90, 24);
        for (int i = 0; i < arc.length; i++) {
            Location at = new Location(p.getWorld(), arc[i][0], chest, arc[i][1]);
            p.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust(0xFFFFFF, 0.45f));
            p.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust(EdgeMath.rainbow(i / 4 + scroll), 0.35f));
        }
        Vector dir = eye.getDirection();
        RayTraceResult hit = p.getWorld().rayTrace(eye, dir, reach, org.bukkit.FluidCollisionMode.NEVER, true, 0.1, e -> e != p && e instanceof LivingEntity);
        Location dot = hit != null && hit.getHitPosition() != null
                ? hit.getHitPosition().toLocation(p.getWorld()).subtract(dir.clone().multiply(0.05)) // on the surface, never through it
                : eye.clone().add(dir.clone().multiply(reach));
        p.spawnParticle(Particle.DUST, dot, 1, 0, 0, 0, 0, dust(0xFFFFFF, 0.8f));
        p.spawnParticle(Particle.DUST, dot, 1, 0, 0, 0, 0, dust(EdgeMath.rainbow(scroll), 0.6f));
    }

    // ------------------------------------------------------------------ every hit: the sweep and the arc

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity victim) || !holds(p)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK && e.getCause() != EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK) return;
        if (plugin.listener() != null && plugin.listener().abilityHitting()) return; // the slash or drill's own hits count themselves
        if (fxTick.getOrDefault(p.getUniqueId(), -1L) != tick) {
            fxTick.put(p.getUniqueId(), tick);
            GemSounds.playScaled(plugin, "prismatic-edge.hit", p.getLocation(), null, 1.0, 1.0 + (Math.random() - 0.5) * 0.12);
            swingArc(p);
        }
    }

    /** A flat grey arc around you at chest height, from your right to your left like the blade's path, white sparks along it. */
    private void swingArc(Player p) {
        Location base = p.getLocation();
        double y = base.getY() + 1.2;
        double[][] arc = EdgeMath.flatArc(base.getX(), base.getZ(), base.getYaw(), 1.6, 140, 16);
        for (int i = 0; i < arc.length; i++) {
            Location at = new Location(p.getWorld(), arc[i][0], y, arc[i][1]);
            p.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust(0x9A9CA6, 1.0f));
            if (i % 2 == 0) p.getWorld().spawnParticle(Particle.WAX_OFF, at, 1, 0, 0, 0, 0);
        }
    }

    // ------------------------------------------------------------------ the end

    void shutdown() {
        if (task != null) task.cancel();
        task = null;
        drill.shutdown();
        moves.shutdown();
        for (Player p : Bukkit.getOnlinePlayers()) if (barShown.remove(p.getUniqueId())) p.sendExperienceChange(p.getExp(), p.getLevel());
    }

    /** Entities near a point (for the slash and drill). */
    static List<LivingEntity> livingNear(Location at, double r) {
        List<LivingEntity> out = new ArrayList<>();
        for (Entity e : at.getWorld().getNearbyEntities(at, r, r, r)) if (e instanceof LivingEntity le && !(e instanceof org.bukkit.entity.ArmorStand)) out.add(le);
        return out;
    }
}
