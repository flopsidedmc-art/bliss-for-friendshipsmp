package dev.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Flux as in Chapter 3 (flux: in config.yml, numbers in FluxMath).
 * <ul>
 * <li>The watt bank (0-2,000,000) fills from the Watt Deposit (Q on the Tier 2 gem in your inventory) or by right-clicking
 * a deposit item with the gem in your off hand. Q with the gem in your hand starts or pauses charging: 0.667% of the bank
 * a second goes into the kinetic charge while you hold the gem.</li>
 * <li>Past 100% it's Overcharge: a 5 s warning, then the charge climbs and hurts you until 115%, where it jumps to 200%.</li>
 * <li>Energy Beam [left-click]: charge% of each victim's current health, armour shredded; between 100 and 200% it costs
 * an energy instead; at 200% it leaves you at half a heart and throws you back. Ground [hit a player]: shares the beam's
 * cooldown, a stun and half the charge as true damage. Kinetic Overdrive [right-click an entity]: ATTACK and MINING
 * points from what the marked do.</li>
 * <li>Passives: Flow State, Shocking Chance, Tireless, Conduction (the damage bank for Kinetic Burst), Charged.</li>
 * </ul>
 * Watts and charge are saved in flux.yml.
 */
final class FluxPower implements Listener {
    private static final Color CYAN = Color.fromRGB(94, 215, 255), WHITE = Color.fromRGB(255, 255, 255);

    /** One player's Flux. */
    private static final class State {
        double watts, charge;
        boolean charging;
        long graceUntil; // the gem left your hand to press Q: charging doesn't pause before this (ms)
        long qAt; // the last Q (ms): the swing it makes isn't a left-click
        int over; // 0 none, 1 the 5 s warning, 2 Overcharge
        int warnLeft; // seconds of warning left
        long nextOver; // the tick of the next Overcharge step
        final FluxMath.Bank bank = new FluxMath.Bank();
        double moved;
        long lastMove;
        int step, told; // Flow State's speed step, and the highest step announced this streak
        int mined;
        long lastMine;
        int hits;
        long lastHit;
        long odUntil; // Kinetic Overdrive runs until (ms)
        int attack, mining;
    }

    private record Mark(UUID caster, long until) {}

    private record DeathTag(String killer, String format, long until) {}

    /** The Watt Deposit's chest. */
    private static final class Deposit implements InventoryHolder {
        Inventory inv;

        @Override public Inventory getInventory() { return inv; }
    }

    private final SoulboundGemsPlugin plugin;
    private final FluxBeamFx fx;
    private final NamespacedKey stunKey, flowKey;
    private final Map<UUID, State> states = new HashMap<>();
    private final Map<UUID, Mark> marks = new HashMap<>(); // marked by Kinetic Overdrive
    private final Map<UUID, Integer> shots = new HashMap<>(); // Shocking Chance arrows -> the tick they were shot
    private final Map<UUID, Integer> stunned = new HashMap<>(); // entity -> the tick its stun ends
    private final Map<UUID, DeathTag> deathTags = new HashMap<>();
    private final Map<UUID, Long> cdTold = new HashMap<>(); // cooldown messages: at most one a second
    private final Map<UUID, Integer> overdriveTick = new HashMap<>(); // one right-click on a mob, two events (ClickMath.sameClick)
    private final Map<UUID, Integer> depositTick = new HashMap<>(); // one right-click deposit a tick (main and off hand both fire)
    private final Set<UUID> firing = new HashSet<>(); // a beam winding up or travelling
    private final Set<UUID> selfHurt = new HashSet<>();
    private final Random rnd = new Random();
    private final File file;
    private boolean dirty;
    private BukkitTask task;
    private long ticks;

    FluxPower(SoulboundGemsPlugin plugin) {
        this.plugin = plugin;
        this.fx = new FluxBeamFx(plugin);
        this.stunKey = new NamespacedKey(plugin, "flux_stun");
        this.flowKey = new NamespacedKey(plugin, "flux_flow");
        this.file = new File(plugin.getDataFolder(), "flux.yml");
    }

    private GemListener gl() { return plugin.listener(); }

    private double cfg(String path, double def) { return plugin.getConfig().getDouble("flux." + path, def); }

    private double budget() { return Math.max(0.1, plugin.getConfig().getDouble("particles.budget", 1.0)); }
    private String msg(String key, String def) { return FluxMath.colour(plugin.getConfig().getString("flux.messages." + key, def)); }

    private static Component legacy(String s) { return LegacyComponentSerializer.legacySection().deserialize(s); }

    private State st(UUID id) { return states.computeIfAbsent(id, k -> new State()); }

    void start() {
        load();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    /** Plugin disable: watts and charge saved, every stun and speed boost off. */
    void shutdown() {
        if (task != null) task.cancel();
        for (UUID id : new ArrayList<>(stunned.keySet())) unstun(Bukkit.getEntity(id));
        stunned.clear();
        for (Player p : Bukkit.getOnlinePlayers()) setFlow(p, 0);
        save();
    }

    // ------------------------------------------------------------------ saving (flux.yml)

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String k : y.getKeys(false)) {
            try {
                State s = st(UUID.fromString(k));
                s.watts = Math.max(0, y.getDouble(k + ".watts", 0));
                s.charge = Math.max(0, Math.min(FluxMath.MAX, y.getDouble(k + ".charge", 0)));
            } catch (IllegalArgumentException ignored) {}
        }
    }

    void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, State> e : states.entrySet()) {
            if (e.getValue().watts <= 0 && e.getValue().charge <= 0) continue;
            y.set(e.getKey() + ".watts", e.getValue().watts);
            y.set(e.getKey() + ".charge", e.getValue().charge);
        }
        try { plugin.getDataFolder().mkdirs(); y.save(file); dirty = false; }
        catch (IOException ex) { plugin.getLogger().warning("Couldn't save flux.yml: " + ex.getMessage()); }
    }

    // ------------------------------------------------------------------ who holds what

    private GemManager gems() { return plugin.gems(); }

    private boolean isFlux(ItemStack it) { return gems().isGem(it) && gems().getType(it) == GemType.FLUX; }

    /** The Tier 2 Flux in this hand, able to use powers (main) or null. */
    private ItemStack t2(ItemStack it) {
        return isFlux(it) && gems().getTier(it) >= 2 && EnergyStage.allowsPowers(gems().getEnergy(it)) ? it : null;
    }

    /** The Flux in your off hand at this energy or more (a passive's Chapter 3 threshold), or null. */
    private ItemStack offFlux(Player p, int minEnergy) {
        ItemStack off = p.getInventory().getItemInOffHand();
        if (!isFlux(off) || gl().isGemDisabled(p)) return null;
        int e = gems().getEnergy(off);
        return e >= minEnergy && EnergyStage.allowsPassives(e) ? off : null;
    }

    /** Flux in either hand at this energy or more. */
    private ItemStack eitherFlux(Player p, int minEnergy) {
        if (gl().isGemDisabled(p)) return null;
        for (ItemStack it : new ItemStack[] {p.getInventory().getItemInMainHand(), p.getInventory().getItemInOffHand()}) {
            if (!isFlux(it)) continue;
            int e = gems().getEnergy(it);
            if (e >= minEnergy && EnergyStage.allowsPassives(e)) return it;
        }
        return null;
    }

    private boolean holdsT2(Player p) {
        if (gl().isGemDisabled(p)) return false;
        return t2(p.getInventory().getItemInMainHand()) != null || t2(p.getInventory().getItemInOffHand()) != null;
    }

    private String name(Entity e) {
        boolean hidden = e instanceof LivingEntity le && le.isInvisible();
        if (hidden) return "§k???";
        return e instanceof Player o ? plugin.shownName(o) : e.getName();
    }

    private boolean trustedPlayer(Player p, Entity e) { return e instanceof Player o && gl().isTrusted(p, o); }

    /** 🔺 for 🔮 when the reader's Flux is Tier 1 (GemChat.forTier). */
    private String tier(Player p, String key, String line) { return plugin.chat() == null ? line : plugin.chat().forTier(p, "flux", key, line); }

    private void cooldownMsg(Player p, String key, String def, long ms) {
        long now = System.currentTimeMillis();
        Long last = cdTold.get(p.getUniqueId());
        if (last != null && now - last < 1000) return;
        cdTold.put(p.getUniqueId(), now);
        p.sendMessage(tier(p, key, GemNames.tx(msg(key, def).replace("{time}", FluxMath.time(ms)))));
    }

    // ------------------------------------------------------------------ the watt bank

    private double maxWatts() { return Math.max(1, cfg("watts.max", 2_000_000)); }

    private Map<String, Long> depositTable() {
        Map<String, Long> t = new LinkedHashMap<>();
        ConfigurationSection sec = plugin.getConfig().getConfigurationSection("flux.watts.deposit");
        if (sec == null) t.put("diamond_block", 17352L);
        else for (String k : sec.getKeys(false)) t.put(k.toLowerCase(java.util.Locale.ROOT), sec.getLong(k));
        return t;
    }

    private void tellWatts(Player p, State s) {
        p.sendMessage(tier(p, "watts", msg("watts", "&f🔮 You now have {watts} watts, up to {percent}% charge.")
                .replace("{watts}", FluxMath.fmt(Math.floor(s.watts))).replace("{percent}", FluxMath.fmt(FluxMath.bankPercent(s.watts, maxWatts())))));
    }

    /** Right-click with a deposit item in your main hand and the Tier 2 gem in your off hand: one of it goes in. */
    boolean tryDeposit(Player p, ItemStack main) {
        if (main == null || main.getType() == Material.AIR || t2(p.getInventory().getItemInOffHand()) == null || gl().isGemDisabled(p)) return false;
        long each = FluxMath.depositWatts(main.getType().name(), depositTable());
        if (each <= 0 || gems().isGem(main)) return false;
        Integer last = depositTick.put(p.getUniqueId(), Bukkit.getCurrentTick());
        if (last != null && last == Bukkit.getCurrentTick()) return true; // the other hand's click this tick
        State s = st(p.getUniqueId());
        if (FluxMath.itemsTaken(s.watts, each, 1, maxWatts()) < 1) { tellWatts(p, s); return true; } // full: nothing taken
        main.setAmount(main.getAmount() - 1);
        s.watts = FluxMath.deposit(s.watts, each, maxWatts());
        dirty = true;
        GemSounds.playTo(plugin, "flux.deposit", p);
        tellWatts(p, s);
        return true;
    }

    /** Q on the Tier 2 gem in your inventory: the Watt Deposit. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDepositOpen(InventoryClickEvent e) {
        if (e.getAction() != InventoryAction.DROP_ONE_SLOT && e.getAction() != InventoryAction.DROP_ALL_SLOT) return;
        if (!(e.getWhoClicked() instanceof Player p) || e.getInventory().getHolder() instanceof Deposit) return;
        ItemStack it = e.getCurrentItem();
        if (!isFlux(it) || gems().getTier(it) < 2 || gems().getEnergy(it) == 0) return;
        e.setCancelled(true);
        if (gl().isGemDisabled(p)) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!p.isOnline()) return;
            Deposit d = new Deposit();
            d.inv = Bukkit.createInventory(d, 27, legacy(msg("deposit-title", "&9Watt Deposit ({watts} watts)")
                    .replace("{watts}", FluxMath.fmt(Math.floor(st(p.getUniqueId()).watts)))));
            p.openInventory(d.inv);
        });
    }

    /** Closing the Watt Deposit: what it takes turns into watts (up to a full bank); everything else comes back. */
    @EventHandler
    public void onDepositClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Deposit) || !(e.getPlayer() instanceof Player p)) return;
        State s = st(p.getUniqueId());
        Map<String, Long> table = depositTable();
        List<ItemStack> back = new ArrayList<>();
        boolean took = false;
        for (ItemStack it : e.getInventory().getContents()) {
            if (it == null || it.getType() == Material.AIR) continue;
            long each = gems().isGem(it) ? 0 : FluxMath.depositWatts(it.getType().name(), table);
            int n = FluxMath.itemsTaken(s.watts, each, it.getAmount(), maxWatts());
            if (n > 0) {
                s.watts = FluxMath.deposit(s.watts, (double) each * n, maxWatts());
                took = true;
            }
            if (n < it.getAmount()) { ItemStack rest = it.clone(); rest.setAmount(it.getAmount() - n); back.add(rest); }
        }
        e.getInventory().clear();
        for (ItemStack it : back)
            for (ItemStack left : p.getInventory().addItem(it).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
        if (took) { dirty = true; GemSounds.playTo(plugin, "flux.deposit", p); }
        tellWatts(p, s);
    }

    // ------------------------------------------------------------------ charging (Q)

    /** Q with the Tier 2 gem in your hand: start or pause charging (GemListener checked the gem). */
    void toggle(Player p) {
        State s = st(p.getUniqueId());
        long now = System.currentTimeMillis();
        s.qAt = now;
        if (!FluxMath.canCharge(s.watts)) { p.sendMessage(msg("no-watts", "&cYou don't have enough energy to charge!")); return; }
        if (!s.charging) {
            s.charging = true;
            s.graceUntil = now + (long) (cfg("charge.drop-grace-seconds", 2) * 1000);
            p.sendMessage(msg("charging-started", "&aCharging started!"));
            GemSounds.playScaled(plugin, "flux.beam-charge", p.getLocation(), p, 0.6, 1.0);
        } else {
            s.charging = false;
            p.sendMessage(msg("charging-paused", "&cCharging paused!"));
        }
    }

    /** /bliss flux start|stop. */
    void setCharging(Player p, boolean on) {
        State s = st(p.getUniqueId());
        if (on && !FluxMath.canCharge(s.watts)) { p.sendMessage(msg("no-watts", "&cYou don't have enough energy to charge!")); return; }
        s.charging = on;
        p.sendMessage(on ? msg("charging-started", "&aCharging started!") : msg("charging-stopped", "&cCharging Stopped!"));
    }

    private void tick() {
        ticks++;
        int now = Bukkit.getCurrentTick();
        long ms = System.currentTimeMillis();
        if (ticks % 20 == 0) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                State s = states.get(p.getUniqueId());
                if (s != null) {
                    if (s.charging) chargeStep(p, s, ms);
                    if (s.over == 1) warn(p, s);
                    flowSecond(p, s, ms);
                    overdriveSecond(p, s, ms);
                }
            }
            marks.values().removeIf(m -> m.until <= ms);
            deathTags.values().removeIf(d -> d.until <= ms);
        }
        if (ticks % 40 == 0) for (Player p : Bukkit.getOnlinePlayers()) tireless(p);
        for (Player p : Bukkit.getOnlinePlayers()) {
            State s = states.get(p.getUniqueId());
            if (s != null && s.over == 2 && now >= s.nextOver) overStep(p, s, now);
        }
        for (Map.Entry<UUID, Integer> s : new ArrayList<>(stunned.entrySet())) {
            if (now < s.getValue()) continue;
            unstun(Bukkit.getEntity(s.getKey()));
            stunned.remove(s.getKey());
        }
        if (!shots.isEmpty()) trails(now);
        if (dirty && ticks % 1200 == 0) save();
    }

    /** One second of charging (only while you hold the Tier 2 gem; let go and it pauses). */
    private void chargeStep(Player p, State s, long ms) {
        if (p.isDead()) return;
        if (!holdsT2(p)) {
            if (ms < s.graceUntil) return;
            s.charging = false;
            p.sendMessage(msg("charging-paused", "&cCharging paused!"));
            return;
        }
        puff(p);
        FluxMath.Charge c = FluxMath.charge(s.charge, s.watts, maxWatts(), cfg("charge.per-second", 0.667));
        s.charge = Math.min(FluxMath.MAX, c.charge());
        s.watts = c.watts();
        dirty = true;
        switch (c.step()) {
            case CHARGED -> GemSounds.playScaled(plugin, "flux.beam-charge", p.getLocation(), null, 0.4 + s.charge / 250, 0.8 + s.charge / 300);
            case RAN_OUT -> {
                s.charging = false;
                p.sendMessage(tier(p, "ran-out", msg("ran-out", "&f🔮 You ran out of watts, your gem is charged at {charge}%").replace("{charge}", FluxMath.fmt(s.charge))));
                if (s.charge > FluxMath.FULL) beginOvercharge(p, s);
            }
            case OVERCHARGE -> {
                s.charging = false;
                beginOvercharge(p, s);
            }
        }
    }

    /** The charging look: cyan dust and a little smoke above you (Chapter 3). */
    private void puff(Player p) {
        Location at = p.getLocation().add(0, 1, 0);
        p.getWorld().spawnParticle(Particle.DUST, at, 16, 0.4, 0.4, 0.4, 0, new Particle.DustOptions(CYAN, 1f), true);
        p.getWorld().spawnParticle(Particle.SMOKE, at, 4, 0.5, 0.5, 0.5, 0, null, true);
    }

    // ------------------------------------------------------------------ Overcharge

    private void beginOvercharge(Player p, State s) {
        if (s.over != 0) return;
        s.over = 1;
        s.warnLeft = (int) Math.max(1, cfg("overcharge.warning-seconds", 5));
        p.sendMessage(msg("overcharge-warning", "&cᴡᴀʀɴɪɴɢ: ᴅᴏ ɴᴏᴛ ʀᴇʟᴇᴀsᴇ ʙᴇᴀᴍ ᴜɴᴛɪʟ 200%"));
        warn(p, s);
    }

    /** The warning: "Overcharging begins in... 5" down to 1, then Overcharge. */
    private void warn(Player p, State s) {
        if (s.warnLeft <= 0) {
            s.over = 2;
            s.nextOver = Bukkit.getCurrentTick() + stepTicks();
            return;
        }
        p.showTitle(Title.title(legacy(msg("overcharge-title", "&c&lWARNING")),
                legacy(msg("overcharge-subtitle", "&6Overcharging begins in... {n}").replace("{n}", String.valueOf(s.warnLeft))),
                Title.Times.times(java.time.Duration.ZERO, java.time.Duration.ofMillis(1100), java.time.Duration.ofMillis(200))));
        p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, 1, 0), 16, 0.4, 0.4, 0.4, 0, new Particle.DustOptions(CYAN, 1f), true);
        GemSounds.playTo(plugin, "flux.overcharge-warning", p);
        s.warnLeft--;
    }

    private int stepTicks() { return (int) Math.max(1, Math.round(cfg("overcharge.step-seconds", 1.5) * 20)); }

    private void overStep(Player p, State s, int now) {
        s.nextOver = now + stepTicks();
        if (p.isDead()) return;
        FluxMath.Over o = FluxMath.overcharge(s.charge, cfg("overcharge.step", 0.667), cfg("overcharge.jump-at", 115),
                cfg("overcharge.step-damage", 2.0), cfg("overcharge.full-damage", 10.0));
        s.charge = o.charge();
        if (o.jumped()) s.watts = 0;
        dirty = true;
        if (o.jumped()) { // Chapter 3: past 115% a smaller, fainter puff
            Location at = p.getLocation().add(0, 1, 0);
            p.getWorld().spawnParticle(Particle.DUST, at, 15, 0.4, 0.4, 0.4, 0, new Particle.DustOptions(CYAN, 0.8f), true);
            p.getWorld().spawnParticle(Particle.SMOKE, at, 4, 0.5, 0.5, 0.5, 0, null, true);
        } else puff(p);
        GemSounds.playScaled(plugin, "flux.overcharge", p.getLocation(), null, 0.6 + s.charge / 400, 1.0 + (s.charge - 100) / 200);
        if (o.damage() > 0) {
            selfHurt.add(p.getUniqueId());
            try { p.damage(o.damage()); } finally { selfHurt.remove(p.getUniqueId()); }
        }
    }

    /** True while Overcharge itself is hurting them. */
    boolean selfHurting(Entity e) { return selfHurt.contains(e.getUniqueId()); }

    // ------------------------------------------------------------------ the Energy Beam (left-click)

    /** Left-click with the Tier 2 gem in your main hand: the beam, on the beam's cooldown (shared with Ground). */
    void fire(Player p, int energy) {
        UUID id = p.getUniqueId();
        State s = st(id);
        if (firing.contains(id) || System.currentTimeMillis() - s.qAt < 250) return; // a beam already, or the swing Q makes
        long left = gl().fluxCooldownLeft(p, "beam");
        if (left > 0) { cooldownMsg(p, "beam-cooldown", "&#03EAFF🔮 &#FF686FYour &f☄&#FF686FEnergy Beam is on cooldown for &#0EC912{time}", left); return; }
        gl().fluxCooldownStart(p, "beam", energy);
        double c = s.charge;
        s.charge = 0;
        s.charging = false;
        s.over = 0;
        dirty = true;
        FluxMath.Band band = FluxMath.band(c);
        if (band == FluxMath.Band.OVERLOAD) { overload(p); return; }
        firing.add(id);
        int windup = (int) cfg("beam.windup-ticks." + band.name().toLowerCase(java.util.Locale.ROOT), switch (band) {
            case EMPTY -> 1; case LOW -> 14; case MID -> 19; case HIGH -> 34; default -> 36; });
        if (band == FluxMath.Band.EMPTY) GemSounds.play(plugin, "flux.beam-empty", p.getLocation());
        else GemSounds.play(plugin, band == FluxMath.Band.HIGH || band == FluxMath.Band.FULL ? "flux.beam-windup-strong" : "flux.beam-windup", p.getLocation());
        Bukkit.getScheduler().runTaskLater(plugin, () -> release(p, c, band), Math.max(1, windup));
    }

    /** Fired between 100 and 200%: no beam, an energy lost, rings round you. */
    private void overload(Player p) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        int loss = (int) cfg("beam.overload-energy-loss", 1);
        if (isFlux(hand) && loss > 0) gems().setEnergy(hand, Math.max(0, gems().getEnergy(hand) - loss));
        GemSounds.play(plugin, "flux.overload", p.getLocation());
        for (int i = 0; i < 20; i++) { // Chapter 3 draws these round you as you move
            final double r = 1.0 + 0.5 * i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) ring(p.getLocation(), r, false); }, i);
        }
    }

    private void release(Player p, double c, FluxMath.Band band) {
        UUID id = p.getUniqueId();
        if (!p.isOnline() || p.isDead()) { firing.remove(id); return; }
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        Location start = eye.clone().add(dir.clone().multiply(1.0));
        if (band == FluxMath.Band.FULL) {
            p.setNoDamageTicks(0);
            p.setHealth(Math.max(0.5, Math.min(p.getHealth(), cfg("beam.full.caster-health", 1.0))));
            Vector back = dir.clone().setY(0);
            if (back.lengthSquared() < 1e-6) back = new Vector(0, 0, 0); else back.normalize();
            p.setVelocity(p.getVelocity().add(new Vector(0, cfg("beam.full.launch-up", 2.0), 0)).add(back.multiply(-cfg("beam.full.launch-back", 4.0))));
            gl().throughWebs(p, true);
            GemSounds.play(plugin, "flux.beam-max", p.getLocation());
        }
        if (band != FluxMath.Band.EMPTY) GemSounds.play(plugin, "flux.energy-beam", p.getLocation());
        double range = FluxMath.range(c, FluxMath.bands(plugin.getConfig().getStringList("flux.beam.range-bands")));
        if (range <= 0) range = 10;
        FluxMath.Look look = FluxMath.look(c);
        if (look == null) look = FluxMath.Look.MAX;
        fx.draw(start, dir, range, look);
        int[] sweeps = look.sweeps();
        int hitting = look.hittingSweeps();
        final double len = range;
        final boolean max = look == FluxMath.Look.MAX;
        for (int k = 0; k < sweeps.length; k++) {
            final int i = k;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (i > 0 && start.getWorld() != null) GemSounds.play(plugin, max ? "flux.beam-max-pulse" : "flux.beam-pulse", start);
                if (i < hitting && p.isOnline()) hitLine(p, start, dir, len, c);
                if (i == sweeps.length - 1) firing.remove(id);
            }, Math.max(0, sweeps[k]));
        }
    }

    /**
     * One sweep of the beam: everything within flux.beam.radius of its whole line is hit at once, as Chapter 3's damage
     * lines do (through blocks), never you; a trusted player's armour is mended instead.
     */
    private void hitLine(Player p, Location start, Vector dir, double range, double c) {
        World w = start.getWorld();
        if (w == null) return;
        double radius = cfg("beam.radius", 5.0);
        int shred = FluxMath.shred(c, cfg("beam.armour-shred", 44));
        Vector d = dir.clone().normalize();
        Location end = start.clone().add(d.clone().multiply(range));
        org.bukkit.util.BoundingBox box = org.bukkit.util.BoundingBox.of(start, end).expand(radius);
        double[] s0 = {start.getX(), start.getY(), start.getZ()}, dv = {d.getX(), d.getY(), d.getZ()};
        for (Entity e : w.getNearbyEntities(box)) {
            if (!(e instanceof LivingEntity le) || e.equals(p) || le.isDead()) continue;
            Location m = le.getLocation().add(0, le.getHeight() / 2, 0);
            if (FluxMath.distanceToBeam(s0, dv, range, new double[] {m.getX(), m.getY(), m.getZ()}) > radius) continue;
            if (trustedPlayer(p, e)) { wearArmour(le, -shred); continue; } // a trusted player's armour is mended instead
            tag(le, p, "beam.death-message", "%s was obliterated by %s", 2000);
            gl().beamHit(le, FluxMath.beamDamage(le.getHealth(), c), p);
            wearArmour(le, shred);
        }
    }

    /** Every armour piece loses {@code amount} durability (negative: mends it). Chapter 3 read the helmet for all four (B3). */
    private void wearArmour(LivingEntity le, int amount) {
        EntityEquipment eq = le.getEquipment();
        if (eq == null || amount == 0) return;
        ItemStack[] armour = eq.getArmorContents();
        for (ItemStack a : armour) {
            if (a == null || a.getType() == Material.AIR || a.getType().getMaxDurability() <= 0) continue;
            if (!(a.getItemMeta() instanceof Damageable dm) || a.getItemMeta().isUnbreakable()) continue;
            dm.setDamage(FluxMath.wear(dm.getDamage(), amount, a.getType().getMaxDurability()));
            a.setItemMeta(dm);
        }
        eq.setArmorContents(armour);
    }

    // ------------------------------------------------------------------ true damage, death messages

    private void tag(LivingEntity v, Player killer, String key, String def, long ms) {
        if (!(v instanceof Player)) return;
        deathTags.put(v.getUniqueId(), new DeathTag(name(killer), plugin.getConfig().getString("flux." + key, def), System.currentTimeMillis() + ms));
    }

    /**
     * True damage (Chapter 3's realDamage): health goes straight down, armour ignored. A lethal one kills, with the
     * credit to you, unless they hold a totem: then it pops as a normal hit would (B4: Chapter 3's check never ran).
     */
    void trueHit(LivingEntity v, double hp, Player source) {
        if (hp <= 0 || v.isDead()) return;
        double h = v.getHealth();
        if (h - hp > 0) {
            v.setHealth(h - hp);
            v.playHurtAnimation(0);
            return;
        }
        boolean totem = v.getEquipment() != null && (v.getEquipment().getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                || v.getEquipment().getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING);
        if (totem) {
            v.setNoDamageTicks(0);
            gl().beamHit(v, 1_000_000, source);
            return;
        }
        if (source != null) v.setKiller(source);
        v.setHealth(0);
    }

    /** Chapter 3's tickless hit: no hurt time, a hit you can see (and the credit). */
    private void tickless(LivingEntity v, Player source) {
        v.setNoDamageTicks(0);
        gl().beamHit(v, 0.001, source);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeathMessage(PlayerDeathEvent e) {
        DeathTag t = deathTags.remove(e.getEntity().getUniqueId());
        if (t == null || t.until < System.currentTimeMillis()) return;
        // the format is the key: CombatRules can still hide an invisible name in it
        e.deathMessage(Component.translatable(t.format, Component.text(e.getEntity().getName()), Component.text(t.killer)));
    }

    // ------------------------------------------------------------------ Ground (hit a player)

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGround(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v) || v.equals(p)) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting()) return;
        ItemStack hand = t2(p.getInventory().getItemInMainHand());
        if (hand == null || gl().isGemDisabled(p)) return;
        if (!(v instanceof Player) && plugin.getConfig().getBoolean("flux.ground.players-only", true)) return;
        long left = gl().fluxCooldownLeft(p, "beam");
        if (left > 0) { cooldownMsg(p, "ground-cooldown", "&#03EAFF🔮 &#FF686FYour &f☄&#FF686FGround is on cooldown for &#0EC912{time}", left); return; }
        if (trustedPlayer(p, v)) { p.sendMessage(msg("ally", "&#FFD773🔮 &fYou cannot cast negative powers on allies!")); return; }
        p.sendMessage(GemNames.tx(msg("ground-used", "&#03EAFF🔮 You have used &f☄&#03EAFFGround on &#0EC912{target}").replace("{target}", name(v))));
        v.sendMessage(GemNames.tx(msg("ground-affected", "&#03EAFF🔮 You have been affected with &f☄&#03EAFFGround by &#0EC912&b{caster}").replace("{caster}", name(p))));
        gl().fluxCooldownStart(p, "beam", gems().getEnergy(hand));
        Bukkit.getScheduler().runTaskLater(plugin, () -> ground(p, v), Math.max(0, (long) cfg("ground.delay-ticks", 5)));
    }

    private void ground(Player p, LivingEntity v) {
        if (!p.isOnline() || v.isDead() || !v.isValid()) return;
        State s = st(p.getUniqueId());
        double c = s.charge;
        if (c >= cfg("ground.shuffle-at", 100) && v instanceof Player vp) shuffleHotbar(vp);
        tag(v, p, "ground.death-message", "%s experienced high voltage from %s", 1000);
        stun(v, (int) Math.round(cfg("ground.stun-seconds", 4) * 20));
        trueHit(v, FluxMath.groundDamage(v.getHealth(), c), p);
        if (plugin.getConfig().getBoolean("flux.ground.damage", true) && !v.isDead()) tickless(v, p);
        double r = cfg("ground.area-radius", 3);
        for (Entity e : v.getNearbyEntities(r, r, r)) {
            if (!(e instanceof LivingEntity le) || e.equals(p) || trustedPlayer(p, e) || le.getLocation().distanceSquared(v.getLocation()) > r * r) continue;
            tag(le, p, "ground.death-message", "%s experienced high voltage from %s", 1000);
            stun(le, (int) Math.round(cfg("ground.area-stun-seconds", 3) * 20));
            tickless(le, p);
        }
        s.charge = 0;
        dirty = true;
        arc(p.getLocation().add(0, 0.8, 0), v.getLocation().add(0, 0.8, 0));
        GemSounds.play(plugin, "flux.ground", v.getLocation());
    }

    /** The first 1-9 hotbar slots, shuffled (Chapter 3's GroundShuffle). */
    private void shuffleHotbar(Player v) {
        PlayerInventory inv = v.getInventory();
        int n = 1 + rnd.nextInt(9);
        List<ItemStack> items = new ArrayList<>();
        for (int i = 0; i < n; i++) items.add(inv.getItem(i));
        Collections.shuffle(items, rnd);
        for (int i = 0; i < n; i++) inv.setItem(i, items.get(i));
    }

    /** groundLine: 0.8 up from you to 0.8 up on them (at most 20 blocks), a point every 0.1: 3 cyan dust and a smoke. */
    private void arc(Location a, Location b) {
        if (!a.getWorld().equals(b.getWorld())) return;
        Vector d = b.toVector().subtract(a.toVector());
        double len = Math.min(20, d.length());
        if (len < 0.1) return;
        double step = 0.1 / Math.min(1, budget());
        d.normalize().multiply(step);
        Location at = a.clone();
        Particle.DustOptions dust = new Particle.DustOptions(CYAN, 1f);
        for (int k = 0, n = (int) Math.floor(len / step); k < n; k++, at.add(d)) {
            a.getWorld().spawnParticle(Particle.DUST, at, 3, 0, 0, 0, 0, dust, true);
            a.getWorld().spawnParticle(Particle.SMOKE, at, 1, 0, 0, 0, 0, null, true);
        }
    }

    // ------------------------------------------------------------------ stuns

    /** No moving or jumping for {@code ticks} (speed and jump strength to zero, and Slowness for the look of it). */
    void stun(LivingEntity v, int ticks) {
        unstun(v);
        for (Attribute at : new Attribute[] {Attribute.MOVEMENT_SPEED, Attribute.JUMP_STRENGTH}) {
            AttributeInstance inst = v.getAttribute(at);
            if (inst != null) inst.addTransientModifier(new AttributeModifier(stunKey, -1, AttributeModifier.Operation.ADD_SCALAR));
        }
        v.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 254, false, false, false));
        stunned.put(v.getUniqueId(), Bukkit.getCurrentTick() + Math.max(1, ticks));
    }

    private void unstun(Entity e) {
        if (!(e instanceof LivingEntity v)) return;
        for (Attribute at : new Attribute[] {Attribute.MOVEMENT_SPEED, Attribute.JUMP_STRENGTH}) {
            AttributeInstance inst = v.getAttribute(at);
            if (inst != null) inst.removeModifier(stunKey);
        }
    }

    // ------------------------------------------------------------------ Kinetic Burst (the ability) and Conduction

    /** Kinetic Burst [hold right-click, off hand]: everyone within 5 takes the banked damage as true damage and flies off. */
    void burst(Player p, int energy) {
        long left = gl().fluxCooldownLeft(p, "burst");
        if (left > 0) { cooldownMsg(p, "burst-cooldown", "&#03EAFF🔮 &#FF686FKinetic Burst is on cooldown for &#0EC912{time}", left); return; }
        gl().fluxCooldownStart(p, "burst", energy);
        State s = st(p.getUniqueId());
        double bank = s.bank.total(System.currentTimeMillis());
        p.sendMessage(tier(p, "burst", GemNames.tx(msg("burst", "&#03EAFF🔮 You have activated &#FF686FKinetic Burst"))));
        double r = cfg("burst.radius", 5), push = cfg("burst.push", 2.0), per = cfg("burst.percent-per-heart", 5);
        boolean toldAlly = false;
        for (Entity e : p.getNearbyEntities(r, r, r)) {
            if (!(e instanceof LivingEntity le) || le.getLocation().distanceSquared(p.getLocation()) > r * r) continue;
            if (trustedPlayer(p, e)) {
                if (!toldAlly) p.sendMessage(msg("ally", "&#FFD773🔮 &fYou cannot cast negative powers on allies!"));
                toldAlly = true;
                continue;
            }
            trueHit(le, FluxMath.burstDamage(le.getHealth(), bank, per), p);
            Vector away = le.getLocation().toVector().subtract(p.getLocation().toVector());
            if (away.lengthSquared() < 1e-4) away = p.getLocation().getDirection();
            le.setVelocity(le.getVelocity().add(away.normalize().multiply(push)));
        }
        s.bank.clear();
        GemSounds.play(plugin, "flux.kinetic-burst", p.getLocation());
        Location at = p.getLocation();
        for (int i = 0; i < 9; i++) { // Chapter 3: 1 to 5 a tick apart, then 5.5 seven times, 0.3 s apart (FluxCirclelast)
            final double rr = 1.0 + 0.5 * i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, rr, false), i);
        }
        for (int k = 0; k < 7; k++) Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, 5.5, false), 9 + k * 6L);
    }

    /**
     * FluxCircle: cyan dust with a smoke on every point, 0.1 apart, at the feet; or, for Overdrive (FluxCircleReal),
     * 360 points of smaller dust with a green sparkle each.
     */
    private void ring(Location at, double r, boolean overdrive) {
        if (overdrive) C3Fx.degreeRing(at, r, new Particle.DustOptions(CYAN, 0.9f), budget());
        else C3Fx.ring(at, r, 0.1, new Particle.DustOptions(CYAN, 1f), Particle.SMOKE, budget());
    }

    /** Conduction: with Flux in your off hand, a third of the damage you take (in hearts) is banked for 15 s. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConduction(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p) || offFlux(p, 1) == null) return;
        st(p.getUniqueId()).bank.add(FluxMath.banked(e.getFinalDamage(), cfg("burst.bank-divisor", 3)),
                System.currentTimeMillis(), (long) (cfg("burst.bank-seconds", 15) * 1000));
    }

    // ------------------------------------------------------------------ Kinetic Overdrive (right-click an entity)

    /** Right-click an entity with the Tier 2 gem in your main hand (GemListener checked the gem and events). */
    void overdrive(Player p, LivingEntity target, int energy) {
        int tick = Bukkit.getCurrentTick();
        if (ClickMath.sameClick(overdriveTick.put(p.getUniqueId(), tick), tick)) return; // the entity click and the air click
        long left = gl().fluxCooldownLeft(p, "overdrive");
        if (left > 0) { cooldownMsg(p, "overdrive-cooldown", "&#03EAFF🔮 &#FF686FYour &f🌀&#FF686FKinetic Energy is on cooldown for &#0EC912{time}", left); return; }
        gl().fluxCooldownStart(p, "overdrive", energy);
        State s = st(p.getUniqueId());
        long until = System.currentTimeMillis() + (long) (cfg("overdrive.seconds", 30) * 1000);
        s.odUntil = until;
        s.attack = 0;
        s.mining = 0;
        double r = FluxMath.overdriveRadius(energy, cfg("overdrive.radius", 4.0), cfg("overdrive.radius-low", 3.0));
        p.sendMessage(GemNames.tx(msg("overdrive", "&#03EAFF🔮 You have activated &f🌀&#03EAFFKinetic Overdrive!")));
        String affected = GemNames.tx(msg("overdrive-affected", "&#03EAFF🔮 You have been affected with {caster}'s &f🌀&#03EAFFKinetic Overdrive! &7Radius {radius}")
                .replace("{caster}", name(p)).replace("{radius}", FluxMath.fmt(r)));
        marks.put(target.getUniqueId(), new Mark(p.getUniqueId(), until));
        target.sendMessage(affected);
        for (Player o : p.getWorld().getPlayers()) {
            if (o.equals(p) || o.equals(target) || gl().isTrusted(p, o) || o.getLocation().distanceSquared(p.getLocation()) > r * r) continue;
            marks.put(o.getUniqueId(), new Mark(p.getUniqueId(), until)); // all at once (B6), not one after another
            o.sendMessage(affected);
        }
        GemSounds.play(plugin, "flux.overdrive", p.getLocation());
        Location at = target.getLocation();
        for (int i = 0; i <= 5; i++) {
            final double rr = Math.max(0.5, r - 2.5 + 0.5 * i);
            final boolean last = i == 5;
            Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, rr, true), i);
            if (last) for (int k = 1; k <= 9; k++) Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, rr, true), i + k * 6L);
        }
    }

    private void overdriveSecond(Player p, State s, long ms) {
        if (s.odUntil == 0 || s.odUntil > ms) return;
        s.odUntil = 0; // over: the points go, and the Haste they gave
        s.attack = 0;
        s.mining = 0;
        p.removePotionEffect(PotionEffectType.HASTE);
    }

    /** The caster of a live mark on this entity, or null. */
    private Player markedBy(Entity e) {
        Mark m = e == null ? null : marks.get(e.getUniqueId());
        if (m == null || m.until <= System.currentTimeMillis()) return null;
        Player c = Bukkit.getPlayer(m.caster);
        State s = c == null ? null : states.get(c.getUniqueId());
        return s != null && s.odUntil > System.currentTimeMillis() ? c : null;
    }

    private static Entity attacker(Entity damager) {
        return damager instanceof Projectile pr && pr.getShooter() instanceof Entity sh ? sh : damager;
    }

    /** A marked player (or mob) hits anyone: an ATTACK point for the caster. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMarkedHit(EntityDamageByEntityEvent e) {
        Entity by = attacker(e.getDamager());
        Player caster = markedBy(by);
        if (caster == null || caster.equals(by)) return;
        State s = st(caster.getUniqueId());
        s.attack++;
        if (FluxMath.attackMilestone(s.attack))
            caster.sendMessage(msg("attack-points", "&7You have &b{points} &cATTACK &7points. &7Your next hit will do &b{mult}x damage.")
                    .replace("{points}", String.valueOf(s.attack)).replace("{mult}", FluxMath.fmt(FluxMath.attackMultiplier(s.attack))));
    }

    /** The caster's next hit with 3+ ATTACK points: x1.1 to x1.5 and a knock back; the points are spent. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onOverdriveHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || gl().abilityHitting()) return;
        State s = states.get(p.getUniqueId());
        if (s == null || s.odUntil <= System.currentTimeMillis()) return;
        double mult = FluxMath.attackMultiplier(s.attack);
        if (mult <= 1.0) return;
        e.setDamage(e.getDamage() * mult);
        s.attack = 0;
        Vector away = e.getEntity().getLocation().toVector().subtract(p.getLocation().toVector()).setY(0);
        if (away.lengthSquared() > 1e-4) e.getEntity().setVelocity(e.getEntity().getVelocity().add(away.normalize().multiply(cfg("overdrive.knockback", 0.7))));
    }

    // ------------------------------------------------------------------ Flow State (off hand)

    private void setFlow(Player p, int step) {
        AttributeInstance inst = p.getAttribute(Attribute.MOVEMENT_SPEED);
        if (inst == null) return;
        inst.removeModifier(flowKey);
        if (step > 0) inst.addTransientModifier(new AttributeModifier(flowKey, step * cfg("flow.speed-per-step", 0.1), AttributeModifier.Operation.MULTIPLY_SCALAR_1));
    }

    private void endFlow(Player p, State s) {
        s.moved = 0;
        s.told = 0;
        if (s.step != 0) { s.step = 0; setFlow(p, 0); }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        Location from = e.getFrom(), to = e.getTo();
        if (to == null || (from.getX() == to.getX() && from.getY() == to.getY() && from.getZ() == to.getZ())) return; // just looking round
        Player p = e.getPlayer();
        if (offFlux(p, (int) cfg("flow.min-energy", 2)) == null) {
            State s = states.get(p.getUniqueId());
            if (s != null && s.step != 0) endFlow(p, s);
            return;
        }
        State s = st(p.getUniqueId());
        s.moved += cfg("flow.units-per-move", 0.5);
        s.lastMove = System.currentTimeMillis();
        int step = plugin.eventBlocks(p, "flow-speed") ? 0 : FluxMath.flowStep(s.moved);
        if (step != s.step) { s.step = step; setFlow(p, step); }
        if (step > s.told) {
            s.told = step;
            p.sendMessage(msg("flow-speed", "&7Now moving at +{percent}% speed!").replace("{percent}", String.valueOf(Math.round(step * cfg("flow.speed-per-step", 0.1) * 100))));
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFlowMine(BlockBreakEvent e) {
        Player p = e.getPlayer();
        if (offFlux(p, (int) cfg("flow.min-energy", 2)) != null) {
            State s = st(p.getUniqueId());
            s.mined++;
            s.lastMine = System.currentTimeMillis();
        }
        Player caster = markedBy(p); // Overdrive's MINING points
        if (caster == null || caster.equals(p)) return;
        State c = st(caster.getUniqueId());
        c.mining++;
        int level = FluxMath.miningHaste(c.mining);
        if (level <= 0) return;
        int secs = (int) (cfg("overdrive.haste-seconds-per-level", 20) * level);
        caster.sendMessage(msg("mining-points", "&7You have &b{level} &eMINING &7point{s}, giving you Haste level &b{level} &7for &b{seconds}s&7.")
                .replace("{level}", String.valueOf(level)).replace("{s}", level == 1 ? "" : "s").replace("{seconds}", String.valueOf(secs)));
        caster.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, secs * 20, level - 1, false, false, true));
    }

    /** Each second: speed and the mining streak run out after 1.5 s idle; the streak's Haste. */
    private void flowSecond(Player p, State s, long ms) {
        long idle = (long) (cfg("flow.idle-seconds", 1.5) * 1000);
        if (s.step != 0 && (ms - s.lastMove > idle || offFlux(p, (int) cfg("flow.min-energy", 2)) == null)) endFlow(p, s);
        else if (s.moved > 0 && ms - s.lastMove > idle) endFlow(p, s);
        if (s.mined > 0 && ms - s.lastMine > idle) s.mined = 0;
        if (s.hits > 0 && ms - s.lastHit > idle) s.hits = 0;
        int haste = FluxMath.flowHaste(s.mined);
        if (haste > 0 && offFlux(p, (int) cfg("flow.min-energy", 2)) != null)
            p.addPotionEffect(new PotionEffect(PotionEffectType.HASTE, 40, haste - 1, false, false, true));
    }

    /** Hits in a row (1.5 s apart at most) hit harder; being hit stops your Flow State. */
    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onFlowHit(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof Player v) {
            State vs = states.get(v.getUniqueId());
            if (vs != null) { endFlow(v, vs); vs.hits = 0; }
        }
        if (!(attacker(e.getDamager()) instanceof Player p) || gl().abilityHitting() || offFlux(p, (int) cfg("flow.min-energy", 2)) == null) return;
        State s = st(p.getUniqueId());
        long now = System.currentTimeMillis();
        if (now - s.lastHit > (long) (cfg("flow.idle-seconds", 1.5) * 1000)) s.hits = 0;
        s.hits++;
        s.lastHit = now;
        e.setDamage(e.getDamage() + FluxMath.flowHitBonus(s.hits, plugin.getConfig().getDoubleList("flux.flow.hit-bonus")));
    }

    // ------------------------------------------------------------------ Shocking Chance (off hand, arrows)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(ProjectileLaunchEvent e) {
        if (!(e.getEntity() instanceof AbstractArrow arrow) || arrow instanceof Trident || !(arrow.getShooter() instanceof Player p)) return;
        ItemStack off = offFlux(p, (int) cfg("shock.min-energy", 4));
        if (off == null) return;
        double chance = gems().getTier(off) >= 2 ? cfg("shock.chance-tier2", 0.20) : cfg("shock.chance-tier1", 0.10);
        if (rnd.nextDouble() < chance) shots.put(arrow.getUniqueId(), Bukkit.getCurrentTick());
    }

    private void trails(int now) {
        Iterator<Map.Entry<UUID, Integer>> it = shots.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Integer> en = it.next();
            Entity a = Bukkit.getEntity(en.getKey());
            if (!(a instanceof AbstractArrow arrow) || !a.isValid() || arrow.isInBlock() || now - en.getValue() > 100) { it.remove(); continue; }
            a.getWorld().spawnParticle(Particle.DUST, a.getLocation(), 1, 0, 0, 0, 0, new Particle.DustOptions(CYAN, 2f), true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onShotLand(ProjectileHitEvent e) {
        if (e.getHitEntity() == null) shots.remove(e.getEntity().getUniqueId()); // a block: the shock is gone
    }

    /** A shocking arrow hits: (harmless) lightning, 1 HP true damage and a 2 s stun. Never a trusted player. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArrowHit(EntityDamageByEntityEvent e) {
        if (shots.remove(e.getDamager().getUniqueId()) == null) return;
        if (!(e.getDamager() instanceof Projectile pr) || !(pr.getShooter() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v) || v.equals(p)) return;
        if (trustedPlayer(p, v)) return;
        v.getWorld().strikeLightningEffect(v.getLocation()); // only the look: no fire, nobody else hurt
        GemSounds.play(plugin, "flux.shock", v.getLocation());
        Bukkit.getScheduler().runTask(plugin, () -> { // after the arrow's own hit
            if (v.isDead() || !v.isValid()) return;
            trueHit(v, cfg("shock.damage", 1.0), p);
            stun(v, (int) Math.round(cfg("shock.stun-seconds", 2) * 20));
        });
    }

    // ------------------------------------------------------------------ Tireless and Charged

    /** Tireless (either hand, energy 5+): every 2 s, Slowness, Hunger and Weakness come off. */
    private void tireless(Player p) {
        if (eitherFlux(p, (int) cfg("tireless.min-energy", 5)) == null) return;
        p.removePotionEffect(PotionEffectType.SLOWNESS);
        p.removePotionEffect(PotionEffectType.HUNGER);
        p.removePotionEffect(PotionEffectType.WEAKNESS);
    }

    /** Charged (Tier 2, either hand, energy 5+): a charged creeper can't hurt you. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCharged(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player p) || !(e.getDamager() instanceof Creeper c) || !c.isPowered()) return;
        ItemStack g = eitherFlux(p, (int) cfg("charged.min-energy", 5));
        if (g != null && gems().getTier(g) >= 2) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ the action bar

    /** Conduction's bank in hearts, as Kinetic Burst's entry shows it. */
    String bankText(Player p) {
        State s = states.get(p.getUniqueId());
        return FluxMath.fmt(s == null ? 0 : s.bank.total(System.currentTimeMillis()));
    }

    /** The charge entry: "64%" (gem colour), fading to white in Overcharge; a cyan dot while charging. */
    String chargeEntry(Player p, String icon) {
        State s = states.get(p.getUniqueId());
        double c = s == null ? 0 : s.charge;
        TextColor gem = LegacyComponentSerializer.legacySection().deserialize(GemType.FLUX.tint() + "x").color();
        if (gem == null) gem = TextColor.color(0x55FFFF);
        TextColor col = TextColor.lerp((float) Math.max(0, Math.min(1, (c - FluxMath.FULL) / (FluxMath.MAX - FluxMath.FULL))), gem, TextColor.color(0xFFFFFF));
        return "§f" + icon + " " + legacyHex(col.value()) + FluxMath.fmt(c) + "%" + (s != null && s.charging ? " §b⚡" : "");
    }

    boolean beamActive(Player p) { return firing.contains(p.getUniqueId()); }

    boolean overdriveActive(Player p) { State s = states.get(p.getUniqueId()); return s != null && s.odUntil > System.currentTimeMillis(); }

    /** "§x§R§R§G§G§B§B": a hex colour as legacy codes. */
    static String legacyHex(int rgb) {
        StringBuilder b = new StringBuilder("§x");
        for (char ch : String.format("%06X", rgb & 0xFFFFFF).toCharArray()) b.append('§').append(ch);
        return b.toString();
    }

    // ------------------------------------------------------------------ admin (/bliss flux)

    double watts(UUID id) { State s = states.get(id); return s == null ? 0 : s.watts; }

    double charge(UUID id) { State s = states.get(id); return s == null ? 0 : s.charge; }

    void setWatts(UUID id, double w) { st(id).watts = Math.max(0, Math.min(maxWatts(), w)); dirty = true; }

    void setCharge(UUID id, double c) { State s = st(id); s.charge = Math.max(0, Math.min(FluxMath.MAX, c)); s.over = 0; dirty = true; }

    /** /bliss flux resetcharge all: everyone's charge to 0, online or not (Chapter 3's /reset-charge). */
    int resetAllCharges() {
        int n = 0;
        for (State s : states.values()) { if (s.charge > 0) n++; s.charge = 0; s.over = 0; s.charging = false; }
        dirty = true;
        return n;
    }

    void tellWatts(Player p) { tellWatts(p, st(p.getUniqueId())); }

    // ------------------------------------------------------------------ ending

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        State s = states.get(p.getUniqueId());
        if (s != null) {
            s.charging = false;
            s.over = 0; // the warning and Overcharge stop; the charge stays
            endFlow(p, s);
        }
        unstun(p);
        stunned.remove(p.getUniqueId());
        firing.remove(p.getUniqueId());
        cdTold.remove(p.getUniqueId());
        depositTick.remove(p.getUniqueId());
        overdriveTick.remove(p.getUniqueId());
        if (dirty) save();
    }

    /** Death: the charge is gone (the watts stay), charging and Overcharge stop. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        State s = states.get(p.getUniqueId());
        if (s == null) return;
        s.charge = 0;
        s.charging = false;
        s.over = 0;
        endFlow(p, s);
        dirty = true;
    }
}
