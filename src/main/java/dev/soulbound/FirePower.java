package dev.soulbound;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LargeFireball;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The Fire gem as Chapter 3 had it (fire.sk, bliss.sk), decisions F1-F6:
 * passives Fire Resistance, Autosmelt (the inventory, every 15 s at full energy), Flamestrike and Fireshot (off hand,
 * 15%); Crisp (off hand, held: 18 s, radius 5, 3 HP to mobs every 4 ticks, with the land engine); Fireball
 * (left-click charges, left-click again fires: power 3-8, true damage 3-11 HP by charge); Meteor Shower (a hit: 60
 * meteors on them, sharing the Fireball's cooldown); Cozy Campfire (right-click a block: a soul campfire healing you and
 * your trusted players 4 HP a second, up to 4 at once for 7.5 minutes). No auto Flame or Fire Aspect (F6).
 */
final class FirePower implements Listener {
    private static final String GEM = "fire", C = "&#FE8120";
    static final Color ORANGE = Color.fromRGB(254, 129, 32);

    private final SoulboundGemsPlugin plugin;
    private final Random random = new Random();

    private static final class Charge { double percent; ItemDisplay ride; BossBar bar; BukkitTask task; }
    private final Map<UUID, Charge> charging = new HashMap<>();
    private record Shot(UUID owner, double percent, long at) {}
    private final Map<UUID, Shot> shots = new HashMap<>();          // a launched Fireball
    private final Map<UUID, UUID> meteors = new HashMap<>();        // a meteor -> its caster
    private record Shower(UUID caster, UUID victim, BukkitTask task) {}
    private final Map<UUID, Shower> showers = new HashMap<>();      // victim -> the shower on them
    private static final class Camp { UUID owner; Block block; long until; double radius; TextDisplay timer; }
    private final List<Camp> camps = new ArrayList<>();
    private record CrispRun(UUID caster, Location at, double radius, long until) {}
    private final List<CrispRun> crisps = new ArrayList<>();
    private final Set<UUID> crisped = new HashSet<>();
    private Shot blast;                    // the Fireball whose explosion is being resolved now
    private UUID meteorBlast;              // the caster of the meteor exploding now
    private final Set<UUID> blastHit = new HashSet<>();
    private BukkitTask task, smelter, rings;
    private long ticks;

    FirePower(SoulboundGemsPlugin plugin) { this.plugin = plugin; }

    private GemListener gl() { return plugin.listener(); }
    private GemChat chat() { return plugin.chat(); }
    private double cfg(String path, double def) { return plugin.getConfig().getDouble("fire." + path, def); }
    private double budget() { return Math.max(0.1, plugin.getConfig().getDouble("particles.budget", 1.0)); }

    void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        rings = Bukkit.getScheduler().runTaskTimer(plugin, this::campRings, 5L, 5L); // Chapter 3 redraws the campfire ring every 0.25 s
        long every = Math.max(20, Math.round(cfg("autosmelt.interval-seconds", 15) * 20));
        smelter = Bukkit.getScheduler().runTaskTimer(plugin, this::autosmelt, every, every);
    }

    void shutdown() {
        if (task != null) task.cancel();
        if (rings != null) rings.cancel();
        if (smelter != null) smelter.cancel();
        for (UUID id : new ArrayList<>(charging.keySet())) stopCharge(id);
        for (Camp c : new ArrayList<>(camps)) endCamp(c);
        for (Shower s : showers.values()) s.task.cancel();
        showers.clear();
        crisps.clear();
        crisped.clear();
    }

    // ------------------------------------------------------------------ passives (bliss.sk, S2)

    /** Every passive tick with the gem in a hand: Fire Resistance (F6: no auto Flame or Fire Aspect). */
    void passives(Player p, int energy) {
        int t = Math.max(40, plugin.getConfig().getInt("passives.tick-seconds", 2) * 20 + 40);
        if (energy > 1) p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, t, 0, true, false, false));
    }

    /** The gem in this hand, or null. */
    private ItemStack fireGem(ItemStack it) {
        return it != null && plugin.gems().isGem(it) && plugin.gems().getType(it) == GemType.FIRE ? it : null;
    }

    /** Autosmelt (F2): every 15 s, at energy 5+, the Fire gem in a hand turns the inventory's raw ores, meat and sand. */
    private void autosmelt() {
        if (!plugin.getConfig().getBoolean("fire.autosmelt.enabled", true)) return;
        Map<String, String> table = table("fire.autosmelt.items", FireMath.inventoryDefaults());
        int max = Math.max(1, (int) cfg("autosmelt.max-per-item", 128));
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (gl().isGemDisabled(p)) continue;
            PlayerInventory inv = p.getInventory();
            ItemStack gem = fireGem(inv.getItemInMainHand());
            if (gem == null) gem = fireGem(inv.getItemInOffHand());
            if (gem == null || plugin.gems().getEnergy(gem) <= 4) continue;
            Map<Material, Integer> done = new HashMap<>();
            ItemStack[] contents = inv.getStorageContents();
            for (int i = 0; i < contents.length; i++) {
                ItemStack s = contents[i];
                if (s == null || s.hasItemMeta() && plugin.gems().isGem(s)) continue;
                String to = FireMath.result(table, s.getType().name());
                Material m = to == null ? null : Material.matchMaterial(to);
                if (m == null || !m.isItem()) continue;
                int left = max - done.getOrDefault(s.getType(), 0);
                if (left <= 0) continue;
                int n = Math.min(left, s.getAmount());
                done.merge(s.getType(), n, Integer::sum);
                if (n == s.getAmount()) contents[i] = null; else s.setAmount(s.getAmount() - n);
                inv.setStorageContents(contents);
                for (ItemStack rest : inv.addItem(new ItemStack(m, n)).values()) p.getWorld().dropItemNaturally(p.getLocation(), rest);
                contents = inv.getStorageContents();
            }
        }
    }

    private Map<String, String> table(String path, Map<String, String> defaults) {
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection(path);
        if (sec == null) return defaults;
        Map<String, String> m = new HashMap<>();
        for (String k : sec.getKeys(false)) m.put(k.toLowerCase(Locale.ROOT), String.valueOf(sec.getString(k)));
        return m;
    }

    /** Flamestrike (F1): the Fire gem in your off hand at energy 3+: your hits have a 15% chance to set them alight. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFlamestrike(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v) || v.equals(p)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting()) return;
        ItemStack gem = fireGem(p.getInventory().getItemInOffHand());
        if (gem == null || plugin.gems().getEnergy(gem) <= 2 || gl().isGemDisabled(p)) return;
        if (v instanceof Player o && gl().isTrusted(p, o)) return;
        if (random.nextDouble() < cfg("flamestrike.chance", 0.15)) v.setFireTicks(Math.max(v.getFireTicks(), (int) (cfg("flamestrike.seconds", 8) * 20)));
    }

    /** Fireshot (F1): the Fire gem in your off hand at energy 4+: your arrows have a 15% chance to fly burning. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFireshot(EntityShootBowEvent e) {
        if (!(e.getEntity() instanceof Player p) || !(e.getProjectile() instanceof AbstractArrow a)) return;
        ItemStack gem = fireGem(p.getInventory().getItemInOffHand());
        if (gem == null || plugin.gems().getEnergy(gem) <= 3 || gl().isGemDisabled(p)) return;
        if (random.nextDouble() < cfg("fireshot.chance", 0.15)) a.setFireTicks(Math.max(a.getFireTicks(), 2000));
    }

    // ------------------------------------------------------------------ Fireball (F5)

    boolean charging(Player p) { return charging.containsKey(p.getUniqueId()); }

    /** Left-click with the Tier 2 gem: the first starts the charge, the next fires it. */
    void fireballClick(Player p, int energy) {
        if (charging(p)) { launch(p, energy); return; }
        long left = gl().cooldownLeft(p, "fireball");
        if (left > 0) {
            chat().cooldown(p, GEM, "fireball-cooldown", C + "🔮 &#FF686FYour &f🧨" + C + "Fireball &cis on cooldown for &e{time}", left);
            return;
        }
        chat().say(p, GEM, "fireball-charging", C + "🔮 &#B8FFFBCharging &f🧨" + C + "fireball");
        Charge c = new Charge();
        UUID id = p.getUniqueId();
        c.bar = BossBar.bossBar(Component.text(GemNames.tx("Fireball Power")), 0f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        p.showBossBar(c.bar);
        c.ride = p.getWorld().spawn(ridePoint(p), ItemDisplay.class, d -> {
            d.setItemStack(new ItemStack(Material.FIRE_CHARGE));
            d.setPersistent(false);
            d.setTeleportDuration(2);
            d.setBillboard(Display.Billboard.CENTER);
        });
        GemSounds.play(plugin, "fire.fireball-charge", p.getLocation());
        final long[] t = {0};
        c.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!p.isOnline() || p.isDead() || (fireGem(p.getInventory().getItemInMainHand()) == null && fireGem(p.getInventory().getItemInOffHand()) == null)) {
                stopCharge(id); // the gem left your hands: the charge is gone, no cooldown
                return;
            }
            if (c.ride.isValid()) c.ride.teleport(ridePoint(p));
            if (c.percent >= 100) return;
            Location at = p.getLocation().add(0, 1, 0); // Chapter 3 draws these every 2 ticks while it charges
            p.getWorld().spawnParticle(Particle.DUST, at, 10, 0.4, 0.4, 0.4, 0, new Particle.DustOptions(ORANGE, 1f), true);
            p.getWorld().spawnParticle(Particle.SMOKE, at, 4, 0.5, 0.5, 0.5, 0, null, true);
            if (++t[0] % 10 != 0) return; // the charge itself: every second (2-tick steps)
            boolean fire = fireBlock(p.getLocation().getBlock().getRelative(BlockFace.DOWN).getType()) || fireBlock(p.getLocation().getBlock().getType());
            c.percent = Math.min(100, c.percent + FireMath.chargeStep(fire));
            c.bar.progress((float) (c.percent / 100));
        }, 2L, 2L);
        charging.put(id, c);
    }

    /** A fire charge floating behind your head while you charge. */
    private static Location ridePoint(Player p) {
        Vector back = p.getLocation().getDirection().setY(0);
        if (back.lengthSquared() < 1e-6) back = new Vector(0, 0, 1);
        return p.getLocation().add(back.normalize().multiply(-0.75)).add(0, 2.3, 0);
    }

    /** fire.fireball.fire-blocks: standing on one charges faster (Chapter 3: obsidian, fire, lava, netherrack, magma). */
    private boolean fireBlock(Material m) {
        List<String> l = plugin.getConfig().getStringList("fire.fireball.fire-blocks");
        if (l.isEmpty()) l = List.of("OBSIDIAN", "FIRE", "LAVA", "NETHERRACK", "MAGMA_BLOCK");
        return l.stream().anyMatch(s -> s.equalsIgnoreCase(m.name()));
    }

    private void stopCharge(UUID id) {
        Charge c = charging.remove(id);
        if (c == null) return;
        if (c.task != null) c.task.cancel();
        if (c.ride != null) c.ride.remove();
        Player p = Bukkit.getPlayer(id);
        if (p != null) p.hideBossBar(c.bar);
    }

    private void launch(Player p, int energy) {
        Charge c = charging.get(p.getUniqueId());
        double percent = c == null ? 0 : c.percent;
        stopCharge(p.getUniqueId());
        gl().cooldownStart(p, "fireball", "fireball", energy);
        chat().say(p, GEM, "fireball", C + "🔮 &#B8FFFBYou have launched a &f🧨" + C + "fireball!");
        Vector dir = p.getEyeLocation().getDirection().normalize();
        LargeFireball fb = p.launchProjectile(LargeFireball.class, dir.clone().multiply(cfg("fireball.speed", 4)));
        fb.setDirection(dir.clone().multiply(0.1));
        fb.setIsIncendiary(false);
        fb.setYield(0);
        fb.getPersistentDataContainer().set(GemListener.ABILITY_PROJECTILE, PersistentDataType.BYTE, (byte) 1);
        shots.put(fb.getUniqueId(), new Shot(p.getUniqueId(), percent, System.currentTimeMillis()));
        GemSounds.play(plugin, "fire.fireball-launch", p.getLocation());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onImpact(ProjectileHitEvent e) {
        UUID id = e.getEntity().getUniqueId();
        Shot s = shots.remove(id);
        UUID meteorCaster = s == null ? meteors.remove(id) : null;
        if (s == null && meteorCaster == null) return;
        e.setCancelled(true);
        Location at = e.getEntity().getLocation();
        e.getEntity().remove();
        World w = at.getWorld();
        if (w == null) return;
        if (s != null) {
            Player owner = Bukkit.getPlayer(s.owner);
            blast = s;
            blastHit.clear();
            try {
                w.createExplosion(at, FireMath.power(s.percent), plugin.getConfig().getBoolean("fire.fireball.set-fire", true),
                        plugin.getConfig().getBoolean("fire.fireball.break-blocks", true), owner);
            } finally { blast = null; }
            return;
        }
        Player caster = Bukkit.getPlayer(meteorCaster);
        meteorBlast = meteorCaster;
        try {
            gl().asAbility(false, () -> w.createExplosion(at, (float) cfg("meteor.power", 1.85), false, false, caster));
        } finally { meteorBlast = null; }
    }

    /**
     * The Fireball's blast breaks nothing the Edge's slash wouldn't (EdgeBreak.cut NEVER: keep-out areas, the Pedestal,
     * reliquaries, unbreakable blocks). The blast is the player's (EntityExplodeEvent), or with no player a block's
     * (BlockExplodeEvent): either way, only while this Fireball's explosion is being resolved.
     */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFireballBlocks(org.bukkit.event.entity.EntityExplodeEvent e) {
        if (blast != null) e.blockList().removeIf(b -> EdgeBreak.cut(plugin, b) == EdgeMath.Cut.NEVER);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFireballBlocksNoOwner(org.bukkit.event.block.BlockExplodeEvent e) {
        if (blast != null) e.blockList().removeIf(b -> EdgeBreak.cut(plugin, b) == EdgeMath.Cut.NEVER);
    }

    /** ...and sets no fire in a keep-out area (or on any off-limits block). */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onFireballFire(org.bukkit.event.block.BlockIgniteEvent e) {
        if (blast == null) return;
        Block b = e.getBlock();
        if (EdgeBreak.offLimits(plugin, b) || EdgeBreak.offLimits(plugin, b.getRelative(BlockFace.DOWN))) e.setCancelled(true);
    }

    /** The Fireball's own blast: no vanilla damage; untrusted take its true damage once. A meteor's: never you or your side. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlast(EntityDamageEvent e) {
        if (blast == null && meteorBlast == null) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.BLOCK_EXPLOSION && e.getCause() != EntityDamageEvent.DamageCause.ENTITY_EXPLOSION) return;
        Entity en = e.getEntity();
        UUID owner = blast != null ? blast.owner : meteorBlast;
        Player op = Bukkit.getPlayer(owner);
        boolean ours = en.getUniqueId().equals(owner) || (op != null && en instanceof Player o && gl().isTrusted(op, o))
                || (gl().blurClones() != null && gl().blurClones().isClone(en));
        if (meteorBlast != null) { if (ours) e.setCancelled(true); return; }
        e.setCancelled(true);
        if (ours || !(en instanceof LivingEntity v) || !blastHit.add(v.getUniqueId())) return;
        double hp = FireMath.trueDamage(blast.percent);
        chat().tagDeath(v, op, plugin.getConfig().getString("fire.fireball.death-message", "%s ate a fireball from %s"), 3000);
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (v.isValid() && plugin.flux() != null) gl().asAbility(false, () -> plugin.flux().trueHit(v, hp, op));
        });
    }

    // ------------------------------------------------------------------ Meteor Shower (a hit; shares the Fireball's cooldown)

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMeteorHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v) || v.equals(p)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting() || charging(p)) return;
        ItemStack gem = fireGem(p.getInventory().getItemInMainHand());
        if (gem == null || plugin.gems().getTier(gem) < 2 || gl().isGemDisabled(p)) return;
        int energy = plugin.gems().getEnergy(gem);
        if (!EnergyStage.allowsPowers(energy)) return;
        if (gl().blurClones() != null && gl().blurClones().isClone(v)) return;
        if (v instanceof Player o && gl().isTrusted(p, o)) { chat().ally(p, GEM); return; }
        if (showers.containsKey(v.getUniqueId())) return; // one shower on someone at a time
        long left = gl().cooldownLeft(p, "fireball");
        if (left > 0) {
            chat().cooldown(p, GEM, "meteor-cooldown", C + "🔮 &#FF686FYour &f🧨" + C + "Meteor Shower &cis on cooldown for &e{time}", left);
            return;
        }
        gl().cooldownStart(p, "fireball", "meteor", energy);
        if (v instanceof Player o) chat().say(o, GEM, "meteor-affected", C + "🔮 {player} &#B8FFFBis raining a &f🧨" + C + "Meteor Shower &#B8FFFBon you!", "player", chat().name(p));
        chat().say(p, GEM, "meteor", C + "🔮 &#B8FFFBYou have summoned a &f🧨" + C + "Meteor Shower &#B8FFFBon {player}!", "player", chat().name(v));
        int count = Math.max(1, (int) cfg("meteor.count", 60));
        long gap = Math.max(1, Math.round(cfg("meteor.gap-seconds", 0.5) * 20));
        chat().tagDeath(v, p, plugin.getConfig().getString("fire.meteor.death-message", "%s was caught in %s's meteor shower"), count * gap * 50 + 5000);
        UUID vid = v.getUniqueId(), pid = p.getUniqueId();
        final int[] n = {0};
        BukkitTask t = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (n[0]++ >= count || !v.isValid() || v.isDead()) { Shower s = showers.remove(vid); if (s != null) s.task.cancel(); return; }
            Location at = v.getLocation().add(random.nextDouble() * 4 - 2, cfg("meteor.height", 10), random.nextDouble() * 4 - 2);
            Vector down = new Vector(0, -1, 0);
            LargeFireball fb = v.getWorld().spawn(at, LargeFireball.class, f -> {
                f.setIsIncendiary(false);
                f.setYield(0);
                f.setDirection(down.clone().multiply(0.1));
                f.setVelocity(down);
                f.getPersistentDataContainer().set(GemListener.ABILITY_PROJECTILE, PersistentDataType.BYTE, (byte) 1);
            });
            meteors.put(fb.getUniqueId(), pid);
        }, 0L, gap);
        showers.put(vid, new Shower(pid, vid, t));
    }

    /** While it rains on someone, nobody breaks blocks within 13 of them (Chapter 3). */
    @EventHandler(ignoreCancelled = true)
    public void onBreakNearShower(BlockBreakEvent e) {
        double r = cfg("meteor.no-break-radius", 13);
        for (Shower s : showers.values()) {
            Entity v = Bukkit.getEntity(s.victim);
            if (v != null && v.getWorld().equals(e.getBlock().getWorld()) && v.getLocation().distanceSquared(e.getBlock().getLocation()) <= r * r) {
                e.setCancelled(true);
                return;
            }
        }
    }

    // ------------------------------------------------------------------ Cozy Campfire (F3)

    /** Right-click a block with the Tier 2 gem: a soul campfire on top of it. */
    void cozy(Player p, Block clicked, int energy) {
        if (clicked == null) return;
        Block place = clicked.getRelative(BlockFace.UP);
        if (!place.getType().isAir()) return; // Chapter 3: only onto open air
        long left = gl().cooldownLeft(p, "cozy");
        if (left > 0) {
            chat().cooldown(p, GEM, "cozy-cooldown", C + "🔮 &#FF686FYour &f🥾&eCozy Campfire &cis on cooldown for &e{time}", left);
            return;
        }
        gl().cooldownStart(p, "cozy", energy);
        place.setType(Material.SOUL_CAMPFIRE, false);
        if (place.getBlockData() instanceof org.bukkit.block.data.type.Campfire cf) { cf.setLit(true); place.setBlockData(cf, false); }
        chat().say(p, GEM, "cozy", C + "🔮 &#B8FFFBYou have used &f🥾&eCozy Campfire &#B8FFFBskill!");
        GemSounds.play(plugin, "fire.cozy-campfire", p.getLocation());
        List<Camp> mine = new ArrayList<>();
        for (Camp c : camps) if (c.owner.equals(p.getUniqueId())) mine.add(c);
        int max = Math.max(1, (int) cfg("cozy.max", 4));
        for (int i = 0; i <= mine.size() - max; i++) endCamp(mine.get(i)); // the oldest go first
        Camp c = new Camp();
        c.owner = p.getUniqueId();
        c.block = place;
        c.until = System.currentTimeMillis() + (long) (cfg("cozy.minutes", 7.5) * 60_000);
        c.radius = FireMath.cozyRadius(energy) * cfg("cozy.radius", 5.5) / 5.5;
        c.timer = place.getWorld().spawn(place.getLocation().add(0.5, 1.4, 0.5), TextDisplay.class, d -> {
            d.setPersistent(false);
            d.setBillboard(Display.Billboard.CENTER);
        });
        camps.add(c);
        campTick(c, System.currentTimeMillis());
    }

    boolean hasCamp(Player p) {
        for (Camp c : camps) if (c.owner.equals(p.getUniqueId())) return true;
        return false;
    }

    private void endCamp(Camp c) {
        camps.remove(c);
        if (c.timer != null) c.timer.remove();
        if (c.block.getType() == Material.SOUL_CAMPFIRE) c.block.setType(Material.AIR, false);
    }

    /** Every second: the countdown and 4 HP (and food, below full) for the owner and their trusted players inside. */
    private void campTick(Camp c, long now) {
        long left = c.until - now;
        if (c.timer != null && c.timer.isValid()) c.timer.text(Component.text("§a" + HudStatus.time(left)));
        World w = c.block.getWorld();
        Location mid = c.block.getLocation().add(0.5, 0.4, 0.5);
        Player owner = Bukkit.getPlayer(c.owner);
        double heal = cfg("cozy.heal", 4), food = cfg("cozy.food", 8);
        for (Player o : w.getPlayers()) {
            if (o.isDead() || o.getLocation().distanceSquared(mid) > c.radius * c.radius) continue;
            if (!o.getUniqueId().equals(c.owner) && (owner == null || !gl().isTrusted(owner, o))) continue;
            double max = o.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH) == null ? 20 : o.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
            o.setHealth(Math.min(max, o.getHealth() + heal));
            if (o.getFoodLevel() < 20) o.setFoodLevel((int) Math.min(20, o.getFoodLevel() + food));
            Location head = o.getLocation().add(0, 1, 0);
            w.spawnParticle(Particle.DUST, head, 5, 0.3, 0.4, 0.3, 0, new Particle.DustOptions(ORANGE, 1f), true);
            w.spawnParticle(Particle.HAPPY_VILLAGER, head, 5, 0.3, 0.4, 0.3, 0, null, true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCampBreak(BlockBreakEvent e) {
        for (Camp c : new ArrayList<>(camps)) {
            if (!c.block.equals(e.getBlock())) continue;
            e.setDropItems(false); // no free soul soil
            endCamp(c);
        }
    }

    // ------------------------------------------------------------------ Crisp (F4: Chapter 3's numbers, the land engine)

    /** Off hand, held right-click: 18 s round where you stand. The cooldown runs from when it ends. */
    void crisp(Player p, int energy) {
        long left = gl().cooldownLeft(p, "crisp");
        if (left > 0) {
            chat().cooldown(p, GEM, "crisp-cooldown", C + "🔮 &f🥾&#FF686FCrisp is on cooldown for {time}", left);
            return;
        }
        double seconds = Math.max(1, cfg("crisp.seconds", 18)), r = Math.max(1, cfg("crisp.radius", 5));
        gl().cooldownStart(p, "crisp", energy, (long) (seconds * 1000));
        chat().say(p, GEM, "crisp", C + "🔮&#FF686F You used &f🥾" + C + "Crisp Ability");
        GemSounds.play(plugin, "fire.crisp", p.getLocation());
        if (plugin.crisp() != null) plugin.crisp().cast(p);
        Location at = p.getLocation().clone();
        CrispRun run = new CrispRun(p.getUniqueId(), at, r, System.currentTimeMillis() + (long) (seconds * 1000));
        crisps.add(run);
        int steps = (int) Math.round(seconds * 5); // every 4 ticks
        double damage = cfg("crisp.mob-damage", 3);
        final int[] i = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, t -> {
            if (i[0]++ >= steps || at.getWorld() == null) {
                t.cancel();
                crisps.remove(run);
                crisped.removeIf(id -> crisps.stream().noneMatch(cr -> cr.caster.equals(id))); // tidy: the flags go with the last Crisp
                return;
            }
            crispRing(at, r);
            Player caster = Bukkit.getPlayer(run.caster);
            for (Entity en : at.getWorld().getNearbyEntities(at, r, r, r)) {
                if (en instanceof Item || en instanceof ArmorStand || !(en instanceof LivingEntity v) || en.getUniqueId().equals(run.caster)) continue;
                if (en.getLocation().distanceSquared(at) > r * r) continue;
                if (gl().blurClones() != null && gl().blurClones().isClone(en)) continue;
                if (en instanceof Player o) {
                    if (caster != null && gl().isTrusted(caster, o)) continue;
                    crisped.add(o.getUniqueId());
                    chat().tagDeath(o, caster, plugin.getConfig().getString("fire.crisp.death-message", "%s was set ablaze by %s"), 5000, true);
                    if (i[0] % 15 == 0) o.setFoodLevel(Math.max(0, o.getFoodLevel() - 1)); // B12: Chapter 3's hunger drain, every 3 s
                } else if (caster != null) {
                    gl().asAbility(false, () -> v.damage(damage, caster)); // Chapter 3: 1.5 hearts, hurt time limits it
                }
            }
        }, 0L, 4L);
    }

    /** CrispCircle: an orange dust and a flame on every point, 0.5 apart, 0.2 up (Chapter 3, every 4 ticks). */
    private void crispRing(Location at, double r) {
        C3Fx.ring(at.clone().add(0, 0.2, 0), r, 0.5, new Particle.DustOptions(ORANGE, 1f), Particle.FLAME, budget());
    }

    /** The campfire ring (dustparticlering2: size 1.3 dust, 0.3 apart) every 0.25 s, as Chapter 3 redraws it. */
    private void campRings() {
        for (Camp c : camps) {
            if (c.block.getType() != Material.SOUL_CAMPFIRE || !c.block.getWorld().isChunkLoaded(c.block.getX() >> 4, c.block.getZ() >> 4)) continue;
            C3Fx.dustRing2(c.block.getLocation().add(0.5, 0, 0.5), ORANGE, 0.4, c.radius, budget());
        }
    }

    /** B12, as intended: what drops inside a running Crisp comes out smelted. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrispDrop(ItemSpawnEvent e) {
        if (crisps.isEmpty()) return;
        Location l = e.getLocation();
        for (CrispRun c : crisps) {
            if (!l.getWorld().equals(c.at.getWorld()) || l.distanceSquared(c.at) > c.radius * c.radius) continue;
            ItemStack s = e.getEntity().getItemStack();
            if (plugin.gems().isGem(s)) return;
            String to = FireMath.result(table("fire.crisp.smelt", FireMath.crispDefaults()), s.getType().name());
            Material m = to == null ? null : Material.matchMaterial(to);
            if (m != null && m.isItem()) e.getEntity().setItemStack(new ItemStack(m, s.getAmount()));
            return;
        }
    }

    // ------------------------------------------------------------------ upkeep

    private void tick() {
        long now = System.currentTimeMillis();
        for (Camp c : new ArrayList<>(camps)) {
            if (now >= c.until || c.block.getType() != Material.SOUL_CAMPFIRE) { endCamp(c); continue; }
            if (c.block.getWorld().isChunkLoaded(c.block.getX() >> 4, c.block.getZ() >> 4)) campTick(c, now);
        }
        if (++ticks % 30 == 0) { // fireballs that flew off and never landed
            shots.values().removeIf(s -> now - s.at > 60_000);
            for (Iterator<UUID> it = meteors.keySet().iterator(); it.hasNext(); ) if (Bukkit.getEntity(it.next()) == null) it.remove();
        }
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) { stopCharge(e.getEntity().getUniqueId()); crisped.remove(e.getEntity().getUniqueId()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { stopCharge(e.getPlayer().getUniqueId()); }
}
