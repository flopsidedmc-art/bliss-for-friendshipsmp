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
 * Speed's Blur clones (the rules and the damage stay in GemListener). Each melee hit brings one lightning clone beside
 * or behind the target, facing it: a copy of the caster's armour and an unenchanted diamond sword. A cosmetic bolt
 * strikes it as it appears, it swings once (that's when its hit lands), and it vanishes in yellow sparks when the
 * bolt's flash is over. What it is (abilities.blur.clone-type):
 *   citizens (default): a Citizens player NPC with the caster's skin (CitizensClone), while Citizens is enabled;
 *     without it, the armour stand (one warning at startup, BlurClones.startupCheck).
 *   fallback: an armour stand with arms and the caster's head; its "swing" is the arm raised and brought down.
 *   mannequin: a Mannequin with the caster's skin. Suspected of getting players kicked when ViaVersion translates it
 *     for newer clients, so it's only an option.
 * Any clone that fails to spawn is logged and replaced by the armour stand; if that fails too, the hit just has no
 * clone. Clones can't be hit, pushed, targeted or collided with, make no sounds, drop nothing and are never saved.
 */
final class BlurClones {
    static final String TEAM = "sg_blur_clones";
    private static final Particle.DustOptions YELLOW = new Particle.DustOptions(Color.fromRGB(0xFFE14D), 1.0f);

    private final SoulboundGemsPlugin plugin;
    private final Map<UUID, List<LivingEntity>> live = new HashMap<>(); // caster -> their clones on screen now
    private final Set<UUID> citizensIds = new HashSet<>(); // the clones that are Citizens NPCs (CitizensClone removes them)
    private boolean citizensUsed;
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
        if (c == null) return; // logged; the hit itself is untouched
        live.computeIfAbsent(id, k -> new ArrayList<>()).add(c);
        cloneIds.add(c.getUniqueId());
        Location at = c.getLocation();
        at.getWorld().strikeLightningEffect(at); // looks only: no fire, no damage, nobody else hurt
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!c.isValid()) return;
            try { swing(c); } catch (Throwable t) { logFail("swing", "Blur clone swing failed: " + t); }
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
        if (citizensUsed && citizensEnabled()) CitizensClone.shutdown(); // every NPC gone, the registry emptied
    }

    /** Citizens is there and enabled now (checked each time: an install, removal or reload picks the right clone). */
    static boolean citizensEnabled() {
        org.bukkit.plugin.Plugin c = Bukkit.getPluginManager().getPlugin("Citizens");
        return c != null && c.isEnabled();
    }

    /** The configured clone type (citizens by default). */
    String configured() {
        return String.valueOf(plugin.getConfig().getString("abilities.blur.clone-type", "citizens")).trim().toLowerCase(java.util.Locale.ROOT);
    }

    /** At startup: clone-type citizens without Citizens gets ONE warning (never one per hit). */
    static void startupCheck(SoulboundGemsPlugin plugin) {
        String t = String.valueOf(plugin.getConfig().getString("abilities.blur.clone-type", "citizens")).trim().toLowerCase(java.util.Locale.ROOT);
        if (BlurMath.cloneType(t, citizensEnabled(), MannequinBody.available()).equals("fallback") && t.equals("citizens"))
            plugin.getLogger().warning("Citizens not found: Blur uses armour stand clones");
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
        if (citizensIds.remove(c.getUniqueId()) && citizensEnabled() && CitizensClone.remove(c)) return; // destroyed and deregistered through Citizens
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

    /** A spawn that may fail: any exception becomes null (and one log line), never a broken hit (BlurTest). */
    static LivingEntity safely(String what, java.util.concurrent.Callable<LivingEntity> spawn, java.util.function.Consumer<String> log) {
        try {
            return spawn.call();
        } catch (Throwable t) {
            log.accept("Blur clone (" + what + ") couldn't spawn: " + t);
            return null;
        }
    }

    private final Map<String, Long> lastLog = new HashMap<>();

    /** A failure line in the console, at most once a minute per clone type (so the cause shows, without spam). */
    private void logFail(String type, String line) {
        long now = System.currentTimeMillis();
        Long last = lastLog.get(type);
        if (last != null && now - last < 60_000) return;
        lastLog.put(type, now);
        plugin.getLogger().warning(line + " (using the armour stand clone instead)");
    }

    private LivingEntity spawn(Player owner, Location at) {
        String type = BlurMath.cloneType(configured(), citizensEnabled(), MannequinBody.available());
        LivingEntity c = null;
        if (type.equals("mannequin"))
            c = safely("mannequin", () -> MannequinBody.spawnClone(owner, at), l -> logFail("mannequin", l));
        else if (type.equals("citizens")) {
            citizensUsed = true;
            c = safely("citizens", () -> CitizensClone.spawn(owner, at), l -> logFail("citizens", l));
            if (c != null) {
                citizensIds.add(c.getUniqueId());
                try { dress(c, owner); } catch (RuntimeException ignored) { } // the armour copy; the sword is Citizens' Equipment
                cloneIds.add(c.getUniqueId());
                team(true).addEntry(c.getUniqueId().toString());
                return c; // an NPC: Citizens keeps it unsaved, protected, silent and still
            }
        }
        if (c == null) c = safely("fallback", () -> standClone(owner, at), l -> logFail("fallback", l));
        if (c == null) return null;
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

    /** The safe clone: an armour stand with arms and your head (no Mannequin, no copied player profile entity). */
    private static LivingEntity standClone(Player owner, Location at) {
        return at.getWorld().spawn(at, org.bukkit.entity.ArmorStand.class, a -> {
            a.setPersistent(false);
            a.setArms(true);
            a.setBasePlate(false);
            a.setInvulnerable(true);
            a.setSilent(true);
            a.setGravity(false);
            a.setCanTick(false);
            dress(a, owner);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof org.bukkit.inventory.meta.SkullMeta sm) {
                sm.setOwningPlayer(owner);
                head.setItemMeta(sm);
            }
            a.getEquipment().setHelmet(head);
            a.setRightArmPose(new org.bukkit.util.EulerAngle(Math.toRadians(-20), 0, Math.toRadians(10)));
        });
    }

    /** The swing: a real arm swing, or (an armour stand) the sword arm raised high then brought down through the target. */
    private void swing(LivingEntity c) {
        if (c instanceof org.bukkit.entity.ArmorStand a) {
            a.setRightArmPose(new org.bukkit.util.EulerAngle(Math.toRadians(-150), 0, Math.toRadians(10)));
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (a.isValid()) a.setRightArmPose(new org.bukkit.util.EulerAngle(Math.toRadians(-40), 0, Math.toRadians(-10)));
            }, 2L);
        } else if (citizensIds.contains(c.getUniqueId()) && citizensEnabled()) CitizensClone.swing(c);
        else c.swingMainHand();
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
            try { eq.setDropChance(s, 0f); } catch (RuntimeException ignored) { } // not every slot (or entity) takes one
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
