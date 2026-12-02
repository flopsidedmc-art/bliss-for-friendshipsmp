package dev.soulbound;

import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Speed's Blur clones (the rules and the damage stay in GemListener). Each melee hit brings one lightning clone: a
 * Mannequin with the caster's skin and a copy of their armour, holding an unenchanted diamond sword, beside or behind
 * the target and facing it. A cosmetic bolt strikes it as it appears, it swings once (that's when its hit lands), and
 * it vanishes in yellow sparks when the bolt's flash is over. Without Mannequins (before Paper 1.21.9) it's a vex.
 * Clones can't be hit, pushed, targeted or collided with, make no sounds, drop nothing and are never saved.
 */
final class BlurClones {
    static final String TEAM = "sg_blur_clones";
    private static final Particle.DustOptions YELLOW = new Particle.DustOptions(Color.fromRGB(0xFFE14D), 1.0f);

    private final SoulboundGemsPlugin plugin;
    private final Map<UUID, List<LivingEntity>> live = new HashMap<>(); // caster -> their clones on screen now
    private final Set<UUID> cloneIds = new HashSet<>();

    BlurClones(SoulboundGemsPlugin plugin) { this.plugin = plugin; }

    private double dist() { return plugin.getConfig().getDouble("abilities.blur.clone-distance", 1.2); }

    boolean isClone(Entity e) { return e != null && cloneIds.contains(e.getUniqueId()); }

    /** The caster whose clone this is, or null. */
    UUID ownerOf(Entity e) {
        if (!isClone(e)) return null;
        for (Map.Entry<UUID, List<LivingEntity>> r : live.entrySet()) if (r.getValue().contains(e)) return r.getKey();
        return null;
    }

    /** The caster's clones still on screen. */
    int count(UUID owner) {
        List<LivingEntity> l = live.get(owner);
        if (l == null) return 0;
        l.removeIf(c -> !c.isValid());
        return l.size();
    }

    /**
     * One clone for one hit: beside or behind the target (the free spot: left, right, then behind), a cosmetic bolt
     * on it, a swing after {@code swingTicks} (then {@code onSwing} lands its hit), gone after {@code lifeTicks}.
     */
    void strike(Player owner, LivingEntity target, int lifeTicks, int swingTicks, Runnable onSwing) {
        UUID id = owner.getUniqueId();
        int slot = count(id);
        LivingEntity c = spawn(owner, spot(slot, owner, target));
        if (c == null) return;
        live.computeIfAbsent(id, k -> new ArrayList<>()).add(c);
        cloneIds.add(c.getUniqueId());
        Location at = c.getLocation();
        at.getWorld().strikeLightningEffect(at); // looks only: no fire, no damage, nobody else hurt
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!c.isValid()) return;
            c.swingMainHand();
            onSwing.run();
        }, Math.max(1, swingTicks));
        Bukkit.getScheduler().runTaskLater(plugin, () -> vanish(id, c), Math.max(2, lifeTicks));
    }

    /** Gone with the bolt: a burst of yellow sparks. */
    private void vanish(UUID owner, LivingEntity c) {
        if (c.isValid()) {
            Location at = c.getLocation().add(0, 1, 0);
            World w = at.getWorld();
            w.spawnParticle(Particle.DUST, at, 20, 0.3, 0.6, 0.3, 0, YELLOW);
            w.spawnParticle(Particle.ELECTRIC_SPARK, at, 16, 0.3, 0.6, 0.3, 0.3);
        }
        discard(c);
        List<LivingEntity> l = live.get(owner);
        if (l != null) { l.remove(c); if (l.isEmpty()) live.remove(owner); }
    }

    /** Every clone of this caster goes now, without a show (logout, death, world change). */
    void removeOwner(UUID owner) {
        List<LivingEntity> l = live.remove(owner);
        if (l != null) for (LivingEntity c : l) discard(c);
    }

    void removeAll() {
        for (UUID id : new ArrayList<>(live.keySet())) removeOwner(id);
    }

    /** A clone that's gone some other way (its chunk unloaded): forget it. */
    void forget(Entity e) {
        if (!isClone(e)) return;
        cloneIds.remove(e.getUniqueId());
        for (List<LivingEntity> l : live.values()) l.removeIf(c -> c.getUniqueId().equals(e.getUniqueId()));
        live.values().removeIf(List::isEmpty);
    }

    private void discard(LivingEntity c) {
        cloneIds.remove(c.getUniqueId());
        Team t = team(false);
        if (t != null) t.removeEntry(c.getUniqueId().toString());
        if (c.isValid()) c.remove();
    }

    // ------------------------------------------------------------------ the clone

    /** The yellow outline and no collisions or name tags: a team of its own on the main scoreboard. */
    private Team team(boolean create) {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team t = sb.getTeam(TEAM);
        if (t == null && create) {
            t = sb.registerNewTeam(TEAM);
            t.color(NamedTextColor.YELLOW);
            t.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.NEVER);
            t.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        }
        return t;
    }

    private LivingEntity spawn(Player owner, Location at) {
        LivingEntity c = null;
        if (MannequinBody.available()) {
            try { c = MannequinBody.spawnClone(owner, at); }
            catch (Throwable t) { plugin.getLogger().warning("Blur clone Mannequin failed (" + t + "), using a vex."); }
        }
        if (c == null) {
            try {
                org.bukkit.entity.Vex vex = at.getWorld().spawn(at, org.bukkit.entity.Vex.class);
                vex.setAI(false); // it stands where the clone goes; it never attacks on its own
                dress(vex, owner);
                c = vex;
            } catch (Exception ex) { return null; }
        }
        c.setPersistent(false); // never saved: a crash can't leave clones behind
        c.setInvulnerable(true);
        c.setSilent(true);
        c.setCollidable(false);
        c.setGravity(false);
        c.setGlowing(true);
        c.setRemoveWhenFarAway(false);
        team(true).addEntry(c.getUniqueId().toString());
        return c;
    }

    /** A copy of your armour and an unenchanted diamond sword, whatever you hit with (looks only: never dropped). */
    static void dress(LivingEntity c, Player p) {
        EntityEquipment eq = c.getEquipment();
        if (eq == null) return;
        eq.setHelmet(copy(p.getInventory().getHelmet()));
        eq.setChestplate(copy(p.getInventory().getChestplate()));
        eq.setLeggings(copy(p.getInventory().getLeggings()));
        eq.setBoots(copy(p.getInventory().getBoots()));
        eq.setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
        eq.setItemInOffHand(null);
        for (org.bukkit.inventory.EquipmentSlot s : org.bukkit.inventory.EquipmentSlot.values()) {
            try { eq.setDropChance(s, 0f); } catch (IllegalArgumentException ignored) { } // not every slot takes one
        }
    }

    private static ItemStack copy(ItemStack it) { return it == null ? null : it.clone(); }

    /** The target's front: toward the caster (they're fighting), or the way the target faces. */
    private static Vector front(Entity owner, LivingEntity victim) {
        Vector f = owner.getLocation().toVector().subtract(victim.getLocation().toVector()).setY(0);
        if (f.lengthSquared() < 1e-4) f = victim.getLocation().getDirection().setY(0);
        if (f.lengthSquared() < 1e-4) f = new Vector(0, 0, 1);
        return f.normalize();
    }

    private Location spot(int i, Entity owner, LivingEntity victim) {
        Vector f = front(owner, victim);
        double[] o = BlurMath.slot(i, f.getX(), f.getZ(), dist());
        Location v = victim.getLocation();
        Location at = v.clone().add(o[0], 0, o[1]);
        at.setYaw(BlurMath.yaw(at.getX(), at.getZ(), v.getX(), v.getZ()));
        at.setPitch(0);
        return at;
    }
}
