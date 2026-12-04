package dev.soulbound;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * The Life gem as Chapter 3 had it (life.sk, bliss.sk), decisions L1-L4 and S4 (Chapter 3's hearts x2 for HP):
 * Heart Drainer (left-click: -4 max HP for 60 s to everyone not trusted round you, all at once, B6); Heart Lock (a hit:
 * their max health held at what they have now for 20 s), one shared cooldown; Life Circle (right-click: 30 s round
 * you, trusted players inside +8 max HP and anyone else -8, held steadily while they're inside, B20; your armour mended
 * as it runs); Privilege Precinct (right-click an entity: you +10 max HP and your trusted players round it +8, 90 s),
 * Life Circle's cooldown. Every max-health change is a keyed modifier that is never saved, on top of what the max is
 * now, so taking it off gives back the max they had (B21), whatever it was. The passives: Bonus Saturation, Bonus
 * Absorption, Green Thumb and Radiant Fist (off hand), Wither Immune and Armour Unbreaking (either hand). The old
 * Regeneration passive is gone (L1). Vitality Vortex is unchanged (GemListener, VortexDrain).
 */
final class LifePower implements Listener {
    private static final String GEM = "life", C = "&#FE04B4", T = "&#B8FFFB";
    static final Color PINK = Color.fromRGB(254, 4, 180), DEEP = Color.fromRGB(255, 20, 147);
    static final String DRAIN = "drain", LOCK = "lock", CIRCLE = "circle", PRECINCT = "precinct";
    private static final String[] KINDS = {DRAIN, LOCK, CIRCLE, PRECINCT};

    private final SoulboundGemsPlugin plugin;
    private final LifeMath.Timers timers = new LifeMath.Timers();
    /** Who each Life Circle has: the player inside -> the caster whose circle it is. */
    private final Map<UUID, UUID> circleOf = new HashMap<>();
    /** Every running Life Circle, by caster. */
    private final Map<UUID, Aura> auras = new HashMap<>();
    /** The tick of each player's last right-click power (a click at an entity can arrive twice). */
    private final Map<UUID, Integer> clickTick = new HashMap<>();
    private BukkitTask task;

    private static final class Aura {
        final double radius;
        final int passes;
        int pass, repairs;

        Aura(double radius, int passes) { this.radius = radius; this.passes = passes; }
    }

    LifePower(SoulboundGemsPlugin plugin) { this.plugin = plugin; }

    private GemListener gl() { return plugin.listener(); }
    private GemChat chat() { return plugin.chat(); }
    private double cfg(String path, double def) { return plugin.getConfig().getDouble("life." + path, def); }
    private double budget() { return Math.max(0.1, plugin.getConfig().getDouble("particles.budget", 1.0)); }
    private NamespacedKey key(String kind) { return new NamespacedKey(plugin, "life_" + kind); }

    /** A reload: nobody keeps max health from before, then the 5-tick pass (Chapter 3's "wait 5 ticks"). */
    void start() {
        for (Player p : Bukkit.getOnlinePlayers()) clearAll(p);
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L, 5L);
    }

    void shutdown() {
        if (task != null) task.cancel();
        for (UUID id : new ArrayList<>(auras.keySet())) endCircle(id);
        for (UUID id : new ArrayList<>(timers.ids())) {
            Entity en = Bukkit.getEntity(id);
            if (en instanceof LivingEntity le) clearAll(le);
        }
        for (Player p : Bukkit.getOnlinePlayers()) clearAll(p);
        circleOf.clear();
        clickTick.clear();
    }

    /** The Life gem in this hand, or null (Broken gems do nothing). */
    private ItemStack life(ItemStack it) {
        return it != null && plugin.gems().isGem(it) && plugin.gems().getType(it) == GemType.LIFE && plugin.gems().getEnergy(it) > 0 ? it : null;
    }

    private ItemStack offhand(Player p) { return gl().isGemDisabled(p) ? null : life(p.getInventory().getItemInOffHand()); }

    // ------------------------------------------------------------------ max health: keyed modifiers, never saved (S4, B21)

    /** {@code amount} on top of their max now (this kind's old one replaced, never stacked), for {@code ms} (0: until taken off). */
    private boolean apply(LivingEntity e, String kind, double amount, long ms) {
        AttributeInstance a = e.getAttribute(Attribute.MAX_HEALTH);
        if (a == null) return false;
        NamespacedKey k = key(kind);
        a.removeModifier(k);
        double amt = LifeMath.clampAmount(a.getValue(), amount, cfg("min-max-health", 2));
        a.addTransientModifier(new AttributeModifier(k, amt, AttributeModifier.Operation.ADD_NUMBER));
        if (!e.isDead() && e.getHealth() > a.getValue()) e.setHealth(Math.max(0.5, a.getValue()));
        timers.give(e.getUniqueId(), kind, ms <= 0 ? Long.MAX_VALUE : System.currentTimeMillis() + ms);
        return true;
    }

    /** This kind off: the max they had back (and health brought down to it). */
    private void clear(LivingEntity e, String kind) {
        timers.take(e.getUniqueId(), kind);
        if (CIRCLE.equals(kind)) circleOf.remove(e.getUniqueId());
        AttributeInstance a = e.getAttribute(Attribute.MAX_HEALTH);
        if (a == null || a.getModifier(key(kind)) == null) return;
        a.removeModifier(key(kind));
        if (!e.isDead() && e.getHealth() > a.getValue()) e.setHealth(Math.max(0.5, a.getValue()));
    }

    private void clearAll(LivingEntity e) { for (String k : KINDS) clear(e, k); }

    /** Heart-locked (Life Circle leaves them alone, as in Chapter 3). */
    boolean locked(Entity e) { return timers.has(e.getUniqueId(), LOCK); }

    private void tick() {
        long now = System.currentTimeMillis();
        for (UUID id : new ArrayList<>(timers.ids())) {
            for (String kind : new ArrayList<>(timers.kinds(id))) {
                if (!timers.due(id, kind, now)) continue;
                Entity en = Bukkit.getEntity(id);
                if (en instanceof LivingEntity le) clear(le, kind);
                else { timers.take(id, kind); if (CIRCLE.equals(kind)) circleOf.remove(id); } // unloaded: the modifier wasn't saved
            }
        }
        for (UUID id : new ArrayList<>(auras.keySet())) circlePass(id);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent e) { // Chapter 3: "on death: set victim's max health to 10"
        clearAll(e.getEntity());
        endCircle(e.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) { Bukkit.getScheduler().runTask(plugin, () -> clearAll(e.getPlayer())); }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        clearAll(e.getPlayer());
        endCircle(e.getPlayer().getUniqueId());
        clickTick.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) { clearAll(e.getPlayer()); }

    // ------------------------------------------------------------------ Heart Drainer (left-click) and Heart Lock (a hit): one cooldown

    /** Left-click, not on anyone (B16): -4 max HP for 60 s to everyone not trusted within the radius, all at once (B6). */
    void heartDrainer(Player p, int energy) {
        long left = gl().cooldownLeft(p, "heartdrainer");
        if (left > 0) {
            chat().cooldown(p, GEM, "heart-drainer-cooldown", C + "🔮 &cYour &8💘" + C + "Heart Drainer &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "heartdrainer", "heartdrainer", energy);
        double r = LifeMath.drainerRadius(cfg("heart-drainer.radius", 3), energy);
        chat().say(p, GEM, "heart-drainer", C + "🔮 " + T + "You used &8💘" + C + "Heart Drainer");
        GemSounds.play(plugin, "life.heart-drainer", p.getLocation());
        rings(p.getLocation(), 1, r, 7);
        double amount = Math.max(0, cfg("heart-drainer.max-health", 4));
        long ms = (long) (Math.max(1, cfg("heart-drainer.seconds", 60)) * 1000);
        String hearts = FluxMath.fmt(amount / 2), secs = String.valueOf(ms / 1000);
        Location at = p.getLocation();
        for (Entity en : p.getNearbyEntities(r, r, r)) {
            if (!(en instanceof LivingEntity v) || en instanceof ArmorStand || en.getLocation().distanceSquared(at) > r * r) continue;
            if (gl().blurClones() != null && gl().blurClones().isClone(en)) continue;
            if (v instanceof Player o && (gl().isTrusted(p, o) || o.getGameMode() == GameMode.SPECTATOR)) continue; // Chapter 3: friends are skipped
            if (!apply(v, DRAIN, -amount, ms)) continue;
            if (v instanceof Player o)
                chat().say(o, GEM, "heart-drainer-affected", C + "🔮 &0💘" + T + "Your heart count has been reduced by &e{hearts} hearts "
                        + T + "for " + C + "{seconds} seconds " + T + "by " + C + "{player}", "hearts", hearts, "seconds", secs, "player", chat().name(p));
        }
    }

    /** A hit (Tier 2, gem in the main hand): the victim's max health is what they have now, for 20 s. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeartLock(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p) || !(e.getEntity() instanceof LivingEntity v) || v.equals(p) || v instanceof ArmorStand) return;
        if (e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting()) return;
        ItemStack gem = p.getInventory().getItemInMainHand();
        if (life(gem) == null || gl().isGemDisabled(p)) return;
        int energy = plugin.gems().getEnergy(gem);
        if (plugin.gems().getTier(gem) < 2 || !EnergyStage.allowsPowers(energy)) return;
        if (gl().blurClones() != null && gl().blurClones().isClone(v)) return;
        AttributeInstance a = v.getAttribute(Attribute.MAX_HEALTH);
        if (a == null || !LifeMath.lockable(a.getValue(), cfg("heart-lock.min-max-health", 6))) return;
        if (v instanceof Player o && gl().isTrusted(p, o)) { chat().ally(p, GEM); return; }
        long left = gl().cooldownLeft(p, "heartdrainer");
        if (left > 0) {
            chat().cooldown(p, GEM, "heart-lock-cooldown", C + "🔮 &cYour &8💘" + C + "Heart Lock &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "heartdrainer", "heartlock", energy);
        long ms = (long) (Math.max(1, cfg("heart-lock.seconds", 20)) * 1000);
        clear(v, CIRCLE); // a circle lets go of anyone locked (Chapter 3)
        a.removeModifier(key(LOCK)); // locked again: at what they have now
        apply(v, LOCK, LifeMath.lockAmount(v.getHealth(), a.getValue()), ms);
        chat().say(p, GEM, "heart-lock", C + "🔮 " + T + "You used &8💘" + C + "Heart Lock " + T + "on " + C + "{player}", "player", chat().name(v));
        if (v instanceof Player o)
            chat().say(o, GEM, "heart-lock-affected", C + "🔮 " + T + "Your heart count has been locked for " + C + "{seconds} seconds " + T + "by " + C + "{player}",
                    "seconds", String.valueOf(ms / 1000), "player", chat().name(p));
        GemSounds.play(plugin, "life.heart-lock", v.getLocation());
        lifeLine(p, v);
    }

    // ------------------------------------------------------------------ Life Circle (right-click) and Privilege Precinct (right-click an entity): one cooldown

    /** A right-click: at an entity Privilege Precinct, anywhere else Life Circle. A click seen twice in one tick counts once. */
    void rightClick(Player p, Entity at, int energy) {
        int now = Bukkit.getCurrentTick();
        Integer last = clickTick.put(p.getUniqueId(), now);
        if (last != null && last == now) return;
        if (at != null) precinct(p, at, energy);
        else lifeCircle(p, energy);
    }

    private void lifeCircle(Player p, int energy) {
        long left = gl().cooldownLeft(p, "circle");
        if (left > 0) {
            chat().cooldown(p, GEM, "life-circle-cooldown", C + "🔮 &cYour &f💖" + C + "Life Circle &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "circle", "circle", energy);
        double r = LifeMath.circleRadius(cfg("life-circle.radius", 3.5), energy);
        chat().say(p, GEM, "life-circle", C + "🔮 " + T + "Activated &f💖" + C + "Life Circle");
        GemSounds.play(plugin, "life.circle-of-life", p.getLocation());
        endCircle(p.getUniqueId()); // a new one replaces yours
        int passes = (int) Math.max(1, Math.round(cfg("life-circle.seconds", 30) * 4)); // a pass every 5 ticks
        auras.put(p.getUniqueId(), new Aura(r, passes));
    }

    /** One pass of a Life Circle (every 5 ticks): the ring, the armour every 2.5 s, and who's inside (B20: held, no flicker). */
    private void circlePass(UUID casterId) {
        Aura aura = auras.get(casterId);
        Player c = Bukkit.getPlayer(casterId);
        if (aura == null) return;
        if (c == null || !c.isOnline() || c.isDead() || aura.pass >= aura.passes) { endCircle(casterId); return; }
        Location at = c.getLocation();
        if (aura.pass % 10 == 0 && aura.repairs < 12) { // Chapter 3: 12 times, each piece +1
            aura.repairs++;
            int mend = Math.max(0, (int) cfg("life-circle.armour-repair", 1));
            for (ItemStack piece : c.getInventory().getArmorContents()) {
                if (piece == null || piece.getType().isAir() || !(piece.getItemMeta() instanceof Damageable d) || !d.hasDamage()) continue;
                d.setDamage(Math.max(0, d.getDamage() - mend));
                piece.setItemMeta(d);
            }
            c.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, at.clone().add(0, 1, 0), 1, 0.3, 0.4, 0.3, 0, null, true);
        }
        aura.pass++;
        ring(at, aura.radius, DEEP, true);
        double r2 = aura.radius * aura.radius;
        double bonus = cfg("life-circle.trusted-max-health", 8), malus = cfg("life-circle.untrusted-max-health", 8);
        for (Player o : c.getWorld().getPlayers()) {
            UUID id = o.getUniqueId();
            boolean inside = !o.equals(c) && !o.isDead() && o.getGameMode() != GameMode.SPECTATOR && o.getLocation().distanceSquared(at) <= r2;
            UUID owner = circleOf.get(id);
            if (casterId.equals(owner)) { if (!inside) clear(o, CIRCLE); continue; } // inside: as it is (B20)
            if (!inside || !LifeMath.circleTakes(false, locked(o), timers.has(id, DRAIN), owner != null)) continue;
            if (apply(o, CIRCLE, LifeMath.circleAmount(gl().isTrusted(c, o), bonus, malus), 0)) circleOf.put(id, casterId);
        }
        // anyone it had who left this world
        for (Map.Entry<UUID, UUID> en : new ArrayList<>(circleOf.entrySet())) {
            if (!casterId.equals(en.getValue())) continue;
            Player o = Bukkit.getPlayer(en.getKey());
            if (o == null) circleOf.remove(en.getKey());
            else if (!o.getWorld().equals(c.getWorld())) clear(o, CIRCLE);
        }
    }

    /** A Life Circle ends: everyone it had gets their max back. */
    private void endCircle(UUID casterId) {
        if (auras.remove(casterId) == null) return;
        for (Map.Entry<UUID, UUID> en : new ArrayList<>(circleOf.entrySet())) {
            if (!casterId.equals(en.getValue())) continue;
            Entity o = Bukkit.getEntity(en.getKey());
            if (o instanceof LivingEntity le) clear(le, CIRCLE);
            else circleOf.remove(en.getKey());
        }
    }

    /** Right-click an entity: you +10 max HP, and every trusted player round it +8, for 90 s (Life Circle's cooldown). */
    private void precinct(Player p, Entity target, int energy) {
        long left = gl().cooldownLeft(p, "circle");
        if (left > 0) {
            chat().cooldown(p, GEM, "precinct-cooldown", C + "🔮 &cYour &f💖" + C + "Privilege Precinct &cskill is on cooldown for " + C + "{time}", left);
            return;
        }
        gl().cooldownStart(p, "circle", "precinct", energy);
        double r = LifeMath.precinctRadius(cfg("privilege-precinct.radius", 4), energy);
        long ms = (long) (Math.max(1, cfg("privilege-precinct.seconds", 90)) * 1000);
        chat().say(p, GEM, "precinct", C + "🔮 " + T + "You have activated &f💖" + C + "Privilege Precinct &r&7(radius {radius})", "radius", FluxMath.fmt(r));
        String got = C + "🔮 " + T + "You have received additional " + C + "hearts " + T + "by " + C + "{player}";
        apply(p, PRECINCT, cfg("privilege-precinct.caster-max-health", 10), ms);
        chat().say(p, GEM, "precinct-received", got, "player", chat().name(p));
        GemSounds.play(plugin, "life.blessing", target.getLocation());
        Location at = target.getLocation();
        precinctRings(at, r);
        double ally = cfg("privilege-precinct.ally-max-health", 8);
        for (Player o : at.getWorld().getPlayers()) {
            if (o.equals(p) || o.isDead() || o.getLocation().distanceSquared(at) > r * r || !gl().isTrusted(p, o)) continue;
            if (timers.has(o.getUniqueId(), DRAIN) || circleOf.containsKey(o.getUniqueId())) continue; // Chapter 3: not someone a Life power already has
            if (apply(o, PRECINCT, ally, ms)) chat().say(o, GEM, "precinct-received", got, "player", chat().name(p));
        }
    }

    // ------------------------------------------------------------------ passives (bliss.sk, life.sk; S2)

    /** Every passive tick with the gem in either hand: Armour Unbreaking (energy 3+). Wither Immune is onWither. */
    void passives(Player p, int tier, int energy) {
        if (!LifeMath.unbreakingPassive(energy)) return;
        for (ItemStack it : p.getInventory().getContents()) {
            if (it == null || it.getType().isAir() || plugin.gems().isGem(it) || !LifeMath.armour(it.getType().name())) continue;
            int lvl = LifeMath.unbreaking(tier, it.getEnchantmentLevel(Enchantment.UNBREAKING));
            if (lvl > 0) it.addUnsafeEnchantment(Enchantment.UNBREAKING, lvl);
        }
    }

    /** Wither Immune: the gem in either hand at energy 4+, no wither damage. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onWither(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.WITHER || !(e.getEntity() instanceof Player p) || gl().isGemDisabled(p)) return;
        for (ItemStack hand : new ItemStack[] {p.getInventory().getItemInMainHand(), p.getInventory().getItemInOffHand()}) {
            if (life(hand) != null && LifeMath.witherImmune(plugin.gems().getEnergy(hand))) { e.setCancelled(true); return; }
        }
    }

    /**
     * Bonus Saturation (off hand, energy 3+): any food but golden apples, half as much saturation again (Tier 1) or
     * double (Tier 2). Bonus Absorption: a golden apple gives Absorption II for a minute, an enchanted one V, and a full
     * saturation bar (L3).
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEat(PlayerItemConsumeEvent e) {
        Player p = e.getPlayer();
        Material food = e.getItem().getType();
        if (!food.isEdible()) return;
        ItemStack gem = offhand(p);
        if (gem == null || !LifeMath.foodPassive(plugin.gems().getEnergy(gem))) return;
        int tier = plugin.gems().getTier(gem);
        boolean golden = food == Material.GOLDEN_APPLE, enchanted = food == Material.ENCHANTED_GOLDEN_APPLE;
        Bukkit.getScheduler().runTask(plugin, () -> { // a tick later, once the food itself has counted
            if (!p.isOnline() || p.isDead()) return;
            if (golden || enchanted) {
                p.removePotionEffect(PotionEffectType.ABSORPTION);
                int secs = (int) Math.max(1, cfg("bonus-absorption.seconds", 60));
                p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, secs * 20, LifeMath.absorptionAmplifier(enchanted)));
                p.setSaturation(20f);
            } else p.setSaturation(LifeMath.bonusSaturation(p.getSaturation(), tier));
        });
    }

    /** Green Thumb (off hand, energy 2+): sneak + right-click a block to bonemeal it (not grass, sand, gravel or moss). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGreenThumb(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK || e.useInteractedBlock() == Event.Result.DENY) return;
        Player p = e.getPlayer();
        Block b = e.getClickedBlock();
        if (b == null || !p.isSneaking()) return;
        ItemStack gem = offhand(p);
        if (gem == null || !LifeMath.greenThumb(plugin.gems().getEnergy(gem)) || !LifeMath.greenThumbBlock(b.getType().name())) return;
        if (!b.applyBoneMeal(e.getBlockFace())) return;
        b.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, b.getLocation().add(0.5, 1, 0.5), 6, 0.3, 0.3, 0.3, 0);
        GemSounds.play(plugin, "life.green-thumb", b.getLocation());
    }

    /** Radiant Fist (off hand, energy 5+): x2 damage to the undead at Tier 2, x1.5 at Tier 1, with a pink puff. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onRadiantFist(EntityDamageByEntityEvent e) {
        Player p = e.getDamager() instanceof Player d ? d
                : e.getDamager() instanceof Projectile pr && pr.getShooter() instanceof Player s ? s : null;
        if (p == null || !LifeMath.undead(e.getEntityType().name())) return;
        ItemStack gem = offhand(p);
        if (gem == null || !LifeMath.radiantFist(plugin.gems().getEnergy(gem))) return;
        e.setDamage(LifeMath.radiant(e.getDamage(), plugin.gems().getTier(gem)));
        e.getEntity().getWorld().spawnParticle(Particle.DUST, e.getEntity().getLocation().add(0, 1, 0), 10, 0.3, 0.4, 0.3, 0,
                new Particle.DustOptions(PINK, 1f), true);
    }

    // ------------------------------------------------------------------ visuals (Chapter 3's LifeCircle, LifeCircleReal, LifeLine)

    /** Rings from {@code from} growing 0.5 a tick to {@code to}, then the last one {@code lastTimes} times every 0.3 s. */
    private void rings(Location at, double from, double to, int lastTimes) {
        int steps = Math.max(0, (int) Math.round((to - from) * 2));
        for (int i = 0; i < steps; i++) {
            final double rad = from + 0.5 * i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, rad, DEEP, true), i);
        }
        for (int i = 0; i < lastTimes; i++) Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, to, DEEP, true), steps + i * 6L);
    }

    /** Privilege Precinct: pink rings with green sparkles out to the radius, then the last one 10 times. */
    private void precinctRings(Location at, double r) {
        double from = Math.max(0.5, r / 2);
        int steps = Math.max(0, (int) Math.round((r - from) * 2));
        for (int i = 0; i < steps; i++) {
            final double rad = from + 0.5 * i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, rad, PINK, false), i);
        }
        for (int i = 0; i < 10; i++) Bukkit.getScheduler().runTaskLater(plugin, () -> ring(at, r, PINK, false), steps + i * 6L);
    }

    /** One flat ring: dust with smoke (the drainer and the circle) or with green sparkles (the precinct). */
    private void ring(Location at, double r, Color colour, boolean smoke) {
        World w = at.getWorld();
        if (w == null) return;
        int n = (int) Math.max(12, Math.min(80 * budget(), 2 * Math.PI * r / 0.1));
        Particle.DustOptions dust = new Particle.DustOptions(colour, smoke ? 1f : 0.9f);
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            Location l = at.clone().add(Math.cos(a) * r, 0.1, Math.sin(a) * r);
            w.spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, dust, true);
            if (i % 3 == 0) {
                if (smoke) w.spawnParticle(Particle.SMOKE, l, 1, 0, 0, 0, 0, null, true);
                else w.spawnParticle(Particle.HAPPY_VILLAGER, l, 1, 0, 0, 0, 0, null, true);
            }
        }
    }

    /** Heart Lock's line: pink from you to them for a few seconds. */
    private void lifeLine(Player p, LivingEntity v) {
        Particle.DustOptions dust = new Particle.DustOptions(PINK, 1f);
        for (int i = 0; i < 15; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || !v.isValid() || !v.getWorld().equals(p.getWorld())) return;
                Location from = p.getEyeLocation().subtract(0, 0.5, 0);
                Vector to = v.getLocation().add(0, v.getHeight() / 2, 0).toVector().subtract(from.toVector());
                double len = Math.min(32, to.length());
                if (len < 0.2) return;
                double step = Math.max(0.15, len / Math.max(8, 40 * budget()));
                to.normalize().multiply(step);
                Location at = from.clone();
                for (double d = 0; d <= len; d += step, at.add(to)) p.getWorld().spawnParticle(Particle.DUST, at, 1, 0, 0, 0, 0, dust, true);
            }, i * 4L);
        }
    }
}
