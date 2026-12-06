package dev.soulbound;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The Prismatic Edge's movement and defence.
 * AIR DASH: in the air with the Edge in the main hand, double-tap W, A, S or D (PlayerInputEvent): a 4-tick launch that
 * way (relative to where you face) and up: ONE velocity impulse (dash.horizontal-speed, dash.vertical-speed: about 6
 * across and 2.5 up) the client flies itself; 2 per airtime, all back on landing; a wall cuts the sideways speed. Breadcrumb circles hang along the path and fade over a second. A backstep (S)
 * also opens the drill's combo window (EdgeDrill).
 * PARRY: right-click for prismatic-edge.parry.window-ms (500): the first melee or projectile hit in it is negated and
 * prismatic-edge.parry.reflect (0.5) of it goes back to the attacker (a projectile bounces back). A hit already
 * cancelled never triggers it.
 */
final class EdgeMoves implements Listener {
    private final SoulboundGemsPlugin plugin;
    private final PrismaticEdge edge;
    private final Map<UUID, EnumMap<EdgeMath.Key, EdgeMath.DoubleTap>> taps = new HashMap<>();
    private final Map<UUID, Integer> dashes = new HashMap<>(); // dashes left this airtime
    private final Map<UUID, Long> parryUntil = new HashMap<>(), parryLast = new HashMap<>();
    private final List<Crumb> crumbs = new ArrayList<>();
    private BukkitTask crumbTask;

    /** A breadcrumb circle: where, facing which way, its colour, and how far it has faded. */
    private static final class Crumb {
        Location at;
        Vector dir;
        int rgb, age;
    }

    EdgeMoves(SoulboundGemsPlugin plugin, PrismaticEdge edge) {
        this.plugin = plugin;
        this.edge = edge;
    }

    void forget(UUID id) {
        taps.remove(id);
        dashes.remove(id);
        parryUntil.remove(id);
        parryLast.remove(id);
    }

    void landed(Player p) { dashes.remove(p.getUniqueId()); } // all charges back (the default)

    void shutdown() {
        crumbs.clear();
        if (crumbTask != null) { crumbTask.cancel(); crumbTask = null; }
        taps.clear();
        dashes.clear();
        parryUntil.clear();
    }

    // ------------------------------------------------------------------ the air dash

    @EventHandler
    public void onInput(PlayerInputEvent e) {
        Player p = e.getPlayer();
        if (!edge.holds(p)) { taps.remove(p.getUniqueId()); return; }
        var in = e.getInput();
        long now = System.currentTimeMillis(), window = (long) edge.cfg("dash.double-tap-ms", 250);
        EnumMap<EdgeMath.Key, EdgeMath.DoubleTap> mine = taps.computeIfAbsent(p.getUniqueId(), k -> {
            EnumMap<EdgeMath.Key, EdgeMath.DoubleTap> m = new EnumMap<>(EdgeMath.Key.class);
            for (EdgeMath.Key key : EdgeMath.Key.values()) m.put(key, new EdgeMath.DoubleTap());
            return m;
        });
        boolean[] pressed = {in.isForward(), in.isBackward(), in.isLeft(), in.isRight()};
        EdgeMath.Key[] keys = EdgeMath.Key.values();
        for (int i = 0; i < keys.length; i++) if (mine.get(keys[i]).update(pressed[i], now, window)) dash(p, keys[i]);
    }

    /** In the air (not swimming, gliding or riding), a charge left, not blocked, paid: launch. */
    private void dash(Player p, EdgeMath.Key key) {
        if (p.isOnGround() || p.isInWater() || p.isInLava() || p.isGliding() || p.isInsideVehicle()) return;
        int max = (int) edge.cfg("dash.charges", 2), left = dashes.getOrDefault(p.getUniqueId(), max);
        if (left <= 0) return;
        if (plugin.eventRefuses(p, "edge-dash")) return;
        boolean wasReady = edge.drillReady(p, p.getInventory().getItemInMainHand()); // READY is checked before the backstep's own cost
        if (!edge.spend(p, edge.cfg("mana.cost.dash", 15))) return;
        dashes.put(p.getUniqueId(), left - 1);
        if (key == EdgeMath.Key.BACK) edge.drill.backstep(p, wasReady);
        double[] d = EdgeMath.dashDir(key, p.getLocation().getYaw());
        // ONE impulse the client flies itself (no teleports, no velocity re-set every tick: that stuttered the camera).
        // horizontal-speed 1.0 and vertical-speed 0.62: about 6 blocks across by the top of a 2.5-block rise (tick 8).
        Vector impulse = new Vector(d[0] * edge.cfg("dash.horizontal-speed", 1.0), edge.cfg("dash.vertical-speed", 0.62), d[1] * edge.cfg("dash.horizontal-speed", 1.0));
        p.setFallDistance(0); // a dash never adds to fall damage
        p.setVelocity(impulse);
        plugin.listener().throughWebs(p, true);
        GemSounds.playScaled(plugin, "prismatic-edge.dash", p.getLocation(), null, 1.0, 1.0 + (Math.random() - 0.5) * 0.3);
        watch(p, impulse);
    }

    /**
     * For 4 ticks after the impulse: breadcrumbs along the path the player really travels (sampled from their position),
     * and the wall stop (blocked ahead: the sideways speed is cut once, the vertical kept; never a teleport back).
     */
    private void watch(Player p, Vector impulse) {
        Vector flat = new Vector(impulse.getX(), 0, impulse.getZ());
        Location[] last = {p.getLocation().add(0, 0.9, 0)};
        int[] n = {0};
        boolean[] stopped = {false};
        Bukkit.getScheduler().runTaskTimer(plugin, t -> {
            if (!p.isOnline() || p.isDead() || n[0]++ >= 4) { t.cancel(); return; }
            Location body = p.getLocation().add(0, 0.9, 0);
            crumbsAlong(last[0], body, impulse);
            last[0] = body;
            if (stopped[0] || flat.lengthSquared() < 1e-6) return;
            Location ahead = p.getLocation().add(flat.clone().normalize().multiply(0.6));
            if (ThunderstepMath.blocked(ahead.getX(), ahead.getY(), ahead.getZ(), (x, y, z) -> GemListener.solidTop(p.getWorld().getBlockAt(x, y, z)))) {
                stopped[0] = true;
                p.setVelocity(new Vector(0, p.getVelocity().getY(), 0)); // a wall: the sideways speed goes
            }
        }, 1L, 1L);
    }

    /** A circle every 0.6 blocks along the segment, alternating rainbow and white, each fading over a second. */
    private void crumbsAlong(Location from, Location to, Vector dir) {
        if (from.getWorld() != to.getWorld()) return;
        Vector seg = to.toVector().subtract(from.toVector());
        double len = seg.length();
        if (len < 1e-3) return;
        Vector unit = seg.clone().multiply(1 / len);
        for (double s = 0; s < len; s += 0.6) {
            Crumb c = new Crumb();
            c.at = from.clone().add(unit.clone().multiply(s));
            c.dir = dir.clone().normalize();
            c.rgb = crumbs.size() % 2 == 0 ? EdgeMath.rainbow(crumbs.size() / 2) : 0xFFFFFF;
            crumbs.add(c);
        }
        if (crumbTask == null) crumbTask = Bukkit.getScheduler().runTaskTimer(plugin, this::drawCrumbs, 0L, 2L);
    }

    private void drawCrumbs() {
        for (Iterator<Crumb> it = crumbs.iterator(); it.hasNext(); ) {
            Crumb c = it.next();
            c.age += 2;
            if (c.age > 20 || c.at.getWorld() == null) { it.remove(); continue; }
            int points = Math.max(3, 10 - c.age / 3);
            float size = Math.max(0.2f, 0.7f * (1 - c.age / 22f));
            double[][] uv = EdgeMath.perpendicular(new double[] {c.dir.getX(), c.dir.getY(), c.dir.getZ()});
            World w = c.at.getWorld();
            Particle.DustOptions dust = new Particle.DustOptions(Color.fromRGB(c.rgb), size);
            for (int i = 0; i < points; i++) {
                double a = Math.PI * 2 * i / points;
                double x = (Math.cos(a) * uv[0][0] + Math.sin(a) * uv[1][0]) * 0.2, y = (Math.cos(a) * uv[0][1] + Math.sin(a) * uv[1][1]) * 0.2,
                        z = (Math.cos(a) * uv[0][2] + Math.sin(a) * uv[1][2]) * 0.2;
                w.spawnParticle(Particle.DUST, c.at.clone().add(x, y, z), 1, 0, 0, 0, 0, dust);
            }
        }
        if (crumbs.isEmpty() && crumbTask != null) { crumbTask.cancel(); crumbTask = null; }
    }

    // ------------------------------------------------------------------ the parry

    @EventHandler(priority = EventPriority.HIGH)
    public void onRightClick(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK)) return;
        Player p = e.getPlayer();
        if (!edge.holds(p)) return;
        if (e.getClickedBlock() != null && e.getClickedBlock().getType().isInteractable() && !p.isSneaking()) return; // a door, a chest
        long now = System.currentTimeMillis();
        if (!EdgeMath.gapOk(parryLast.getOrDefault(p.getUniqueId(), 0L), now, (long) edge.cfg("parry.gap-ms", 750))) return;
        if (!edge.spend(p, edge.cfg("mana.cost.parry", 15))) return;
        parryLast.put(p.getUniqueId(), now);
        parryUntil.put(p.getUniqueId(), now + (long) edge.cfg("parry.window-ms", 500));
    }

    /** The first melee or projectile hit in the window: negated, part of it back at the attacker. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onParry(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p) || !edge.holds(p)) return;
        if (!EdgeMath.inWindow(parryUntil.getOrDefault(p.getUniqueId(), 0L), System.currentTimeMillis())) return;
        LivingEntity attacker = null;
        Projectile shot = null;
        if (e.getDamager() instanceof Projectile pr) { shot = pr; if (pr.getShooter() instanceof LivingEntity s) attacker = s; }
        else if (e.getDamager() instanceof LivingEntity le && (e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK
                || e.getCause() == EntityDamageEvent.DamageCause.ENTITY_SWEEP_ATTACK)) attacker = le;
        if (attacker == null && shot == null) return;
        parryUntil.remove(p.getUniqueId());
        e.setCancelled(true);
        edge.refund(p, edge.cfg("mana.parry-refund", 10));
        double back = EdgeMath.reflect(e.getDamage(), edge.cfg("parry.reflect", 0.5));
        if (attacker != null && !attacker.equals(p) && back > 0) attacker.damage(back, p);
        if (shot != null) {
            Projectile s = shot;
            Vector v = s.getVelocity().multiply(-0.8);
            Bukkit.getScheduler().runTask(plugin, () -> { if (s.isValid()) { s.setShooter(p); s.setVelocity(v); } }); // it bounces back
        }
        parryFx(p);
    }

    /** White and pale-lavender four-point stars bursting in an arc around you and the blade, a few rainbow sparks, a bright chime. */
    private void parryFx(Player p) {
        Location base = p.getLocation();
        World w = p.getWorld();
        double[][] arc = EdgeMath.flatArc(base.getX(), base.getZ(), base.getYaw(), 1.3, 160, 6);
        for (int i = 0; i < arc.length; i++) {
            Location c = new Location(w, arc[i][0], base.getY() + 1.1 + (i % 2) * 0.3, arc[i][1]);
            int tint = i % 2 == 0 ? 0xFFFFFF : 0xE6DDFF;
            star(w, c, tint, 0.35);
        }
        for (int i = 0; i < 6; i++)
            w.spawnParticle(Particle.DUST, base.clone().add(0, 1.2, 0), 1, 0.7, 0.4, 0.7, 0, new Particle.DustOptions(Color.fromRGB(EdgeMath.rainbow(i)), 1.0f));
        w.spawnParticle(Particle.END_ROD, base.clone().add(0, 1.2, 0), 6, 0.5, 0.4, 0.5, 0.05);
        GemSounds.play(plugin, "prismatic-edge.parry", base);
    }

    /** A four-point star: a bright centre and four arms (up, down, and both sides), each three dots long. */
    private static void star(World w, Location c, int rgb, double size) {
        Particle.DustOptions core = new Particle.DustOptions(Color.fromRGB(rgb), 1.2f), arm = new Particle.DustOptions(Color.fromRGB(rgb), 0.6f);
        w.spawnParticle(Particle.DUST, c, 1, 0, 0, 0, 0, core);
        double[][] dirs = {{0, 1, 0}, {0, -1, 0}, {1, 0, 0}, {-1, 0, 0}};
        for (double[] d : dirs) for (int k = 1; k <= 3; k++)
            w.spawnParticle(Particle.DUST, c.clone().add(d[0] * size * k / 3, d[1] * size * k / 3, d[2] * size * k / 3), 1, 0, 0, 0, 0, arm);
    }
}
