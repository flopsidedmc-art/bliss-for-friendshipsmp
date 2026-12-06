package dev.soulbound;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * The Puff gem as Chapter 3 had it (puff.sk, bliss.sk), decisions P1-P3:
 * Power and Punch on every bow you carry by tier and energy; Double Jump (look direction, up 1.8, 5 s after you land);
 * Breezy Bash on a hit (thrown up, then slammed down: the fall is the damage) and the group version on a left-click
 * (everyone not trusted round you thrown up and away, no damage), one shared cooldown; Dash (right-click: look x 3.5,
 * 2 s of touching, each target once: 2 HP true to players, 2.5 to mobs, B5). The old combo float is gone (P3).
 */
final class PuffPower implements Listener {
    private static final String GEM = "puff", C = "&#EFEFEF";
    static final Color WHITE = Color.fromRGB(239, 239, 239);

    private final SoulboundGemsPlugin plugin;

    PuffPower(SoulboundGemsPlugin plugin) { this.plugin = plugin; }

    private GemListener gl() { return plugin.listener(); }
    private GemChat chat() { return plugin.chat(); }
    private double cfg(String path, double def) { return plugin.getConfig().getDouble("puff." + path, def); }
    private double budget() { return Math.max(0.1, plugin.getConfig().getDouble("particles.budget", 1.0)); }

    // ------------------------------------------------------------------ passives (bliss.sk)

    /** Power and Punch on every bow in your inventory (PuffMath.power / punch). */
    void passives(Player p, int tier, int energy) {
        int power = PuffMath.power(tier, energy), punch = PuffMath.punch(tier, energy);
        if (power <= 0 && punch <= 0) return;
        for (ItemStack it : p.getInventory().getContents()) {
            if (it == null || it.getType() != Material.BOW || plugin.gems().isGem(it)) continue;
            if (power > 0 && it.getEnchantmentLevel(Enchantment.POWER) < power) it.addUnsafeEnchantment(Enchantment.POWER, power);
            if (punch > 0 && it.getEnchantmentLevel(Enchantment.PUNCH) < punch) it.addUnsafeEnchantment(Enchantment.PUNCH, punch);
        }
    }

    // ------------------------------------------------------------------ Double Jump

    /** The second jump: where you look, up 1.8; the 5 s cooldown starts when you land. */
    void doubleJump(Player p, int energy) {
        Vector v = p.getEyeLocation().getDirection();
        v.setY(cfg("double-jump.up", 1.8));
        p.setVelocity(v);
        gl().throughWebs(p, true); // a web would eat the jump
        p.setFallDistance(0);
        gl().cooldownStart(p, "doublejump", energy, 120_000); // in the air: not again until you land
        chat().say(p, GEM, "double-jump", C + "🔮 &#B8FFFBYou have used " + C + "Double Jump&f! &#B8FFFBNow on cooldown for " + C + "{seconds} seconds",
                "seconds", String.valueOf(gl().cooldownSeconds("doublejump", energy)));
        GemSounds.play(plugin, "puff.double-jump", p.getLocation());
        final int[] t = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            boolean landed = t[0]++ > 2 && (p.isOnGround() || p.isInWater() || p.isGliding());
            if (!p.isOnline() || p.isDead() || landed || t[0] > 1200) {
                task.cancel();
                if (p.isOnline()) gl().cooldownStart(p, "doublejump", energy); // Chapter 3: 5 s from landing
                return;
            }
            p.getWorld().spawnParticle(Particle.CLOUD, p.getLocation(), 2, 0, 0, 0, 0);
        }, 1L, 1L);
    }

    // ------------------------------------------------------------------ Breezy Bash: a hit, and the group version on a left-click (one cooldown)

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreezyHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v) || v.equals(p)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting()) return;
        ItemStack gem = p.getInventory().getItemInMainHand();
        if (!plugin.gems().isGem(gem) || plugin.gems().getType(gem) != GemType.PUFF || gl().isGemDisabled(p)) return;
        int energy = plugin.gems().getEnergy(gem);
        if (plugin.gems().getTier(gem) < 2 || !EnergyStage.allowsPowers(energy)) return;
        if (gl().blurClones() != null && gl().blurClones().isClone(v)) return;
        if (v instanceof Player o && gl().isTrusted(p, o)) { chat().ally(p, GEM); return; }
        long left = gl().cooldownLeft(p, "bash");
        if (left > 0) {
            chat().cooldown(p, GEM, "bash-cooldown", C + "🔮 &cYour &f☁" + C + "Breezy Bash &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "bash", "bash", energy);
        if (v instanceof Player o)
            chat().say(o, GEM, "bash-affected", C + "🔮 &#B8FFFBYou have been affected with &f☁" + C + "Breezy Bash &#B8FFFBby " + C + "{player}", "player", chat().name(p));
        chat().say(p, GEM, "bash", C + "🔮 &#B8FFFBYou have activated &f☁" + C + "Breezy Bash &#B8FFFBskill on " + C + "{player}", "player", chat().name(v));
        line(p, v);
        GemSounds.play(plugin, "puff.breezy-bash", v.getLocation());
        double up = cfg("breezy-bash.up", 6), down = cfg("breezy-bash.down", 9);
        long gap = Math.max(1, Math.round(cfg("breezy-bash.slam-after-seconds", 0.95) * 20));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!v.isValid() || v.isDead()) return;
            v.setFallDistance(0); // the fall counts from the top
            v.setVelocity(v.getVelocity().add(new Vector(0, up, 0)));
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (v.isValid() && !v.isDead()) v.setVelocity(v.getVelocity().add(new Vector(0, -down, 0)));
            }, gap);
        }, 1L);
    }

    /** Left-click (not on anyone: a hit is the other one, B16): everyone not trusted round you thrown up and away. No damage (P2). */
    void breezyGroup(Player p, int energy) {
        long left = gl().cooldownLeft(p, "bash");
        if (left > 0) {
            chat().cooldown(p, GEM, "bash-cooldown", C + "🔮 &cYour &f☁" + C + "Breezy Bash &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "bash", "bash", energy);
        double r = PuffMath.bashRadius(cfg("breezy-bash.radius", 4), energy);
        chat().say(p, GEM, "bash-group", C + "🔮 &#B8FFFBYou have activated group &f☁" + C + "Breezy Bash &#B8FFFBskill &7(radius {radius})", "radius", FluxMath.fmt(r));
        GemSounds.play(plugin, "puff.breezy-bash", p.getLocation());
        rings(p.getLocation(), r);
        double up = cfg("breezy-bash.group-up", 1), away = cfg("breezy-bash.group-away", 3);
        boolean allyTold = false;
        for (Entity en : p.getNearbyEntities(r, r, r)) {
            if (!(en instanceof LivingEntity v) || en instanceof ArmorStand || en.getLocation().distanceSquared(p.getLocation()) > r * r) continue;
            if (gl().blurClones() != null && gl().blurClones().isClone(en)) continue;
            if (v instanceof Player o && gl().isTrusted(p, o)) { if (!allyTold) chat().ally(p, GEM); allyTold = true; continue; }
            if (v instanceof Player o)
                chat().say(o, GEM, "bash-affected", C + "🔮 &#B8FFFBYou have been affected with &f☁" + C + "Breezy Bash &#B8FFFBby " + C + "{player}", "player", chat().name(p));
            Vector dir = v.getLocation().toVector().subtract(p.getLocation().toVector());
            if (dir.lengthSquared() < 1e-6) dir = p.getLocation().getDirection();
            v.setVelocity(v.getVelocity().add(new Vector(0, up, 0)).add(dir.normalize().multiply(away)));
        }
    }

    // ------------------------------------------------------------------ Dash (P1)

    /** Right-click: look x 3.5 (up 2.85 looking up, a low skim off the ground); 2 s of touching, each target once (B5). */
    void dash(Player p, int energy) {
        long left = gl().cooldownLeft(p, "dash");
        if (left > 0) {
            chat().cooldown(p, GEM, "dash-cooldown", C + "🔮 &cYour &f⏫" + C + "Dash &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        if (plugin.eventRefuses(p, "dash")) return; // a Pantheon event (event-blocked-powers): no cooldown spent
        gl().cooldownStart(p, "dash", energy);
        Location at = p.getLocation();
        boolean ground = at.getBlock().getRelative(BlockFace.DOWN).isSolid();
        double[] v = PuffMath.dashVelocity(p.getEyeLocation().getDirection().getX(), p.getEyeLocation().getDirection().getY(),
                p.getEyeLocation().getDirection().getZ(), at.getPitch(), ground, cfg("dash.speed", 3.5));
        p.setVelocity(new Vector(v[0], v[1], v[2]));
        gl().throughWebs(p, true); // a web would eat the dash
        chat().say(p, GEM, "dash", C + "🔮 &#B8FFFBYou have activated &f⏫" + C + "Dash &#B8FFFBskill");
        GemSounds.play(plugin, "puff.dash", at);
        double reach = cfg("dash.reach", 2.5), players = cfg("dash.player-damage", 4), mobs = cfg("dash.mob-damage", 5);
        int ticks = Math.max(1, (int) cfg("dash.contact-ticks", 40));
        Set<UUID> hit = new HashSet<>();
        final boolean[] allyTold = {false};
        final int[] t = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (t[0]++ >= ticks || !p.isOnline() || p.isDead()) { task.cancel(); return; }
            for (Entity en : p.getNearbyEntities(reach, reach, reach)) {
                if (!(en instanceof LivingEntity le) || en instanceof ArmorStand || hit.contains(en.getUniqueId())) continue;
                if (en.getLocation().distanceSquared(p.getLocation()) > reach * reach) continue;
                if (gl().blurClones() != null && gl().blurClones().isClone(en)) continue;
                if (le instanceof Player o && gl().isTrusted(p, o)) { if (!allyTold[0]) chat().ally(p, GEM); allyTold[0] = true; continue; }
                hit.add(en.getUniqueId()); // B5: each of them once
                double hp = le instanceof Player ? players : mobs;
                if (plugin.flux() != null) gl().asAbility(false, () -> plugin.flux().trueHit(le, hp, p));
            }
        }, 1L, 1L);
    }

    // ------------------------------------------------------------------ the look

    /** puffLine: white dust (1.2) and smoke from you to them, every 3 ticks for 3 s (Chapter 3). */
    private void line(Player p, LivingEntity v) { C3Fx.line(plugin, p, v, WHITE, 1.2f, 20, budget()); }

    /**
     * PuffCircle (Chapter 3): {@code 2 x radius} rings from 0.5 growing 0.5 a tick, then one 0.5 wider 7 times, 0.3 s
     * apart (PuffCirclelast).
     */
    private void rings(Location at, double r) {
        int steps = Math.max(1, (int) Math.round(r * 2));
        for (int i = 0; i < steps; i++) {
            final double rad = 0.5 + 0.5 * i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, rad), i);
        }
        double last = 0.5 + 0.5 * steps;
        for (int i = 0; i < 7; i++) Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, last), steps + i * 6L);
    }

    /** White dust with a smoke on every point, 0.1 apart, at your feet. */
    private void ring(Location at, double r) { C3Fx.ring(at, r, 0.1, new Particle.DustOptions(WHITE, 1f), Particle.SMOKE, budget()); }
}
