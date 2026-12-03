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
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.BoundingBox;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Prismatic Edge's Shrine slash: double left-click a block (within prismatic-edge.slash.double-click-ms) and a
 * giant curved cut follows your swing: an arc in the plane of your look and your flat right, its middle on the block
 * you clicked, prismatic-edge.slash.length (10) blocks along the curve, prismatic-edge.slash.thickness (3) blocks thick
 * across the swing plane. White squares sweep along the arc
 * over 3 ticks, rainbow squares burst, then every block on it breaks at once (EdgeBreak: right-tool drops; never the
 * protected or unbreakable ones) and everyone whose hitbox touches it (or the block above it) takes
 * prismatic-edge.slash.damage once. Kept in its own class so it's easy to build on.
 */
final class ShrineSlash implements Listener {
    private final SoulboundGemsPlugin plugin;
    private final PrismaticEdge edge;
    private final Map<UUID, Long> lastClick = new HashMap<>(), lastSlash = new HashMap<>();

    ShrineSlash(SoulboundGemsPlugin plugin, PrismaticEdge edge) {
        this.plugin = plugin;
        this.edge = edge;
    }

    void forget(UUID id) { lastClick.remove(id); lastSlash.remove(id); }

    @EventHandler(priority = EventPriority.HIGH)
    public void onLeftClick(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.LEFT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        Player p = e.getPlayer();
        if (!edge.holds(p) || edge.drill.windowOpen(p)) return; // in the drill's window a double left-click is the drill
        long now = System.currentTimeMillis();
        Long prev = lastClick.get(p.getUniqueId());
        if (prev == null || now - prev > (long) edge.cfg("slash.double-click-ms", 350)) { lastClick.put(p.getUniqueId(), now); return; }
        lastClick.remove(p.getUniqueId());
        e.setCancelled(true);
        slash(p, e.getClickedBlock());
    }

    /** The cut: the anti-spam gap, the mana, then the arc (SlashMath in EdgeMath.arc) and its show. */
    void slash(Player p, Block clicked) {
        long now = System.currentTimeMillis();
        if (!EdgeMath.gapOk(lastSlash.getOrDefault(p.getUniqueId(), 0L), now, (long) edge.cfg("slash.gap-ms", 1000))) return;
        if (!edge.spend(p, edge.cfg("mana.cost.slash", 35))) return;
        lastSlash.put(p.getUniqueId(), now);
        Location eye = p.getEyeLocation();
        double radius = Math.max(3, eye.toVector().distance(clicked.getLocation().add(0.5, 0.5, 0.5).toVector()));
        double[] look = EdgeMath.look(eye.getYaw(), eye.getPitch()), right = EdgeMath.right(eye.getYaw());
        List<double[]> points = EdgeMath.arc(new double[] {eye.getX(), eye.getY(), eye.getZ()}, look, right, radius, edge.cfg("slash.length", 10), 0.25);
        World w = p.getWorld();
        int[] t = {0};
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!p.isOnline() || p.getWorld() != w) { task.cancel(); return; }
            int k = t[0]++;
            if (k < 3) { // white squares sweep in, end to end
                int from = points.size() * k / 3, to = points.size() * (k + 1) / 3;
                for (int i = from; i < to; i++) {
                    Location at = loc(w, points.get(i));
                    w.spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, new Particle.DustOptions(Color.WHITE, 0.8f));
                    w.spawnParticle(Particle.WHITE_ASH, at, 1, 0.05, 0.05, 0.05, 0);
                }
                return;
            }
            task.cancel();
            for (int i = 0; i < points.size(); i++) // then the rainbow burst along the same arc (at most ~150 a tick)
                w.spawnParticle(Particle.DUST, loc(w, points.get(i)), 2, 0.08, 0.08, 0.08, 0, new Particle.DustOptions(Color.fromRGB(EdgeMath.rainbow(i)), 1.3f));
            cut(p, w, EdgeMath.blocks(EdgeMath.thick(points, look, right, (int) edge.cfg("slash.thickness", 3)))); // a 3-block-thick cut
            GemSounds.play(plugin, "prismatic-edge.slash", loc(w, points.get(points.size() / 2)));
        }, 0L, 1L);
    }

    private static Location loc(World w, double[] p) { return new Location(w, p[0], p[1], p[2]); }

    /** Every block on the cut breaks at once (EdgeBreak); everyone touching it (or the block above) is hit once. */
    private void cut(Player p, World w, List<int[]> blocks) {
        ItemStack sword = p.getInventory().getItemInMainHand();
        List<BoundingBox> band = new ArrayList<>();
        for (int[] b : blocks) {
            Block bl = w.getBlockAt(b[0], b[1], b[2]);
            if (EdgeBreak.cut(plugin, bl) == EdgeMath.Cut.BREAK) EdgeBreak.breakIt(bl, sword);
            band.add(new BoundingBox(b[0], b[1], b[2], b[0] + 1, b[1] + 2, b[2] + 1)); // the cut and the block above it
        }
        if (band.isEmpty()) return;
        BoundingBox all = band.get(0).clone();
        for (BoundingBox bb : band) all.union(bb);
        Set<UUID> hit = new HashSet<>(); // once per slash
        boolean trusted = edge.cfgB("slash.hit-trusted", false);
        double dmg = edge.cfg("slash.damage", 10.0);
        for (var en : w.getNearbyEntities(all.clone().expand(1))) {
            if (!(en instanceof LivingEntity le) || le.equals(p) || en instanceof org.bukkit.entity.ArmorStand || !hit.add(le.getUniqueId())) continue;
            if (le instanceof Player o && !trusted && plugin.listener() != null && plugin.listener().isTrusted(p, o)) continue;
            BoundingBox box = le.getBoundingBox();
            boolean touches = false;
            for (BoundingBox bb : band) if (bb.overlaps(box)) { touches = true; break; }
            if (!touches) continue;
            if (plugin.listener() != null) plugin.listener().rawAbilityHit(le, dmg, p); else le.damage(dmg, p);
        }
    }
}
