package dev.soulbound;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityShootBowEvent;
import org.bukkit.event.player.PlayerExpChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * The Wealth gem as Chapter 3 had it (wealth.sk, bliss.sk), decisions W1-W3:
 * passives Luck, Hero of the Village (II at Tier 2), Mending / Looting III / Fortune III on the whole inventory (energy
 * 3+), and with the gem in your off hand Bonus Ores (25%), Extra EXP (x2), Durability Chip (crit or sprint hits take 2
 * from each armour piece) and, Tier 2, Double Debris; Unfortune (a hit: 40 s of a 33% chance that what they do fails)
 * and Item Lock (left-click: the held item of everyone within 2 locked 30 s) share one cooldown; Rich Rush (right-click:
 * 5 minutes of double ore and mob loot, Haste II) and Amplification (right-click an entity: +1 to max-level enchants for
 * you and your trusted players by it, 50 s) share another. Unfortune and Item Lock spare trusted players (W3).
 */
final class WealthPower implements Listener {
    private static final String GEM = "wealth", C = "&#0EC912";
    static final Color GREEN = Color.fromRGB(0, 166, 44), BRIGHT = Color.fromRGB(14, 201, 18);

    private final SoulboundGemsPlugin plugin;
    private final Random random = new Random();

    private final Map<UUID, Long> unfortunate = new HashMap<>();           // victim -> until
    private record Lock(Material item, long until) {}
    private final Map<UUID, Lock> locks = new HashMap<>();                   // victim -> the item they can't use
    private final Map<UUID, Long> rush = new HashMap<>();                    // Rich Rush -> until
    private record Bar(UUID viewer, String title, BossBar bar, long from, long until) {}
    private final List<Bar> bars = new ArrayList<>();
    private BukkitTask task;

    WealthPower(SoulboundGemsPlugin plugin) { this.plugin = plugin; }

    private GemListener gl() { return plugin.listener(); }
    private GemChat chat() { return plugin.chat(); }
    private double cfg(String path, double def) { return plugin.getConfig().getDouble("wealth." + path, def); }
    private double budget() { return Math.max(0.1, plugin.getConfig().getDouble("particles.budget", 1.0)); }

    void start() { task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L); }

    void shutdown() {
        if (task != null) task.cancel();
        for (Bar b : bars) { Player v = Bukkit.getPlayer(b.viewer); if (v != null) v.hideBossBar(b.bar); }
        bars.clear();
        unfortunate.clear();
        locks.clear();
        rush.clear();
    }

    private static boolean active(Map<UUID, Long> m, UUID id) { Long u = m.get(id); return u != null && u > System.currentTimeMillis(); }

    boolean rushing(Player p) { return active(rush, p.getUniqueId()); }

    /** The Wealth gem in this hand, or null (Broken gems do nothing). */
    private ItemStack wealth(ItemStack it) {
        return it != null && plugin.gems().isGem(it) && plugin.gems().getType(it) == GemType.WEALTH && plugin.gems().getEnergy(it) > 0 ? it : null;
    }

    private ItemStack offhand(Player p) { return gl().isGemDisabled(p) ? null : wealth(p.getInventory().getItemInOffHand()); }

    // ------------------------------------------------------------------ passives (bliss.sk, S2, W1)

    /** Every passive tick with the gem in a hand. */
    void passives(Player p, int tier, int energy, boolean inOffHand) {
        int t = Math.max(40, plugin.getConfig().getInt("passives.tick-seconds", 2) * 20 + 40);
        p.addPotionEffect(new PotionEffect(PotionEffectType.LUCK, t, 0, true, false, false));
        p.addPotionEffect(new PotionEffect(PotionEffectType.HERO_OF_THE_VILLAGE, t, tier >= 2 ? 1 : 0, true, false, false));
        if (energy <= 2) return;
        boolean shields = tier < 2 && !inOffHand; // Chapter 3: only a Tier 1 gem in the main hand mends shields and elytra
        for (ItemStack it : p.getInventory().getContents()) {
            if (it == null || it.getType().isAir() || plugin.gems().isGem(it)) continue;
            String n = it.getType().name();
            if (WealthMath.mendable(n, shields) && it.getEnchantmentLevel(Enchantment.MENDING) < 1) it.addUnsafeEnchantment(Enchantment.MENDING, 1);
            if (n.endsWith("_SWORD") && it.getEnchantmentLevel(Enchantment.LOOTING) < 3) it.addUnsafeEnchantment(Enchantment.LOOTING, 3);
            if (WealthMath.fortuneTool(n) && it.getEnchantmentLevel(Enchantment.SILK_TOUCH) == 0 && it.getEnchantmentLevel(Enchantment.FORTUNE) < 3)
                it.addUnsafeEnchantment(Enchantment.FORTUNE, 3);
        }
    }

    /** Extra EXP: the gem in your off hand doubles every bit of XP you get. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onExp(PlayerExpChangeEvent e) {
        if (e.getAmount() > 0 && offhand(e.getPlayer()) != null) e.setAmount(e.getAmount() * 2);
    }

    /**
     * The drops as they really fall (Fortune counted): Bonus Ores (off hand, 25% for a second set), Rich Rush (always a
     * second set). Silk Touch: the single block only (B9). Double Debris (Tier 2, off hand): ancient debris drops 2 scrap.
     */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrops(BlockDropItemEvent e) {
        Player p = e.getPlayer();
        Material was = e.getBlockState().getType();
        ItemStack off = offhand(p);
        if (was == Material.ANCIENT_DEBRIS) {
            if (off != null && plugin.gems().getTier(off) >= 2) {
                for (var item : e.getItems()) item.remove();
                e.getItems().clear();
                e.getBlock().getWorld().dropItemNaturally(e.getBlock().getLocation().add(0.5, 0.5, 0.5), new ItemStack(Material.NETHERITE_SCRAP, 2));
            }
            return;
        }
        if (!WealthMath.ore(was.name()) || e.getItems().isEmpty()) return;
        if (p.getInventory().getItemInMainHand().getEnchantmentLevel(Enchantment.SILK_TOUCH) > 0) return;
        int extra = 0;
        if (off != null && random.nextDouble() < cfg("bonus-ores.chance", 0.25)) extra++;
        if (rushing(p) && !gl().isGemDisabled(p)) {
            extra++;
            e.getBlock().getWorld().spawnParticle(Particle.DUST, e.getBlock().getLocation().add(0.5, 0.5, 0.5), 30, 0.15, 0.15, 0.15, 0,
                    new Particle.DustOptions(BRIGHT, 1f), true);
        }
        Location at = e.getBlock().getLocation().add(0.5, 0.5, 0.5);
        for (int i = 0; i < extra; i++)
            for (var item : e.getItems()) e.getBlock().getWorld().dropItemNaturally(at, item.getItemStack().clone());
    }

    /** Rich Rush: what mobs you kill drops twice (not players, nor mules, donkeys, llamas or foxes). */
    @EventHandler(priority = EventPriority.HIGH)
    public void onKill(EntityDeathEvent e) {
        Player k = e.getEntity().getKiller();
        if (k == null || !rushing(k) || !WealthMath.doubleLoot(e.getEntityType().name())) return;
        List<ItemStack> more = new ArrayList<>();
        for (ItemStack s : e.getDrops()) if (s != null && !plugin.gems().isGem(s)) more.add(s.clone());
        e.getDrops().addAll(more);
    }

    /** Durability Chip: the gem in your off hand: a critical or sprinting hit takes 2 from each of their armour pieces. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChip(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v) || v.equals(p)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || offhand(p) == null) return;
        if (!e.isCritical() && !p.isSprinting()) return;
        if (v instanceof Player o && gl().isTrusted(p, o)) return;
        EntityEquipment eq = v.getEquipment();
        if (eq == null) return;
        int chip = (int) cfg("durability-chip.amount", 2);
        ItemStack[] armour = eq.getArmorContents();
        boolean changed = false;
        for (ItemStack a : armour) {
            if (a == null || a.getType().isAir() || a.getType().getMaxDurability() <= 0) continue;
            if (!(a.getItemMeta() instanceof Damageable d) || d.isUnbreakable()) continue;
            d.setDamage(Math.min(a.getType().getMaxDurability(), d.getDamage() + chip)); // Chapter 3: down to none left, never broken here
            a.setItemMeta(d);
            changed = true;
        }
        if (changed) eq.setArmorContents(armour);
    }

    // ------------------------------------------------------------------ Unfortune (a hit) and Item Lock (left-click): one cooldown (S3)

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onUnfortune(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v) || v.equals(p)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting()) return;
        ItemStack gem = wealth(p.getInventory().getItemInMainHand());
        if (gem == null || plugin.gems().getTier(gem) < 2 || gl().isGemDisabled(p)) return;
        int energy = plugin.gems().getEnergy(gem);
        if (!EnergyStage.allowsPowers(energy)) return;
        if (gl().blurClones() != null && gl().blurClones().isClone(v)) return;
        if (v instanceof Player o && gl().isTrusted(p, o)) { chat().ally(p, GEM); return; } // W3: never your trusted players
        long left = gl().cooldownLeft(p, "unfortunate");
        if (left > 0) {
            chat().cooldown(p, GEM, "unfortunate-cooldown", C + "🔮 &cYour &f🍀" + C + "Unfortunate &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "unfortunate", "unfortunate", energy);
        long ms = (long) (cfg("unfortunate.seconds", 40) * 1000);
        unfortunate.put(v.getUniqueId(), System.currentTimeMillis() + ms);
        chat().say(p, GEM, "unfortunate", C + "🔮 &#B8FFFBYou have used &f🍀" + C + "Unfortunate &#B8FFFBon &e{player}", "player", chat().name(v));
        if (v instanceof Player o) {
            chat().say(o, GEM, "unfortunate-affected", C + "🔮 &#B8FFFBYou have been affected with &f🍀" + C + "Unfortunate &#B8FFFBby &e{player}", "player", chat().name(p));
            bar(o, "Unfortunate", ms);
        }
        line(p, v);
        GemSounds.play(plugin, "wealth.unfortunate", p.getLocation());
    }

    /** Left-click (not on anyone: a hit is Unfortune, B16): every untrusted player within 2 has their held item locked 30 s. */
    void itemLock(Player p, int energy) {
        long left = gl().cooldownLeft(p, "unfortunate");
        if (left > 0) {
            chat().cooldown(p, GEM, "itemlock-cooldown", C + "🔮 &cYour &f🍀" + C + "Item Lock &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "unfortunate", "itemlock", energy);
        chat().say(p, GEM, "itemlock", C + "🔮 &#B8FFFBYou have used &f🍀" + C + "Item Lock");
        GemSounds.play(plugin, "wealth.item-lock", p.getLocation());
        double r = cfg("itemlock.radius", 2);
        rings(p.getLocation(), r, true);
        long ms = (long) (cfg("itemlock.seconds", 30) * 1000);
        for (Player o : p.getWorld().getPlayers()) { // B6: everyone at once
            if (o.equals(p) || o.isDead() || o.getLocation().distanceSquared(p.getLocation()) > r * r || gl().isTrusted(p, o)) continue;
            ItemStack held = o.getInventory().getItemInMainHand();
            if (held.getType().isAir() || plugin.gems().isGem(held)) continue; // Chapter 3: never a gem
            locks.put(o.getUniqueId(), new Lock(held.getType(), System.currentTimeMillis() + ms));
            o.setCooldown(held.getType(), (int) (ms / 50));
            chat().say(o, GEM, "itemlock-affected", C + "🔮 &#B8FFFBYour held item has been locked for " + C + "{seconds} seconds &#B8FFFBby " + C + "{player}",
                    "player", chat().name(p), "seconds", String.valueOf(ms / 1000));
            bar(o, "Item Lock", ms);
        }
    }

    /** Their locked item, if they hold it (main hand, or the off hand for eating). */
    private boolean locked(Player p, boolean offhandToo) {
        Lock l = locks.get(p.getUniqueId());
        if (l == null) return false;
        if (l.until <= System.currentTimeMillis()) { locks.remove(p.getUniqueId()); return false; }
        return p.getInventory().getItemInMainHand().getType() == l.item
                || (offhandToo && p.getInventory().getItemInOffHand().getType() == l.item);
    }

    /** Unfortune's 33%: the anvil sound, and it doesn't happen. */
    private boolean unlucky(Player p) {
        if (!active(unfortunate, p.getUniqueId()) || random.nextDouble() >= cfg("unfortunate.chance", 0.33)) return false;
        p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_LAND, 0.6f, 1f);
        return true;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() == Action.PHYSICAL) return;
        Player p = e.getPlayer();
        boolean left = e.getAction() == Action.LEFT_CLICK_AIR || e.getAction() == Action.LEFT_CLICK_BLOCK;
        if (left && p.getTargetEntity(4) != null) return; // the swing of a hit: onAttack rolls for that one
        if (locked(p, false) || unlucky(p)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) { if (locked(e.getPlayer(), true)) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) { if (locked(e.getPlayer(), false)) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent e) {
        if (e.getDamager() instanceof Player p && e.getCause() == EntityDamageEvent.DamageCause.ENTITY_ATTACK && !gl().abilityHitting()) {
            if (locked(p, false) || unlucky(p)) e.setCancelled(true);
        } else if (e.getDamager() instanceof LivingEntity mob && !(mob instanceof Player) && active(unfortunate, mob.getUniqueId())
                && random.nextDouble() < cfg("unfortunate.chance", 0.33)) {
            e.setCancelled(true); // Chapter 3: an unlucky mob misses too
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onShoot(EntityShootBowEvent e) {
        if (e.getEntity() instanceof Player p ? unlucky(p) : active(unfortunate, e.getEntity().getUniqueId()) && random.nextDouble() < cfg("unfortunate.chance", 0.33))
            e.setCancelled(true);
    }

    // ------------------------------------------------------------------ Rich Rush (right-click) and Amplification (right-click an entity): one cooldown

    void richRush(Player p, int energy) {
        long left = gl().cooldownLeft(p, "richrush");
        if (left > 0) {
            chat().cooldown(p, GEM, "richrush-cooldown", C + "🔮 &cYour &f💸" + C + "Rich Rush &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "richrush", "richrush", energy);
        double minutes = cfg("richrush.minutes", 5);
        rush.put(p.getUniqueId(), System.currentTimeMillis() + (long) (minutes * 60_000));
        p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, (int) (cfg("richrush.haste-seconds", 150) * 20), 1, false, false, true));
        chat().say(p, GEM, "richrush", C + "🔮 &#B8FFFBYou have used &f💸" + C + "Rich Rush &#B8FFFBfor " + C + "{minutes} minutes",
                "minutes", FluxMath.fmt(minutes));
        Location at = p.getLocation().add(0, 1, 0);
        p.getWorld().spawnParticle(Particle.DUST, at, 10, 0.3, 0.3, 0.3, 0, new Particle.DustOptions(BRIGHT, 1f), true);
        p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, at, 5, 0.4, 0.4, 0.4, 0, null, true);
        GemSounds.play(plugin, "wealth.rich-rush", p.getLocation());
    }

    /** Right-click an entity: you and your trusted players within 2.5 of it get +1 to their top enchants for 50 s. */
    void amplification(Player p, int energy, Entity target) {
        long left = gl().cooldownLeft(p, "richrush");
        if (left > 0) {
            chat().cooldown(p, GEM, "amplification-cooldown", C + "🔮 &cYour &f💸" + C + "Amplification &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        if (plugin.amplification() == null) return;
        gl().cooldownStart(p, "richrush", "amp", energy);
        chat().say(p, GEM, "amplification", C + "🔮 &#B8FFFBYou have used " + C + "Amplification &#B8FFFBon " + C + "{player}", "player", chat().name(target));
        Location at = target.getLocation();
        rings(at, cfg("amplification.radius", 2.5), false);
        for (Player o : plugin.amplification().cast(p, at, cfg("amplification.radius", 2.5), (int) cfg("amplification.seconds", 50)))
            if (!o.equals(p)) chat().say(o, GEM, "amplification-affected", C + "🔮 &#B8FFFBYou have been affected with " + C + "Amplification &#B8FFFBby " + C + "{player}", "player", chat().name(p));
    }

    // ------------------------------------------------------------------ the look

    /** A green boss bar draining over the time. */
    private void bar(Player v, String title, long ms) {
        long now = System.currentTimeMillis();
        bars.removeIf(b -> {
            if (b.viewer.equals(v.getUniqueId()) && b.title().equals(title)) { v.hideBossBar(b.bar); return true; }
            return false;
        });
        BossBar bar = BossBar.bossBar(Component.text(GemNames.tx(title)), 1f, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
        v.showBossBar(bar);
        bars.add(new Bar(v.getUniqueId(), title, bar, now, now + Math.max(50, ms)));
    }

    private void tick() {
        long now = System.currentTimeMillis();
        bars.removeIf(b -> {
            Player v = Bukkit.getPlayer(b.viewer);
            if (v == null) return true;
            if (now >= b.until) { v.hideBossBar(b.bar); return true; }
            b.bar.progress((float) Math.max(0, Math.min(1, (b.until - now) / (double) (b.until - b.from))));
            return false;
        });
        if (now % 20_000 < 50) { // tidy every 20 s
            unfortunate.values().removeIf(u -> u <= now);
            locks.values().removeIf(l -> l.until <= now);
            rush.values().removeIf(u -> u <= now);
        }
    }

    /** WealthLine: green dust and smoke from you to them, every 3 ticks for 3 s. */
    private void line(Player p, LivingEntity v) {
        for (int i = 0; i < 20; i++) {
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
                    p.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, new Particle.DustOptions(GREEN, 1f), true);
                    p.getWorld().spawnParticle(Particle.SMOKE, at, 1, 0, 0, 0, 0, null, true);
                }
            }, i * 3L);
        }
    }

    /** WealthCircle(EXP): green rings growing by 0.5 a tick to the radius, then the last one 7 times (happy villager or smoke). */
    private void rings(Location at, double r, boolean villager) {
        int steps = Math.max(1, (int) Math.round(r * 2) - 1);
        for (int i = 0; i < steps; i++) {
            final double rad = 1 + 0.5 * i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, Math.min(rad, r), villager), i);
        }
        for (int i = 0; i < 7; i++) Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, r, villager), steps + i * 6L);
    }

    private void ring(Location at, double r, boolean villager) {
        World w = at.getWorld();
        if (w == null) return;
        int n = (int) Math.max(12, Math.min(80 * budget(), 2 * Math.PI * r / 0.1));
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            Location l = at.clone().add(Math.cos(a) * r, 0.1, Math.sin(a) * r);
            w.spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, new Particle.DustOptions(GREEN, 1f), true);
            if (i % 3 == 0) w.spawnParticle(villager ? Particle.HAPPY_VILLAGER : Particle.SMOKE, l, 1, 0, 0, 0, 0, null, true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        bars.removeIf(b -> b.viewer.equals(id));
    }
}
