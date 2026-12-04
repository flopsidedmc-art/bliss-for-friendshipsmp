package dev.soulbound;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Horse;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.SpectralArrow;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.HorseJumpEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleSneakEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Astra gem as Chapter 3 had it (astra.sk), decisions A1-A5:
 * <ul>
 *   <li>Phasing: the gem anywhere in your inventory, 5% (Tier 1) / 10% (Tier 2) of hits cancelled, and you're hidden from
 *   everyone for half a second (Tier 1 also Invisibility).</li>
 *   <li>Soul Healing and Soul Capture (A1), gem in the off hand at energy 3+: a kill leaves a purple soul for 30 s. Walk into
 *   your own: a mob's heals 4 HP and 4 saturation, a player's 8 HP and 10. A mob's soul is also captured by any Astra
 *   off hand walking in (4 HP and 3 saturation); the last 2 are kept, and sneak + right-click a block within 5 lets the
 *   newest out as a plain vanilla mob.</li>
 *   <li>Dimensional Drift (off hand, both tiers): an invisible ghost horse for 5 s, a new one each time you land, one
 *   jump each throwing you up and forward; sneak ends it (cooldown 35 s instead of 40). No fall damage for 11 s.</li>
 *   <li>Phantom Daggers (A2, left-click): five appear in a fan in front of you; each click throws the next. A hit is
 *   2.5 HP true damage and adds 10 s to their gem's disable. After the fifth: 1:30. Unused for 50 s: they go, 4:35.</li>
 *   <li>Unbounded (A3, hit a player, the daggers' cooldown): the hit is cancelled and you ride inside them (spectator) up
 *   to 15 s; when you come out, on them, everyone within 1 has their gem disabled 25 s; cooldown 4:30.</li>
 *   <li>Astral Projection (A4, right-click) and Astral Void (A5, right-click an entity): one cooldown. Projection is
 *   AstralSpectate; Void leaves a zone of 7 at that spot for 2 minutes, disabling every gem not on your side in it.</li>
 * </ul>
 */
final class AstraPower implements Listener {
    private static final String GEM = "astra", C = "&#A01FFF", T = "&#B8FFFB", G = "&#C7C7C7", R = "&#FF686F";
    static final Color PURPLE = Color.fromRGB(160, 31, 255), DRIFT = Color.fromRGB(156, 16, 255);
    private static final int DAGGER_CMD = 12350; // the pack's Astra dagger (blissgems:custom/astra_dagger)
    private static final float FAN_SCALE = 0.5f;
    static final NamespacedKey DRIFT_HORSE = new NamespacedKey("soulboundgems", "drift_horse");
    private static final NamespacedKey SOULS = new NamespacedKey("soulboundgems", "astra_souls");

    private final SoulboundGemsPlugin plugin;

    /** One summon of daggers: those still waiting (Chapter 3's Dagger1..5; null once thrown), its boss bar. */
    private static final class Volley {
        final ItemDisplay[] waiting = new ItemDisplay[AstraMath.DAGGERS];
        int thrown, energy;
        long summonedAt, nextThrow;
        float yaw;
        BossBar bar;
    }

    private record Soul(Location at, String type, UUID killer, long until) {}

    private static final class Drift {
        long until, noFallUntil;
        Horse horse;
        boolean active = true, jumping;
    }

    private record VoidZone(UUID caster, Location at, long until) {}

    private final Map<UUID, Volley> volleys = new HashMap<>();
    private final Map<UUID, UUID> daggerShots = new HashMap<>(); // the hidden arrow -> who threw it
    private final Set<ItemDisplay> flying = new HashSet<>();
    private final List<Soul> souls = new ArrayList<>();
    private final Map<UUID, Drift> drifts = new HashMap<>();
    private final List<VoidZone> voids = new ArrayList<>();
    private final Map<UUID, Long> phasedUntil = new HashMap<>();
    private final Map<UUID, Long> told = new HashMap<>(); // "You can only unbound on players": once a second
    private final Map<UUID, Integer> rightTick = new HashMap<>(); // a right-click on an entity can arrive twice in a tick
    private BukkitTask task;
    private long ticks;

    AstraPower(SoulboundGemsPlugin plugin) { this.plugin = plugin; }

    private GemListener gl() { return plugin.listener(); }
    private GemChat chat() { return plugin.chat(); }
    private GemManager gems() { return plugin.gems(); }
    private double cfg(String path, double def) { return plugin.getConfig().getDouble("astra." + path, def); }
    private double budget() { return Math.max(0.1, plugin.getConfig().getDouble("particles.budget", 1.0)); }

    void start() { task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L); }

    /** Plugin disable: no daggers, horses or hidden players left behind. */
    void shutdown() {
        if (task != null) task.cancel();
        task = null;
        for (UUID id : new ArrayList<>(volleys.keySet())) endVolley(id, false, false);
        for (ItemDisplay d : flying) if (d.isValid()) d.remove();
        flying.clear();
        for (UUID id : new ArrayList<>(drifts.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) stopDrift(p, false);
        }
        for (UUID id : new ArrayList<>(phasedUntil.keySet())) reveal(id);
    }

    // ------------------------------------------------------------------ the gem, wherever it is

    private ItemStack astraIn(ItemStack it) {
        return gems().isGem(it) && gems().getType(it) == GemType.ASTRA ? it : null;
    }

    private ItemStack anywhere(Player p) {
        for (ItemStack it : p.getInventory().getContents()) if (astraIn(it) != null) return it;
        return null;
    }

    private ItemStack offHand(Player p) { return astraIn(p.getInventory().getItemInOffHand()); }

    private int energyOf(Player p) {
        ItemStack g = anywhere(p);
        return g == null ? 10 : gems().getEnergy(g);
    }

    /** The off hand's passives (Soul Healing, Soul Capture): Chapter 3's energy above {@code min - 1}. */
    private boolean offPassive(Player p, int min) {
        ItemStack g = offHand(p);
        return g != null && gems().getEnergy(g) >= min && !gl().isGemDisabled(p);
    }

    // ------------------------------------------------------------------ every tick

    private void tick() {
        long now = System.currentTimeMillis();
        ticks++;
        if (!volleys.isEmpty()) tickVolleys(now);
        if (!drifts.isEmpty()) tickDrifts(now);
        if (ticks % 10 == 0 && !souls.isEmpty()) tickSouls(now);
        if (ticks % 40 == 0 && !voids.isEmpty()) tickVoids(now);
        if (!phasedUntil.isEmpty())
            for (Map.Entry<UUID, Long> e : new ArrayList<>(phasedUntil.entrySet())) if (e.getValue() <= now) reveal(e.getKey());
    }

    // ------------------------------------------------------------------ Phasing

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPhase(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        if (phasedUntil.containsKey(v.getUniqueId())) { e.setCancelled(true); return; }
        Entity by = e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Entity s ? s : e.getDamager();
        if (by.equals(v)) return;
        ItemStack gem = anywhere(v);
        if (gem == null || gems().getEnergy(gem) <= 0 || gl().isGemDisabled(v)) return;
        int tier = gems().getTier(gem);
        if (Math.random() >= AstraMath.phaseChance(tier, cfg("phasing.chance-tier1", 0.05), cfg("phasing.chance-tier2", 0.10))) return;
        e.setCancelled(true);
        phase(v, tier);
    }

    /** Half a second hidden: nothing can hurt you meanwhile (Chapter 3). */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onPhasedHurt(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player v && phasedUntil.containsKey(v.getUniqueId())) e.setCancelled(true);
    }

    /** Hidden from everyone for astra.phasing.vanish-ticks (10); Tier 1 also Invisibility. A purple ring where you were. */
    private void phase(Player v, int tier) {
        int ticksHidden = Math.max(1, (int) cfg("phasing.vanish-ticks", 10));
        phasedUntil.put(v.getUniqueId(), System.currentTimeMillis() + ticksHidden * 50L);
        for (Player o : Bukkit.getOnlinePlayers()) if (!o.equals(v)) o.hidePlayer(plugin, v);
        if (tier < 2) v.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, ticksHidden, 0, false, false, false));
        Location c = v.getLocation().add(0, 1.0, 0);
        int n = (int) Math.max(12, 24 * budget());
        for (int i = 0; i < n; i++) {
            double a = i * Math.PI * 2 / n;
            Location at = c.clone().add(Math.cos(a) * 0.85, 0, Math.sin(a) * 0.85);
            v.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, new Particle.DustOptions(i % 3 == 0 ? Color.WHITE : PURPLE, 1f), true);
        }
        GemSounds.play(plugin, "astra.phasing", c);
    }

    private void reveal(UUID id) {
        phasedUntil.remove(id);
        Player v = Bukkit.getPlayer(id);
        if (v == null) return;
        for (Player o : Bukkit.getOnlinePlayers()) if (!o.equals(v)) o.showPlayer(plugin, v);
    }

    /** Chapter 3's "on join: reveal player": nobody stays hidden through a logout. */
    @EventHandler
    public void onJoinReveal(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (o.equals(p)) continue;
            if (!phasedUntil.containsKey(o.getUniqueId())) p.showPlayer(plugin, o);
            o.showPlayer(plugin, p);
        }
    }

    // ------------------------------------------------------------------ Soul Healing and Soul Capture (A1)

    @EventHandler(priority = EventPriority.MONITOR)
    public void onSoulKill(EntityDeathEvent e) {
        LivingEntity v = e.getEntity();
        Player k = v.getKiller();
        if (k == null || k.equals(v) || !offPassive(k, 3) || plugin.inPantheonEvent(k)) return;
        if (v instanceof Player) {
            souls.add(new Soul(v.getLocation(), null, k.getUniqueId(), System.currentTimeMillis() + (long) (cfg("souls.seconds", 30) * 1000)));
            return;
        }
        if (!(v instanceof Mob) || v.getPersistentDataContainer().has(DRIFT_HORSE, PersistentDataType.BYTE)) return;
        if (gl().blurClones() != null && gl().blurClones().isClone(v)) return;
        souls.add(new Soul(v.getLocation(), v.getType().name(), k.getUniqueId(), System.currentTimeMillis() + (long) (cfg("souls.seconds", 30) * 1000)));
    }

    /** Every half second: the souls glow; walking into one heals (your own kill) and captures (a mob's). */
    private void tickSouls(long now) {
        double reach = cfg("souls.pickup-radius", 1.0);
        for (Iterator<Soul> it = souls.iterator(); it.hasNext(); ) {
            Soul s = it.next();
            World w = s.at().getWorld();
            if (w == null || now >= s.until()) { it.remove(); continue; }
            w.spawnParticle(Particle.DUST, s.at().clone().add(0, 1, 0), (int) Math.max(10, 60 * budget()), 0.15, 0.15, 0.15, 0,
                    new Particle.DustOptions(PURPLE, 1f), true);
            for (Player p : w.getPlayers()) {
                if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR || p.isDead() || p.getLocation().distanceSquared(s.at()) > reach * reach) continue;
                boolean mine = p.getUniqueId().equals(s.killer()) && offPassive(p, 3);
                boolean capture = s.type() != null && offPassive(p, 3);
                if (!mine && !capture) continue;
                if (mine) { // Soul Healing
                    boolean player = s.type() == null;
                    heal(p, player ? cfg("souls.heal-player-kill", 8) : cfg("souls.heal-mob-kill", 4),
                            player ? cfg("souls.saturation-player-kill", 10) : cfg("souls.saturation-mob-kill", 4));
                }
                if (capture) { // Soul Capture
                    List<String> stored = AstraMath.capture(stored(p), s.type(), (int) cfg("souls.max-stored", 2));
                    p.getPersistentDataContainer().set(SOULS, PersistentDataType.STRING, AstraMath.join(stored));
                    heal(p, cfg("souls.heal-capture", 4), cfg("souls.saturation-capture", 3));
                    GemSounds.play(plugin, "astra.soul-capture", s.at());
                }
                it.remove();
                break;
            }
        }
    }

    private static void heal(Player p, double hp, double saturation) {
        AttributeInstance max = p.getAttribute(Attribute.MAX_HEALTH);
        double top = max == null ? 20 : max.getValue();
        p.setHealth(Math.min(top, p.getHealth() + hp));
        p.setSaturation((float) Math.min(20, p.getSaturation() + saturation));
    }

    private List<String> stored(Player p) {
        return AstraMath.split(p.getPersistentDataContainer().get(SOULS, PersistentDataType.STRING));
    }

    /** Sneak + right-click a block within 5, Astra in the off hand (energy 2+): the newest soul comes out, a plain mob. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onRelease(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        Block b = e.getClickedBlock();
        if (!p.isSneaking() || b == null || !offPassive(p, 2)) return;
        if (b.getLocation().add(0.5, 0.5, 0.5).distanceSquared(p.getLocation()) > 25) return;
        List<String> stored = stored(p);
        String type = AstraMath.newest(stored);
        if (type == null || plugin.eventRefuses(p, "soul-release")) return; // refused: the soul stays stored
        EntityType et;
        try { et = EntityType.valueOf(type); } catch (IllegalArgumentException ex) { et = null; }
        stored.remove(stored.size() - 1);
        p.getPersistentDataContainer().set(SOULS, PersistentDataType.STRING, AstraMath.join(stored));
        if (et == null || !et.isSpawnable() || !et.isAlive()) return;
        Location at = b.getLocation().add(0.5, 1, 0.5);
        Entity mob = b.getWorld().spawnEntity(at, et);
        GemSounds.play(plugin, "astra.soul-release", at);
        for (int i = 0; i < 3; i++) Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (mob.isValid()) mob.getWorld().spawnParticle(Particle.DUST, mob.getLocation().add(0, 0.5, 0), 20, 0.4, 0.4, 0.4, 0,
                    new Particle.DustOptions(PURPLE, 1f), true);
        }, i * 20L);
    }

    @EventHandler
    public void onAstraDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        endVolley(p.getUniqueId(), false, true);
        stopDrift(p, false);
        if (anywhere(p) != null) // Chapter 3: a burst of purple where an Astra holder dies
            p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, 1, 0), (int) Math.max(40, 250 * budget()), 1, 1, 1, 0,
                    new Particle.DustOptions(PURPLE, 1f), true);
    }

    @EventHandler
    public void onAstraQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        endVolley(id, false, true);
        stopDrift(e.getPlayer(), false);
        if (phasedUntil.containsKey(id)) reveal(id);
        told.remove(id);
        rightTick.remove(id);
    }

    @EventHandler
    public void onAstraWorld(PlayerChangedWorldEvent e) {
        endVolley(e.getPlayer().getUniqueId(), false, true);
        stopDrift(e.getPlayer(), false);
    }

    // ------------------------------------------------------------------ Dimensional Drift

    /** Off hand, both tiers, not sneaking (sneak + right-click is Soul Capture's release). */
    void drift(Player p, int energy) {
        if (p.isSneaking() || drifts.containsKey(p.getUniqueId())) return;
        long left = gl().cooldownLeft(p, "drift");
        if (left > 0) {
            chat().cooldown(p, GEM, "drift-cooldown", C + "🔮 " + R + "Your " + G + "Dimensional Drift " + R + "skill is on cooldown for " + C + "{time}", left);
            return;
        }
        if (plugin.eventRefuses(p, "drift")) return; // no cooldown spent
        gl().cooldownStartFlat(p, "drift", Math.max(0, plugin.getConfig().getInt("cooldowns.drift", 40)) * 1000L); // flat, as Chapter 3
        chat().say(p, GEM, "drift", C + "🔮 " + R + "You used " + G + "Dimensional Drift");
        GemSounds.play(plugin, "astra.dimensional-drift", p.getLocation());
        p.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, 200, 0, false, false, false));
        Drift d = new Drift();
        long now = System.currentTimeMillis();
        d.until = now + (long) (cfg("drift.seconds", 5) * 1000);
        d.noFallUntil = now + (long) (cfg("drift.no-fall-seconds", 11) * 1000);
        drifts.put(p.getUniqueId(), d);
        mount(p, d);
    }

    boolean drifting(Player p) {
        Drift d = drifts.get(p.getUniqueId());
        return d != null && d.active;
    }

    private void mount(Player p, Drift d) {
        if (d.horse != null && d.horse.isValid()) d.horse.remove();
        d.horse = p.getWorld().spawn(p.getLocation(), Horse.class, h -> {
            h.setPersistent(false); // never saved: a stop mid-ride can't leave a tame saddled horse behind
            h.getPersistentDataContainer().set(DRIFT_HORSE, PersistentDataType.BYTE, (byte) 1);
            h.setAdult();
            h.setTamed(true);
            h.setOwner(p);
            h.getInventory().setSaddle(new ItemStack(Material.SADDLE));
            h.setInvisible(true);
            h.setInvulnerable(true);
            set(h, Attribute.MOVEMENT_SPEED, cfg("drift.horse-speed", 0.243));
            set(h, Attribute.JUMP_STRENGTH, cfg("drift.horse-jump", 1.2));
            set(h, Attribute.MAX_HEALTH, 53);
            h.setHealth(53);
        });
        d.horse.addPassenger(p);
    }

    private static void set(LivingEntity e, Attribute a, double v) {
        AttributeInstance i = e.getAttribute(a);
        if (i != null) i.setBaseValue(v);
    }

    private void tickDrifts(long now) {
        for (UUID id : new ArrayList<>(drifts.keySet())) {
            Player p = Bukkit.getPlayer(id);
            Drift d = drifts.get(id);
            if (p == null || d == null) { drifts.remove(id); continue; }
            if (!d.active) { if (now >= d.noFallUntil) drifts.remove(id); continue; } // only the fall immunity left
            if (now >= d.until || p.isDead() || plugin.inPantheonEvent(p)) { stopDrift(p, false); continue; }
            if (ticks % 2 == 0)
                p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, 1, 0), (int) Math.max(5, 20 * budget()), 0.4, 0.4, 0.4, 0,
                        new Particle.DustOptions(DRIFT, 1f), true);
            // Chapter 3: back on the ground and not riding, a new horse
            if (ticks % 10 == 0 && !d.jumping && !(p.getVehicle() instanceof Horse)
                    && !p.getLocation().getBlock().getRelative(org.bukkit.block.BlockFace.DOWN).getType().isAir()) mount(p, d);
        }
    }

    /** The ride ends: the horse goes and you're seen again. Early (sneak): the cooldown is 35 s instead. */
    private void stopDrift(Player p, boolean early) {
        Drift d = drifts.get(p.getUniqueId());
        if (d == null || !d.active) return;
        d.active = false;
        p.removePotionEffect(PotionEffectType.INVISIBILITY);
        if (d.horse != null) { d.horse.eject(); d.horse.remove(); }
        d.horse = null;
        if (early) gl().cooldownStartFlat(p, "drift", Math.max(0, plugin.getConfig().getInt("cooldowns.drift-early", 35)) * 1000L);
        if (!p.isOnline() || p.isDead()) drifts.remove(p.getUniqueId());
    }

    /** One jump: off the horse, then up 1.5 and forward 2.5 (Chapter 3); a new horse when you land. */
    @EventHandler
    public void onDriftJump(HorseJumpEvent e) {
        if (!e.getEntity().getPersistentDataContainer().has(DRIFT_HORSE, PersistentDataType.BYTE)) return;
        List<Entity> riders = e.getEntity().getPassengers();
        if (riders.isEmpty() || !(riders.get(0) instanceof Player p)) return;
        Drift d = drifts.get(p.getUniqueId());
        if (d == null || !d.active || d.jumping) return;
        d.jumping = true;
        Horse h = d.horse;
        if (h != null) h.eject();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (h != null && h.isValid()) h.remove();
            if (!p.isOnline() || !d.active) { d.jumping = false; return; }
            Vector fwd = p.getLocation().getDirection().setY(0);
            if (fwd.lengthSquared() > 1e-6) fwd.normalize();
            p.setVelocity(p.getVelocity().add(new Vector(0, cfg("drift.jump-up", 1.5), 0)).add(fwd.multiply(cfg("drift.jump-forward", 2.5))));
            Bukkit.getScheduler().runTaskLater(plugin, () -> d.jumping = false, 20L);
        }, 3L);
    }

    /** Sneaking on the ghost horse ends the drift early. */
    @EventHandler
    public void onDriftSneak(PlayerToggleSneakEvent e) {
        if (!e.isSneaking()) return;
        Player p = e.getPlayer();
        Drift d = drifts.get(p.getUniqueId());
        if (d != null && d.active && d.horse != null && d.horse.equals(p.getVehicle())) stopDrift(p, true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDriftFall(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL || !(e.getEntity() instanceof Player p)) return;
        Drift d = drifts.get(p.getUniqueId());
        if (d != null && System.currentTimeMillis() < d.noFallUntil) e.setCancelled(true);
    }

    /** The ghost horse drops nothing (its saddle was free). */
    @EventHandler
    public void onDriftHorseDeath(EntityDeathEvent e) {
        if (!e.getEntity().getPersistentDataContainer().has(DRIFT_HORSE, PersistentDataType.BYTE)) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
    }

    // ------------------------------------------------------------------ Phantom Daggers (A2)

    boolean daggersOut(Player p) { return volleys.containsKey(p.getUniqueId()); }

    /** Left-click (Tier 2): the first summons five in front of you, each click after throws the next. */
    void daggersClick(Player p, int energy) {
        if (busy(p)) return;
        Volley v = volleys.get(p.getUniqueId());
        if (v != null) { throwNext(p, v); return; }
        if (gl().aimingAtEntity(p)) return; // B16: a hit on a player is Unbounded
        long left = gl().cooldownLeft(p, "daggers");
        if (left > 0) {
            chat().cooldown(p, GEM, "daggers-cooldown", C + "🔮 " + G + "Phantom Daggers " + R + "are on cooldown for " + C + "{time}", left);
            return;
        }
        summon(p, energy);
    }

    private boolean busy(Player p) {
        return p.getGameMode() == org.bukkit.GameMode.SPECTATOR || plugin.astral() != null && plugin.astral().busy(p);
    }

    private void summon(Player p, int energy) {
        Volley v = new Volley();
        v.summonedAt = System.currentTimeMillis();
        v.nextThrow = v.summonedAt + 50; // the summoning click never throws one too
        v.energy = energy;
        v.yaw = p.getLocation().getYaw();
        Location anchor = unturned(p.getLocation());
        for (int i = 0; i < AstraMath.DAGGERS; i++) {
            final int slot = i;
            v.waiting[i] = p.getWorld().spawn(anchor, ItemDisplay.class, d -> {
                d.setItemStack(daggerItem());
                d.setPersistent(false);
                d.setBrightness(new Display.Brightness(15, 15));
                d.setTeleportDuration(2);
                d.setTransformation(fanPose(slot, v.yaw, 0f)); // nothing yet: it grows in
            });
        }
        v.bar = Bukkit.createBossBar(FluxMath.colour("&fDaggers"), BarColor.BLUE, BarStyle.SOLID);
        v.bar.setProgress(1);
        v.bar.addPlayer(p);
        volleys.put(p.getUniqueId(), v);
        Bukkit.getScheduler().runTaskLater(plugin, () -> follow(p, v, true), 1L);
        chat().say(p, GEM, "daggers", C + "🔮 " + T + "You have used " + G + "Phantom Daggers");
        GemSounds.play(plugin, "astra.daggers-summon", p.getLocation());
    }

    private void tickVolleys(long now) {
        long unused = (long) (cfg("daggers.unused-seconds", 50) * 1000);
        for (UUID id : new ArrayList<>(volleys.keySet())) {
            Player p = Bukkit.getPlayer(id);
            Volley v = volleys.get(id);
            if (p == null || v == null) { endVolley(id, false, false); continue; }
            if (busy(p) || p.isDead()) { endVolley(id, true, true); continue; }
            double left = AstraMath.barLeft(v.summonedAt, now, unused);
            if (v.bar != null) v.bar.setProgress(left);
            if (left <= 0) { endVolley(id, true, true); continue; } // unused: 4:35
            if (ticks % 2 == 0) follow(p, v, false);
        }
    }

    /** Dagger {@code i} of the fan at this yaw: its spot in front of you (AstraMath.fanSlot), tip pointing the way you face. */
    static Transformation fanPose(int i, float yaw, float scale) {
        Vector off = AstraMath.turned(AstraMath.fanSlot(i), yaw);
        double r = Math.toRadians(yaw);
        Transformation pose = daggerPose(new Vector(-Math.sin(r), 0, Math.cos(r)), scale);
        Vector3f t = new Vector3f((float) off.getX(), (float) off.getY(), (float) off.getZ()).add(pose.getTranslation());
        return new Transformation(t, pose.getLeftRotation(), pose.getScale(), pose.getRightRotation());
    }

    /** The waiting daggers move with you (a 2-tick client-side glide) and turn with you (an interpolated pose). */
    private void follow(Player p, Volley v, boolean grow) {
        if (volleys.get(p.getUniqueId()) != v || !p.isOnline()) return;
        Location anchor = unturned(p.getLocation());
        float yaw = p.getLocation().getYaw();
        float turn = (yaw - v.yaw) % 360f;
        if (turn > 180) turn -= 360;
        if (turn < -180) turn += 360;
        boolean pose = grow || Math.abs(turn) > 1.5f;
        for (int i = 0; i < v.waiting.length; i++) {
            ItemDisplay d = v.waiting[i];
            if (d == null || !d.isValid()) continue;
            if (!d.getWorld().equals(p.getWorld())) { d.remove(); v.waiting[i] = null; continue; }
            d.teleport(anchor);
            if (pose) {
                d.setInterpolationDelay(0);
                d.setInterpolationDuration(grow ? 4 : 3);
                d.setTransformation(fanPose(i, yaw, FAN_SCALE));
            }
        }
        if (pose) v.yaw = yaw;
    }

    /**
     * The volley is over: those still waiting fade out (or just go) and the bar goes. {@code unused}: Chapter 3's 4:35
     * (they went unthrown); otherwise the cooldown was already set by the fifth throw.
     */
    private void endVolley(UUID id, boolean fade, boolean unused) {
        Volley v = volleys.remove(id);
        if (v == null) return;
        if (v.bar != null) v.bar.removeAll();
        for (ItemDisplay d : v.waiting) {
            if (d == null || !d.isValid()) continue;
            if (!fade) { d.remove(); continue; }
            Transformation t = d.getTransformation();
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(5);
            d.setTransformation(new Transformation(t.getTranslation(), t.getLeftRotation(), new Vector3f(), t.getRightRotation()));
            flying.add(d);
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (d.isValid()) d.remove(); flying.remove(d); }, 6L);
        }
        Player p = Bukkit.getPlayer(id);
        if (unused && p != null && v.thrown < AstraMath.DAGGERS) gl().cooldownStart(p, "daggers", "daggers-unused", v.energy);
    }

    private ItemStack daggerItem() {
        ItemStack item = new ItemStack(Material.NAUTILUS_SHELL);
        ItemMeta meta = item.getItemMeta();
        meta.setCustomModelData(DAGGER_CMD);
        item.setItemMeta(meta);
        return item;
    }

    /** The next in Chapter 3's order, from its spot in the fan to what's under your crosshair, at 3 blocks a tick. */
    private void throwNext(Player p, Volley v) {
        long now = System.currentTimeMillis();
        if (now < v.nextThrow || v.thrown >= AstraMath.DAGGERS) return; // Chapter 3: 7 ticks between throws
        int index = AstraMath.THROW_ORDER[v.thrown];
        ItemDisplay dagger = v.waiting[index];
        v.waiting[index] = null;
        if (dagger != null) dagger.remove();
        v.thrown++;
        v.nextThrow = now + (long) (cfg("daggers.throw-gap-ticks", 7) * 50);
        World w = p.getWorld();
        Location from = unturned(p.getLocation()).add(AstraMath.turned(AstraMath.fanSlot(index), p.getLocation().getYaw()));
        Location eye = p.getEyeLocation();
        Vector look = eye.getDirection().normalize();
        var hit = w.rayTrace(eye, look, 64, FluidCollisionMode.NEVER, true, 0.2,
                en -> en instanceof LivingEntity && !en.getUniqueId().equals(p.getUniqueId()));
        Vector aim = hit != null ? hit.getHitPosition() : eye.toVector().add(look.clone().multiply(64));
        Vector dir = aim.subtract(from.toVector());
        if (dir.lengthSquared() < 1e-6) dir = look.clone();
        dir.normalize();
        // A spectral arrow does the flying and the hit, hidden from everyone; the pack's dagger model flies in its place.
        SpectralArrow arrow = w.spawn(from, SpectralArrow.class, a -> {
            a.setVisibleByDefault(false);
            a.setShooter(p);
            a.setPickupStatus(AbstractArrow.PickupStatus.DISALLOWED);
            a.setDamage(1.0); // replaced by astra.daggers.damage (onDaggerHit)
            a.setGlowingTicks(0);
        });
        arrow.setVelocity(dir.multiply(cfg("daggers.speed", 3.0)));
        daggerShots.put(arrow.getUniqueId(), p.getUniqueId());
        flyModel(arrow);
        GemSounds.play(plugin, "astra.daggers", from);
        if (v.thrown >= AstraMath.DAGGERS) { // the fifth: 1:30
            gl().cooldownStart(p, "daggers", v.energy);
            endVolley(p.getUniqueId(), false, false);
        }
    }

    /** The pack's Astra dagger, tip first, following its (hidden) arrow with a purple trail; stuck in a wall for a second. */
    private void flyModel(AbstractArrow arrow) {
        float scale = 0.8f;
        ItemDisplay model = arrow.getWorld().spawn(unturned(arrow.getLocation()), ItemDisplay.class, d -> {
            d.setItemStack(daggerItem());
            d.setPersistent(false);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTeleportDuration(1);
            d.setInterpolationDuration(1);
            d.setTransformation(daggerPose(arrow.getVelocity(), scale));
        });
        flying.add(model);
        new org.bukkit.scheduler.BukkitRunnable() {
            int age, stuck;
            @Override public void run() {
                if (!model.isValid() || !arrow.isValid() || ++age > 200) { finish(); return; }
                if (arrow.isInBlock()) { if (++stuck > 20) finish(); return; }
                model.teleport(unturned(arrow.getLocation()));
                arrow.getWorld().spawnParticle(Particle.DUST, arrow.getLocation(), 1, 0, 0, 0, 0, new Particle.DustOptions(PURPLE, 1f), true);
                Vector v = arrow.getVelocity();
                if (v.lengthSquared() > 1.0e-4) { model.setInterpolationDelay(0); model.setTransformation(daggerPose(v, scale)); }
            }
            private void finish() {
                if (model.isValid()) model.remove();
                flying.remove(model);
                daggerShots.remove(arrow.getUniqueId());
                if (arrow.isValid()) arrow.remove();
                cancel();
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /**
     * A dagger's hit (Chapter 3's daggerDMG): 2.5 HP true damage, a 0.4 knockback, no hurt time, and +10 s on their
     * gem's disable (it stacks). Never your own side.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDaggerHit(EntityDamageByEntityEvent e) {
        UUID shooterId = daggerShots.get(e.getDamager().getUniqueId());
        if (shooterId == null) return;
        e.setCancelled(true);
        daggerShots.remove(e.getDamager().getUniqueId());
        Vector push = e.getDamager().getVelocity().setY(0);
        e.getDamager().remove(); // a cancelled hit would bounce the arrow back
        Player shooter = Bukkit.getPlayer(shooterId);
        if (shooter == null || !(e.getEntity() instanceof LivingEntity v) || v.equals(shooter)) return;
        if (gl().blurClones() != null && gl().blurClones().isClone(v)) return;
        if (v instanceof Player o && gl().isTrusted(shooter, o)) { chat().ally(shooter, GEM); return; }
        if (v instanceof Player o)
            chat().tagDeath(o, shooter, plugin.getConfig().getString("astra.messages.death-pierced", "%s was pierced by %s"), 10_000, true);
        double dmg = cfg("daggers.damage", 2.5);
        if (plugin.flux() != null) gl().asAbility(false, () -> plugin.flux().trueHit(v, dmg, shooter));
        v.setNoDamageTicks(0);
        if (push.lengthSquared() > 1e-6 && v.isValid() && !v.isDead())
            v.setVelocity(v.getVelocity().add(push.normalize().multiply(cfg("daggers.knockback", 0.4)).setY(0.2)));
        if (v instanceof Player o) gl().stackGemDisable(o, (long) (cfg("daggers.disable-seconds", 10) * 1000), "Phantom Daggers");
    }

    /**
     * Turns the Astra dagger model (blade along +Y, tip at the top, flat face toward +Z) so the tip points along
     * {@code v} with the flat face sideways, then centres the model on the display.
     */
    static Transformation daggerPose(Vector v, float scale) {
        Vector3f tip = new Vector3f((float) v.getX(), (float) v.getY(), (float) v.getZ());
        if (tip.lengthSquared() < 1.0e-6f) tip.set(0, 1, 0);
        tip.normalize();
        Vector3f side = new Vector3f(-tip.z, 0, tip.x);
        if (side.lengthSquared() < 1.0e-6f) side.set(1, 0, 0); else side.normalize();
        Vector3f x = new Vector3f(tip).cross(side);
        Quaternionf rot = new Quaternionf().setFromNormalized(new Matrix3f(x, tip, side));
        // The model's middle sits at (8.5, 5.5, 6.5) px, not the item's centre (8, 8, 8): move it back onto the display.
        Vector3f centre = new Vector3f(-0.5f / 16, 2.5f / 16, 1.5f / 16).mul(scale).rotate(rot);
        return new Transformation(centre, rot, new Vector3f(scale, scale, scale), new Quaternionf());
    }

    private static Location unturned(Location at) {
        Location l = at.clone();
        l.setYaw(0);
        l.setPitch(0);
        return l;
    }

    // ------------------------------------------------------------------ Unbounded (A3)

    /** Hit a player (Tier 2, the daggers' cooldown, not while they're out): you ride inside them up to 15 s. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onUnbounded(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || e.getEntity().equals(p)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting()) return;
        ItemStack gem = p.getInventory().getItemInMainHand();
        if (astraIn(gem) == null || gl().isGemDisabled(p)) return;
        int energy = gems().getEnergy(gem);
        if (gems().getTier(gem) < 2 || !EnergyStage.allowsPowers(energy) || volleys.containsKey(p.getUniqueId())) return;
        if (gl().blurClones() != null && gl().blurClones().isClone(e.getEntity())) return;
        long left = gl().cooldownLeft(p, "daggers");
        if (left > 0) {
            chat().cooldown(p, GEM, "unbounded-cooldown", C + "🔮 " + G + "Unbounded " + R + "is on cooldown for " + C + "{time}", left);
            return;
        }
        if (!(e.getEntity() instanceof Player host)) {
            if (once(p)) chat().say(p, GEM, "unbounded-players", C + "🔮&c You can only unbound on &eplayers");
            return;
        }
        if (gl().isTrusted(p, host)) { if (once(p)) chat().ally(p, GEM); return; }
        if (plugin.eventRefuses(p, "unbounded")) return;
        if (plugin.inPantheonEvent(host)) { if (plugin.eventBlock() != null) plugin.eventBlock().say(p); return; } // never into an event
        if (plugin.astral() == null || !plugin.astral().startUnbounded(p, host)) return;
        e.setCancelled(true);
        chat().say(p, GEM, "unbounded", C + "🔮 " + T + "You have used " + G + "Unbounded " + T + "on &2{player}", "player", chat().name(host));
    }

    private boolean once(Player p) {
        long now = System.currentTimeMillis();
        Long last = told.put(p.getUniqueId(), now);
        return last == null || now - last >= 1000;
    }

    /** Out of Unbounded (AstralSpectate): 4:30, and everyone within 1 of where you came out has their gem disabled 25 s. */
    void unboundedEnded(Player p, SpectatorSessions.End why) {
        gl().cooldownStart(p, "daggers", "unbounded", energyOf(p));
        if (!AstraMath.haunts(why) || !p.isOnline()) return;
        double r = cfg("unbounded.haunt-radius", 1);
        int secs = (int) cfg("unbounded.haunt-seconds", 25);
        for (Player o : p.getWorld().getPlayers()) {
            if (o.equals(p) || o.getGameMode() == org.bukkit.GameMode.SPECTATOR || o.getLocation().distanceSquared(p.getLocation()) > r * r) continue;
            if (gl().isTrusted(p, o) || plugin.inPantheonEvent(o)) continue;
            gl().disableGemFor(o, secs * 1000L, "Unbounded");
            ItemStack g = null;
            for (ItemStack it : o.getInventory().getContents()) if (gems().isGem(it) && !gems().isMythic(it)) { g = it; break; }
            chat().say(p, GEM, "haunted", C + "🔮 " + T + "You haunted and disabled &e{player}&e's {gem} " + T + "for &e{seconds}s",
                    "player", chat().name(o), "gem", g == null ? "&7gem" : gemName(gems().getType(g)), "seconds", String.valueOf(secs));
        }
        GemSounds.play(plugin, "astra.haunt", p.getLocation());
    }

    /** "<colour>&lᴀsᴛʀᴀ" as Chapter 3 wrote each gem's name. */
    static String gemName(GemType t) {
        if (t == null) return "&7gem";
        String c = switch (t) {
            case ASTRA -> "&#A01FFF";
            case WEALTH -> "&#0EC912";
            case PUFF -> "&#EFEFEF";
            case SPEED -> "&#FEFD17";
            case LIFE -> "&#FE04B4";
            case STRENGTH -> "&#F10103";
            case FLUX -> "&#5ED7FF";
            case FIRE -> "&#FE8120";
            default -> "&7";
        };
        return c + "&l" + SmallCaps.of(t.name().toLowerCase(java.util.Locale.ROOT));
    }

    // ------------------------------------------------------------------ Astral Projection (A4) and Astral Void (A5): one cooldown

    /** Tier 2 right-click: at an entity it's Astral Void, anywhere else Astral Projection (AstraMath.route). */
    void rightClick(Player p, Entity at, int energy) {
        int tick = Bukkit.getCurrentTick();
        Integer last = rightTick.put(p.getUniqueId(), tick);
        if (last != null && last == tick) return; // one right-click, two events
        if (busy(p)) return;
        switch (AstraMath.route(false, true, at != null)) {
            case VOID -> astralVoid(p, at, energy);
            case PROJECTION -> projection(p, energy);
            default -> { }
        }
    }

    private void projection(Player p, int energy) {
        if (gl().cooldownLeft(p, "projection") > 0) return; // Chapter 3: silent (right-clicking the air is common)
        if (plugin.eventRefuses(p, "projection")) return;
        if (plugin.astral() == null || !plugin.astral().startProjection(p)) return;
        endVolley(p.getUniqueId(), true, true);
        gl().cooldownStart(p, "projection", "projection", energy); // 3:45 while you're out; coming back sets its own
        chat().say(p, GEM, "projection", C + "🔮 " + T + "You have activated &#c7c7c7Astral Projection");
    }

    /** Back in the body (AstralSpectate): 2:00 for a left-click back, 2:30 after a Spook or a hit on your body. */
    void projectionEnded(Player p, SpectatorSessions.End why) {
        gl().cooldownStart(p, "projection", AstraMath.projectionCooldownKey(why), energyOf(p));
    }

    private void astralVoid(Player p, Entity target, int energy) {
        if (gl().cooldownLeft(p, "projection") > 0) return; // shared with Projection; Chapter 3: silent
        gl().cooldownStart(p, "projection", "void", energy);
        chat().say(p, GEM, "void", C + "🔮 " + T + "You have activated &7Astral Void");
        GemSounds.play(plugin, "astra.astral-void", target.getLocation());
        voids.add(new VoidZone(p.getUniqueId(), target.getLocation().clone(), System.currentTimeMillis() + (long) (cfg("void.seconds", 120) * 1000)));
        pulse(voids.get(voids.size() - 1));
    }

    private void tickVoids(long now) {
        for (Iterator<VoidZone> it = voids.iterator(); it.hasNext(); ) {
            VoidZone z = it.next();
            if (now >= z.until() || z.at().getWorld() == null || Bukkit.getPlayer(z.caster()) == null) { it.remove(); continue; }
            pulse(z);
        }
    }

    /** Every 2 s: every gem not on the caster's side within 7 of the spot is disabled a little longer; the purple dome. */
    private void pulse(VoidZone z) {
        Player caster = Bukkit.getPlayer(z.caster());
        World w = z.at().getWorld();
        if (caster == null || w == null) return;
        double r = cfg("void.radius", 7);
        for (Player o : w.getPlayers()) {
            if (o.equals(caster) || o.getGameMode() == org.bukkit.GameMode.SPECTATOR || o.getLocation().distanceSquared(z.at()) > r * r) continue;
            if (gl().isTrusted(caster, o) || plugin.inPantheonEvent(o)) continue;
            gl().applyGemDisable(o, 3000L, "Astral Void"); // refreshed every 2 s while they stay
        }
        dome(z.at(), r);
    }

    /** domeparticles: purple rings stacked from 7 wide at the bottom to 1 at the top (1.3 dust, 0.3 apart). */
    private void dome(Location at, double r) {
        World w = at.getWorld();
        if (w == null) return;
        int rings = (int) Math.max(1, Math.round(r));
        for (int i = 0; i < rings; i++) {
            double rad = r - i * (r / rings), h = 1 + i;
            int n = (int) Math.max(8, Math.floor(2 * Math.PI * rad / 0.3) * Math.min(1, budget()));
            for (int k = 0; k < n; k++) {
                double a = 2 * Math.PI * k / n;
                w.spawnParticle(Particle.DUST, at.clone().add(Math.cos(a) * rad, h, Math.sin(a) * rad), 1, 0, 0, 0, 0,
                        new Particle.DustOptions(PURPLE, 1.3f), true);
            }
        }
    }
}
