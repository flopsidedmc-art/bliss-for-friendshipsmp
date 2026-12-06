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
import java.util.Set;
import java.util.UUID;

/**
 * Speed as in Chapter 3 (speed.sk, decisions SP1-SP4, S2, S3, S5): the passives by energy, Thunder Step, the armed
 * four-clone Blur and both Speedy Storms (20 s of real lightning, or 30 s of attack speed for your side).
 */
final class SpeedPower implements Listener {
    private static final Color YELLOW = Color.fromRGB(254, 253, 23);
    private static final String GEM = "speed", C = "&#FEFD17";
    private final SoulboundGemsPlugin plugin;
    private final NamespacedKey attackKey;
    private final Random random = new Random();

    private final Map<UUID, Long> armedUntil = new HashMap<>();   // Blur: your next hit inflicts it
    private final Set<UUID> blurring = new HashSet<>();           // victims mid-Blur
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

    void start() { Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L); }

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
            gl().throughWebs(p, true);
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

    // ------------------------------------------------------------------ Blur (SP1)

    /** Left-click with the Tier 2 gem in your main hand (not on an entity): your next hit within 5 s inflicts Blur. */
    void armBlur(Player p, int energy) {
        long left = gl().cooldownLeft(p, "blur");
        if (left > 0) { chat().cooldown(p, GEM, "blur-cooldown", C + "🔮 &#FFADADYour &f🎯&#FEFD17Blur &#FFADADskill is on cooldown for &#FEFD17{time}", left); return; }
        if (plugin.eventRefuses(p, "blur")) return;
        long until = System.currentTimeMillis() + (long) (cfg("blur.armed-seconds", 5) * 1000);
        armedUntil.put(p.getUniqueId(), until);
        p.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, p.getLocation().add(0, 1, 0), 5, 0.5, 0.5, 0.5, 0.00001, null, true);
        chat().say(p, GEM, "blur-armed", C + "Your next hit will inflict Blur!");
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Long u = armedUntil.get(p.getUniqueId());
            if (u == null || u != until) return; // used, or armed again
            armedUntil.remove(p.getUniqueId());
            if (p.isOnline()) chat().say(p, GEM, "blur-unarmed", "&f🎯" + C + "Blur Unreadied, You took too long"); // B19: "Unredied"
        }, Math.max(1, (long) (cfg("blur.armed-seconds", 5) * 20)));
    }

    boolean blurArmed(Player p) { Long u = armedUntil.get(p.getUniqueId()); return u != null && u > System.currentTimeMillis(); }

    boolean blurring(UUID owner) { return gl().blurClones().count(owner) > 0; }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlurHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting() || !blurArmed(p)) return;
        if (blurring.contains(v.getUniqueId()) || gl().blurClones().isClone(v)) return;
        if (v instanceof Player o && gl().isTrusted(p, o)) { chat().ally(p, GEM); return; } // stays armed
        armedUntil.remove(p.getUniqueId());
        ItemStack hand = p.getInventory().getItemInMainHand();
        int energy = plugin.gems().isGem(hand) ? plugin.gems().getEnergy(hand) : 5;
        gl().cooldownStart(p, "blur", energy);
        chat().say(v instanceof Player ? (Player) v : null, GEM, "blur-affected", C + "🔮 &#B8FFFBYou have been affected by &f🎯" + C + "Blur &#B8FFFBby " + C + "{player}", "player", chat().name(p));
        chat().say(p, GEM, "blur-used", C + "🔮 &#B8FFFBYou have used &f🎯" + C + "Blur &#B8FFFBon " + C + "{player}", "player", chat().name(v));
        blurring.add(v.getUniqueId());
        double[][] spots = SpeedMath.BLUR_SPOTS;
        double[] dmg = SpeedMath.blurDamage(plugin.getConfig().getDoubleList("speed.blur.damage"));
        Location[] last = {null};
        for (int i = 0; i < spots.length; i++) {
            final int k = i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || v.isDead() || !v.getWorld().equals(p.getWorld())) return;
                Location at = SpeedMath.around(v.getLocation(), spots[k]);
                gl().blurClones().strikeAt(p, v, at, Math.max(2, cfgI("blur.clone-ticks", 5)));
                Location spark = at.clone().add(0, 2, 0); // Chapter 3: 1 above the spot, and blurPart lifts it 1 more
                if (last[0] != null) sparkLine(last[0], spark);
                last[0] = spark;
                chat().tagDeath(v, p, plugin.getConfig().getString("speed.blur.death-message", "%s couldn't keep up with %s"), 2000);
                v.setNoDamageTicks(0);
                gl().beamHit(v, dmg[k], p); // Chapter 3's 1, 1, 1.5, 1 hearts; armour counts
                v.setNoDamageTicks(0);
                Vector push = v.getLocation().toVector().subtract(at.toVector()).setY(0);
                if (push.lengthSquared() > 1e-6) push.normalize().multiply(spots[k][3]); else push = new Vector();
                v.setVelocity(v.getVelocity().add(push).add(new Vector(0, spots[k][4], 0)));
                GemSounds.play(plugin, "speed.blur", v.getLocation());
            }, (long) i * Math.max(1, cfgI("blur.strike-gap-ticks", 5)));
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> blurring.remove(v.getUniqueId()),
                (long) spots.length * Math.max(1, cfgI("blur.strike-gap-ticks", 5)) + 5);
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
