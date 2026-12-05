package dev.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Supply drops (supply-drops: in config.yml; the loot and the crates out right now in supplydrops.yml). A crate
 * parachutes down somewhere round the world's centre, announced to everyone with rough coordinates. It lands with a
 * thud, a beam of its tier's colour stands over it, and after a short countdown anyone can right-click it: a shared
 * chest of gear rolled from its tier's pool. Emptied, it falls apart; untouched, it's gone after despawn-minutes.
 *
 * Admins edit each tier's pool in game (/bliss supplydrop edit <tier>): put in exactly the items you want, enchanted,
 * named, any amount; close to save. Every item is one entry; put one in twice and it comes up twice as often.
 */
final class SupplyDrops implements Listener {
    private static final int SIZE = 27;
    private static final Set<InventoryAction> TAKING = EnumSet.of(InventoryAction.PICKUP_ALL, InventoryAction.PICKUP_HALF,
            InventoryAction.PICKUP_ONE, InventoryAction.PICKUP_SOME, InventoryAction.MOVE_TO_OTHER_INVENTORY,
            InventoryAction.DROP_ALL_SLOT, InventoryAction.DROP_ONE_SLOT, InventoryAction.COLLECT_TO_CURSOR,
            InventoryAction.NOTHING, InventoryAction.CLONE_STACK);

    private final SoulboundGemsPlugin plugin;
    private final NamespacedKey key;
    private final File file;
    private final Random rnd = new Random();
    private final Map<String, List<ItemStack>> loot = new LinkedHashMap<>();
    private final Map<UUID, Drop> drops = new LinkedHashMap<>();
    private BukkitTask task;
    private long ticks, nextAuto;
    private boolean dirty;

    /** One crate: falling (landedAt 0), then on the ground. Its entities are only there while its chunk is loaded. */
    static final class Drop {
        final UUID id;
        final String tier, world;
        final int x, z;
        int ground; // the block the crate stands in
        double top, y;
        long fallTicks, landedAt, unlockAt, expireAt, emptiedAt;
        boolean opened, emptied;
        final Crate holder = new Crate(this);
        UUID crate, chute, hit, label;

        Drop(UUID id, String tier, String world, int x, int z) { this.id = id; this.tier = tier; this.world = world; this.x = x; this.z = z; }
    }

    /** The crate's chest: one inventory everyone shares. */
    static final class Crate implements InventoryHolder {
        final Drop drop;
        Inventory inv;

        Crate(Drop drop) { this.drop = drop; }

        @Override public Inventory getInventory() { return inv; }
    }

    /** /bliss supplydrop edit: a tier's pool, saved on close. */
    static final class Editor implements InventoryHolder {
        final String tier;
        Inventory inv;

        Editor(String tier) { this.tier = tier; }

        @Override public Inventory getInventory() { return inv; }
    }

    SupplyDrops(SoulboundGemsPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "supply_drop");
        this.file = new File(plugin.getDataFolder(), "supplydrops.yml");
    }

    void start() {
        load();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 2L, 2L);
    }

    /** Plugin disable: open editors save, every crate is saved (its loot too) and its entities go. */
    void shutdown() {
        if (task != null) task.cancel();
        for (Player p : Bukkit.getOnlinePlayers()) {
            InventoryHolder h = p.getOpenInventory().getTopInventory().getHolder();
            if (h instanceof Editor ed) saveEditor(p, ed);
            if (h instanceof Editor || h instanceof Crate) p.closeInventory();
        }
        save();
        for (Drop d : drops.values()) despawn(d);
    }

    // ------------------------------------------------------------------ config

    private ConfigurationSection cfg() {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("supply-drops");
        return c != null ? c : plugin.getConfig().createSection("supply-drops");
    }

    List<String> tiers() {
        ConfigurationSection t = cfg().getConfigurationSection("tiers");
        return t == null ? List.of() : new ArrayList<>(t.getKeys(false));
    }

    private String tierString(String tier, String path, String def) { return cfg().getString("tiers." + tier + "." + path, def); }

    private double tierNumber(String tier, String path, double def) { return cfg().getDouble("tiers." + tier + "." + path, def); }

    /** The tier's name with its colour codes, e.g. "&6&lLegendary Supply Drop". */
    private String tierName(String tier) { return FluxMath.colour(tierString(tier, "name", "&f" + tier + " Supply Drop")); }

    private Color tierColour(String tier) {
        TextColor c = TextColor.fromHexString(tierString(tier, "colour", "#C8A060"));
        return Color.fromRGB(c == null ? 0xC8A060 : c.value());
    }

    private static Component legacy(String s) { return LegacyComponentSerializer.legacySection().deserialize(s); }

    private String message(String key, String def, String... pairs) {
        String s = cfg().getString("messages." + key, def);
        for (int i = 0; i + 1 < pairs.length; i += 2) s = s.replace("{" + pairs[i] + "}", pairs[i + 1]);
        return FluxMath.colour(s);
    }

    // ------------------------------------------------------------------ calling one in

    /**
     * Sends a crate: {@code tier} null or "random" picks one by weight; {@code at} null picks a spot between min- and
     * max-distance from the centre (not in water or lava, not on protected land, inside the border). Null when it went,
     * else why not.
     */
    String call(String tier, Location at) {
        if (tier == null || tier.equalsIgnoreCase("random")) {
            Map<String, Double> w = new LinkedHashMap<>();
            for (String t : tiers()) w.put(t, tierNumber(t, "weight", 1));
            tier = SupplyMath.pickTier(w, rnd);
            if (tier == null) return "No tier has a weight above 0 (supply-drops.tiers).";
        } else if (!tiers().contains(tier.toLowerCase())) {
            return "No tier called '" + tier + "'. Tiers: " + String.join(", ", tiers());
        }
        tier = tier.toLowerCase();
        World w;
        int x, z;
        if (at != null) {
            w = at.getWorld();
            x = at.getBlockX();
            z = at.getBlockZ();
        } else {
            String name = cfg().getString("world", "");
            w = name.isEmpty() ? Bukkit.getWorlds().get(0) : Bukkit.getWorld(name);
            if (w == null) return "supply-drops.world '" + name + "' isn't loaded.";
            int[] spot = findSpot(w);
            if (spot == null) return "Couldn't find dry, unprotected ground there after 24 tries.";
            x = spot[0];
            z = spot[1];
        }
        int ground = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
        Drop d = new Drop(UUID.randomUUID(), tier, w.getName(), x, z);
        d.ground = ground;
        d.top = d.y = ground + Math.max(10, cfg().getDouble("fall-height", 80));
        drops.put(d.id, d);
        dirty = true;
        int step = cfg().getInt("announce-rounding", 25);
        String msg = message("incoming", "&6📦 {tier} &eis falling near &f{x}, {z}&e!", "tier", tierName(tier),
                "x", String.valueOf(SupplyMath.rounded(x, step)), "z", String.valueOf(SupplyMath.rounded(z, step)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.sendMessage(msg + (p.getWorld().equals(w) ? "" : FluxMath.colour(" &7(" + w.getName() + ")")));
            GemSounds.playTo(plugin, "supply.incoming", p);
        }
        return null;
    }

    private int[] findSpot(World w) {
        String centre = cfg().getString("centre", "spawn");
        double cx = w.getSpawnLocation().getX(), cz = w.getSpawnLocation().getZ();
        if (!centre.equalsIgnoreCase("spawn")) {
            String[] parts = centre.split(",");
            try { cx = Double.parseDouble(parts[0].trim()); cz = Double.parseDouble(parts[1].trim()); } catch (RuntimeException ignored) {}
        }
        double min = cfg().getDouble("min-distance", 150), max = cfg().getDouble("max-distance", 1000);
        for (int i = 0; i < 24; i++) {
            int[] s = SupplyMath.spot(cx, cz, min, max, rnd);
            if (!w.getWorldBorder().isInside(new Location(w, s[0] + 0.5, 64, s[1] + 0.5))) continue;
            Block top = w.getHighestBlockAt(s[0], s[1], HeightMap.MOTION_BLOCKING_NO_LEAVES);
            if (top.isLiquid() || top.getType() == Material.AIR) continue;
            if (plugin.land() != null && plugin.land().protectedSpot(top)) continue;
            return s;
        }
        return null;
    }

    // ------------------------------------------------------------------ every 2 ticks

    private void tick() {
        ticks += 2;
        long now = System.currentTimeMillis();
        auto(now);
        double speed = cfg().getDouble("fall-speed", 6);
        for (Iterator<Drop> it = drops.values().iterator(); it.hasNext(); ) {
            Drop d = it.next();
            World w = Bukkit.getWorld(d.world);
            if (w == null) continue;
            boolean loaded = w.isChunkLoaded(d.x >> 4, d.z >> 4);
            if (d.landedAt == 0) {
                d.fallTicks += 2;
                d.y = SupplyMath.height(d.top, d.ground, speed, d.fallTicks);
                if (d.y <= d.ground) { land(d, w, loaded, now); continue; }
                if (loaded) { ensure(d, w); move(d); trail(d, w); }
                continue;
            }
            if (now >= d.expireAt || (d.emptied && now >= d.emptiedAt + 3000)) {
                if (loaded) poof(d, w);
                close(d);
                despawn(d);
                it.remove();
                dirty = true;
                continue;
            }
            if (loaded) { ensure(d, w); landed(d, w, now); }
        }
        if (dirty && ticks % 200 == 0) save();
    }

    /** supply-drops.auto: one every every-minutes (give or take jitter-minutes) with min-players online. */
    private void auto(long now) {
        if (!cfg().getBoolean("auto.enabled", true)) return;
        if (nextAuto == 0) { nextAuto = scheduleNext(now); return; }
        if (now < nextAuto) return;
        nextAuto = scheduleNext(now);
        dirty = true;
        if (Bukkit.getOnlinePlayers().size() < cfg().getInt("auto.min-players", 2)) return;
        if (drops.size() >= cfg().getInt("auto.max-out", 2)) return;
        String why = call(null, null);
        if (why != null) plugin.getLogger().info("Supply drop skipped: " + why);
    }

    private long scheduleNext(long now) {
        return SupplyMath.nextAuto(now, cfg().getDouble("auto.every-minutes", 45), cfg().getDouble("auto.jitter-minutes", 10), rnd);
    }

    long minutesToNext() { return nextAuto == 0 ? -1 : Math.max(0, (nextAuto - System.currentTimeMillis()) / 60_000L); }

    private void land(Drop d, World w, boolean loaded, long now) {
        d.y = d.ground;
        d.landedAt = now;
        d.unlockAt = now + (long) (cfg().getDouble("unlock-seconds", 20) * 1000);
        d.expireAt = now + (long) (cfg().getDouble("despawn-minutes", 15) * 60_000);
        if (d.holder.inv == null) fill(d);
        dirty = true;
        remove(d.chute);
        d.chute = null;
        if (!loaded) return;
        Location c = new Location(w, d.x + 0.5, d.ground, d.z + 0.5);
        ensure(d, w);
        move(d);
        Block under = c.clone().subtract(0, 0.5, 0).getBlock();
        w.spawnParticle(Particle.EXPLOSION, c, 2, 0.4, 0.2, 0.4, 0);
        w.spawnParticle(Particle.CLOUD, c.clone().add(0, 1.2, 0), 30, 0.8, 0.4, 0.8, 0.05); // the chute folding up
        if (under.getType().isSolid()) w.spawnParticle(Particle.BLOCK, c, 40, 0.8, 0.1, 0.8, 0, under.getBlockData());
        GemSounds.play(plugin, "supply.land", c);
    }

    /** Rolls the crate's chest from its tier's pool. */
    private void fill(Drop d) {
        List<ItemStack> pool = loot.getOrDefault(d.tier, List.of());
        int n = SupplyMath.rolls((int) tierNumber(d.tier, "items-min", 3), (int) tierNumber(d.tier, "items-max", 6), pool.size(), SIZE, rnd);
        Inventory inv = Bukkit.createInventory(d.holder, SIZE, legacy(tierName(d.tier)));
        List<Integer> picks = SupplyMath.pick(pool.size(), n, rnd), slots = SupplyMath.slots(SIZE, n, rnd);
        for (int i = 0; i < picks.size(); i++) inv.setItem(slots.get(i), pool.get(picks.get(i)).clone());
        d.holder.inv = inv;
    }

    // ------------------------------------------------------------------ the look

    private static boolean up(UUID id) {
        Entity en = id == null ? null : Bukkit.getEntity(id);
        return en != null && en.isValid();
    }

    private static void remove(UUID id) {
        Entity en = id == null ? null : Bukkit.getEntity(id);
        if (en != null) en.remove();
    }

    private void despawn(Drop d) {
        for (UUID id : new UUID[] {d.crate, d.chute, d.hit, d.label}) remove(id);
        d.crate = d.chute = d.hit = d.label = null;
    }

    private void close(Drop d) {
        if (d.holder.inv == null) return;
        for (HumanEntity v : new ArrayList<>(d.holder.inv.getViewers())) v.closeInventory();
    }

    private ItemStack model(String name) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("blissgems", name));
        it.setItemMeta(m);
        return it;
    }

    private String crateModel(Drop d) {
        String base = tierString(d.tier, "model", "supply/crate_" + d.tier);
        return d.opened ? base + "_open" : base;
    }

    private void tag(Entity en, Drop d) {
        en.setPersistent(false); // never saved with the chunk: rebuilt from supplydrops.yml, never doubled
        en.getPersistentDataContainer().set(key, PersistentDataType.STRING, d.id.toString());
    }

    private Location crateAt(World w, Drop d) { return new Location(w, d.x + 0.5, d.y + 0.5, d.z + 0.5); }

    /** Whatever is missing (a chunk unloaded and came back, a restart): the crate, its chute or its click box and label. */
    private void ensure(Drop d, World w) {
        Location c = crateAt(w, d);
        if (!up(d.crate)) d.crate = w.spawn(c, ItemDisplay.class, it -> {
            tag(it, d);
            it.setItemStack(model(crateModel(d)));
            it.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            it.setTeleportDuration(2);
            it.setViewRange(4f);
            if (cfg().getBoolean("glow", true)) { it.setGlowing(true); it.setGlowColorOverride(tierColour(d.tier)); }
            if (tierString(d.tier, "fullbright", "false").equalsIgnoreCase("true")) it.setBrightness(new Display.Brightness(15, 15));
        }).getUniqueId();
        if (d.landedAt == 0) {
            if (!up(d.chute)) d.chute = w.spawn(c.clone().add(0, 2.4, 0), ItemDisplay.class, it -> {
                tag(it, d);
                it.setItemStack(model(cfg().getString("parachute-model", "supply/parachute")));
                it.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                it.setTeleportDuration(2);
                it.setViewRange(4f);
                it.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(3f, 3f, 3f), new Quaternionf()));
            }).getUniqueId();
            return;
        }
        if (!up(d.hit)) d.hit = w.spawn(new Location(w, d.x + 0.5, d.ground, d.z + 0.5), Interaction.class, it -> {
            tag(it, d);
            it.setInteractionWidth(1.1f);
            it.setInteractionHeight(1.1f);
            it.setResponsive(true);
        }).getUniqueId();
        if (!up(d.label)) d.label = w.spawn(new Location(w, d.x + 0.5, d.ground + 1.55, d.z + 0.5), TextDisplay.class, it -> {
            tag(it, d);
            it.setBillboard(Display.Billboard.CENTER);
            it.setShadowed(true);
            it.setBackgroundColor(Color.fromARGB(90, 0, 0, 0));
            it.setViewRange(0.5f);
        }).getUniqueId();
    }

    /** Falling: the crate and chute come down together, the chute swaying. */
    private void move(Drop d) {
        World w = Bukkit.getWorld(d.world);
        if (w == null) return;
        Location c = crateAt(w, d);
        if (Bukkit.getEntity(d.crate) instanceof ItemDisplay crate) crate.teleport(c);
        if (d.chute != null && Bukkit.getEntity(d.chute) instanceof ItemDisplay chute) {
            chute.teleport(c.clone().add(0, 2.4, 0));
            float sway = (float) (0.12 * Math.sin(ticks / 9.0));
            chute.setInterpolationDelay(0);
            chute.setInterpolationDuration(2);
            chute.setTransformation(new Transformation(new Vector3f(), new Quaternionf().rotateZ(sway).rotateX(sway * 0.6f),
                    new Vector3f(3f, 3f, 3f), new Quaternionf()));
        }
    }

    /** Falling: smoke and a flare of its tier's colour behind it. */
    private void trail(Drop d, World w) {
        Location c = crateAt(w, d);
        w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, c.clone().add(0, -0.4, 0), 1, 0.1, 0, 0.1, 0.01, null, true);
        w.spawnParticle(Particle.DUST, c.clone().add(0, -0.6, 0), 3, 0.15, 0.1, 0.15, 0, new Particle.DustOptions(tierColour(d.tier), 1.4f), true);
        if (ticks % 10 == 0) w.spawnParticle(Particle.FIREWORK, c.clone().add(0, -0.6, 0), 2, 0.1, 0.1, 0.1, 0.02, null, true);
    }

    /** On the ground: the label (countdown, then "open"), and a beam of its colour until it's emptied. */
    private void landed(Drop d, World w, long now) {
        if (ticks % 10 == 0 && Bukkit.getEntity(d.label) instanceof TextDisplay t) {
            String text = now < d.unlockAt
                    ? message("label-locked", "&c🔒 &7Unlocks in &f{time}", "time", SupplyMath.clock(d.unlockAt - now))
                    : d.opened ? message("label-open", "&7Opened")
                    : message("label-ready", "&a📦 &fRight-click to open");
            t.text(legacy(tierName(d.tier) + "\n" + text));
        }
        if (d.emptied || ticks % 4 != 0) return;
        Particle.DustOptions beam = new Particle.DustOptions(tierColour(d.tier), 2.0f);
        double height = cfg().getDouble("beam-height", 40);
        for (double h = 1.5; h < height; h += 2.5)
            w.spawnParticle(Particle.DUST, d.x + 0.5, d.ground + h, d.z + 0.5, 1, 0.05, 0.6, 0.05, 0, beam, true);
        if (tierString(d.tier, "fullbright", "false").equalsIgnoreCase("true"))
            w.spawnParticle(Particle.END_ROD, d.x + 0.5, d.ground + 1.1, d.z + 0.5, 1, 0.35, 0.2, 0.35, 0.01);
    }

    private void poof(Drop d, World w) {
        Location c = new Location(w, d.x + 0.5, d.ground + 0.5, d.z + 0.5);
        w.spawnParticle(Particle.CLOUD, c, 20, 0.4, 0.4, 0.4, 0.03);
        w.spawnParticle(Particle.BLOCK, c, 30, 0.4, 0.4, 0.4, 0, Material.BARREL.createBlockData());
        GemSounds.play(plugin, "supply.break", c);
    }

    // ------------------------------------------------------------------ opening

    private Drop dropOf(Entity en) {
        String id = en.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null) return null;
        try { return drops.get(UUID.fromString(id)); } catch (IllegalArgumentException ex) { return null; }
    }

    /** Right-clicking the crate: the countdown, or its chest. The first to open it is named to everyone nearby. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onOpen(PlayerInteractEntityEvent e) {
        if (!e.getRightClicked().getPersistentDataContainer().has(key, PersistentDataType.STRING)) return;
        e.setCancelled(true);
        if (e instanceof PlayerInteractAtEntityEvent || e.getHand() != EquipmentSlot.HAND) return; // one open per click
        Drop d = dropOf(e.getRightClicked());
        Player p = e.getPlayer();
        if (d == null || d.landedAt == 0 || d.emptied) return;
        long now = System.currentTimeMillis();
        if (now < d.unlockAt) {
            p.sendActionBar(legacy(message("locked", "&c🔒 &7It unlocks in &f{time}", "time", SupplyMath.clock(d.unlockAt - now))));
            GemSounds.playTo(plugin, "supply.locked", p);
            return;
        }
        if (d.holder.inv == null) fill(d);
        if (!d.opened) {
            d.opened = true;
            dirty = true;
            if (Bukkit.getEntity(d.crate) instanceof ItemDisplay crate) crate.setItemStack(model(crateModel(d)));
            String msg = message("opened", "&6📦 &f{player} &ecracked open the {tier}&e!", "player", p.getName(), "tier", tierName(d.tier));
            double r = cfg().getDouble("opened-radius", 150);
            for (Player o : p.getWorld().getPlayers()) if (o.getLocation().distanceSquared(p.getLocation()) <= r * r) o.sendMessage(msg);
            Location c = new Location(p.getWorld(), d.x + 0.5, d.ground + 1, d.z + 0.5);
            p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, c, 40, 0.3, 0.3, 0.3, 0.4);
            GemSounds.play(plugin, "supply.open", c);
        }
        p.openInventory(d.holder.inv);
    }

    /** The crate's chest only gives: nothing goes in (no shift-click, no placing, no swapping a hotbar item in). */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCrateClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Crate)) return;
        Inventory top = e.getView().getTopInventory();
        boolean inTop = e.getClickedInventory() == top;
        if (!inTop) {
            if (e.getAction() == InventoryAction.MOVE_TO_OTHER_INVENTORY) e.setCancelled(true);
            return;
        }
        InventoryAction a = e.getAction();
        if (a == InventoryAction.HOTBAR_SWAP || a == InventoryAction.HOTBAR_MOVE_AND_READD) {
            ItemStack there = e.getHotbarButton() >= 0 ? e.getWhoClicked().getInventory().getItem(e.getHotbarButton()) : null;
            if (there != null && !there.getType().isAir()) e.setCancelled(true);
            return;
        }
        if (!TAKING.contains(a)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCrateDrag(InventoryDragEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Crate)) return;
        int size = e.getView().getTopInventory().getSize();
        for (int slot : e.getRawSlots()) if (slot < size) { e.setCancelled(true); return; }
    }

    /** Closing an emptied crate: it falls apart a moment later. Closing an editor: its pool is saved. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) {
        InventoryHolder h = e.getInventory().getHolder();
        if (h instanceof Editor ed && e.getPlayer() instanceof Player p) { saveEditor(p, ed); return; }
        if (!(h instanceof Crate c)) return;
        dirty = true;
        if (c.drop.emptied || !c.inv.isEmpty()) return;
        c.drop.emptied = true;
        c.drop.emptiedAt = System.currentTimeMillis();
    }

    // ------------------------------------------------------------------ admin

    /** /bliss supplydrop edit <tier>: the pool in a double chest. */
    String openEditor(Player p, String tier) {
        tier = tier.toLowerCase();
        if (!tiers().contains(tier)) return "No tier called '" + tier + "'. Tiers: " + String.join(", ", tiers());
        Editor ed = new Editor(tier);
        Inventory inv = Bukkit.createInventory(ed, 54, legacy(FluxMath.colour("&8Supply loot: ") + tierName(tier)));
        List<ItemStack> pool = loot.getOrDefault(tier, List.of());
        for (int i = 0; i < pool.size() && i < 54; i++) inv.setItem(i, pool.get(i).clone());
        ed.inv = inv;
        p.openInventory(inv);
        p.sendMessage(Component.text("Put in the gear this tier can drop (an item twice: twice as likely), then close to save.", NamedTextColor.GRAY));
        return null;
    }

    private void saveEditor(Player p, Editor ed) {
        List<ItemStack> pool = new ArrayList<>();
        for (ItemStack it : ed.inv.getContents()) if (it != null && !it.getType().isAir()) pool.add(it.clone());
        loot.put(ed.tier, pool);
        save();
        p.sendMessage(Component.text("Saved " + pool.size() + " item" + (pool.size() == 1 ? "" : "s") + " for ", NamedTextColor.GREEN)
                .append(legacy(tierName(ed.tier))).append(Component.text(".", NamedTextColor.GREEN)));
    }

    /** /bliss supplydrop list: each crate out now. */
    List<String> describe() {
        List<String> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Drop d : drops.values()) {
            String state = d.landedAt == 0 ? "falling (" + (int) (d.y - d.ground) + " blocks up)"
                    : d.emptied ? "emptied" : now < d.unlockAt ? "locked " + SupplyMath.clock(d.unlockAt - now)
                    : (d.opened ? "open, " : "ready, ") + "gone in " + SupplyMath.clock(d.expireAt - now);
            out.add(tierName(d.tier) + FluxMath.colour(" &7at &f" + d.x + ", " + d.ground + ", " + d.z + " &7(" + d.world + "): " + state));
        }
        return out;
    }

    /** /bliss supplydrop clear: every crate gone, loot and all. */
    int clear() {
        int n = drops.size();
        for (Drop d : drops.values()) { close(d); despawn(d); }
        drops.clear();
        save();
        return n;
    }

    // ------------------------------------------------------------------ saving

    private void save() {
        dirty = false;
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<String, List<ItemStack>> e : loot.entrySet()) y.set("loot." + e.getKey(), e.getValue());
        for (Drop d : drops.values()) {
            String b = "active." + d.id + ".";
            y.set(b + "tier", d.tier);
            y.set(b + "world", d.world);
            y.set(b + "x", d.x);
            y.set(b + "z", d.z);
            y.set(b + "ground", d.ground);
            y.set(b + "landed-at", d.landedAt);
            y.set(b + "unlock-at", d.unlockAt);
            y.set(b + "expire-at", d.expireAt);
            y.set(b + "opened", d.opened);
            if (d.holder.inv != null) for (int i = 0; i < SIZE; i++) {
                ItemStack it = d.holder.inv.getItem(i);
                if (it != null && !it.getType().isAir()) y.set(b + "items." + i, it);
            }
        }
        y.set("next-auto", nextAuto);
        try { y.save(file); } catch (IOException ex) { plugin.getLogger().warning("Couldn't save supplydrops.yml: " + ex.getMessage()); }
    }

    /** The pools (a tier with none yet gets the starter gear) and the crates that were out at the last stop. */
    private void load() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String t : tiers()) {
            List<?> raw = y.getList("loot." + t);
            List<ItemStack> pool = new ArrayList<>();
            if (raw != null) for (Object o : raw) if (o instanceof ItemStack it) pool.add(it);
            loot.put(t, raw == null ? starter(t) : pool);
        }
        ConfigurationSection act = y.getConfigurationSection("active");
        if (act != null) for (String id : act.getKeys(false)) {
            ConfigurationSection s = act.getConfigurationSection(id);
            if (s == null || !tiers().contains(s.getString("tier", ""))) continue;
            Drop d;
            try { d = new Drop(UUID.fromString(id), s.getString("tier"), s.getString("world", "world"), s.getInt("x"), s.getInt("z")); }
            catch (IllegalArgumentException ex) { continue; }
            d.ground = s.getInt("ground");
            d.landedAt = s.getLong("landed-at");
            d.unlockAt = s.getLong("unlock-at");
            d.expireAt = s.getLong("expire-at");
            d.opened = s.getBoolean("opened");
            d.top = d.y = d.ground; // one still falling at the stop lands straight away
            if (d.landedAt != 0) {
                Inventory inv = Bukkit.createInventory(d.holder, SIZE, legacy(tierName(d.tier)));
                ConfigurationSection items = s.getConfigurationSection("items");
                if (items != null) for (String slot : items.getKeys(false)) {
                    ItemStack it = items.getItemStack(slot);
                    try { if (it != null) inv.setItem(Integer.parseInt(slot), it); } catch (RuntimeException ignored) {}
                }
                d.holder.inv = inv;
            }
            drops.put(d.id, d);
        }
        nextAuto = y.getLong("next-auto", 0);
        if (nextAuto != 0 && nextAuto < System.currentTimeMillis()) nextAuto = scheduleNext(System.currentTimeMillis());
        if (!file.exists()) save();
    }

    // ------------------------------------------------------------------ the starter pools

    private static ItemStack item(Material m, int amount) { return new ItemStack(m, amount); }

    private static ItemStack enchanted(Material m, Object... enchants) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        for (int i = 0; i + 1 < enchants.length; i += 2) meta.addEnchant((Enchantment) enchants[i], (Integer) enchants[i + 1], true);
        it.setItemMeta(meta);
        return it;
    }

    private static ItemStack named(ItemStack it, String name, TextColor colour) {
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text(name, colour).decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.BOLD, true));
        it.setItemMeta(m);
        return it;
    }

    /** Gear for a tier nobody has edited yet: common (iron), rare (enchanted diamond), legendary (netherite). */
    private List<ItemStack> starter(String tier) {
        GemManager gems = plugin.gems();
        Enchantment prot = Enchantment.PROTECTION, sharp = Enchantment.SHARPNESS, unb = Enchantment.UNBREAKING;
        List<ItemStack> l = new ArrayList<>();
        switch (tier) {
            case "common" -> {
                l.add(item(Material.IRON_HELMET, 1)); l.add(item(Material.IRON_CHESTPLATE, 1)); l.add(item(Material.IRON_LEGGINGS, 1));
                l.add(item(Material.IRON_BOOTS, 1)); l.add(item(Material.IRON_SWORD, 1)); l.add(item(Material.IRON_AXE, 1));
                l.add(item(Material.BOW, 1)); l.add(item(Material.ARROW, 32)); l.add(item(Material.SHIELD, 1));
                l.add(item(Material.COOKED_BEEF, 16)); l.add(item(Material.GOLDEN_APPLE, 2)); l.add(item(Material.ENDER_PEARL, 4));
                l.add(item(Material.EXPERIENCE_BOTTLE, 16)); l.add(item(Material.OAK_LOG, 32));
            }
            case "rare" -> {
                l.add(enchanted(Material.DIAMOND_HELMET, prot, 2)); l.add(enchanted(Material.DIAMOND_CHESTPLATE, prot, 2));
                l.add(enchanted(Material.DIAMOND_LEGGINGS, prot, 2)); l.add(enchanted(Material.DIAMOND_BOOTS, prot, 2, Enchantment.FEATHER_FALLING, 3));
                l.add(enchanted(Material.DIAMOND_SWORD, sharp, 3)); l.add(enchanted(Material.DIAMOND_AXE, sharp, 2));
                l.add(enchanted(Material.CROSSBOW, Enchantment.QUICK_CHARGE, 2)); l.add(item(Material.GOLDEN_APPLE, 6));
                l.add(item(Material.ENDER_PEARL, 8)); l.add(item(Material.EXPERIENCE_BOTTLE, 32));
                if (gems != null) l.add(gems.createEnergyBottle());
            }
            case "legendary" -> {
                l.add(enchanted(Material.NETHERITE_HELMET, prot, 4, unb, 3)); l.add(enchanted(Material.NETHERITE_CHESTPLATE, prot, 4, unb, 3));
                l.add(enchanted(Material.NETHERITE_LEGGINGS, prot, 4, unb, 3)); l.add(enchanted(Material.NETHERITE_BOOTS, prot, 4, unb, 3));
                l.add(named(enchanted(Material.NETHERITE_SWORD, sharp, 5, unb, 3, Enchantment.LOOTING, 3), "Airdrop Cleaver", TextColor.color(0xFFB12B)));
                l.add(item(Material.ENCHANTED_GOLDEN_APPLE, 1)); l.add(item(Material.TOTEM_OF_UNDYING, 1));
                l.add(item(Material.GOLDEN_APPLE, 12)); l.add(item(Material.ENDER_PEARL, 16));
                if (gems != null) { l.add(gems.createEnergyBottle()); l.add(gems.createEnergyBottle()); l.add(gems.createRepairKit()); }
            }
            default -> { l.add(item(Material.BREAD, 16)); l.add(item(Material.IRON_INGOT, 16)); }
        }
        return l;
    }
}
