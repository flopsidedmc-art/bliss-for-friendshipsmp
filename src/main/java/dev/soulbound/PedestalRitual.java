package dev.soulbound;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The Pedestal's rituals as rar's Bliss script had them (RitualMath), on your own build (Pedestal):
 * <ul>
 * <li><b>Repair:</b> drop a Repair Kit within 5 blocks of the open Pedestal, then drop 5 Bottles of Energy by its heart,
 * 3 s apart (lightning round it each time, a thunderstorm from the first). Then 5 pulses, 10 s apart, each give +1
 * energy to everyone standing within 4 blocks of the heart.</li>
 * <li><b>Restoration:</b> drop a Revive Item within 5 blocks with your gem Broken, deposit 5 Bottles of Energy, and stand
 * on the heart. You float up while all eight gems rise and circle you; your own gem's energy climbs back to Pristine
 * (it stays your gem: rar's random new gem is left out, as asked).</li>
 * <li><b>Durability:</b> 5 when it opens, 3 once a ritual starts. Breaking the beacon heart takes 1 and starts a 10 s wait
 * (attempts meanwhile only say so); at 1 the next attempt ends the ritual and closes the Pedestal.</li>
 * </ul>
 * Nothing here is saved: a restart, the Pedestal closing or the player leaving ends a ritual cleanly (displays gone,
 * gravity back).
 */
final class PedestalRitual implements Listener {
    enum Kind { REPAIR, RESTORE }

    private static final String TEAL = "&#96FFD9", GOLD = "&#FFD773";
    /** rar's ring order: Strength, Astra, Flux, Wealth, Puff, Fire, Speed, Life (45 degrees apart). */
    private static final GemType[] RING = {GemType.STRENGTH, GemType.ASTRA, GemType.FLUX, GemType.WEALTH, GemType.PUFF,
            GemType.FIRE, GemType.SPEED, GemType.LIFE};

    private final SoulboundGemsPlugin plugin;
    private final Pedestal pedestal;

    private Kind kind;
    private UUID reviving;
    private int count, cooldown, durability = 5, waitLeft;
    private boolean ascending, fulfilled, hadFlight;
    private final List<ItemDisplay> displays = new ArrayList<>();
    private final List<BukkitTask> tasks = new ArrayList<>();
    private BukkitTask second;

    PedestalRitual(SoulboundGemsPlugin plugin, Pedestal pedestal) {
        this.plugin = plugin;
        this.pedestal = pedestal;
    }

    private GemManager gems() { return plugin.gems(); }

    void start() { second = Bukkit.getScheduler().runTaskTimer(plugin, this::everySecond, 20L, 20L); }

    void shutdown() {
        if (second != null) second.cancel();
        end(null);
    }

    boolean running() { return kind != null; }

    /** The Pedestal opened (or reopened): a fresh 5 durability and no ritual (rar's "bliss pedestal activate"). */
    void opened() { end(null); durability = 5; waitLeft = 0; }

    /** The Pedestal closed: any ritual ends. */
    void closed() { end(null); }

    // ------------------------------------------------------------------ helpers

    private Location heart() { return pedestal.center(); }

    /** The top of the heart, where you stand (rar's PedestalLoc1). */
    private Location top() { Location c = heart(); return c == null ? null : c.add(0.5, 1, 0.5); }

    private boolean within(Location at, double r) {
        Location c = heart();
        return c != null && at.getWorld() != null && at.getWorld().equals(c.getWorld()) && at.distanceSquared(c.clone().add(0.5, 0.5, 0.5)) <= r * r;
    }

    private void nearby(double r, String msg) {
        Location c = heart();
        if (c == null) return;
        String line = FluxMath.colour(msg);
        for (Player p : c.getWorld().getPlayers()) if (within(p.getLocation(), r)) p.sendMessage(line);
    }

    private void later(long ticks, Runnable r) { tasks.add(Bukkit.getScheduler().runTaskLater(plugin, r, ticks)); }

    private void sound(Sound s, float volume, float pitch) {
        Location c = heart();
        if (c != null) c.getWorld().playSound(c, s, volume, pitch);
    }

    /** The player's own standard gem: either hand first, then the inventory. */
    private ItemStack ownGem(Player p) {
        GemManager g = gems();
        for (ItemStack it : new ItemStack[] {p.getInventory().getItemInMainHand(), p.getInventory().getItemInOffHand()})
            if (g.isGem(it) && !g.isMythic(it)) return it;
        for (ItemStack it : p.getInventory().getContents()) if (g.isGem(it) && !g.isMythic(it)) return it;
        return null;
    }

    private boolean isKit(ItemStack it) { return "repairkit".equals(gems().getKind(it)); }

    private boolean isRevive(ItemStack it) {
        String k = gems().getKind(it);
        return "reviveitem_closed".equals(k) || "revivalitem_open".equals(k);
    }

    private boolean isBottle(ItemStack it) { return "energybottle".equals(gems().getKind(it)); }

    private boolean realLightning() { return plugin.getConfig().getBoolean("pedestal.ritual.real-lightning", false); }

    /** rar's pedestalLightning: 3 strikes, each at one of four spots 7-15 blocks out (one per quarter). */
    private void lightning() {
        Location c = heart();
        if (c == null) return;
        for (int i = 0; i < 3; i++) {
            int a = 7 + (int) (Math.random() * 9), b = 7 + (int) (Math.random() * 9);
            int sx = Math.random() < 0.5 ? -1 : 1, sz = Math.random() < 0.5 ? -1 : 1;
            Location at = c.clone().add(sx * a + 0.5, 1, sz * b + 0.5);
            at.setY(c.getWorld().getHighestBlockYAt(at) + 1);
            if (realLightning()) c.getWorld().strikeLightning(at);
            else c.getWorld().strikeLightningEffect(at);
        }
    }

    /**
     * Chapter 3 (revival.sk), every 5 s while a ritual has deposits in: 3 ticks of a lightning flash 7-15 blocks out and
     * 3 campfire smoke 1 above the heart, then 25 ticks of 5 smoke 2 above it (offset 0.8, 0.5, 0.6). Flashes only:
     * Chapter 3's are effects.
     */
    private void ambience() {
        Location c = heart();
        if (c == null || c.getWorld() == null) return;
        Location low = c.clone().add(0.5, 1, 0.5), high = c.clone().add(0.5, 2, 0.5);
        for (int i = 0; i < 3; i++) {
            later(i, () -> {
                int a = 7 + (int) (Math.random() * 9), b = 7 + (int) (Math.random() * 9);
                int sx = Math.random() < 0.5 ? -1 : 1, sz = Math.random() < 0.5 ? -1 : 1;
                Location at = c.clone().add(sx * a + 0.5, 1, sz * b + 0.5);
                at.setY(c.getWorld().getHighestBlockYAt(at) + 1);
                c.getWorld().strikeLightningEffect(at);
                c.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, low, 3, 0.8, 0.5, 0.6, 0, null, true);
            });
        }
        for (int i = 0; i < 25; i++)
            later(3 + i, () -> c.getWorld().spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, high, 5, 0.8, 0.5, 0.6, 0, null, true));
    }

    private void thunder(int seconds) {
        if (!plugin.getConfig().getBoolean("pedestal.ritual.weather", true)) return;
        World w = heart().getWorld();
        w.setStorm(true);
        w.setThundering(true);
        w.setWeatherDuration(seconds * 20);
        w.setThunderDuration(seconds * 20);
    }

    // ------------------------------------------------------------------ starting one (drop the item by the Pedestal)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        Player p = e.getPlayer();
        Item drop = e.getItemDrop();
        ItemStack it = drop.getItemStack();
        if (!pedestal.isOpen()) return;
        if (isBottle(it) && running() && within(p.getLocation(), 2.5)) { deposit(drop); return; }
        if (running() || !within(p.getLocation(), 5)) return;
        if (isKit(it)) {
            later(20, () -> {
                if (!drop.isValid() || running() || !pedestal.isOpen()) return;
                drop.remove();
                begin(Kind.REPAIR, p);
            });
        } else if (isRevive(it)) {
            ItemStack gem = ownGem(p);
            if (gem == null || gems().getEnergy(gem) > 0) {
                p.sendMessage(FluxMath.colour("&cOnly a Broken gem can be restored."));
                return;
            }
            later(20, () -> {
                if (!drop.isValid() || running() || !pedestal.isOpen() || !p.isOnline()) return;
                drop.remove();
                reviving = p.getUniqueId();
                begin(Kind.RESTORE, p);
            });
        }
    }

    private void begin(Kind k, Player p) {
        kind = k;
        count = 0;
        cooldown = 0;
        fulfilled = false;
        durability = 3; // rar: 3 once a ritual starts
        sound(Sound.BLOCK_BEACON_ACTIVATE, 30, 1);
        Bukkit.broadcastMessage(FluxMath.colour("&d" + p.getName() + " has started a " + (k == Kind.REPAIR ? "repair" : "restoration") + " ritual!"));
        nearby(8, TEAL + "Please deposit 1 &lᴇɴᴇʀɢʏ!");
    }

    // ------------------------------------------------------------------ the 5 energy deposits

    /** A Bottle of Energy dropped by the heart: taken a second later if it's off cooldown (otherwise when it is). */
    private void deposit(Item drop) {
        sound(Sound.BLOCK_BEACON_AMBIENT, 40, 1.6f);
        if (RitualMath.deposit(running(), count, cooldown) == RitualMath.Deposit.REFUSED) return;
        later(20, () -> take(drop));
    }

    private void take(Item drop) {
        if (!drop.isValid() || !running()) return;
        RitualMath.Deposit d = RitualMath.deposit(true, count, cooldown);
        if (d == RitualMath.Deposit.REFUSED) return;
        drop.remove();
        sound(Sound.ITEM_AXE_SCRAPE, 10, 0.5f);
        sound(Sound.BLOCK_AMETHYST_BLOCK_BREAK, 20, 1.2f);
        if (d == RitualMath.Deposit.NEXT) {
            if (count == 0) thunder(20);
            count++;
            lightning();
            cooldown = 3;
            nearby(8, TEAL + count + "/5 energy deposited!");
            nearby(8, "&cPlease wait for pedestal cooldown...");
            return;
        }
        count = RitualMath.DEPOSITS;
        fulfilled = true;
        nearby(8, GOLD + "Energy deposit requirement has been fulfilled!");
        if (kind == Kind.REPAIR) repairPulses();
        else {
            thunder(200);
            lightning();
            nearby(8, TEAL + "Please stand on the pedestal center!");
        }
    }

    private int seconds;

    private void everySecond() {
        if (waitLeft > 0) waitLeft--;
        if (++seconds % 5 == 0 && running() && count > 0) ambience();
        if (!running() || cooldown <= 0) return;
        if (--cooldown > 0) return;
        nearby(8, "&6Pedestal cooldown is over. " + TEAL + "Please deposit 1 &lᴇɴᴇʀɢʏ!");
        Location c = heart(); // a bottle dropped during the cooldown counts now (rar)
        for (Entity en : c.getWorld().getNearbyEntities(c, 8, 8, 8)) {
            if (en instanceof Item i && isBottle(i.getItemStack())) { take(i); break; }
        }
    }

    // ------------------------------------------------------------------ the repair: 5 pulses, 10 s apart

    private void repairPulses() {
        for (int n = 1; n <= 5; n++) later(n * 200L, this::pulse);
        later(5 * 200L + 40, () -> {
            sound(Sound.BLOCK_BEACON_DEACTIVATE, 20, 2);
            end(null);
            durability = 5; // rar runs "bliss pedestal activate": ready again
        });
    }

    private void pulse() {
        Location t = top();
        if (t == null) return;
        sound(Sound.BLOCK_BEACON_AMBIENT, 40, 1.6f);
        double[] radii = {0.75, 1, 1.25, 1.5, 1.75, 2, 2.5, 3, 3.5, 4};
        for (int i = 0; i < radii.length; i++) {
            final double r = radii[i];
            later(i / 2, () -> ring(t, r));
        }
        for (Player p : t.getWorld().getPlayers()) {
            if (p.getLocation().distanceSquared(t) > 16) continue;
            ItemStack gem = ownGem(p);
            if (gem == null || !RitualMath.repairs(gems().getEnergy(gem))) continue;
            gems().setEnergy(gem, gems().getEnergy(gem) + 1);
            p.sendMessage(FluxMath.colour("&aThe ritual restores +1 energy (" + EnergyStage.name(gems().getEnergy(gem)) + ")"));
        }
    }

    private static void ring(Location at, double r) {
        int n = (int) Math.max(12, 2 * Math.PI * r / 0.25);
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            at.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, at.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r), 1, 0, 0, 0, 0, null, true);
        }
    }

    // ------------------------------------------------------------------ the restoration: stand on the heart

    @EventHandler(priority = EventPriority.HIGH)
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();
        if (reviving == null || !reviving.equals(p.getUniqueId())) return;
        if (ascending) { // locked in place (rar's RevivalLocked): only the head turns
            if (e.getTo() != null && e.getFrom().distanceSquared(e.getTo()) > 0) {
                Location back = e.getFrom().clone();
                back.setYaw(e.getTo().getYaw());
                back.setPitch(e.getTo().getPitch());
                e.setTo(back);
            }
            return;
        }
        Location t = top();
        if (!fulfilled || kind != Kind.RESTORE || t == null || e.getTo() == null || !t.getWorld().equals(e.getTo().getWorld())) return;
        Location to = e.getTo();
        double dx = to.getX() - t.getX(), dz = to.getZ() - t.getZ();
        if (dx * dx + dz * dz > 0.25 || Math.abs(to.getY() - t.getY()) > 0.6) return;
        ascend(p);
    }

    private void ascend(Player p) {
        ascending = true;
        Location t = top();
        Location spawn = heart().add(0.5, -3, 0.5);
        final int[] tick = {0};
        final BukkitTask[] self = new BukkitTask[1];
        self[0] = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            int s = tick[0]++;
            if (!p.isOnline() || !running()) { self[0].cancel(); return; }
            if (s == RitualMath.LIFT_START) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 30 * 20, 0, false, false, true));
                p.setGravity(false);
                hadFlight = p.getAllowFlight();
                p.setAllowFlight(true); // floating this long would otherwise be kicked for flying
                p.setVelocity(new Vector());
            }
            if (s >= RitualMath.LIFT_START && s < RitualMath.LIFT_START + RitualMath.LIFT_TICKS) {
                p.teleport(p.getLocation().add(0, 0.02, 0));
                if (RitualMath.liftLightning(s)) lightning();
            }
            int g = s - RitualMath.LIFT_START - RitualMath.LIFT_TICKS; // the gems
            if (g == 0) spawnGems(spawn);
            if (g >= 0 && g < RitualMath.GEMS_RISE) placeGems(spawn.clone().add(0, 0.1 * (g + 1), 0), 0);
            int c = g - RitualMath.GEMS_RISE; // circling
            if (c >= 0 && c < RitualMath.CIRCLE_TICKS) {
                placeGems(spawn.clone().add(0, 0.1 * RitualMath.GEMS_RISE, 0), c);
                if (RitualMath.energySteps(c) > RitualMath.energySteps(c - 1)) climb(p);
            }
            if (s >= RitualMath.end()) {
                self[0].cancel();
                finish(p, t);
            }
        }, 1L, 1L);
        tasks.add(self[0]);
    }

    private void spawnGems(Location at) {
        for (GemType type : RING) {
            ItemDisplay d = at.getWorld().spawn(at, ItemDisplay.class, x -> {
                x.setItemStack(gems().createGem(type, 2, 5));
                x.setPersistent(false); // a crash never leaves one behind
                x.setGlowing(true);
                x.setTeleportDuration(1);
            });
            displays.add(d);
        }
    }

    private void placeGems(Location centre, int c) {
        for (int i = 0; i < displays.size(); i++) {
            double a = Math.toRadians(RitualMath.gemAngle(i, c));
            Location l = centre.clone().add(-Math.sin(a) * 6, 0, Math.cos(a) * 6);
            l.setYaw((float) RitualMath.gemAngle(i, c));
            displays.get(i).teleport(l);
        }
    }

    /** One step of the energy climbing back: your own gem, never past Pristine. */
    private void climb(Player p) {
        ItemStack gem = ownGem(p);
        if (gem == null) return;
        gems().setEnergy(gem, Math.min(5, gems().getEnergy(gem) + 1));
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f);
    }

    private void finish(Player p, Location t) {
        ItemStack gem = ownGem(p);
        if (gem != null && gems().getEnergy(gem) < 5) gems().setEnergy(gem, 5); // all the way back, whatever happened on the way
        Color colour = burst(gem == null ? null : gems().getType(gem));
        p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, 1, 0), 350, 1.5, 1.5, 1.5, 0, new Particle.DustOptions(colour, 3f), true);
        for (Entity en : t.getWorld().getNearbyEntities(t, 10, 10, 10)) {
            if (en.equals(p) || !(en instanceof LivingEntity) || en instanceof Player o && o.getGameMode() == GameMode.SPECTATOR) continue;
            Vector away = en.getLocation().toVector().subtract(t.toVector()).setY(0);
            if (away.lengthSquared() < 1e-6) away = new Vector(1, 0, 0);
            en.setVelocity(away.normalize().multiply(2.2).setY(1.5));
        }
        Location at = p.getLocation();
        for (Sound s : new Sound[] {Sound.ENTITY_WARDEN_SONIC_BOOM, Sound.ENTITY_ENDER_DRAGON_GROWL, Sound.BLOCK_BELL_RESONATE,
                Sound.BLOCK_BEACON_ACTIVATE, Sound.ENTITY_GENERIC_EXPLODE}) at.getWorld().playSound(at, s, 2, 1);
        at.getWorld().playSound(at, Sound.ENTITY_WITHER_SPAWN, 0.5f, 0.5f);
        for (Player o : Bukkit.getOnlinePlayers()) {
            o.sendMessage(FluxMath.colour("&a" + p.getName() + " has successfully completed their Restoration ritual!"));
            o.sendMessage(FluxMath.colour("&f" + p.getName() + " has made the advancement &a[Reawakening]"));
            o.playSound(o.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1, 0.5f);
        }
        end(null);
        durability = 5;
    }

    /** rar's burst colours, by the gem you end with. */
    static Color burst(GemType t) {
        if (t == null) return Color.WHITE;
        return switch (t) {
            case STRENGTH -> Color.fromRGB(241, 3, 3);
            case FIRE -> Color.fromRGB(254, 129, 32);
            case WEALTH -> Color.fromRGB(0, 166, 44);
            case SPEED -> Color.fromRGB(254, 253, 23);
            case PUFF -> Color.fromRGB(239, 239, 239);
            case ASTRA -> Color.fromRGB(160, 31, 255);
            case LIFE -> Color.fromRGB(255, 20, 147);
            case FLUX -> Color.fromRGB(94, 215, 255);
            default -> Color.WHITE;
        };
    }

    /** Ends the ritual (if any), cleanly: tasks stopped, gems gone, the restored player free and falling softly. */
    private void end(String why) {
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        for (ItemDisplay d : displays) if (d.isValid()) d.remove();
        displays.clear();
        if (reviving != null) {
            Player p = Bukkit.getPlayer(reviving);
            if (p != null && ascending) {
                p.setGravity(true);
                if (!hadFlight) { p.setFlying(false); p.setAllowFlight(false); }
                p.setFallDistance(0);
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOW_FALLING, 100, 0, false, false, true)); // never a fall from up there
            }
        }
        if (why != null && kind != null) nearby(8, why);
        kind = null;
        reviving = null;
        ascending = false;
        fulfilled = false;
        count = 0;
        cooldown = 0;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        if (reviving != null && reviving.equals(e.getPlayer().getUniqueId())) end("&cThe restoration ritual was interrupted.");
    }

    // ------------------------------------------------------------------ durability: breaking the beacon heart

    /** A break attempt on the beacon heart (Pedestal hands it over; the beacon itself never goes). */
    void breakAttempt(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (p.getGameMode() == GameMode.CREATIVE) return; // rar: creative players aren't counted
        switch (RitualMath.hit(durability, waitLeft)) {
            case WAIT -> p.sendMessage(FluxMath.colour("&cPedestal break cooldown! " + waitLeft + "&a Seconds"));
            case COUNTED -> {
                waitLeft = 10;
                durability--;
                nearby(8, "&cPedestal break attempt, durability is " + durability);
                sound(Sound.BLOCK_ANVIL_LAND, 1, 0.7f);
            }
            case BROKEN -> {
                nearby(8, "&4Pedestal broken, repair process terminated.");
                end(null);
                durability = 3;
                waitLeft = 0;
                pedestal.closeBroken();
            }
        }
    }
}
