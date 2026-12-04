package dev.soulbound;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Strength gem as Chapter 3 had it (strength.sk, bliss.sk), decisions ST1-ST3 and S1-S5:
 * passives Strength I and Sharpness on every sword and axe in your inventory (Bloodthorns stays off, as in Bliss);
 * Frailer on a hit (clears the victim's effects, Weakness 20 s) and Nullify on a left-click (clears effects and blocks
 * potions for 30 s round you), sharing one cooldown; Chad Strength (right-click: your next hit after 3 critical hits is
 * double; right-click an entity: you and your trusted players near it, after 8). Bounty Hunter stays in BountyHunt.
 */
final class StrengthPower implements Listener {
    private static final String GEM = "strength", C = "&#F10303";
    static final Color RED = Color.fromRGB(241, 3, 3), DARK = Color.fromRGB(126, 2, 2);

    private final SoulboundGemsPlugin plugin;
    private final Map<UUID, StrengthMath.Chad> solo = new HashMap<>();  // Chad Strength: 3 crits, then double
    private final Map<UUID, StrengthMath.Chad> group = new HashMap<>(); // the group version: 8 crits, then double
    private final Map<UUID, Long> potionBlock = new HashMap<>();         // Nullify: no potions until
    private final Map<UUID, Long> lastChadClick = new HashMap<>();
    private record Bar(UUID viewer, String title, BossBar bar, long start, long end) {}
    private final List<Bar> bars = new ArrayList<>();
    private BukkitTask task;

    StrengthPower(SoulboundGemsPlugin plugin) { this.plugin = plugin; }

    private GemListener gl() { return plugin.listener(); }
    private GemChat chat() { return plugin.chat(); }
    private double cfg(String path, double def) { return plugin.getConfig().getDouble("strength." + path, def); }
    private double budget() { return Math.max(0.1, plugin.getConfig().getDouble("particles.budget", 1.0)); }

    void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 2L, 2L);
    }

    void shutdown() {
        if (task != null) task.cancel();
        for (Bar b : bars) { Player v = Bukkit.getPlayer(b.viewer); if (v != null) v.hideBossBar(b.bar); }
        bars.clear();
        solo.clear();
        group.clear();
        potionBlock.clear();
    }

    /** Every 2 ticks: Chad Strength's dots (Chapter 3's "every 2 ticks"), the boss bars draining, the ends. */
    private void tick() {
        long now = System.currentTimeMillis();
        solo.values().removeIf(c -> c.until <= now);
        group.values().removeIf(c -> c.until <= now);
        potionBlock.values().removeIf(t -> t <= now);
        for (Iterator<Bar> it = bars.iterator(); it.hasNext(); ) {
            Bar b = it.next();
            Player v = Bukkit.getPlayer(b.viewer);
            if (v == null || now >= b.end) { if (v != null) v.hideBossBar(b.bar); it.remove(); continue; }
            b.bar.progress((float) Math.max(0, Math.min(1, (b.end - now) / (double) (b.end - b.start))));
        }
        for (Map.Entry<UUID, StrengthMath.Chad> e : solo.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null && !gl().isGemDisabled(p)) soloDots(p, e.getValue().crits);
        }
        for (Map.Entry<UUID, StrengthMath.Chad> e : group.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null || gl().isGemDisabled(p)) continue;
            Location at = p.getLocation().add(0, 2.5, 0);
            if (e.getValue().charged()) p.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, new Particle.DustOptions(DARK, 1f));
            else p.getWorld().spawnParticle(Particle.SMOKE, at, 1, 0, 0, 0, 0);
        }
    }

    /** Three dots ahead of you at chest height; each critical hit turns one from smoke to red (left, middle, right). */
    private void soloDots(Player p, int crits) {
        Location base = p.getLocation();
        Vector fwd = base.getDirection().setY(0);
        if (fwd.lengthSquared() < 1e-6) fwd = new Vector(0, 0, 1);
        fwd.normalize();
        Vector right = new Vector(-fwd.getZ(), 0, fwd.getX());
        Location left = base.clone().add(fwd.clone().multiply(0.4)).add(right.clone().multiply(-0.5)).add(0, 1.1, 0);
        Location mid = base.clone().add(fwd.clone().multiply(0.6)).add(0, 1.1, 0);
        Location rgt = base.clone().add(fwd.clone().multiply(0.4)).add(right.clone().multiply(0.5)).add(0, 1.1, 0);
        dot(left, crits >= 1);
        dot(mid, crits >= 2);
        dot(rgt, crits >= 3);
    }

    private void dot(Location at, boolean red) {
        if (red) at.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, new Particle.DustOptions(RED, 1f));
        else at.getWorld().spawnParticle(Particle.SMOKE, at, 1, 0, 0, 0, 0);
    }

    // ------------------------------------------------------------------ passives (bliss.sk, S2)

    /** Every passive tick with the gem in a hand: Strength I, and Sharpness on every sword and axe you carry. */
    void passives(Player p, int tier, int energy) {
        int ticks = Math.max(40, plugin.getConfig().getInt("passives.tick-seconds", 2) * 20 + 40);
        if (energy > 1) p.addPotionEffect(new PotionEffect(PotionEffectType.STRENGTH, ticks, 0, true, false, false));
        int sharp = StrengthMath.sharpness(tier, energy);
        if (sharp <= 0) return;
        for (ItemStack it : p.getInventory().getContents()) {
            if (it == null || plugin.gems().isGem(it) || !weapon(it.getType())) continue;
            if (it.getEnchantmentLevel(Enchantment.SHARPNESS) < sharp) it.addUnsafeEnchantment(Enchantment.SHARPNESS, sharp);
        }
    }

    /** Swords and axes (not pickaxes). */
    static boolean weapon(Material m) {
        String n = m.name();
        return n.endsWith("_SWORD") || (n.endsWith("_AXE") && !n.endsWith("_PICKAXE"));
    }

    // ------------------------------------------------------------------ Frailer (hit) and Nullify (left-click): one cooldown (S3)

    /** Frailer: a melee hit with the Tier 2 gem in your main hand on anyone not trusted. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFrailer(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v) || v.equals(p)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting()) return;
        ItemStack gem = p.getInventory().getItemInMainHand();
        if (!plugin.gems().isGem(gem) || plugin.gems().getType(gem) != GemType.STRENGTH || gl().isGemDisabled(p)) return;
        int energy = plugin.gems().getEnergy(gem);
        if (plugin.gems().getTier(gem) < 2 || !EnergyStage.allowsPowers(energy)) return;
        if (gl().blurClones() != null && gl().blurClones().isClone(v)) return;
        if (v instanceof Player o && gl().isTrusted(p, o)) { chat().ally(p, GEM); return; }
        long left = gl().cooldownLeft(p, "frailer");
        if (left > 0) {
            chat().cooldown(p, GEM, "frailer-cooldown", C + "🔮 &cYour &f🤺" + C + "Frailer &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "frailer", "frailer", energy);
        chat().say(v instanceof Player o ? o : null, GEM, "frailer-affected",
                C + "🔮 &#B8FFFBYou have been affected with &f🤺" + C + "Frailer &#B8FFFBby " + C + "{player}", "player", chat().name(p));
        chat().say(p, GEM, "frailer", C + "🔮 &#B8FFFBYou have activated &f🤺" + C + "Frailer &#B8FFFBskill on " + C + "{player}", "player", chat().name(v));
        clearEffects(v);
        int weak = (int) Math.round(cfg("frailer.weakness-seconds", 20) * 20);
        Bukkit.getScheduler().runTask(plugin, () -> { // after this hit, so nothing of it comes back
            if (v.isValid()) v.addPotionEffect(new PotionEffect(PotionEffectType.WEAKNESS, weak, 0));
        });
        if (v instanceof Player o) bar(o, "Frailer", weak * 50L);
        line(p, v);
        GemSounds.play(plugin, "strength.frailer", v.getLocation());
    }

    /** Left-click (not on anyone) with the Tier 2 gem: Nullify round you. */
    void nullify(Player p, int energy) {
        long left = gl().cooldownLeft(p, "frailer");
        if (left > 0) {
            chat().cooldown(p, GEM, "nullify-cooldown", C + "🔮 &cYour &f🤺" + C + "Nullify &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        double r = StrengthMath.nullifyRadius(cfg("nullify.radius", 5), energy);
        gl().cooldownStart(p, "frailer", "nullify", energy);
        chat().say(p, GEM, "nullify", C + "🔮 &#B8FFFBYou have used &f🤺" + C + "Nullify &7(radius {radius})", "radius", FluxMath.fmt(r));
        GemSounds.play(plugin, "strength.nullify", p.getLocation());
        rings(p.getLocation(), r, false);
        long block = (long) (cfg("nullify.potion-block-seconds", 30) * 1000);
        for (Entity en : p.getNearbyEntities(r, r, r)) { // B6: everyone at once, not one after another
            if (!(en instanceof LivingEntity v) || en.getLocation().distanceSquared(p.getLocation()) > r * r) continue;
            if (gl().blurClones() != null && gl().blurClones().isClone(v)) continue;
            if (v instanceof Player o && gl().isTrusted(p, o)) continue;
            clearEffects(v);
            if (v instanceof Player o) {
                chat().say(o, GEM, "nullify-affected", C + "🔮 &#B8FFFBYou have been affected with &f🤺" + C + "Nullify &#B8FFFBby " + C + "{player}", "player", chat().name(p));
                potionBlock.put(o.getUniqueId(), System.currentTimeMillis() + block);
                bar(o, "Nullify", block);
            }
        }
    }

    private static void clearEffects(LivingEntity v) {
        for (PotionEffect fx : new ArrayList<>(v.getActivePotionEffects())) v.removePotionEffect(fx.getType());
    }

    /** True while Nullify keeps this player from drinking, splashing or lingering a potion. */
    boolean potionsBlocked(Player p) { return potionBlock.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis(); }

    @EventHandler(ignoreCancelled = true)
    public void onDrink(PlayerItemConsumeEvent e) {
        if (e.getItem().getType() == Material.POTION && potionsBlocked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onThrow(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack it = e.getItem();
        if (it == null || (it.getType() != Material.SPLASH_POTION && it.getType() != Material.LINGERING_POTION)) return;
        if (potionsBlocked(e.getPlayer())) e.setCancelled(true);
    }

    /** A draining red boss bar named after the power, for its victim (Chapter 3's "Frailer" and "Nullify" bars). */
    private void bar(Player v, String title, long ms) {
        long now = System.currentTimeMillis();
        bars.removeIf(b -> {
            if (b.viewer.equals(v.getUniqueId()) && b.title().equals(title)) { v.hideBossBar(b.bar); return true; }
            return false;
        });
        BossBar bar = BossBar.bossBar(Component.text(GemNames.tx(title)), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        v.showBossBar(bar);
        bars.add(new Bar(v.getUniqueId(), title, bar, now, now + Math.max(50, ms)));
    }

    /** Frailer's line (strengthline): red dust and smoke from you to them, every 3 ticks for 3 s. */
    private void line(Player p, LivingEntity v) {
        int times = Math.max(1, (int) Math.round(cfg("frailer.line-seconds", 3) * 20 / 3));
        for (int i = 0; i < times; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || !v.isValid() || !v.getWorld().equals(p.getWorld())) return;
                Location from = p.getEyeLocation().subtract(0, 0.7, 0);
                Vector to = v.getEyeLocation().toVector().subtract(p.getEyeLocation().toVector());
                double len = Math.min(48, v.getLocation().distance(from));
                if (len < 0.2) return;
                double step = Math.max(0.1, len / Math.max(8, 60 * budget()));
                to.normalize().multiply(step);
                Location at = from.clone();
                for (double d = 0; d <= len; d += step, at.add(to)) {
                    p.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, new Particle.DustOptions(RED, 1f), true);
                    p.getWorld().spawnParticle(Particle.SMOKE, at, 1, 0, 0, 0, 0, null, true);
                }
            }, i * 3L);
        }
    }

    /** StrengthCircle: red (and smoke, or happy-villager for Chad) rings growing by 0.5 a tick to the radius, then the last one 7 times. */
    private void rings(Location at, double r, boolean chad) {
        int steps = Math.max(1, (int) Math.round(r * 2));
        for (int i = 0; i < steps; i++) {
            final double rad = 0.5 + 0.5 * i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, rad, chad), i);
        }
        final double last = 0.5 + 0.5 * steps;
        for (int i = 0; i < 7; i++) Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, last, chad), steps + i * 6L);
    }

    private void ring(Location at, double r, boolean chad) {
        World w = at.getWorld();
        if (w == null) return;
        int n = (int) Math.max(8, Math.min(60 * budget(), 2 * Math.PI * r / 0.1));
        for (int i = 0; i < n; i++) {
            double t = 2 * Math.PI * i / n;
            Location l = at.clone().add(Math.cos(t) * r, 0.1, Math.sin(t) * r);
            w.spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, new Particle.DustOptions(RED, 1f), true);
            if (i % 2 == 0) w.spawnParticle(chad ? Particle.HAPPY_VILLAGER : Particle.SMOKE, l, 1, 0, 0, 0, 0, null, true);
        }
    }

    // ------------------------------------------------------------------ Chad Strength (right-click)

    /** Right-click with the Tier 2 gem: alone, or (at an entity) for you and your trusted players near it. */
    void chad(Player p, int energy, Entity target) {
        long now = System.currentTimeMillis();
        Long last = lastChadClick.put(p.getUniqueId(), now);
        if (last != null && now - last < 150) return; // one click can reach here twice (on an entity, then in the air)
        long left = gl().cooldownLeft(p, "chad");
        if (left > 0) {
            chat().cooldown(p, GEM, "chad-cooldown", C + "🔮 &cYour &f⚔" + C + "Chad Strength &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "chad", "chad", energy);
        long until = System.currentTimeMillis() + (long) (cfg("chad.seconds", 60) * 1000);
        GemSounds.play(plugin, "strength.chad-strength", p.getLocation());
        if (target == null) {
            solo.put(p.getUniqueId(), new StrengthMath.Chad(until, (int) cfg("chad.crits", 3)));
            chat().say(p, GEM, "chad", C + "🔮 &#B8FFFBYou have activated &f⚔" + C + "Chad Strength");
            Location head = p.getLocation().add(0, 1, 0);
            p.getWorld().spawnParticle(Particle.DUST, head, 5, 0.3, 0.4, 0.3, 0, new Particle.DustOptions(RED, 1f), true);
            p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, head, 5, 0.3, 0.4, 0.3, 0, null, true);
            return;
        }
        double r = cfg("chad.group-radius", 4);
        chat().say(p, GEM, "chad-group", C + "🔮 &#B8FFFBYou have used group &f⚔" + C + "Chad Strength &7(radius {radius})", "radius", FluxMath.fmt(r));
        Location at = target.getLocation();
        rings(at, 3.5, true);
        int need = (int) cfg("chad.group-crits", 8);
        group.put(p.getUniqueId(), new StrengthMath.Chad(until, need));
        for (Player o : at.getWorld().getPlayers()) {
            if (o.equals(p) || o.getLocation().distanceSquared(at) > r * r || !gl().isTrusted(p, o)) continue;
            group.put(o.getUniqueId(), new StrengthMath.Chad(until, need));
        }
    }

    boolean chadActive(Player p) { return solo.containsKey(p.getUniqueId()) || group.containsKey(p.getUniqueId()); }

    /** Your hits while Chad Strength is on: crits charge it, the hit after the last crit deals double. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onChadHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting() || gl().isGemDisabled(p)) return;
        long now = System.currentTimeMillis();
        boolean twice = false;
        for (Map<UUID, StrengthMath.Chad> m : List.of(solo, group)) {
            StrengthMath.Chad c = m.get(p.getUniqueId());
            if (c != null && c.until > now && c.hit(e.isCritical())) twice = true;
        }
        if (!twice) return;
        e.setDamage(e.getDamage() * 2);
        GemSounds.play(plugin, "strength.chad-fourth-hit", p.getLocation());
        v.getWorld().spawnParticle(Particle.DUST, v.getLocation().add(0, v.getHeight() * 0.6, 0), 24, 0.35, 0.45, 0.35, 0,
                new Particle.DustOptions(RED, 1.4f), true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) { forget(e.getEntity()); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { forget(e.getPlayer()); }

    private void forget(Player p) {
        UUID id = p.getUniqueId();
        potionBlock.remove(id);
        lastChadClick.remove(id);
        bars.removeIf(b -> { if (b.viewer.equals(id)) { p.hideBossBar(b.bar); return true; } return false; });
    }
}
