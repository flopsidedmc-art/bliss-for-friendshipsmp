package dev.soulbound;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerAnimationEvent;
import org.bukkit.event.player.PlayerAnimationType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Prismatic Edge's ultimate, the Prismatic Drill. Charged by prismatic-edge.drill.hits-needed (20) hits on players
 * (the Edge's name counts them; at 20 it shimmers and says READY). While ready: a backstep (the air dash backwards)
 * opens prismatic-edge.drill.combo-window-ms (2000), and a double left-click in it (anything: air, a block, a player)
 * fires it, if mana was full when the backstep started (it then empties all of it).
 *   1. Spin-up (20 ticks): a white double helix winds up around you, rainbow sparks off it; you're held in place.
 *   2. The drill (up to 40 ticks): you launch the way you look at prismatic-edge.drill.speed for up to .distance blocks
 *      in the spinning tornado, carving a 3x3 tunnel (EdgeBreak: right-tool drops; a never-break block stops it there).
 *      Anyone within .radius (2.5) of the path is pulled in and hit once for .damage, credited to you.
 *   3. The end: the helix bursts into rainbow squares, a deep chime and a crack; you drop out with no fall damage.
 * No damage from blocks, suffocation or falling during it and for 2 s after. Death, logout, a world change, a disabled
 * gem or an event block ends it at once. It's a movement power for the event blocks (edge-drill).
 */
final class EdgeDrill implements Listener {
    private final SoulboundGemsPlugin plugin;
    private final PrismaticEdge edge;
    private final Map<UUID, Long> windowUntil = new HashMap<>();
    private final Set<UUID> windowPaid = new HashSet<>(); // mana was full when the backstep started
    private final Map<UUID, Long> lastSwing = new HashMap<>();
    private final Map<UUID, Run> runs = new HashMap<>();
    private final Map<UUID, Long> safeUntil = new HashMap<>();

    private static final class Run {
        BukkitTask task;
        int tick;
        Location anchor;
        Vector dir;
        Location pos; // the centre of the drill (your body)
        double travelled;
        final Set<UUID> hit = new HashSet<>();
    }

    EdgeDrill(SoulboundGemsPlugin plugin, PrismaticEdge edge) {
        this.plugin = plugin;
        this.edge = edge;
    }

    boolean windowOpen(Player p) { return windowUntil.getOrDefault(p.getUniqueId(), 0L) >= System.currentTimeMillis(); }

    boolean drilling(Player p) { return runs.containsKey(p.getUniqueId()); }

    /** A backstep: with the drill READY, the combo window opens (and remembers whether mana was full before it). */
    void backstep(Player p, boolean manaWasFull) {
        if (!edge.ready(p.getInventory().getItemInMainHand())) return;
        windowUntil.put(p.getUniqueId(), System.currentTimeMillis() + (long) edge.cfg("drill.combo-window-ms", 2000));
        if (manaWasFull) windowPaid.add(p.getUniqueId()); else windowPaid.remove(p.getUniqueId());
    }

    /** A double left-click in the window: the drill (or, without full mana, the "not ready" tick). Any left-click counts. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onSwing(PlayerAnimationEvent e) {
        if (e.getAnimationType() != PlayerAnimationType.ARM_SWING) return;
        Player p = e.getPlayer();
        if (!windowOpen(p) || !edge.holds(p) || drilling(p)) return;
        long now = System.currentTimeMillis();
        Long prev = lastSwing.get(p.getUniqueId());
        if (prev == null || now - prev > (long) edge.cfg("slash.double-click-ms", 350)) { lastSwing.put(p.getUniqueId(), now); return; }
        lastSwing.remove(p.getUniqueId());
        windowUntil.remove(p.getUniqueId());
        boolean paid = windowPaid.remove(p.getUniqueId());
        if (!paid || !edge.ready(p.getInventory().getItemInMainHand())) { GemSounds.playTo(plugin, "prismatic-edge.no-mana", p); return; }
        if (plugin.eventRefuses(p, "edge-drill") || plugin.listener() != null && plugin.listener().isGemDisabled(p)) return;
        edge.empty(p); // it costs all of it
        start(p);
    }

    private void start(Player p) {
        Run r = new Run();
        r.anchor = p.getLocation().clone();
        runs.put(p.getUniqueId(), r);
        safeUntil.put(p.getUniqueId(), Long.MAX_VALUE);
        r.task = Bukkit.getScheduler().runTaskTimer(plugin, () -> step(p, r), 0L, 1L);
    }

    private void step(Player p, Run r) {
        if (!p.isOnline() || p.isDead() || plugin.eventBlocks(p, "edge-drill") || plugin.listener() != null && plugin.listener().isGemDisabled(p)) {
            end(p, false);
            return;
        }
        int t = r.tick++;
        World w = p.getWorld();
        if (t < 20) { // 1. spin-up: held in place, the helix winds up
            Location hold = r.anchor.clone();
            hold.setYaw(p.getLocation().getYaw());
            hold.setPitch(p.getLocation().getPitch());
            p.teleport(hold);
            p.setVelocity(new Vector());
            helix(w, r.anchor.clone().add(0, 0.1, 0), new Vector(0, 1, 0), 6.0 * (t + 1) / 20, 0.9, t, 30);
            if (t % 4 == 0) GemSounds.playScaled(plugin, "prismatic-edge.drill-whir", r.anchor, null, 1.0, 0.7 + t * 0.04);
            if (t == 19) {
                r.dir = p.getEyeLocation().getDirection().normalize(); // the way you look as it launches
                r.pos = p.getLocation().add(0, 0.9, 0);
                GemSounds.play(plugin, "prismatic-edge.drill-launch", r.pos);
            }
            return;
        }
        // 2. the drill
        double speed = Math.max(0.1, edge.cfg("drill.speed", 0.6)), max = edge.cfg("drill.distance", 20);
        if (t >= 20 + 40 || r.travelled >= max) { end(p, true); return; }
        Location next = r.pos.clone().add(r.dir.clone().multiply(speed));
        ItemStack sword = p.getInventory().getItemInMainHand();
        for (double[] c : EdgeMath.crossSection(new double[] {next.getX(), next.getY(), next.getZ()}, new double[] {r.dir.getX(), r.dir.getY(), r.dir.getZ()})) {
            Block b = w.getBlockAt((int) Math.floor(c[0]), (int) Math.floor(c[1]), (int) Math.floor(c[2]));
            EdgeMath.Cut cut = EdgeBreak.cut(plugin, b);
            if (cut == EdgeMath.Cut.NEVER) { end(p, true); return; } // a protected or unbreakable block stops it there
            if (cut == EdgeMath.Cut.BREAK) EdgeBreak.breakIt(b, sword); // at most 9 a tick
        }
        r.pos = next;
        r.travelled += speed;
        Location body = next.clone().subtract(0, 0.9, 0);
        body.setYaw(p.getLocation().getYaw());
        body.setPitch(p.getLocation().getPitch());
        p.teleport(body);
        p.setVelocity(new Vector());
        p.setFallDistance(0);
        helix(w, next.clone().subtract(r.dir.clone().multiply(1.5)), r.dir, 3.0, 1.5, t, 40);
        pullAndHit(p, r, w);
    }

    /** Anyone within the radius of the path: pulled into the tornado and hit once, credited to you. */
    private void pullAndHit(Player p, Run r, World w) {
        double radius = edge.cfg("drill.radius", 2.5), dmg = edge.cfg("drill.damage", 10.0);
        boolean trusted = edge.cfgB("drill.hit-trusted", false);
        double[] a = {r.pos.getX(), r.pos.getY(), r.pos.getZ()}, d = {r.dir.getX(), r.dir.getY(), r.dir.getZ()};
        for (LivingEntity le : PrismaticEdge.livingNear(r.pos, radius + 1)) {
            if (le.equals(p)) continue;
            if (le instanceof Player o && !trusted && plugin.listener() != null && plugin.listener().isTrusted(p, o)) continue;
            Location c = le.getLocation().add(0, le.getHeight() / 2, 0);
            if (EdgeMath.toLine(new double[] {c.getX(), c.getY(), c.getZ()}, a, d) > radius || c.distance(r.pos) > radius + 1) continue;
            Vector pull = r.pos.toVector().subtract(c.toVector()).multiply(0.35).add(r.dir.clone().multiply(0.6));
            le.setVelocity(pull); // kept in the tornado's path while it passes
            if (r.hit.add(le.getUniqueId())) {
                if (plugin.listener() != null) plugin.listener().rawAbilityHit(le, dmg, p); else le.damage(dmg, p);
            }
        }
    }

    /** Two intertwined white spirals along {@code axis} from {@code base}, with rainbow sparks flicking off. */
    private static void helix(World w, Location base, Vector axis, double length, double radius, int t, int points) {
        double[][] uv = EdgeMath.perpendicular(new double[] {axis.getX(), axis.getY(), axis.getZ()});
        Vector u = new Vector(uv[0][0], uv[0][1], uv[0][2]), v = new Vector(uv[1][0], uv[1][1], uv[1][2]), ax = axis.clone().normalize();
        Particle.DustOptions white = new Particle.DustOptions(Color.WHITE, 0.8f);
        int n = Math.max(4, points / 2);
        for (int s = 0; s < 2; s++) {
            for (int i = 0; i < n; i++) {
                double f = i / (double) n, ang = f * Math.PI * 6 + t * 0.5 + s * Math.PI;
                Location at = base.clone().add(ax.clone().multiply(f * length))
                        .add(u.clone().multiply(Math.cos(ang) * radius)).add(v.clone().multiply(Math.sin(ang) * radius));
                w.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, white);
                if (i % 6 == t % 6) w.spawnParticle(Particle.DUST, at, 1, 0.1, 0.1, 0.1, 0, new Particle.DustOptions(Color.fromRGB(EdgeMath.rainbow(i + t)), 0.9f));
            }
        }
    }

    /** Over (or cut short): the burst and the sound if it ran to its end, the charge back to 0, safe for 2 s. */
    void end(Player p, boolean burst) {
        Run r = runs.remove(p.getUniqueId());
        windowUntil.remove(p.getUniqueId());
        windowPaid.remove(p.getUniqueId());
        lastSwing.remove(p.getUniqueId());
        if (r == null) { safeUntil.remove(p.getUniqueId()); return; }
        if (r.task != null) r.task.cancel();
        safeUntil.put(p.getUniqueId(), System.currentTimeMillis() + 2000);
        if (p.isOnline()) {
            p.setFallDistance(0);
            ItemStack it = p.getInventory().getItemInMainHand();
            if (edge.isEdge(it)) edge.setCharge(it, 0); // the shimmer goes with it
            else for (ItemStack s : p.getInventory().getContents()) if (edge.isEdge(s)) edge.setCharge(s, 0);
            if (burst) {
                Location c = r.pos == null ? p.getLocation().add(0, 1, 0) : r.pos;
                for (int i = 0; i < 120; i++)
                    c.getWorld().spawnParticle(Particle.DUST, c, 1, 1.6, 1.6, 1.6, 0, new Particle.DustOptions(Color.fromRGB(EdgeMath.rainbow(i)), 1.4f));
                GemSounds.play(plugin, "prismatic-edge.drill-end", c);
            }
        }
    }

    /** No damage from blocks, suffocation or falling while drilling and for 2 s after. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Long until = safeUntil.get(p.getUniqueId());
        if (until == null || until < System.currentTimeMillis()) return;
        switch (e.getCause()) {
            case SUFFOCATION, FALL, CONTACT, FLY_INTO_WALL, CRAMMING, FALLING_BLOCK -> e.setCancelled(true);
            default -> { }
        }
    }

    void shutdown() {
        for (UUID id : new java.util.ArrayList<>(runs.keySet())) {
            Player p = Bukkit.getPlayer(id);
            Run r = runs.remove(id);
            if (r != null && r.task != null) r.task.cancel();
            if (p != null) p.setFallDistance(0);
        }
        windowUntil.clear();
        windowPaid.clear();
        safeUntil.clear();
    }
}
