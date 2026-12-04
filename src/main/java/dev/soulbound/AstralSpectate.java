package dev.soulbound;

import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.WorldBorder;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.event.block.Action;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Astra's spectator powers, as Chapter 3 had them (astra.sk, A3 and A4). Astral Projection: spectator with no time
 * limit (astra.projection.max-seconds caps it), your body (a Mannequin with your skin and armour, or a zombie with your
 * head where there's no Mannequin) left where you stood, a world border of your own 100 wide round it, Blindness in
 * stone, dirt and grass. Right-click an entity: it glows 20 s (tagged). Spectate one: it's spooked (Darkness 10 s, its gem
 * disabled 10 s) and you're back. A left-click (or sneaking) takes you back; a hit on your body pulls you back.
 * Unbounded: spectator with your camera inside the player you hit, up to 15 s; sneaking, their being hurt or the time
 * running out brings you out on them (AstraPower haunts whoever is there). Every way out goes through end(), which puts
 * back your game mode and spot exactly once (SpectatorSessions); a restore record on disk covers logouts and crashes,
 * so nobody is left in spectator.
 */
final class AstralSpectate implements Listener {
    private final SoulboundGemsPlugin plugin;
    private final SpectatorSessions sessions = new SpectatorSessions();
    private final Map<UUID, LivingEntity> bodies = new HashMap<>();
    private final Map<UUID, UUID> hosts = new HashMap<>(); // Unbounded rider -> the player they're in
    private final Map<UUID, Location> hostLast = new HashMap<>(); // where that player was last tick
    private final Map<UUID, WorldBorder> borders = new HashMap<>(); // the personal border each projector had before (null: none)
    private long ticks;
    private final Map<UUID, Long> projectedAt = new HashMap<>(); // a swing sent with the starting click doesn't end it
    private final File file;
    private final YamlConfiguration records;
    private BukkitTask task;

    AstralSpectate(SoulboundGemsPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "astral-restore.yml");
        this.records = YamlConfiguration.loadConfiguration(file);
    }

    void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        for (Player p : Bukkit.getOnlinePlayers()) restoreRecord(p); // a reload with someone still out
    }

    /** Plugin disable or server stop: everyone back in their body, in their own game mode. */
    void shutdown() {
        for (UUID id : sessions.ids()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) end(p, SpectatorSessions.End.DISABLE);
            else forget(id);
        }
        if (task != null) task.cancel();
        task = null;
    }

    private double cfgD(String k, double def) { return plugin.getConfig().getDouble("astra." + k, def); }

    boolean projecting(Player p) { return p != null && sessions.in(p.getUniqueId(), SpectatorSessions.Kind.PROJECTION); }

    boolean unbounded(Player p) { return p != null && sessions.in(p.getUniqueId(), SpectatorSessions.Kind.UNBOUNDED); }

    boolean busy(Player p) { return p != null && sessions.any(p.getUniqueId()); }

    private static final Color PURPLE = Color.fromRGB(160, 31, 255);

    // ------------------------------------------------------------------ Astral Projection

    boolean startProjection(Player p) {
        UUID id = p.getUniqueId();
        if (busy(p) || p.isDead() || p.getGameMode() == GameMode.SPECTATOR) return false;
        if (p.isInsideVehicle()) p.leaveVehicle();
        Location home = p.getLocation().clone();
        double max = cfgD("projection.max-seconds", 0); // A4: 0 is Chapter 3's no limit
        long ends = max > 0 ? System.currentTimeMillis() + (long) (max * 1000) : Long.MAX_VALUE;
        if (!sessions.start(id, SpectatorSessions.Kind.PROJECTION, p.getGameMode(), home, ends)) return false;
        writeRecord(id, home, p.getGameMode());
        LivingEntity body = spawnBody(p, home);
        body.setGravity(false); // it stays exactly where you were, even mid-air
        bodies.put(id, body);
        p.setGameMode(GameMode.SPECTATOR);
        projectedAt.put(id, System.currentTimeMillis());
        // Chapter 3: a world border of your own, 100 wide, round where you left your body
        borders.put(id, p.getWorldBorder());
        WorldBorder wb = Bukkit.createWorldBorder();
        wb.setCenter(home);
        wb.setSize(Math.max(2, cfgD("projection.border-size", 100)));
        p.setWorldBorder(wb);
        GemSounds.play(plugin, "astra.projection", home);
        return true;
    }

    private LivingEntity spawnBody(Player p, Location at) {
        if (MannequinBody.available()) {
            try { return MannequinBody.spawn(p, at); }
            catch (Throwable t) { plugin.getLogger().warning("Mannequin body failed (" + t + "), using a zombie."); }
        }
        return at.getWorld().spawn(at, Zombie.class, z -> {
            z.setAI(false);
            z.setSilent(true);
            z.setAdult();
            z.setCanPickupItems(false);
            z.setShouldBurnInDay(false);
            z.setPersistent(false); // never saved: a crash can't leave a body behind
            z.setRemoveWhenFarAway(false);
            AttributeInstance kb = z.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
            if (kb != null) kb.setBaseValue(1.0);
            dress(z, p, true);
        });
    }

    /** The body wears copies of your armour (the zombie wears your head instead of your helmet). Nothing of yours is touched. */
    static void dress(LivingEntity body, Player p, boolean head) {
        EntityEquipment eq = body.getEquipment();
        if (eq == null) return;
        PlayerInventory inv = p.getInventory();
        ItemStack helmet = head ? playerHead(p) : copy(inv.getHelmet());
        eq.setHelmet(helmet);
        eq.setChestplate(copy(inv.getChestplate()));
        eq.setLeggings(copy(inv.getLeggings()));
        eq.setBoots(copy(inv.getBoots()));
        try { // only mobs have drop chances; nothing it wears may ever drop
            eq.setHelmetDropChance(0);
            eq.setChestplateDropChance(0);
            eq.setLeggingsDropChance(0);
            eq.setBootsDropChance(0);
        } catch (RuntimeException ignored) { }
        body.setCustomName(p.getName() + "'s Body");
        body.setCustomNameVisible(true);
    }

    private static ItemStack copy(ItemStack it) { return it == null ? null : it.clone(); }

    private static ItemStack playerHead(Player p) {
        ItemStack skull = new ItemStack(Material.PLAYER_HEAD);
        if (skull.getItemMeta() instanceof SkullMeta m) {
            m.setOwningPlayer(p);
            skull.setItemMeta(m);
        }
        return skull;
    }

    /** Right-click an entity while projected (Chapter 3): "Tagged X", and it glows for 20 s. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTag(PlayerInteractEntityEvent e) {
        Player p = e.getPlayer();
        if (!projecting(p) || e.getHand() != EquipmentSlot.HAND) return;
        e.setCancelled(true);
        if (!(e.getRightClicked() instanceof LivingEntity le)) return;
        le.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, (int) (cfgD("projection.tag-glow-seconds", 20) * 20), 0, false, false, false));
        if (plugin.chat() != null) plugin.chat().say(p, "astra", "tagged", "&#A01FFF🔮 &#B8FFFBTagged {target}", "target", plugin.chat().name(le));
        GemSounds.playTo(plugin, "astra.tag", p);
    }

    /**
     * Spectating something while projected is Chapter 3's Spook: Darkness for 10 s, the warden's "closer" in their ears,
     * their gem disabled 10 s, and you're straight back in your body (cooldown 2:30). Never on your own side.
     */
    private void spook(Player p, Entity target) {
        if (!(target instanceof LivingEntity le) || target.equals(p)) return;
        if (le instanceof Player o && plugin.listener() != null && plugin.listener().isTrusted(p, o)) {
            if (plugin.chat() != null) plugin.chat().ally(p, "astra");
            return;
        }
        int secs = (int) cfgD("projection.spook-seconds", 10);
        le.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, secs * 20, 0, false, false, false));
        if (plugin.chat() != null) {
            plugin.chat().say(p, "astra", "spooked", "&#A01FFF🔮 &#B8FFFBSpooked &e{target} &#B8FFFBfor &e{seconds}s",
                    "target", plugin.chat().name(le), "seconds", String.valueOf(secs));
            if (le instanceof Player o)
                plugin.chat().say(o, "astra", "spooked-by", "&#A01FFF🔮 &#B8FFFBYou have been Spooked by &e{player} &#B8FFFBfor &e{seconds} &7seconds",
                        "player", plugin.chat().name(p), "seconds", String.valueOf(secs));
        }
        if (le instanceof Player o) {
            o.playSound(o.getLocation(), Sound.ENTITY_WARDEN_NEARBY_CLOSER, 20f, 0.5f);
            if (plugin.listener() != null) plugin.listener().applyGemDisable(o, secs * 1000L, "Spooked");
        }
        end(p, SpectatorSessions.End.SPOOK);
    }

    // ------------------------------------------------------------------ Unbounded

    boolean startUnbounded(Player p, Player host) {
        UUID id = p.getUniqueId();
        if (busy(p) || busy(host) || p.isDead() || host.isDead() || host.getGameMode() == GameMode.SPECTATOR
                || p.getGameMode() == GameMode.SPECTATOR || !host.getWorld().equals(p.getWorld())) return false;
        if (p.isInsideVehicle()) p.leaveVehicle();
        long ends = System.currentTimeMillis() + (long) (Math.max(1, cfgD("unbounded.seconds", 15)) * 1000);
        if (!sessions.start(id, SpectatorSessions.Kind.UNBOUNDED, p.getGameMode(), p.getLocation(), ends)) return false;
        writeRecord(id, p.getLocation(), p.getGameMode());
        hosts.put(id, host.getUniqueId());
        hostLast.put(id, host.getLocation());
        p.setGameMode(GameMode.SPECTATOR);
        p.setSpectatorTarget(host);
        GemSounds.play(plugin, "astra.unbounded-enter", p.getLocation());
        GemSounds.playTo(plugin, "astra.unbounded-whisper", host); // a subtle cue for them, nothing more
        return true;
    }

    private Player hostOf(UUID rider) {
        UUID h = hosts.get(rider);
        return h == null ? null : Bukkit.getPlayer(h);
    }

    /** Chapter 3: you come out on them, facing the way you were looking. */
    private static Location onHost(Player host, Player rider) {
        Location at = host.getLocation().clone();
        at.setYaw(rider.getLocation().getYaw());
        at.setPitch(0);
        return at;
    }

    // ------------------------------------------------------------------ every tick

    private void tick() {
        long now = System.currentTimeMillis();
        double max = Math.max(1, cfgD("projection.border-size", 100) / 2);
        boolean half = ++ticks % 10 == 0, puff = ticks % 40 == 0;
        List<Material> blinding = blinding();
        for (UUID id : sessions.ids()) {
            Player p = Bukkit.getPlayer(id);
            SpectatorSessions.Session s = sessions.get(id);
            if (p == null || s == null) continue; // a logout is handled by onQuit
            if (p.getGameMode() != GameMode.SPECTATOR) { end(p, SpectatorSessions.End.MODE_CHANGED); continue; }
            // Pulled into a Pantheon event: out at once, in their own game mode, where the event put them.
            if (plugin.inPantheonEvent(p)) { end(p, SpectatorSessions.End.EVENT); continue; }
            if (s.kind() == SpectatorSessions.Kind.PROJECTION) {
                LivingEntity body = bodies.get(id);
                if (body == null || !body.isValid()) { end(p, SpectatorSessions.End.BODY_HIT); continue; }
                if (now >= s.endsAt()) { end(p, SpectatorSessions.End.TIME_UP); continue; }
                if (!p.getWorld().equals(body.getWorld())) { end(p, SpectatorSessions.End.WORLD_CHANGE); continue; }
                Vector back = AstraMath.clamp(body.getLocation().toVector(), p.getLocation().toVector(), max);
                if (back != null) {
                    Location to = back.toLocation(p.getWorld(), p.getLocation().getYaw(), p.getLocation().getPitch());
                    p.teleport(to); // pulled back at the edge (a spectator isn't stopped by the border)
                }
                // Chapter 3: Blindness V inside stone, grass, dirt or cobblestone; a purple puff where you are every 2 s
                if (half && blinding.contains(p.getEyeLocation().getBlock().getType()))
                    p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 60, 4, false, false, false));
                if (puff) p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, 1, 0), 20, 0.4, 0.4, 0.4, 0,
                        new Particle.DustOptions(PURPLE, 1f), true);
            } else {
                Player host = hostOf(id);
                if (host == null || !host.isOnline() || host.isDead() || !host.getWorld().equals(p.getWorld())) {
                    end(p, SpectatorSessions.End.TARGET_GONE);
                    continue;
                }
                // Their host is in a Pantheon event: back where they started, never into the arena.
                if (plugin.inPantheonEvent(host)) { end(p, SpectatorSessions.End.HOST_EVENT); continue; }
                hostLast.put(id, host.getLocation());
                if (now >= s.endsAt()) { end(p, SpectatorSessions.End.TIME_UP); continue; }
                if (!host.equals(p.getSpectatorTarget())) p.setSpectatorTarget(host);
            }
        }
    }

    private List<Material> blinding() {
        List<Material> out = new ArrayList<>();
        for (String n : plugin.getConfig().getStringList("astra.projection.blinding-blocks")) {
            Material m = Material.matchMaterial(n);
            if (m != null) out.add(m);
        }
        if (out.isEmpty() && !plugin.getConfig().isList("astra.projection.blinding-blocks"))
            out.addAll(List.of(Material.STONE, Material.GRASS_BLOCK, Material.DIRT, Material.COBBLESTONE));
        return out;
    }

    // ------------------------------------------------------------------ the end, every way

    /** Back to the body (or out behind the target), in the old game mode, once. */
    void end(Player p, SpectatorSessions.End why) {
        UUID id = p.getUniqueId();
        SpectatorSessions.Session s = sessions.end(id, why);
        if (s == null) return;
        Location on = null, last = null;
        if (s.kind() == SpectatorSessions.Kind.PROJECTION) {
            LivingEntity body = bodies.remove(id);
            if (body != null && body.isValid()) body.remove();
            projectedAt.remove(id);
            WorldBorder before = borders.remove(id);
            p.setWorldBorder(before); // null: back to the world's own border
        } else {
            Player host = hostOf(id);
            hosts.remove(id);
            last = hostLast.remove(id);
            if (host != null && host.isOnline() && !host.isDead() && host.getWorld().equals(p.getWorld())
                    && why != SpectatorSessions.End.TARGET_GONE) on = onHost(host, p);
        }
        Location to = SpectatorSessions.where(s, why, on, last);
        if (p.getGameMode() == GameMode.SPECTATOR && p.getSpectatorTarget() != null) p.setSpectatorTarget(null);
        if (to != null) p.teleport(to);
        if (why != SpectatorSessions.End.MODE_CHANGED) p.setGameMode(s.mode()); // someone gave them another mode: theirs stands
        p.setFallDistance(0);
        if (why == SpectatorSessions.End.LOGOUT && to != null) writeRecord(id, to, s.mode()); // put back again on join
        else clearRecord(id);
        if (s.kind() == SpectatorSessions.Kind.PROJECTION) {
            if (to != null) GemSounds.play(plugin, "astra.projection-end", to);
            if (plugin.astra() != null && why != SpectatorSessions.End.DISABLE) plugin.astra().projectionEnded(p, why);
        } else {
            GemSounds.play(plugin, "astra.unbounded-exit", p.getLocation());
            if (plugin.astra() != null && why != SpectatorSessions.End.DISABLE) plugin.astra().unboundedEnded(p, why); // the cooldown, the haunting (A3)
        }
    }

    /** A session whose player is gone without a logout event (shouldn't happen): its body goes, its record stays. */
    private void forget(UUID id) {
        sessions.end(id, SpectatorSessions.End.DISABLE);
        LivingEntity body = bodies.remove(id);
        if (body != null && body.isValid()) body.remove();
        hosts.remove(id);
        hostLast.remove(id);
        borders.remove(id);
        projectedAt.remove(id);
    }

    /** Everyone riding inside {@code host} comes out where they were. */
    private void dropRiders(Player host) {
        for (Map.Entry<UUID, UUID> e : new ArrayList<>(hosts.entrySet())) {
            if (!e.getValue().equals(host.getUniqueId())) continue;
            Player rider = Bukkit.getPlayer(e.getKey());
            hostLast.put(e.getKey(), host.getLocation());
            if (rider != null) end(rider, SpectatorSessions.End.TARGET_GONE);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        dropRiders(p);
        if (busy(p)) end(p, SpectatorSessions.End.LOGOUT);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        dropRiders(p);
        if (busy(p)) end(p, SpectatorSessions.End.DEATH);
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        dropRiders(p);
        if (busy(p)) end(p, SpectatorSessions.End.WORLD_CHANGE);
    }

    /** Back from a logout or a crash mid-projection: the record puts them back. */
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline() && !busy(p)) restoreRecord(p); });
    }

    /** Sneaking: out of Unbounded; back from a projection (as a left-click is, in case a spectator's click never arrives). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking() || !busy(e.getPlayer())) return;
        end(e.getPlayer(), projecting(e.getPlayer()) ? SpectatorSessions.End.RETURN : SpectatorSessions.End.SNEAK);
    }

    /** Chapter 3: a left-click while projected takes you back to your body. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onReturnClick(PlayerInteractEvent e) {
        if (e.getAction() != Action.LEFT_CLICK_AIR && e.getAction() != Action.LEFT_CLICK_BLOCK) return;
        if (returnable(e.getPlayer())) end(e.getPlayer(), SpectatorSessions.End.RETURN);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onReturnSwing(PlayerAnimationEvent e) {
        if (e.getAnimationType() == PlayerAnimationType.ARM_SWING && returnable(e.getPlayer())) end(e.getPlayer(), SpectatorSessions.End.RETURN);
    }

    private boolean returnable(Player p) {
        Long at = projectedAt.get(p.getUniqueId());
        return projecting(p) && (at == null || System.currentTimeMillis() - at >= 500);
    }

    /** Chapter 3: whoever is riding inside a player who gets hurt comes out on them. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHostHurt(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player host) || hosts.isEmpty()) return;
        for (Map.Entry<UUID, UUID> en : new ArrayList<>(hosts.entrySet())) {
            if (!en.getValue().equals(host.getUniqueId())) continue;
            Player rider = Bukkit.getPlayer(en.getKey());
            if (rider != null) Bukkit.getScheduler().runTask(plugin, () -> { if (unbounded(rider)) end(rider, SpectatorSessions.End.HOST_HIT); });
        }
    }

    /** Spectating while projected is a Spook (Chapter 3); while Unbounded the camera stays in them. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpectate(PlayerStartSpectatingEntityEvent e) {
        Player p = e.getPlayer();
        if (projecting(p)) {
            e.setCancelled(true);
            Entity target = e.getNewSpectatorTarget();
            Bukkit.getScheduler().runTask(plugin, () -> { if (projecting(p)) spook(p, target); });
        } else if (unbounded(p)) {
            UUID h = hosts.get(p.getUniqueId());
            if (h == null || !h.equals(e.getNewSpectatorTarget().getUniqueId())) e.setCancelled(true);
        }
    }

    /** Sneaking out of the camera ends Unbounded (and so does the target dying or leaving: the tick sees to that). */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onStopSpectating(PlayerStopSpectatingEntityEvent e) {
        Player p = e.getPlayer();
        if (!unbounded(p)) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!unbounded(p)) return;
            Player host = hostOf(p.getUniqueId());
            boolean gone = host == null || !host.isOnline() || host.isDead() || !host.getWorld().equals(p.getWorld());
            end(p, gone ? SpectatorSessions.End.TARGET_GONE : SpectatorSessions.End.SNEAK);
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPortal(PlayerPortalEvent e) {
        if (busy(e.getPlayer())) e.setCancelled(true);
    }

    /** No spectator hotbar teleports and no portals while out. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onTeleport(PlayerTeleportEvent e) {
        if (!busy(e.getPlayer())) return;
        switch (e.getCause()) {
            case SPECTATE, NETHER_PORTAL, END_PORTAL, END_GATEWAY -> e.setCancelled(true);
            default -> { }
        }
    }

    // ------------------------------------------------------------------ the body

    private UUID ownerOf(Entity en) {
        for (Map.Entry<UUID, LivingEntity> b : bodies.entrySet()) if (b.getValue().getUniqueId().equals(en.getUniqueId())) return b.getKey();
        return null;
    }

    /** Chapter 3: a hit on your body pulls you back into it (cooldown 2:30). The body itself can't be hurt. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBodyHit(EntityDamageEvent e) {
        UUID owner = ownerOf(e.getEntity());
        if (owner == null) return;
        e.setCancelled(true);
        if (!(e instanceof EntityDamageByEntityEvent) && e.getCause() != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION) return;
        Player p = Bukkit.getPlayer(owner);
        if (p != null && projecting(p)) end(p, SpectatorSessions.End.BODY_HIT);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBodyBurn(EntityCombustEvent e) {
        if (ownerOf(e.getEntity()) != null) e.setCancelled(true);
    }

    /** A body removed some other way (/kill) drops nothing; the tick ends that projection. */
    @EventHandler
    public void onBodyDeath(EntityDeathEvent e) {
        if (ownerOf(e.getEntity()) == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
    }

    // ------------------------------------------------------------------ the restore record

    private void writeRecord(UUID id, Location at, GameMode mode) {
        if (at.getWorld() == null) return;
        String k = "players." + id + ".";
        records.set(k + "world", at.getWorld().getName());
        records.set(k + "x", at.getX());
        records.set(k + "y", at.getY());
        records.set(k + "z", at.getZ());
        records.set(k + "yaw", (double) at.getYaw());
        records.set(k + "pitch", (double) at.getPitch());
        records.set(k + "mode", mode.name());
        save();
    }

    private void clearRecord(UUID id) {
        if (!records.contains("players." + id)) return;
        records.set("players." + id, null);
        save();
    }

    private void restoreRecord(Player p) {
        ConfigurationSection c = records.getConfigurationSection("players." + p.getUniqueId());
        if (c == null) return;
        World w = Bukkit.getWorld(c.getString("world", ""));
        GameMode mode;
        try { mode = GameMode.valueOf(c.getString("mode", "SURVIVAL")); } catch (IllegalArgumentException ex) { mode = GameMode.SURVIVAL; }
        if (mode == GameMode.SPECTATOR) mode = GameMode.SURVIVAL;
        if (w != null) p.teleport(new Location(w, c.getDouble("x"), c.getDouble("y"), c.getDouble("z"), (float) c.getDouble("yaw"), (float) c.getDouble("pitch")));
        p.setGameMode(mode);
        p.setFallDistance(0);
        clearRecord(p.getUniqueId());
        p.sendMessage(ChatColor.DARK_PURPLE + "You're back in your body.");
    }

    private void save() {
        try { records.save(file); }
        catch (IOException ex) { plugin.getLogger().warning("Couldn't save astral-restore.yml: " + ex.getMessage()); }
    }

}
