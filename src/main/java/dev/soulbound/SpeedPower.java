package dev.soulbound;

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
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Speed as in Chapter 3 (speed.sk, decisions SP1-SP4, S2, S3, S5): the passives by energy, Thunder Step and both Speedy
 * Storms (20 s of real lightning, or 30 s of attack speed for your side); Blur is the server's own replica combo.
 */
final class SpeedPower implements Listener {
    private static final Color YELLOW = Color.fromRGB(254, 253, 23);
    private static final String GEM = "speed", C = "&#FEFD17";
    private final SoulboundGemsPlugin plugin;
    private final NamespacedKey attackKey;
    private final Random random = new Random();

    private final Map<UUID, Long> armedUntil = new HashMap<>();   // Blur: your next hit starts it
    private final Map<UUID, Integer> armedEnergy = new HashMap<>(); // ...at the energy it was armed at
    private final Map<UUID, Chain> chains = new HashMap<>();      // caster -> their Blur under way
    private final Map<UUID, Integer> fullSwing = new HashMap<>();  // caster -> the tick of their last full-charge swing
    private final Map<UUID, Storm> storms = new HashMap<>();      // caster -> their storm
    private final Map<UUID, UUID> bolts = new HashMap<>();        // a storm's lightning -> its caster
    private final Map<UUID, Long> attackUntil = new HashMap<>();  // the group storm's attack speed
    private final Map<UUID, Long> lastStormClick = new HashMap<>();

    private record Storm(Location at, long until) {}

    SpeedPower(SoulboundGemsPlugin plugin) {
        this.plugin = plugin;
        this.attackKey = new NamespacedKey(plugin, "speed_storm_attack");
    }

    private GemListener gl() { return plugin.listener(); }
    private GemChat chat() { return plugin.chat(); }
    private double cfg(String path, double def) { return plugin.getConfig().getDouble("speed." + path, def); }
    private int cfgI(String path, int def) { return plugin.getConfig().getInt("speed." + path, def); }

    void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::blurTick, 1L, 1L);
    }

    void shutdown() {
        for (UUID id : new HashSet<>(attackUntil.keySet())) { Player p = Bukkit.getPlayer(id); if (p != null) attack(p, false); }
        attackUntil.clear();
        storms.clear();
        bolts.clear();
    }

    private void tick() {
        long now = System.currentTimeMillis();
        attackUntil.entrySet().removeIf(en -> {
            if (en.getValue() > now) return false;
            Player p = Bukkit.getPlayer(en.getKey());
            if (p != null) attack(p, false);
            return true;
        });
        storms.values().removeIf(s -> s.until <= now);
        if (storms.isEmpty()) bolts.clear();
    }

    // ------------------------------------------------------------------ passives (bliss.sk, S2: Chapter 3's energy thresholds)

    /** Every passive tick with the gem in a hand: Speed, Dolphin's Grace, the inventory's Efficiency and Soul Speed. */
    void passives(Player p, int tier, int energy, boolean offhand) {
        int ticks = Math.max(40, plugin.getConfig().getInt("passives.tick-seconds", 2) * 20 + 40);
        boolean t2 = tier >= 2;
        if (energy > 1 && !plugin.eventBlocks(p, "speed-passive")) // a Pantheon event (Motion): no passive Speed
            p.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, ticks, t2 ? 1 : 0, true, false, false)); // T2 Speed II
        if (energy > 3) // SP2: with any boots (Chapter 3 needed the boots slot empty)
            p.addPotionEffect(new PotionEffect(PotionEffectType.DOLPHINS_GRACE, ticks, t2 ? 1 : 0, true, false, false));
        int eff = SpeedMath.efficiency(tier, energy), soul = SpeedMath.soulSpeed(tier, energy);
        for (ItemStack it : p.getInventory().getContents()) {
            if (it == null || plugin.gems().isGem(it)) continue;
            String n = it.getType().name();
            if (eff > 0 && diggingTool(it.getType())
                    && it.getEnchantmentLevel(Enchantment.EFFICIENCY) < eff) it.addUnsafeEnchantment(Enchantment.EFFICIENCY, eff);
            if (soul > 0 && n.endsWith("_BOOTS") && it.getEnchantmentLevel(Enchantment.SOUL_SPEED) < soul)
                it.addUnsafeEnchantment(Enchantment.SOUL_SPEED, soul);
        }
        // the swim trail: off hand, swimming without Depth Strider, a yellow dot behind you every 2 s
        if (offhand && p.isSwimming()) {
            ItemStack boots = p.getInventory().getBoots();
            if (boots == null || boots.getEnchantmentLevel(Enchantment.DEPTH_STRIDER) == 0) {
                Location at = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(-0.5)).add(0, 0.2, 0);
                p.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, new Particle.DustOptions(YELLOW, 1f), true);
            }
        }
    }

    // ------------------------------------------------------------------ Thunder Step (the ability)

    /** Off hand: swap places with the entity you look at, or a push forward at 1.5 (SP3: no Chapter 1-2 cooldown cut). */
    void thunderStep(Player p, int energy) {
        long left = gl().cooldownLeft(p, "thunderstep");
        if (left > 0) { chat().cooldown(p, GEM, "thunderstep-cooldown", C + "🔮 &#FF686FThunder Step is on cooldown for {time}", left); return; }
        if (plugin.eventRefuses(p, "thunderstep")) return;
        gl().cooldownStart(p, "thunderstep", energy);
        Location from = p.getLocation().clone();
        Entity target = p.getTargetEntity(Math.max(1, cfgI("thunder-step.target-range", 20)));
        if (target != null && swappable(target)) {
            Location theirs = target.getLocation().clone();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || !target.isValid()) return;
                Location mine = from.clone();
                mine.setYaw(target.getLocation().getYaw()); mine.setPitch(target.getLocation().getPitch());
                Location to = theirs.clone();
                to.setYaw(p.getLocation().getYaw()); to.setPitch(p.getLocation().getPitch());
                target.teleport(mine);
                p.teleport(to);
                p.setFallDistance(0);
                target.setFallDistance(0);
            }, 2L);
        } else {
            p.setVelocity(p.getLocation().getDirection().normalize().multiply(cfg("thunder-step.push", 1.5)));
        }
        cloudRing(p);
        GemSounds.play(plugin, "speed.thunderstep", p.getLocation());
        chat().say(p, GEM, "thunderstep", C + "🔮 &#B8FFFBYou activated &#FF686FThunder Step");
        if (target != null && swappable(target)) { // Chapter 3 draws it only for a swap: from where you were to where they were
            Location theirs = target.getLocation().clone();
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) sparkLine(from.clone().add(0, 1, 0), theirs.add(0, 1, 0)); }, 5L);
        }
    }

    /** Chapter 3 swaps with any entity; here never a player in an event or in spectator. */
    private boolean swappable(Entity e) {
        if (e instanceof Player o) return !plugin.inPantheonEvent(o) && !plugin.isInSoulboundEvent(o) && o.getGameMode() != GameMode.SPECTATOR;
        return e instanceof LivingEntity && !(gl().blurClones().isClone(e));
    }

    /**
     * thunderStep: a ring of cloud standing up across you, 1 up: 360 clouds, one a degree, each from 0.1 out flying
     * outwards (a zero-count particle: offset 2 is its direction, extra 0.1 its speed), 50 a tick.
     */
    private void cloudRing(Player p) {
        Location c = p.getLocation().add(0, 1, 0);
        Vector side = p.getLocation().getDirection().setY(0);
        if (side.lengthSquared() < 1e-6) side = new Vector(1, 0, 0);
        side = new Vector(-side.getZ(), 0, side.getX()).normalize(); // to your left
        Vector[] ab = {side, new Vector(0, 1, 0)};
        int step = budget() >= 1 ? 1 : 2;
        for (int k = 0; k * 50 < 360; k++) {
            final int from = k * 50 + 1;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                for (int deg = from; deg < from + 50 && deg <= 360; deg += step) {
                    double t = Math.toRadians(deg);
                    Vector dir = ab[0].clone().multiply(Math.cos(t)).add(ab[1].clone().multiply(Math.sin(t)));
                    Vector off = dir.clone().multiply(2);
                    c.getWorld().spawnParticle(Particle.CLOUD, c.clone().add(dir.multiply(0.1)), 0, off.getX(), off.getY(), off.getZ(), 0.1, null, true);
                }
            }, k);
        }
    }

    private double budget() { return Math.max(0.1, plugin.getConfig().getDouble("particles.budget", 1.0)); }

    /** Chapter 3's blurPart: 2 electric sparks every 0.2 blocks from one spot to the next. */
    private void sparkLine(Location a, Location b) {
        if (a.getWorld() == null || !a.getWorld().equals(b.getWorld())) return;
        Vector step = b.toVector().subtract(a.toVector());
        double len = step.length();
        if (len < 0.01) return;
        double spacing = 0.2 / Math.min(1, budget());
        step.normalize().multiply(spacing);
        Location at = a.clone();
        for (int i = 0, n = (int) Math.floor(len / spacing); i < n; i++, at.add(step))
            a.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at, 2, 0, 0, 0, 0.001, null, true);
    }

    // ------------------------------------------------------------------ Blur

    /**
     * A Blur under way: its victim, the energy it was armed at, how many uninterrupted hits so far and the last one, the
     * replicas still to come in line ({n, k, damage}: spot k of the n that hit brought), the ticks until the next one's
     * turn, and whether the target's last hit was a replica's.
     */
    private static final class Chain {
        final UUID victim;
        final int energy;
        final java.util.ArrayDeque<double[]> queue = new java.util.ArrayDeque<>();
        int hits, wait, countedTick = -1; // countedTick: the swing that last counted (a sweep of it counts once)
        boolean replicaLast;
        long lastHit;
        Chain(UUID victim, int energy) { this.victim = victim; this.energy = energy; }
    }

    /** Left-click with the Tier 2 gem in your main hand (not on an entity): your next hit within 5 s starts Blur. */
    void armBlur(Player p, int energy) {
        if (chains.containsKey(p.getUniqueId())) return; // already blurring: it runs until it's broken
        long left = gl().cooldownLeft(p, "blur");
        if (left > 0) { chat().cooldown(p, GEM, "blur-cooldown", C + "🔮 &#FFADADYour &f🎯&#FEFD17Blur &#FFADADskill is on cooldown for &#FEFD17{time}", left); return; }
        if (plugin.eventRefuses(p, "blur")) return;
        long until = System.currentTimeMillis() + (long) (cfg("blur.armed-seconds", 5) * 1000);
        armedUntil.put(p.getUniqueId(), until);
        armedEnergy.put(p.getUniqueId(), energy);
        p.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, p.getLocation().add(0, 1, 0), 5, 0.5, 0.5, 0.5, 0.00001, null, true);
        chat().say(p, GEM, "blur-armed", C + "Your next hit will inflict Blur!");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Long u = armedUntil.get(p.getUniqueId());
            if (u == null || u != until) return; // used, or armed again
            armedUntil.remove(p.getUniqueId());
            armedEnergy.remove(p.getUniqueId());
            if (p.isOnline()) chat().say(p, GEM, "blur-unarmed", "&f🎯" + C + "Blur Unreadied, You took too long"); // B19: "Unredied"
        }, Math.max(1, (long) (cfg("blur.armed-seconds", 5) * 20)));
    }

    boolean blurArmed(Player p) { Long u = armedUntil.get(p.getUniqueId()); return u != null && u > System.currentTimeMillis(); }

    /** A Blur of this caster's is under way (the HUD shows it as active; the cooldown waits for it to end). */
    boolean blurring(UUID owner) { return chains.containsKey(owner); }

    /**
     * Your full-charge hit (a sweep of one counts) while armed starts Blur on that target; every uninterrupted full-charge
     * hit on it brings one replica more (1, 2, 3... up to blur.max-replicas, 6), each striking for half that hit's damage
     * (blur.replica-damage). They join the line and strike one after another from the next tick, blur.replica-gap-ticks
     * apart (blurTick). A weaker hit that lands does its own damage and keeps the combo going, but adds no hit and no
     * replicas (no spam-clicking it up). Read at MONITOR, so the damage is the hit as it finally lands; other targets
     * don't count and don't break it.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlurHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v)) return;
        if (!SpeedMath.blurHit(e.getCause().name()) || gl().abilityHitting() || gl().blurClones().isClone(v)) return;
        UUID id = p.getUniqueId();
        int tick = Bukkit.getCurrentTick();
        boolean full = SpeedMath.countedSwing(fullSwing.get(id), tick); // this attack's swing was at full charge (onBlurSwing)
        Chain c = chains.get(id);
        if (c == null) {
            if (!blurArmed(p)) return;
            if (v instanceof Player o && gl().isTrusted(p, o)) { chat().ally(p, GEM); return; } // stays armed
            if (!full) return; // a weak hit doesn't start it: still armed
            armedUntil.remove(id);
            Integer energy = armedEnergy.remove(id);
            c = new Chain(v.getUniqueId(), energy == null ? 5 : energy);
            chains.put(id, c);
            chat().say(v instanceof Player ? (Player) v : null, GEM, "blur-affected", C + "🔮 &#B8FFFBYou have been affected by &f🎯" + C + "Blur &#B8FFFBby " + C + "{player}", "player", chat().name(p));
            chat().say(p, GEM, "blur-used", C + "🔮 &#B8FFFBYou have used &f🎯" + C + "Blur &#B8FFFBon " + C + "{player}", "player", chat().name(v));
        } else if (!c.victim.equals(v.getUniqueId())) return;
        c.lastHit = System.currentTimeMillis(); // any hit that lands keeps the combo alive
        if (!full || c.countedTick == tick) return; // a weaker hit: its own damage only, no hit and no replicas
        c.countedTick = tick;
        c.hits++;
        int n = SpeedMath.replicas(c.hits, cfgI("blur.max-replicas", 6));
        double damage = SpeedMath.replicaDamage(e.getDamage(), cfg("blur.replica-damage", 0.5));
        c.replicaLast = false;
        if (c.queue.isEmpty()) c.wait = 1; // the first one the tick after your hit
        for (int k = 0; k < n; k++) c.queue.add(new double[] {n, k, damage});
    }

    /** Hit back by Blur's target (a hit, its arrow, its power; never Thorns): Blur ends and the cooldown starts. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlurHitBack(EntityDamageByEntityEvent e) {
        Chain c = chains.get(e.getEntity().getUniqueId());
        if (c == null || e.getCause() == EntityDamageEvent.DamageCause.THORNS) return;
        Entity by = e.getDamager() instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Entity s ? s : e.getDamager();
        if (!c.victim.equals(by.getUniqueId())) return;
        endBlur(e.getEntity().getUniqueId(), "blur-interrupted",
                C + "🔮 &f🎯" + C + "Blur &#FFADADwas broken by " + C + "{player} &7({hits} hits)", chat().name(by));
    }

    /** Blur is over: the cooldown starts now (at the energy it was armed at) and you're told how far it got. */
    private void endBlur(UUID id, String key, String line, String by) {
        Chain c = chains.remove(id);
        if (c == null) return;
        Player p = Bukkit.getPlayer(id);
        if (p == null) return;
        gl().cooldownStart(p, "blur", c.energy);
        chat().say(p, GEM, key, line, "player", by == null ? "" : by, "hits", String.valueOf(c.hits));
    }

    /**
     * Every tick: the next replica in line strikes when its turn comes (one every blur.replica-gap-ticks). A Blur ends
     * when either of you dies, leaves or changes world, or when no replicas are left to come and you haven't hit the
     * target for combo-gap-seconds. Being hit back ends it at once, and the replicas still to come with it.
     */
    private void blurTick() {
        if (chains.isEmpty()) return;
        long gap = (long) (cfg("blur.combo-gap-seconds", 3) * 1000), now = System.currentTimeMillis();
        for (Map.Entry<UUID, Chain> en : new java.util.ArrayList<>(chains.entrySet())) {
            Player p = Bukkit.getPlayer(en.getKey());
            Entity v = Bukkit.getEntity(en.getValue().victim);
            Chain c = en.getValue();
            boolean gone = p == null || p.isDead() || v == null || v.isDead() || !v.isValid() || !v.getWorld().equals(p.getWorld());
            if (!gone && !c.queue.isEmpty()) {
                if (--c.wait <= 0 && v instanceof LivingEntity lv) {
                    double[] r = c.queue.poll();
                    replica(p, lv, c, (int) r[0], (int) r[1], r[2]);
                    c.wait = Math.max(1, cfgI("blur.replica-gap-ticks", 2));
                }
                continue;
            }
            if (gone || now - c.lastHit > gap)
                endBlur(en.getKey(), "blur-ended", C + "🔮 &f🎯" + C + "Blur &#B8FFFBended &7({hits} hits)", null);
        }
    }

    /**
     * One replica, in its turn: it appears round the target (spot {@code k} of the {@code n} its hit brought;
     * BlurClones: a Citizens NPC, armour stand fallback), joined to you by a crackling yellow bolt, and strikes the moment
     * it's there for {@code damage} (armour counts, as it did on your hit). It clears the frames left by the hit before
     * it, so it always lands; it knocks the target back like a hit from you and leaves its own frames, which your own
     * next hit ignores (onBlurSwing).
     */
    private void replica(Player p, LivingEntity v, Chain c, int n, int k, double damage) {
        Location[] spots = SpeedMath.replicaSpots(v.getLocation(), p.getLocation(), n, cfg("blur.replica-distance", 2.0));
        Location at = spots[Math.min(k, spots.length - 1)];
        gl().blurClones().strikeAt(p, v, at, Math.max(3, cfgI("blur.clone-ticks", 8)));
        bolt(p.getLocation().add(0, 1.1, 0), at.clone().add(0, 1.1, 0));
        for (int t = 1, bolt = Math.max(1, cfgI("blur.bolt-ticks", 4)); t < bolt; t++)
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && p.getWorld().equals(at.getWorld())) bolt(p.getLocation().add(0, 1.1, 0), at.clone().add(0, 1.1, 0));
            }, t);
        chat().tagDeath(v, p, plugin.getConfig().getString("speed.blur.death-message", "%s couldn't keep up with %s"), 2000);
        v.setNoDamageTicks(0);
        gl().beamHit(v, damage, p); // raw HP, armour counts, the hit's own knockback; its frames stay
        c.replicaLast = true;
        thunder(v, at, k == 0);
        GemSounds.play(plugin, "speed.blur", v.getLocation());
    }

    /**
     * Right before an attack (the charge is read here, before the attack resets it): a full-charge swing (0.9 or more,
     * SpeedMath.FULL_CHARGE) is remembered for this tick, so onBlurHit counts it (and a sweep of it); and if it's at
     * your Blur target, frames a replica left are cleared so your hit lands in full. A weaker swing gets neither: it
     * lands or not as vanilla decides, and never counts.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlurSwing(io.papermc.paper.event.player.PrePlayerAttackEntityEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        float charge = e.getPlayer().getAttackCooldown();
        if (SpeedMath.fullCharge(charge)) fullSwing.put(id, Bukkit.getCurrentTick()); else fullSwing.remove(id);
        Chain c = chains.get(id);
        if (c == null || !e.willAttack() || !(e.getAttacked() instanceof LivingEntity v) || !c.victim.equals(v.getUniqueId())) return;
        if (!SpeedMath.clearReplicaFrames(c.replicaLast, charge)) return;
        v.setNoDamageTicks(0);
        c.replicaLast = false;
    }

    /**
     * The thunder (speed.blur.thunder): a lightning bolt, the look and the thunderclap only (no damage, no fire, nobody
     * set alight). victim: on the target with the first replica of each hit; replicas: on every replica.
     */
    private void thunder(LivingEntity v, Location replica, boolean first) {
        switch (SpeedMath.thunderMode(plugin.getConfig().getString("speed.blur.thunder", "victim"))) {
            case "victim" -> { if (first) v.getWorld().strikeLightningEffect(v.getLocation()); }
            case "replicas" -> v.getWorld().strikeLightningEffect(replica);
            default -> { }
        }
    }

    /** The yellow electric bolt: a fresh jagged line every tick, yellow dust along it and a spark at each kink. */
    private void bolt(Location a, Location b) {
        if (a.getWorld() == null || !a.getWorld().equals(b.getWorld())) return;
        java.util.List<Vector> pts = SpeedMath.jagged(a.toVector(), b.toVector(), 0.7, cfg("blur.bolt-jag", 0.35), random);
        Particle.DustOptions dust = new Particle.DustOptions(YELLOW, 0.7f);
        double spacing = 0.15 / Math.min(1, budget());
        for (int i = 1; i < pts.size(); i++) {
            Vector from = pts.get(i - 1), step = pts.get(i).clone().subtract(from);
            double len = step.length();
            if (len < 1e-6) continue;
            step.multiply(spacing / len);
            Vector at = from.clone();
            for (int k = 0, m = (int) Math.ceil(len / spacing); k < m; k++, at.add(step))
                a.getWorld().spawnParticle(Particle.DUST, at.getX(), at.getY(), at.getZ(), 1, 0, 0, 0, 0, dust, true);
            if (i < pts.size() - 1) a.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, from.getX(), from.getY(), from.getZ(), 1, 0, 0, 0, 0, null, true);
        }
    }

    // ------------------------------------------------------------------ Speedy Storm (SP4)

    /** Right-click with the Tier 2 gem: at an entity, the group storm (attack speed); anywhere else, the lightning storm. */
    void storm(Player p, int energy, Entity target) {
        long now = System.currentTimeMillis();
        Long last = lastStormClick.put(p.getUniqueId(), now);
        if (last != null && now - last < 150) return; // one click can reach here twice (on an entity, then in the air)
        long left = gl().cooldownLeft(p, "storm");
        if (left > 0) { chat().cooldown(p, GEM, "storm-cooldown", C + "🔮 &#FFADADYour &f🌩" + C + "Speedy Storm &#FFADADskill is on cooldown for " + C + "{time}", left); return; }
        if (plugin.eventRefuses(p, "speedy-storm")) return;
        gl().cooldownStart(p, "storm", energy);
        GemSounds.play(plugin, "speed.speedy-storm", p.getLocation());
        if (target != null) groupStorm(p, target.getLocation());
        else lightningStorm(p);
    }

    /** 🧑: 20 s of real lightning round where you stood; struck yourself: Speed VI; anyone else not trusted: stunned 3 s. */
    private void lightningStorm(Player p) {
        Location at = p.getLocation().clone();
        int seconds = Math.max(1, cfgI("storm.seconds", 20));
        storms.put(p.getUniqueId(), new Storm(at, System.currentTimeMillis() + seconds * 1000L + 4000L));
        chat().say(p, GEM, "storm", C + "🔮 &#B8FFFBYou summoned a &f🌩" + C + "speed storm");
        int lead = rings(at);
        double spread = cfg("storm.spread", 5);
        for (int s = 0; s < seconds; s++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                World w = at.getWorld();
                if (w == null) return;
                Location hit = at.clone().add((random.nextDouble() * 2 - 1) * spread, 0, (random.nextDouble() * 2 - 1) * spread);
                LightningStrike bolt = w.strikeLightning(hit);
                bolts.put(bolt.getUniqueId(), p.getUniqueId());
                cloud(at);
            }, lead + s * 20L);
        }
    }

    /** 🤼: you, and your trusted players within 4 of what you clicked, attack faster (6 a second) for 30 s. */
    private void groupStorm(Player p, Location at) {
        chat().say(p, GEM, "storm-group", C + "🔮 &#B8FFFBYou have used group &f🌩" + C + "speed storm &#B8FFFBskill &7(radius {radius})",
                "radius", FluxMath.fmt(cfg("storm.group-radius", 4)));
        rings(at);
        long until = System.currentTimeMillis() + (long) (cfg("storm.group-seconds", 30) * 1000);
        attackUntil.put(p.getUniqueId(), until);
        attack(p, true);
        double r = cfg("storm.group-radius", 4);
        for (Player o : at.getWorld().getPlayers()) {
            if (o.equals(p) || o.getLocation().distanceSquared(at) > r * r || !gl().isTrusted(p, o)) continue;
            attackUntil.put(o.getUniqueId(), until);
            attack(o, true);
        }
    }

    private void attack(Player p, boolean on) {
        AttributeInstance a = p.getAttribute(Attribute.ATTACK_SPEED);
        if (a == null) return;
        if (a.getModifier(attackKey) != null) a.removeModifier(attackKey);
        if (on) a.addModifier(new AttributeModifier(attackKey, cfg("storm.attack-speed", 6) - 4, AttributeModifier.Operation.ADD_NUMBER));
    }

    /** Yellow and green rings growing from 1 to 4, then the last one 7 times (SpeedCircleEXP). Returns the ticks they take. */
    private int rings(Location at) {
        for (int i = 0; i < 6; i++) {
            final double r = 1 + 0.5 * i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, r), i);
        }
        for (int i = 0; i < 7; i++) Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, 4), 6 + i * 6L);
        return 6 + 7 * 6;
    }

    /** SpeedCircleEXP: yellow dust with a green sparkle on every point, 0.1 apart, at your feet. */
    private void ring(Location at, double r) {
        C3Fx.ring(at, r, 0.1, new Particle.DustOptions(YELLOW, 1f), Particle.HAPPY_VILLAGER, budget());
    }

    /** The storm cloud: campfire smoke in 10 clusters, 10 blocks up. */
    private void cloud(Location at) {
        World w = at.getWorld();
        int per = (int) Math.max(2, 20 * Math.min(1, budget()));
        for (int c = 0; c < 10; c++) { // Chapter 3: 10 clusters, each 20 puffs scattered 1 either way (offset 0.2)
            Location l = at.clone().add(random.nextDouble() * 10 - 5, 10, random.nextDouble() * 10 - 5);
            for (int k = 0; k < per; k++)
                w.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, l.clone().add(random.nextDouble() * 2 - 1, 0, random.nextDouble() * 2 - 1), 1, 0.2, 0.2, 0.2, 0, null, true);
        }
    }

    /** The storm's own lightning: the caster (within 12 of it) takes none and gets Speed VI; trusted take none; others are stunned. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStruck(EntityDamageByEntityEvent e) {
        UUID caster = e.getDamager() instanceof LightningStrike l ? bolts.get(l.getUniqueId()) : null;
        if (caster == null || !(e.getEntity() instanceof LivingEntity v)) return;
        Player p = Bukkit.getPlayer(caster);
        Storm s = storms.get(caster);
        if (v.getUniqueId().equals(caster)) {
            e.setCancelled(true);
            if (s != null && v.getWorld().equals(s.at.getWorld()) && v.getLocation().distance(s.at) <= cfg("storm.self-radius", 12))
                v.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, (int) (cfg("storm.self-speed-seconds", 12) * 20), 5, true, false, true));
            return;
        }
        if (p != null && v instanceof Player o && gl().isTrusted(p, o)) { e.setCancelled(true); return; } // never your side
        if (gl().blurClones().isClone(v)) { e.setCancelled(true); return; }
        if (plugin.flux() != null) plugin.flux().stun(v, (int) (cfg("storm.stun-seconds", 3) * 20));
    }

    /** The storm never starts a fire: not on blocks, not on anyone. */
    @EventHandler(ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (e.getCause() == BlockIgniteEvent.IgniteCause.LIGHTNING && e.getIgnitingEntity() != null && bolts.containsKey(e.getIgnitingEntity().getUniqueId()))
            e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onCombust(EntityCombustByEntityEvent e) {
        if (bolts.containsKey(e.getCombuster().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        armedUntil.remove(id);
        armedEnergy.remove(id);
        fullSwing.remove(id);
        endBlur(id, "blur-ended", C + "🔮 &f🎯" + C + "Blur &#B8FFFBended &7({hits} hits)", null); // the cooldown still starts
        lastStormClick.remove(id);
        if (attackUntil.remove(id) != null) attack(e.getPlayer(), false);
    }

    /** /bliss info and the HUD: the group storm's attack speed is on. */
    boolean stormActive(Player p) {
        Storm s = storms.get(p.getUniqueId());
        return (s != null && s.until > System.currentTimeMillis()) || attackUntil.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis();
    }

    /** The tools that get Efficiency: pickaxes, shovels, axes and hoes. */
    static boolean diggingTool(Material m) {
        String n = m.name();
        return n.endsWith("_PICKAXE") || n.endsWith("_SHOVEL") || n.endsWith("_AXE") || n.endsWith("_HOE");
    }
}
