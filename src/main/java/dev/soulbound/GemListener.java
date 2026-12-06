package dev.soulbound;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Arrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.damage.DamageSource;
import org.bukkit.damage.DamageType;
import org.bukkit.entity.SpectralArrow;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Passives tick, actionbar, powers, energy kill/death, protection. */
public class GemListener implements Listener {
    private final SoulboundGemsPlugin plugin;
    private final GemManager gems;

    /** Cooldown end times per player, per ability key ("nullify", "chad", "crisp", ...). Nothing is shared. */
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private final Map<UUID, List<ItemStack>> pendingRespawnGem = new HashMap<>(); // every standard gem kept through a death
    private final Map<UUID, Boolean> deathInEvent = new HashMap<>(); // this death happened inside a Pantheon event (D3)
    /** A held mythic taken out of the hand at death, until the death is over (MONITOR puts it back under keepInventory). */
    private final Map<UUID, ItemStack> mythicTakenAtDeath = new HashMap<>();
    private final Map<UUID, Boolean> mythicTakenFromOffhand = new HashMap<>();
    // Strength systems (user-supplied kit)
    private final Map<UUID, Long> nullifiedUntil = new HashMap<>();
    private final Map<UUID, Set<UUID>> trusted = new HashMap<>();
    // Wealth (Chapter 3: WealthPower). Pockets, the off hand's, stay here with their save file.
    private final Map<UUID, org.bukkit.inventory.Inventory> pockets = new HashMap<>();
    // Speed: SpeedPower (Chapter 3). Thunder Step is the off hand's held right-click.
    private BlurClones blurClones;
    private AbilityHold abilityHold;

    /** The off-hand abilities fire only after a held right-click (AbilityHold), then through the usual dispatch. */
    AbilityHold abilityHold() {
        if (abilityHold == null) abilityHold = new AbilityHold(plugin, (p, off) -> handleOffhandRightClick(p, off, Action.RIGHT_CLICK_AIR, null));
        return abilityHold;
    }

    BlurClones blurClones() {
        if (blurClones == null) blurClones = new BlurClones(plugin);
        return blurClones;
    }
    // The gem disable (Astra's daggers, Unbounded, Spook and Void; Strength's Nullify; the Gold Gem's Snap; Relay).
    private final Map<UUID, Long> gemDisabledUntil = new HashMap<>();
    // Life systems (user-supplied kit). Vortex is offhand-right-click only.

    public GemListener(SoulboundGemsPlugin plugin) {
        this.plugin = plugin;
        this.gems = plugin.gems();
        loadSaved();
    }

    // ---------- saved to disk: trust lists (trust.yml) and gems held through a death (respawn-gems.yml) ----------

    private java.io.File dataFile(String name) { return new java.io.File(plugin.getDataFolder(), name); }

    private void loadSaved() {
        var t = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dataFile("trust.yml"));
        for (String owner : t.getKeys(false)) {
            try {
                Set<UUID> set = new HashSet<>();
                for (String o : t.getStringList(owner)) set.add(UUID.fromString(o));
                if (!set.isEmpty()) trusted.put(UUID.fromString(owner), set);
            } catch (IllegalArgumentException ignored) { }
        }
        var r = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dataFile("respawn-gems.yml"));
        for (String id : r.getKeys(false)) {
            try {
                List<ItemStack> kept = new ArrayList<>();
                if (r.isList(id)) for (String enc : r.getStringList(id)) kept.add(GoldGem.decode(enc));
                else kept.add(GoldGem.decode(r.getString(id))); // the old one-gem format
                if (!kept.isEmpty()) pendingRespawnGem.put(UUID.fromString(id), kept);
            }
            catch (RuntimeException e) { plugin.getLogger().warning("respawn-gems.yml: skipping " + id + " (" + e.getMessage() + ")"); }
        }
    }

    private void saveTrust() {
        var y = new org.bukkit.configuration.file.YamlConfiguration();
        for (var e : trusted.entrySet()) if (!e.getValue().isEmpty()) y.set(e.getKey().toString(), e.getValue().stream().map(UUID::toString).toList());
        try { y.save(dataFile("trust.yml")); } catch (java.io.IOException e) { plugin.getLogger().warning("Couldn't save trust.yml: " + e.getMessage()); }
    }

    /** A gem kept through a death waits here until its owner respawns, so a restart (or a logout on the death screen) can't lose it. */
    private void saveRespawnGems() {
        var y = new org.bukkit.configuration.file.YamlConfiguration();
        for (var e : pendingRespawnGem.entrySet()) y.set(e.getKey().toString(), e.getValue().stream().map(GoldGem::encode).toList());
        try { y.save(dataFile("respawn-gems.yml")); } catch (java.io.IOException e) { plugin.getLogger().warning("Couldn't save respawn-gems.yml: " + e.getMessage()); }
    }

    // ---------- helpers ----------

    /** Active gem: only a gem actually held in main/offhand grants gameplay effects. */
    public ItemStack findGem(Player p) {
        ItemStack main = p.getInventory().getItemInMainHand();
        if (gems.isGem(main)) return main;
        ItemStack off = p.getInventory().getItemInOffHand();
        if (gems.isGem(off)) return off;
        return null;
    }

    private ItemStack heldGem(Player p) {
        ItemStack main = p.getInventory().getItemInMainHand();
        if (gems.isGem(main)) return main;
        ItemStack off = p.getInventory().getItemInOffHand();
        if (gems.isGem(off)) return off;
        return null;
    }

    /** Per-ability base cooldowns (seconds), x1.5 while Cracked/Scratched. */
    private long cooldownMs(String which, int energy) {
        int base = switch (which) {
            case "crisp" -> 30; // Chapter 3: 30 s after its 18 s end
            case "thunderstep" -> 33; // Chapter 3's Thunder Step
            case "blur" -> 90; // Chapter 3's Blur: 1:30
            case "storm" -> 150; // Chapter 3's Speedy Storm, both versions: 2:30
            case "pockets" -> 0; // Chapter 3: none
            case "beam" -> 30; // Flux's Energy Beam, shared with Ground (Chapter 3)
            case "burst" -> 35; // Kinetic Burst (Chapter 3: 35 s)
            case "doublejump" -> 5; // Chapter 3: from when you land
            case "vortex" -> 60;
            case "bash" -> 75; // Chapter 3's Breezy Bash, both versions: 1:15
            case "dash" -> 45; // Chapter 3's Dash
            case "daggers" -> 90; // Chapter 3's Phantom Daggers: 1:30 after the fifth
            case "daggers-unused" -> 275; // Chapter 3: 4:35 when they go unthrown (50 s)
            case "unbounded" -> 270; // Chapter 3's Unbounded: 4:30 (the daggers' cooldown)
            case "projection" -> 225; // Chapter 3's Astral Projection: 3:45 while you're out
            case "projection-return" -> 120; // back with a left-click: 2:00
            case "projection-spook", "projection-hit" -> 150; // after a Spook, or a hit on your body: 2:30
            case "void" -> 150; // Chapter 3's Astral Void: 2:30 (Projection's cooldown)
            case "frailer" -> 90; // Chapter 3's Frailer: 1:30 (shares its cooldown with Nullify)
            case "chad" -> 150; // Chapter 3's Chad Strength, both versions: 2:30
            case "bounty" -> 180; // Chapter 3's Bounty Hunter: 3:00 (ST2)
            case "unfortunate", "itemlock" -> 70; // Chapter 3's Unfortune and Item Lock: 1:10, one cooldown
            case "nullify", "overdrive" -> 120;
            case "heartdrainer", "heartlock" -> 120; // Chapter 3's Heart Drainer and Heart Lock: 2:00, one cooldown
            case "circle", "precinct" -> 180; // Chapter 3's Life Circle and Privilege Precinct: 3:00, one cooldown
            case "fireball" -> 150; // Chapter 3: 2:30 (Meteor Shower shares it)
            case "meteor" -> 105; // Chapter 3: 1:45
            case "cozy" -> 60; // Chapter 3: 1:00
            case "amp" -> 180; // Chapter 3's Amplification: 3:00 (shares Rich Rush's cooldown)
            case "richrush" -> 600; // Chapter 3's Rich Rush: 10:00
            case "ability" -> plugin.getConfig().getInt("cooldowns-seconds.tier2-ability", 35);
            default -> plugin.getConfig().getInt("cooldowns-seconds.power", 20);
        };
        // Per-ability overrides live under cooldowns.<key> (see /config).
        base = plugin.getConfig().getInt("cooldowns." + which, base);
        double mult = EnergyStage.cooldownMultiplier(energy);
        return (long) (base * mult * 1000L);
    }

    /** Above zero only while abilityDamage is dealing its hit, so the cap applies to that hit alone. */
    private int abilityHits;
    private int uncappedHits; // the Energy Beam: an ability hit past the cap (Overcharge reaches flux.overcharge.max-damage)
    /** Above zero while gem (standard) or mythic ability damage is being dealt: a Broken victim takes it x1.5 (D11; every hit with energy.broken.all-damage). */
    private int gemAbilityHits, mythicAbilityHits;
    private static final Component BROKEN_BAR = LegacyComponentSerializer.legacySection().deserialize("§c§l" + SmallCaps.of("Broken"));
    static final org.bukkit.NamespacedKey ABILITY_PROJECTILE = new org.bukkit.NamespacedKey("soulboundgems", "ability_projectile");

    /** Runs {@code hit}, marking the damage it deals as ability damage (standard gem or mythic) for Broken victims. */
    void asAbility(boolean mythic, Runnable hit) {
        if (mythic) mythicAbilityHits++; else gemAbilityHits++;
        try { hit.run(); } finally { if (mythic) mythicAbilityHits--; else gemAbilityHits--; }
    }

    /**
     * Flat damage from a standard-gem ability (Crisp, Breezy Bash, Dash, Kinetic Burst, Energy Beam).
     * The base numbers were written for unarmored targets and barely scratch enchanted diamond, so they
     * are scaled by ability-damage.multiplier; onAbilityDamageCap then limits the total after the
     * holder's on-hit bonuses (Overdrive, Ground) so no single ability hit can one-shot through armor.
     */
    private void abilityDamage(LivingEntity victim, double base, Player source) {
        abilityDamage(victim, base, source, true);
    }

    /**
     * Ability damage: base x ability-damage.multiplier, capped (onAbilityDamageCap). With ability-damage.pierce-armor
     * and {@code pierce}, it skips armour points the way magic does; Protection and Resistance still count. Without,
     * it lands like a hit from the caster.
     */
    private void abilityDamage(LivingEntity victim, double base, Player source, boolean pierce) {
        double scaled = base * Math.max(0.0, plugin.getConfig().getDouble("ability-damage.multiplier", 3.0));
        abilityHits++;
        gemAbilityHits++;
        try {
            if (pierce && plugin.getConfig().getBoolean("ability-damage.pierce-armor", true)) victim.damage(scaled, piercing(source));
            else victim.damage(scaled, source);
        } finally {
            abilityHits--;
            gemAbilityHits--;
        }
    }

    /** The same scaled, capped ability damage, with armour counting. */
    void abilityHit(LivingEntity victim, double base, Player source) {
        abilityDamage(victim, base, source, false);
    }

    /** An Energy Beam hit (FluxPower): raw HP before armour, past the ability cap. */
    void beamHit(LivingEntity victim, double raw, Player source) {
        abilityHits++;
        uncappedHits++;
        gemAbilityHits++;
        try { victim.damage(Math.max(0, raw), source); } finally { uncappedHits--; abilityHits--; gemAbilityHits--; }
    }

    /** Left-click with Tier 2 Flux in the main hand: the Energy Beam (FluxPower), on the beam's cooldown. */
    private void fluxFire(Player p, int energy) {
        if (plugin.flux() != null) plugin.flux().fire(p, energy);
    }

    /** Any standard gem's cooldown, for the gem classes (SpeedPower ...): cooldowns.<key>, x1.5 at energy 3-4, the Gold cap. */
    long cooldownLeft(Player p, String key) { return cdRemain(p, key); }

    void cooldownStart(Player p, String key, int energy) { cdStart(p, key, cooldownMs(key, energy)); }

    /** A shared cooldown: {@code slot} is the one both powers use, {@code durationKey} the power just used (Frailer / Nullify). */
    void cooldownStart(Player p, String slot, String durationKey, int energy) { cdStart(p, slot, cooldownMs(durationKey, energy)); }

    /** A cooldown that runs from when a timed power ends: {@code extraMs} (its duration) is added untouched (Crisp). */
    void cooldownStart(Player p, String key, int energy, long extraMs) { cdStart(p, key, extraMs + cooldownMs(key, energy)); }

    /** A cooldown of exactly {@code ms}, whatever the energy (Dimensional Drift, flat as in Chapter 3). */
    void cooldownStartFlat(Player p, String key, long ms) { cdStart(p, key, ms); }

    /** A cooldown's length in whole seconds, for the chat lines that name it (Double Jump). */
    long cooldownSeconds(String key, int energy) { return Math.round(cooldownMs(key, energy) / 1000.0); }

    /** Flux's cooldowns (beam, burst, overdrive) live with the others: cooldowns.<key>, x1.5 at energy 3-4, the Gold cap. */
    long fluxCooldownLeft(Player p, String key) { return cdRemain(p, key); }

    void fluxCooldownStart(Player p, String key, int energy) { cdStart(p, key, cooldownMs(key, energy)); }

    /** An ability hit is landing right now (the Prismatic Edge doesn't count those as its own melee hits). */
    boolean abilityHitting() { return abilityHits > 0; }

    /** The Auratus' chains, Aegis and slam: raw HP (no multiplier), the ability-damage cap, armour counts (AuratusGem drops Protection). */
    void rawAbilityHit(LivingEntity victim, double raw, Player source) {
        abilityHits++;
        mythicAbilityHits++; // the Auratus
        try { victim.damage(Math.max(0, raw), source); } finally { abilityHits--; mythicAbilityHits--; }
    }

    /** Raw damage (no multiplier or cap) that skips armour points when ability-damage.pierce-armor is on: the Heretic's saws and slams. */
    void pierceHit(LivingEntity victim, double amount, Player source) {
        asAbility(true, () -> { // the Heretic's saws and slams
            if (source == null) victim.damage(amount);
            else if (plugin.getConfig().getBoolean("ability-damage.pierce-armor", true)) victim.damage(amount, piercing(source));
            else victim.damage(amount, source);
        });
    }

    /** Magic from the caster: armour points don't reduce it, Protection does. Shields don't block it. */
    private static DamageSource piercing(Player source) {
        return DamageSource.builder(DamageType.INDIRECT_MAGIC).withCausingEntity(source).withDirectEntity(source).build();
    }

    /** Broken (D11): they carry a standard gem and every standard gem they carry is at 0. */
    boolean isBroken(Player p) {
        List<Integer> energies = new ArrayList<>();
        for (ItemStack it : p.getInventory().getContents()) if (standardGem(it)) energies.add(gems.getEnergy(it));
        return BrokenMath.broken(energies);
    }

    /**
     * A Broken player takes energy.broken.damage-multiplier (1.5x, Chapter 3's "add damage / 2") from every hit with
     * energy.broken.all-damage; without it, only from gem abilities (and the mythics' with energy.broken.include-mythics).
     * After the ability cap (HIGH), so it raises hits past the cap too, up to energy.broken.max-damage (0 = none; never
     * below the hit as it was).
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBrokenVictim(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        double mult = plugin.getConfig().getDouble("energy.broken.damage-multiplier", 1.5);
        double ceiling = plugin.getConfig().getDouble("energy.broken.max-damage", 0.0);
        if (plugin.getConfig().getBoolean("energy.broken.all-damage", true)) {
            if (isBroken(v)) e.setDamage(BrokenMath.damage(e.getDamage(), mult, ceiling));
            return;
        }
        boolean std = gemAbilityHits > 0, mythic = mythicAbilityHits > 0;
        if (e instanceof EntityDamageByEntityEvent by) {
            if (by.getDamager().getPersistentDataContainer().has(ABILITY_PROJECTILE, org.bukkit.persistence.PersistentDataType.BYTE)) std = true;
            if (by.getDamager() instanceof Player a && plugin.gold() != null && plugin.gold().drilling(a)) mythic = true;
            if (by.getDamager().equals(v)) return; // never your own power
        }
        if (mythic && !plugin.getConfig().getBoolean("energy.broken.include-mythics", true)) mythic = false;
        if (!std && !mythic) return;
        if (!isBroken(v)) return;
        e.setDamage(BrokenMath.damage(e.getDamage(), mult, ceiling));
    }

    /** Runs after onHit (NORMAL) has applied the holder's bonuses. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAbilityDamageCap(EntityDamageByEntityEvent e) {
        if (abilityHits <= 0 || uncappedHits > 0) return;
        double cap = plugin.getConfig().getDouble("ability-damage.cap", 40.0);
        if (cap > 0 && e.getDamage() > cap) e.setDamage(cap);
    }

    /** Milliseconds left on one ability's own cooldown. */
    private long cdRemain(Player p, String ability) {
        Map<String, Long> mine = cooldowns.get(p.getUniqueId());
        Long until = mine == null ? null : mine.get(ability);
        return until == null ? 0 : Math.max(0, until - System.currentTimeMillis());
    }

    private void cdStart(Player p, String ability, long durationMs) {
        cooldowns.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>()).put(ability, System.currentTimeMillis() + capped(p, durationMs));
    }

    /** Nothing on the Gold Gem cools down longer than gold.max-cooldown-seconds (GoldGem); every other gem as before. */
    private long capped(Player p, long ms) { return plugin.gold() == null ? ms : plugin.gold().cap(p, ms); }

    /** The Heretic's Games' Gem Roulette: this player's cooldowns as they are now (until-times), to put back later. */
    Map<String, Long> cooldownSnapshot(UUID id) {
        Map<String, Long> mine = cooldowns.get(id);
        return mine == null ? new HashMap<>() : new HashMap<>(mine);
    }

    /** ...and back: exactly those cooldowns, nothing the roulette gems started. */
    void restoreCooldowns(UUID id, Map<String, Long> snapshot) {
        if (snapshot == null || snapshot.isEmpty()) cooldowns.remove(id);
        else cooldowns.put(id, new HashMap<>(snapshot));
    }

    private void cdClear(Player p, String ability) {
        Map<String, Long> mine = cooldowns.get(p.getUniqueId());
        if (mine != null) mine.remove(ability);
    }

    private long remain(Map<UUID, Long> map, UUID id) {
        Long until = map.get(id);
        if (until == null) return 0;
        return Math.max(0, until - System.currentTimeMillis());
    }

    private final Map<String, Long> announceThrottle = new HashMap<>();

    /** Tier icon from the pack font: T1 triangle / T2 crystal, else plain diamond. */
    private String tierDiamond(Player p) {
        ItemStack gem = heldGem(p);
        if (gem == null) gem = findGem(p);
        if (gem != null && gems.getTier(gem) >= 2) return "🔮";
        return "🔺";
    }

    /** Standard-gem usage line: "◆ Used Crisp." (tier-colored diamond). */
    private void used(Player p, String ability) {
        // Silenced — no chat spam, keep the wonder
    }

    /** Standard-gem targeted line: "◆ Used Bounty Hunter on Mugm." (throttled 5s). */
    private void usedOn(Player p, String ability, String target) {
        // Silenced — no chat spam
    }

    /** Standard-gem group line: "◆ Used Circle of Life Group (3)." (throttled 5s). */
    private void usedGroup(Player p, String ability, int count) {
        // Silenced — no chat spam
    }

    // ---------- tick: passives + actionbar ----------
    /** Applies the official Bliss Pack v3.5 visual binding to existing gems when a player joins. */
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        for (int i = 0; i < p.getInventory().getStorageContents().length; i++) {
            ItemStack item = p.getInventory().getStorageContents()[i];
            if (gems.isGem(item) && !gems.isMythic(item)) gems.refreshVisuals(item);
            gems.styleLore(item);
            if (item != null) gems.styleKind(item);
        }
        ItemStack off = p.getInventory().getItemInOffHand();
        if (gems.isGem(off) && !gems.isMythic(off)) gems.refreshVisuals(off);
        gems.styleLore(off);
        if (off != null) gems.styleKind(off);
    }


    public void tick() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            ItemStack gem = findGem(p);
            puffFlightTick(p, gem); // everyone, every pass: Puff's allowFlight goes off the moment it isn't needed
            // Broken (D11): nothing on the gem works, so its HUD is the word itself, always (held or not).
            if ((gem == null || standardGem(gem) && gems.getEnergy(gem) <= 0) && isBroken(p)) {
                if (!plugin.hudHeld(p)) p.sendActionBar(BROKEN_BAR);
                continue;
            }
            if (gem == null) continue;
            gems.styleLore(gem); // gems made before small-caps lore switch over when held
            GemType type = gems.getType(gem);
            int tier = gems.getTier(gem);
            int energy = gems.getEnergy(gem);
            if (type == null) continue;
            if (type.isMythic()) continue;

            // Passives (blocked at Broken/Ruined)
            if (EnergyStage.allowsPassives(energy)) {
                applyPassive(p, gem, type, tier, energy);
            }

            // Mythics alone glow (togglable). Standard gems never do.
            if (type.isMythic() && plugin.getConfig().getBoolean("mythics.glow", true)) {
                if (!p.hasPotionEffect(PotionEffectType.GLOWING)) {
                    p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 60, 0, true, false, false));
                }
            }

            // Disabled gems show dark status and grant nothing
            if (isGemDisabled(p)) {
                ItemStack heldD = heldGem(p);
                if (heldD != null && gems.getType(heldD) == type && !plugin.hudHeld(p)) {
                    Long until = gemDisabledUntil.get(p.getUniqueId());
                    long secs = (until == null) ? 0 : Math.max(0, (until - now) / 1000);
                    p.sendActionBar(Component.text(ChatColor.DARK_PURPLE + "✦ GEM DISABLED " + secs + "s"));
                }
                continue;
            }

            // Actionbar for held gem (accurate live status)
            ItemStack held = heldGem(p);
            if (held != null && !plugin.hudHeld(p)) { // a one-off message (1.5 s) or a Pantheon event's own HUD has the bar
                if (plugin.revenant() == null || !plugin.revenant().hudActive(p)) sendActionbar(p, held); // the Revenant HUD has the bar
            }
        }
    }

    private void applyPassive(Player p, ItemStack gem, GemType type, int tier, int energy) {
        switch (type) {
            case STRENGTH:
                if (plugin.strength() != null) plugin.strength().passives(p, tier, energy); // Chapter 3: StrengthPower
                break;
            case FIRE:
                if (plugin.fire() != null) plugin.fire().passives(p, energy); // Chapter 3: Fire Resistance only (F6)
                break;
            case SPEED: // Chapter 3: Speed I/II, Dolphin's Grace, Efficiency and Soul Speed by energy, the swim trail (SpeedPower)
                if (plugin.speed() != null) plugin.speed().passives(p, tier, energy, gem == p.getInventory().getItemInOffHand());
                break;
            case WEALTH:
                if (plugin.wealth() != null) plugin.wealth().passives(p, tier, energy, gem == p.getInventory().getItemInOffHand()); // Chapter 3 (WealthPower)
                break;
            case FLUX:
                // Flow State, Tireless, Charged, Conduction and Shocking Chance: FluxPower (Chapter 3's energy thresholds).
                break;
            case ASTRA:
                // User kit: dodge handled on hit (Phasing). No aura potion.
                break;
            case LIFE: // Chapter 3: Armour Unbreaking (LifePower; Wither Immune and the off hand's passives are events). No Regeneration (L1)
                if (plugin.life() != null) plugin.life().passives(p, tier, energy);
                break;
            case PUFF: // Chapter 3: Power and Punch on every bow (PuffPower); fall, sculk and trampling are handled by events
                if (plugin.puff() != null) plugin.puff().passives(p, tier, energy);
                break;
        }
    }

    private void sendActionbar(Player p, ItemStack gem) {
        if (plugin.gold() != null && plugin.gold().hud(p, gem)) return; // the Gold Gem's own bar (GOLD mode, or the gem you just switched to)
        GemType type = gems.getType(gem);
        int tier = gems.getTier(gem);
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();

        // Bliss-style HUD: no gem name. Each entry is one ability's own icon followed by that
        // ability's own status, so nothing on the bar repeats and no two entries share a timer.
        // Tier 2: left-click power, the ability, right-click power (HudStatus.gemBar). Tier 1: the ability only. Each
        // entry is built with its own icon and its own timer first, so reordering never moves a timer to another icon.
        boolean t2 = tier >= 2;
        String ability = abilityIcon(type, tier);
        List<String> bar = new ArrayList<>();
        switch (type) {
            case STRENGTH -> bar.addAll(HudStatus.gemBar(t2,
                    hudEntry(icon(type, "left"), cdRemain(p, "frailer"), false), // Frailer and Nullify share it
                    hudEntry(ability, cdRemain(p, "bounty"), false),
                    hudEntry(icon(type, "right"), cdRemain(p, "chad"), plugin.strength() != null && plugin.strength().chadActive(p))));
            case FIRE -> bar.addAll(HudStatus.gemBar(t2,
                    hudEntry(icon(type, "left"), cdRemain(p, "fireball"), plugin.fire() != null && plugin.fire().charging(p)),
                    hudEntry(ability, cdRemain(p, "crisp"), false),
                    hudEntry(icon(type, "right"), cdRemain(p, "cozy"), plugin.fire() != null && plugin.fire().hasCamp(p))));
            case SPEED -> bar.addAll(HudStatus.gemBar(t2,
                    hudEntry(icon(type, "left"), cdRemain(p, "blur"), plugin.speed() != null && (plugin.speed().blurArmed(p) || plugin.speed().blurring(id))),
                    hudEntry(ability, cdRemain(p, "thunderstep"), false),
                    hudEntry(icon(type, "right"), cdRemain(p, "storm"), plugin.speed() != null && plugin.speed().stormActive(p))));
            case WEALTH -> bar.addAll(HudStatus.gemBar(t2,
                    hudEntry(icon(type, "left"), cdRemain(p, "unfortunate"), false), // Unfortune and Item Lock share it
                    hudEntry(ability, cdRemain(p, "pockets"), pockets.containsKey(id)
                            && p.getOpenInventory() != null && p.getOpenInventory().getTopInventory().equals(pockets.get(id))),
                    hudEntry(icon(type, "right"), cdRemain(p, "richrush"), plugin.wealth() != null && plugin.wealth().rushing(p)))); // Rich Rush and Amplification share it
            case PUFF -> {
                bar.addAll(HudStatus.gemBar(t2,
                        hudEntry(icon(type, "left"), cdRemain(p, "bash"), false),
                        hudEntry(ability, cdRemain(p, "doublejump"), false),
                        hudEntry(icon(type, "right"), cdRemain(p, "dash"), false)));
            }
            case ASTRA -> bar.addAll(HudStatus.gemBar(t2, // Daggers and Unbounded share one cooldown, Projection and Void another
                    hudEntry(icon(type, "left"), cdRemain(p, "daggers"), plugin.astra() != null && plugin.astra().daggersOut(p)
                            || plugin.astral() != null && plugin.astral().unbounded(p)),
                    hudEntry(ability, cdRemain(p, "drift"), plugin.astra() != null && plugin.astra().drifting(p)),
                    hudEntry(icon(type, "right"), cdRemain(p, "projection"), isProjecting(p))));
            case LIFE -> bar.addAll(HudStatus.gemBar(t2,
                    hudEntry(icon(type, "left"), cdRemain(p, "heartdrainer"), false),
                    hudEntry(ability, cdRemain(p, "vortex"), false),
                    hudEntry(icon(type, "right"), cdRemain(p, "circle"), false)));
            case FLUX -> {
                sendFluxActionbar(p, now, tier);
                return;
            }
            default -> {
                return;
            }
        }
        p.sendActionBar(LegacyComponentSerializer.legacySection().deserialize(String.join("  ", bar) + captureHud(p)));
    }

    /** Your time on a running capture point, at the end of the bar (empty when you're not on one). */
    private String captureHud(Player p) {
        return (plugin.captures() == null ? "" : plugin.captures().hudSuffix(p)) + (plugin.bounty() == null ? "" : plugin.bounty().hudSuffix(p))
                + (plugin.amplification() == null ? "" : plugin.amplification().hudSuffix(p));
    }

    /** One ability on the action bar: icons and timers only, no words (HudStatus). */
    private String hudEntry(String icon, long remainMs, boolean active) {
        return HudStatus.entry(icon, remainMs, active);
    }

    /**
     * Flux as in Chapter 3: the beam's cooldown, Kinetic Burst (its cooldown, or Conduction's bank in hearts), the charge
     * in % (a bolt while charging) and Kinetic Overdrive at Tier 2; Kinetic Burst alone at Tier 1.
     */
    private void sendFluxActionbar(Player p, long now, int tier) {
        String burstIcon = abilityIcon(GemType.FLUX, tier);
        long burstCooldown = cdRemain(p, "burst");
        String bank = plugin.flux() == null ? "0" : plugin.flux().bankText(p);
        String burst = burstCooldown > 0 ? hudEntry(burstIcon, burstCooldown, false) : "§f" + burstIcon + " §b" + bank;
        if (tier < 2 || plugin.flux() == null) {
            p.sendActionBar(LegacyComponentSerializer.legacySection().deserialize(burst + captureHud(p)));
            return;
        }
        String beam = hudEntry(icon(GemType.FLUX, "left"), cdRemain(p, "beam"), plugin.flux().beamActive(p));
        String charge = plugin.flux().chargeEntry(p, tier2Glyph());
        String overdrive = hudEntry(icon(GemType.FLUX, "right"), cdRemain(p, "overdrive"), plugin.flux().overdriveActive(p));
        String msg = beam + "  " + burst + "  " + charge + "  " + overdrive + captureHud(p);
        p.sendActionBar(LegacyComponentSerializer.legacySection().deserialize(msg));
    }

    private String tier2Glyph() {
        return "\uA43A"; // pack icon: blissgems:gems/icons/tier2.png
    }

    /** Uses the real glyph code points from the user-provided Bliss Pack, unless overridden in config. */
    /**
     * HUD icon for one of a gem's three slots: "left" (left-click power), "right" (right-click
     * power) or "ability" (offhand ability). Defaults are the Bliss Pack v3.5 font glyphs: the
     * pack's own per-ability icons for the powers and the gem's crystal for its ability.
     * Override per gem under actionbar.icons.
     */
    private String icon(GemType type, String slot) {
        String custom = plugin.getConfig().getString("actionbar.icons." + type.name() + "." + slot, "");
        if (custom != null && !custom.isEmpty()) return custom;
        int index = "left".equals(slot) ? 0 : "right".equals(slot) ? 1 : 2;
        String[] icons = switch (type) {
            case STRENGTH -> new String[]{"\uA437", "\uA436", "\uA449"}; // muscle, giga, crystal
            case FIRE -> new String[]{"\uA425", "\uA426", "\uA43F"};     // fireball, campfire, crystal
            case SPEED -> new String[]{"\uA433", "\uA432", "\uA447"};    // injection, bolt, crystal
            case WEALTH -> new String[]{"\uA43B", "\uA43C", "\uA44B"};   // clover, money, crystal
            case PUFF -> new String[]{"\uA430", "\uA42F", "\uA445"};     // fist, arrow, crystal
            case ASTRA -> new String[]{"\uA41F", "\uA420", "\uA43D"};    // dagger, projection, crystal
            case LIFE -> new String[]{"\uA42A", "\uA42B", "\uA443"};     // heart, rose, crystal
            case FLUX -> new String[]{"\uA427", "\uA428", "\uA441"};     // beam, domain, crystal
            default -> new String[]{type.powerIcon, type.abilityIcon, type.abilityIcon};
        };
        return icons[index];
    }

    /** The ability's crystal for this tier: actionbar.icons.<GEM>.ability (Tier 1) or ability-tier2 (HudStatus.abilityIcon). */
    private String abilityIcon(GemType type, int tier) {
        return HudStatus.abilityIcon(type, tier, icon(type, "ability"),
                plugin.getConfig().getString("actionbar.icons." + type.name() + ".ability-tier2", ""));
    }

    public boolean isTrusted(Player owner, Player other) {
        if (owner.getUniqueId().equals(other.getUniqueId())) return true;
        Set<UUID> s = trusted.get(owner.getUniqueId());
        return s != null && s.contains(other.getUniqueId());
    }

    public boolean addTrust(Player owner, Player other) {
        boolean added = trusted.computeIfAbsent(owner.getUniqueId(), k -> new HashSet<>()).add(other.getUniqueId());
        if (added) saveTrust();
        return added;
    }

    public boolean removeTrust(Player owner, Player other) {
        Set<UUID> s = trusted.get(owner.getUniqueId());
        boolean removed = s != null && s.remove(other.getUniqueId());
        if (removed) saveTrust();
        return removed;
    }

    public Set<UUID> getTrusted(Player owner) {
        return trusted.getOrDefault(owner.getUniqueId(), Set.of());
    }

    // ---------- Bounty Hunter (the board, the offering and the hunts are in BountyHunt) ----------

    /** A hunt began (BountyHunt): the Bounty Hunter cooldown starts now, with its sound. */
    void bountyBegan(Player p) {
        ItemStack bountyGem = findGem(p);
        int bountyEnergy = bountyGem == null ? 5 : gems.getEnergy(bountyGem);
        cdStart(p, "bounty", cooldownMs("bounty", bountyEnergy));
        GemSounds.playTo(plugin, "strength.bounty-hunter", p);
    }

    /** Milliseconds until Bounty Hunter can be used again. */
    long bountyCooldownLeft(Player p) { return cdRemain(p, "bounty"); }

    @EventHandler
    public void onLeave(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        if (blurClones != null) blurClones.removeOwner(p.getUniqueId()); // no clones left behind
        plugin.forgetHold(p.getUniqueId());
        if (plugin.eventBlock() != null) plugin.eventBlock().forget(p.getUniqueId());
    }

    private boolean isCriticalHit(Player p) {
        return p.getFallDistance() > 0 && !p.isOnGround() && !p.isInWater() && p.getVehicle() == null;
    }

    // ---------- powers ----------

    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (plugin.gold() != null && plugin.gold().handleInteract(e)) return; // a repurpose, the ritual site, GOLD mode's Snap and Drill
        Action a = e.getAction();
        boolean left = (a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK);
        boolean right = (a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK);
        if (!left && !right) return;
        Player p = e.getPlayer();
        // With the Revenant in the main hand, clicks belong to its powers, not to a gem in the other hand.
        if (plugin.revenant() != null && plugin.revenant().holdsMace(p)) return;

        // Off-hand gem abilities need a held right-click (AbilityHold); feeding Flux an ingot stays a click.
        if (e.getHand() == EquipmentSlot.OFF_HAND) {
            if (!right) return;
            ItemStack off = p.getInventory().getItemInOffHand();
            if (!gems.isGem(off)) return;
            if (gems.isMythic(off)) { plugin.mythics().handleInteract(e); return; }
            if (gems.getType(off) == GemType.FLUX && plugin.flux() != null && plugin.flux().tryDeposit(p, p.getInventory().getItemInMainHand())) {
                e.setCancelled(true); // the item went into the watt bank: no placing or using it
                return;
            }
            abilityHold().click(p, off, e.getClickedBlock());
            return;
        }
        if (e.getHand() != EquipmentSlot.HAND) return;
        ItemStack inHand = p.getInventory().getItemInMainHand();

        // Special items first (right-click only, main hand or offhand, consumed in place)
        String kind = gems.getKind(inHand);
        ItemStack special = inHand;
        if (kind == null) {
            ItemStack offCheck = p.getInventory().getItemInOffHand();
            String offKind = gems.getKind(offCheck);
            if (offKind != null) {
                kind = offKind;
                special = offCheck;
            }
        }
        if (kind != null) {
            if (right) handleSpecial(p, special, kind);
            return;
        }

        if (gems.isGem(inHand) && throughPassable(e, p, left)) return; // a web (grass, a flower) in front of a mob or player
        if (gems.isMythic(inHand)) {
            plugin.mythics().handleInteract(e);
            return;
        }
        if (!gems.isGem(inHand)) {
            // Main empty (or holding a material) but gem in offhand: offhand abilities + ingot taps.
            if (right) {
                ItemStack off = p.getInventory().getItemInOffHand();
                if (gems.isGem(off)) {
                    if (gems.isMythic(off)) { plugin.mythics().handleInteract(e); return; }
                    if (gems.getType(off) == GemType.FLUX && plugin.flux() != null && plugin.flux().tryDeposit(p, inHand)) {
                        e.setCancelled(true); // the item went into the watt bank: no placing or using it
                        return;
                    }
                    abilityHold().click(p, off, e.getClickedBlock()); // eating, placing, using an item: ignored there
                } else {
                    String offKind = gems.getKind(off);
                    if (offKind != null) handleSpecial(p, off, offKind);
                }
            }
            return;
        }
        GemType type = gems.getType(inHand);
        int tier = gems.getTier(inHand);
        int energy = gems.getEnergy(inHand);
        if (type == null) return;

        if (isGemDisabled(p)) {
            p.sendMessage(ChatColor.DARK_PURPLE + "Your gem is disabled.");
            return;
        }

        if (!EnergyStage.allowsPowers(energy)) {
            if (right) {
                // Silenced — no chat spam
                GemSounds.playTo(plugin, "general.not-ready", p);
            }
            return;
        }

        // Strength (Chapter 3): Nullify [Left-click, not on anyone: a hit is Frailer, B16]; Chad Strength [Right-click; at an
        // entity the group version]. Frailer is StrengthPower's hit. Bounty Hunter is the off hand's (BountyHunt).
        if (type == GemType.STRENGTH && plugin.strength() != null) {
            if (tier < 2) { plugin.chat().needTier2(p, "strength", "&#F10303"); return; }
            if (left) { if (!aimingAtEntity(p)) plugin.strength().nullify(p, energy); return; } // B16: a hit is Frailer
            plugin.strength().chad(p, energy, targetedEntity(p, 5));
            return;
        }
        if (left && !ClickMath.leftClickPower(type)) return; // Speed is on the list: Blur is its left-click

        // Fire (Chapter 3, FirePower): Fireball [Left-click x2] + Cozy Campfire [Right-click a block], Tier 2
        if (type == GemType.FIRE) {
            if (plugin.fire() == null) return;
            if (tier < 2) { if (left || a == Action.RIGHT_CLICK_BLOCK) plugin.chat().needTier2(p, "fire", "&#FE8120"); return; }
            if (left) { if (plugin.fire().charging(p) || !aimingAtEntity(p)) plugin.fire().fireballClick(p, energy); return; } // B16: a hit is Meteor Shower
            if (a == Action.RIGHT_CLICK_BLOCK) plugin.fire().cozy(p, e.getClickedBlock(), energy);
            return;
        }

        // Wealth (Chapter 3, WealthPower): Item Lock [Left-click, not on anyone: a hit is Unfortune, B16]; Rich Rush
        // [Right-click, not at an entity: that's Amplification, onEntityInteract]. Pockets is the off hand's.
        if (type == GemType.WEALTH) {
            if (plugin.wealth() == null) return;
            if (tier < 2) { plugin.chat().needTier2(p, "wealth", "&#0EC912"); return; }
            if (aimingAtEntity(p)) return;
            if (left) plugin.wealth().itemLock(p, energy);
            else plugin.wealth().richRush(p, energy);
            return;
        }

        // Speed routing (Chapter 3): Blur [Left-click arms it, your next hit within 5 s]; Speedy Storm [Right-click: at an
        // entity the group storm, anywhere else the lightning storm]. Thunder Step (ability) is offhand-only.
        if (type == GemType.SPEED) {
            if (plugin.speed() == null) return;
            if (tier < 2) {
                if (right) plugin.chat().needTier2(p, "speed", "&#FEFD17");
                return;
            }
            if (left) { if (!aimingAtEntity(p)) plugin.speed().armBlur(p, energy); return; } // B16: a hit is the hit Blur lands on
            if (right) plugin.speed().storm(p, energy, targetedEntity(p, 5));
            return;
        }

        // Puff (Chapter 3, PuffPower): group Breezy Bash [Left-click, not on anyone: a hit is the other one, B16];
        // Dash [Right-click]. Double Jump is the ability (a double jump, or the off hand's hold).
        if (type == GemType.PUFF) {
            if (plugin.puff() == null) return;
            if (tier < 2) { plugin.chat().needTier2(p, "puff", "&#EFEFEF"); return; }
            if (left) { if (!aimingAtEntity(p)) plugin.puff().breezyGroup(p, energy); return; }
            if (right) plugin.puff().dash(p, energy);
            return;
        }

        // Astra (Chapter 3, AstraPower): Phantom Daggers [Left-click]; Unbounded [Hit a player] (AstraPower's hit);
        // Astral Void [Right-click an entity: onEntityInteract, or here when one is under the crosshair]; Astral
        // Projection [Right-click anywhere else]. Dimensional Drift is the off hand's.
        if (type == GemType.ASTRA) {
            if (plugin.astra() == null) return;
            if (tier < 2) { plugin.chat().needTier2(p, "astra", "&#A01FFF"); return; }
            if (left) { plugin.astra().daggersClick(p, energy); return; } // B16 in there: a hit is Unbounded
            plugin.astra().rightClick(p, entityInReach(p), energy);
            return;
        }

        // Life (Chapter 3, LifePower): Heart Drainer [Left-click, not on anyone: a hit is Heart Lock, B16]; Privilege
        // Precinct [Right-click an entity: onEntityInteract, or here when one is under the crosshair]; Life Circle
        // [Right-click anywhere else]. Vitality Vortex is the off hand's.
        if (type == GemType.LIFE) {
            if (plugin.life() == null) return;
            if (tier < 2) { plugin.chat().needTier2(p, "life", "&#FE04B4"); return; }
            if (left) { if (!aimingAtEntity(p)) plugin.life().heartDrainer(p, energy); return; }
            plugin.life().rightClick(p, entityInReach(p), energy);
            return;
        }

        // Flux routing (Chapter 3): Energy Beam [Left-click] (T2). Ground is a hit (FluxPower), Kinetic Overdrive a
        // right-click on an entity (onEntityInteract, or here when one is under the crosshair), Q charges (onDrop). Kinetic Burst (ability) is offhand-only.
        if (type == GemType.FLUX) {
            if (tier >= 2 && left) fluxFire(p, energy);
            else if (tier >= 2 && right) { // Kinetic Overdrive, when the entity click didn't come (FluxPower drops the double)
                LivingEntity at = entityInReach(p);
                if (at != null && plugin.flux() != null && !plugin.eventRefuses(p, "overdrive-speed")) plugin.flux().overdrive(p, at, energy);
            }
            return;
        }

        boolean sneak = p.isSneaking();
        if (sneak && tier < 2) {
            // Silenced — no chat spam
            return;
        }
        if (sneak && tier >= 2) {
            long rem = cdRemain(p, "ability:" + type.name());
            if (rem > 0) {
                // Silenced — no chat spam
                return;
            }
            cdStart(p, "ability:" + type.name(), cooldownMs("ability", energy));
            useTier2(p, type, energy);
            return;
        }

        long rem = cdRemain(p, "power:" + type.name());
        if (rem > 0) {
            // Silenced — no chat spam
            return;
        }
        if (type == GemType.PUFF && plugin.eventRefuses(p, "dash")) return;
        cdStart(p, "power:" + type.name(), cooldownMs("power", energy));
        usePower(p, type, tier, energy);
    }

    /** Offhand-hold right-click abilities: Fire Crisp + Strength Bounty Hunter. */
    private void handleOffhandRightClick(Player p, ItemStack offGem, Action a, Block clicked) {
        GemType type = gems.getType(offGem);
        int tier = gems.getTier(offGem);
        int energy = gems.getEnergy(offGem);
        if (type == null) return;
        if (isGemDisabled(p) || !EnergyStage.allowsPowers(energy)) { // disabled, Broken or Shattered: say so with the sound
            GemSounds.playTo(plugin, "general.not-ready", p);
            return;
        }
        if (type == GemType.FIRE) { if (plugin.fire() != null) plugin.fire().crisp(p, energy); return; } // its cooldown and message there
        if (type == GemType.STRENGTH) {
            long rem = cdRemain(p, "bounty");
            if (rem > 0) { /* Silenced */ return; }
            if (plugin.bounty() != null) plugin.bounty().openBoard(p); // the cooldown starts when a hunt begins
            return;
        }
        if (type == GemType.WEALTH) {
            long rem = cdRemain(p, "pockets");
            if (rem > 0) { /* Silenced */ return; }
            if (plugin.eventRefuses(p, "pockets")) return; // the Heretic's Games: Pockets would reach past the stashed inventory
            cdStart(p, "pockets", cooldownMs("pockets", energy));
            openPockets(p);
            return;
        }
        if (type == GemType.SPEED) {
            if (plugin.speed() != null) plugin.speed().thunderStep(p, energy); // its cooldown and messages are in there
            return;
        }
        if (type == GemType.PUFF) {
            if (cdRemain(p, "doublejump") > 0 || plugin.eventRefuses(p, "double-jump") || plugin.puff() == null) return;
            plugin.puff().doubleJump(p, energy); // its cooldown starts when you land
            return;
        }
        if (type == GemType.ASTRA) { // Dimensional Drift (both tiers): its cooldown, refusals and messages are in AstraPower
            if (plugin.astra() != null) plugin.astra().drift(p, energy);
            return;
        }
        if (type == GemType.LIFE) {
            if (p.isSneaking()) return; // sneak + right-click is Green Thumb (LifePower)
            long rem = cdRemain(p, "vortex");
            if (rem > 0) {
                plugin.chat().cooldown(p, "life", "vortex-cooldown", "&#FE04B4🔮 &#FF686FYour &f💖&#FE04B4Vitality Vortex &#FF686FAbility is on cooldown for &#FE04B4{time}", rem);
                return;
            }
            cdStart(p, "vortex", cooldownMs("vortex", energy));
            useVitalityVortex(p, tier, energy);
            return;
        }
        if (type == GemType.FLUX && plugin.flux() != null) plugin.flux().burst(p, energy); // its cooldown and message there
    }

    void shutdown() {
        if (abilityHold != null) abilityHold.shutdown();
        for (Player p : Bukkit.getOnlinePlayers()) puffFlightOff(p); // nobody keeps Puff's allowFlight past the plugin
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (pockets.containsValue(p.getOpenInventory().getTopInventory())) p.closeInventory(); // nothing left on the cursor
        }
        savePockets(); // what's in everyone's Pockets survives the restart
        if (blurClones != null) blurClones.removeAll(); // every Blur clone is gone
    }

    // ================= WEALTH (user kit, abilities offhand-only) =================

    private void openPockets(Player p) {
        org.bukkit.inventory.Inventory inv = pocketOf(p.getUniqueId());
        p.openInventory(inv);
        GemSounds.play(plugin, "wealth.pockets", p.getLocation());
        used(p, GemNames.tx("Pockets"));
    }

    /** Pockets are saved to pockets.yml (each close, and on disable), so a restart or crash never loses what's in them. */
    private org.bukkit.inventory.Inventory pocketOf(UUID id) {
        org.bukkit.inventory.Inventory inv = pockets.get(id);
        if (inv != null) return inv;
        inv = Bukkit.createInventory(null, org.bukkit.event.inventory.InventoryType.DROPPER, GemNames.tx("Pockets")); // Chapter 3: a 3x3 dropper
        var y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dataFile("pockets.yml"));
        List<String> saved = y.getStringList(id.toString());
        for (int i = 0; i < Math.min(9, saved.size()); i++) {
            String s = saved.get(i);
            if (s == null || s.isEmpty()) continue;
            try { inv.setItem(i, GoldGem.decode(s)); }
            catch (RuntimeException ex) { plugin.getLogger().warning("pockets.yml: skipping slot " + i + " of " + id + " (" + ex.getMessage() + ")"); }
        }
        pockets.put(id, inv);
        return inv;
    }

    void savePockets() {
        if (pockets.isEmpty()) return;
        var y = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(dataFile("pockets.yml"));
        for (var e : pockets.entrySet()) {
            List<String> slots = new ArrayList<>();
            for (ItemStack it : e.getValue().getContents()) slots.add(it == null || it.getType().isAir() ? "" : GoldGem.encode(it));
            y.set(e.getKey().toString(), slots);
        }
        try { y.save(dataFile("pockets.yml")); } catch (java.io.IOException ex) { plugin.getLogger().warning("Couldn't save pockets.yml: " + ex.getMessage()); }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPocketsClose(org.bukkit.event.inventory.InventoryCloseEvent e) {
        if (pockets.containsValue(e.getInventory())) savePockets();
    }

    /** B16: a left-click that is really a hit (or a right-click at an entity) leaves the click powers alone. */
    boolean aimingAtEntity(Player p) { return entityInReach(p) != null; }

    /**
     * The mob or player under your crosshair within your attack reach (the entity interaction range, 3), the one a hit or
     * a right-click lands on; null when there's none, or a block is in the way. Past reach a click is a click.
     */
    LivingEntity entityInReach(Player p) {
        org.bukkit.Location eye = p.getEyeLocation();
        org.bukkit.util.RayTraceResult r = p.getWorld().rayTrace(eye, eye.getDirection(), SwingClick.reach(p),
                org.bukkit.FluidCollisionMode.NEVER, true, 0.0, en -> en instanceof LivingEntity && !en.equals(p)
                        && !(en instanceof org.bukkit.entity.ArmorStand) && !(en instanceof Player o && o.getGameMode() == org.bukkit.GameMode.SPECTATOR));
        return r != null && r.getHitEntity() instanceof LivingEntity le ? le : null;
    }

    private Player targetedEntity(Player p, double maxDist) {
        Vector dir = p.getEyeLocation().getDirection();
        Player best = null;
        double bestD = maxDist;
        for (Entity e : p.getNearbyEntities(maxDist, maxDist, maxDist)) {
            if (!(e instanceof Player o) || o.getUniqueId().equals(p.getUniqueId())) continue;
            Vector to = o.getEyeLocation().toVector().subtract(p.getEyeLocation().toVector());
            double d = to.length();
            if (d > maxDist) continue;
            double dot = to.normalize().dot(dir);
            if (dot > 0.9 && d < bestD) { bestD = d; best = o; }
        }
        return best;
    }

    // ================= SPEED: Chapter 3 (SpeedPower) =================

    /** A block's solid top (world Y), or NaN when you pass through it: no collision, or a thin snow layer (Edge's dash). */
    static double solidTop(Block b) {
        if (b.isPassable() || b.getType() == Material.SNOW) return Double.NaN;
        return b.getBoundingBox().getMaxY();
    }

    /** Blur clones are only part of the effect: they can't be hurt, hit by projectiles or targeted. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlurCloneHurt(EntityDamageEvent e) {
        if (blurClones != null && blurClones.isClone(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlurCloneShot(org.bukkit.event.entity.ProjectileHitEvent e) {
        if (blurClones != null && blurClones.isClone(e.getHitEntity())) e.setCancelled(true); // it flies through
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlurCloneTarget(org.bukkit.event.entity.EntityTargetEvent e) {
        if (blurClones != null && blurClones.isClone(e.getTarget())) e.setCancelled(true);
    }

    /** Nothing a clone wears or holds can ever drop. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlurCloneDeath(org.bukkit.event.entity.EntityDeathEvent e) {
        if (blurClones == null || !blurClones.isClone(e.getEntity())) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        blurClones.forget(e.getEntity());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlurDeath(org.bukkit.event.entity.PlayerDeathEvent e) {
        if (blurClones != null) blurClones.removeOwner(e.getEntity().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlurWorld(org.bukkit.event.player.PlayerChangedWorldEvent e) {
        if (blurClones != null) blurClones.removeOwner(e.getPlayer().getUniqueId());
    }

    /** A clone's chunk unloading: it goes unsaved; forget it. */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlurUnload(org.bukkit.event.world.EntitiesUnloadEvent e) {
        if (blurClones == null) return;
        for (Entity en : e.getEntities()) blurClones.forget(en);
    }

    // ================= the gem disable (Astra and others) =================

    public boolean isGemDisabled(Player p) {
        Long until = gemDisabledUntil.get(p.getUniqueId());
        return until != null && until > System.currentTimeMillis();
    }

    /** The gem disable, for others (the Gold Gem's Snap). */
    void disableGemFor(Player p, long millis, String reason) { disableGem(p, millis, reason); }

    private void disableGem(Player p, long millis, String reason) {
        if (plugin.mythics().heldMythicType(p) == GemType.RELAY) return; // Relay: Clean Signal
        gemDisabledUntil.put(p.getUniqueId(), System.currentTimeMillis() + millis);
        p.sendMessage(ChatColor.DARK_PURPLE + "Your gem is disabled (" + reason + ")!");
        GemSounds.playTo(plugin, "general.gem-disabled", p);
    }

    /**
     * Refreshing disable used by Relay's Time Dilation / Time Lock. The longest timer wins and the
     * message/sound only play when the gem was not already disabled. Relay holders are immune.
     */
    public void applyGemDisable(Player p, long millis, String reason) {
        if (plugin.mythics().heldMythicType(p) == GemType.RELAY) return; // Relay: Clean Signal
        boolean already = isGemDisabled(p);
        long until = System.currentTimeMillis() + millis;
        Long cur = gemDisabledUntil.get(p.getUniqueId());
        if (cur == null || cur < until) gemDisabledUntil.put(p.getUniqueId(), until);
        if (!already) {
            p.sendMessage(ChatColor.DARK_PURPLE + "Your gem is disabled (" + reason + ")!");
            GemSounds.playTo(plugin, "general.gem-disabled", p);
        }
    }

    /** Astra's Phantom Daggers (Chapter 3): each hit adds to what's left of the disable instead of restarting it. */
    void stackGemDisable(Player p, long addMs, String reason) {
        if (plugin.mythics().heldMythicType(p) == GemType.RELAY) return; // Relay: Clean Signal
        boolean already = isGemDisabled(p);
        long now = System.currentTimeMillis();
        gemDisabledUntil.put(p.getUniqueId(), AstraMath.stackedUntil(gemDisabledUntil.get(p.getUniqueId()), now, addMs));
        if (!already) {
            p.sendMessage(ChatColor.DARK_PURPLE + "Your gem is disabled (" + reason + ")!");
            GemSounds.playTo(plugin, "general.gem-disabled", p);
        }
    }

    /** Out of your body (Astral Projection, AstralSpectate). */
    public boolean isProjecting(Player p) {
        return plugin.astral() != null && plugin.astral().projecting(p);
    }

    // ================= LIFE: Chapter 3 (LifePower); the Vitality Vortex stays here =================

    /**
     * Vitality Vortex [offhand right-click]: works anywhere. It drains the life out of the land around you (VortexDrain:
     * patchy dead blocks that grow back) and turns it into Resistance, Regeneration and Absorption, longer and
     * stronger the more it drained (as before, from 20 s and Resistance I).
     */
    private void useVitalityVortex(Player p, int tier, int energy) {
        Location c = p.getLocation();
        int absorbed = plugin.vortex() == null ? 0 : plugin.vortex().drain(p);
        int dur = Math.min(60, 20 + absorbed / 2);
        int resAmp = Math.min(2, absorbed / 25);
        p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, dur * 20, resAmp));
        p.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, dur * 20, 1));
        p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, dur * 20, 1));
        if (plugin.life() != null) plugin.life().vortexRings(c); // Chapter 3's VortexCircle
        GemSounds.play(plugin, "life.vitality-vortex", c);
        used(p, GemNames.tx("Vitality Vortex"));
    }

    private void usePower(Player p, GemType type, int tier, int energy) {
        switch (type) {
            case FLUX -> fluxFire(p, energy);
        }
    }

    private void useTier2(Player p, GemType type, int energy) {
        switch (type) {
            case STRENGTH -> {
                Player t = plugin.bounty() == null ? null : plugin.bounty().target(p);
                if (t == null) p.sendMessage(ChatColor.GRAY + GemNames.tx("Bounty Hunter: Strength in your off hand + right-click opens the Bounty Board."));
                else p.sendMessage(ChatColor.RED + GemNames.tx("Bounty Hunter: ") + plugin.shownName(t) + ChatColor.GRAY + " — follow the thread.");
            }
            case SPEED -> {
                GemSounds.play(plugin, "speed.speed-boost", p.getLocation());
                // Silenced — no chat spam
            }
            case WEALTH -> {
                // Silenced — no chat spam
            }
            case FLUX -> {
                // Silenced — no chat spam
            }
            case ASTRA -> {
                // Silenced — no chat spam
            }
        }
    }

    private Player nearestPlayer(Player p, int radius) {
        Player best = null;
        double bd = radius * radius;
        for (Entity e : p.getNearbyEntities(radius, radius / 2, radius)) {
            if (e instanceof Player o && !o.getUniqueId().equals(p.getUniqueId())) {
                double d = p.getLocation().distanceSquared(o.getLocation());
                if (d < bd) {
                    bd = d;
                    best = o;
                }
            }
        }
        return best;
    }

    // ---------- special items ----------

    private void handleSpecial(Player p, ItemStack inHand, String kind) {
        gems.styleKind(inHand);
        // The Bottle of Energy, Upgrader and Trader work on a gem anywhere in your inventory (held or not); the Gold Gem is skipped.
        if (kind.equals("repairkit") && (gems.isGold(offOrMainGem(p)) || gems.isGold(findGem(p)))) { // the Gold Gem takes no repairs
            p.sendMessage(ChatColor.GOLD + SmallCaps.of("The Gold Gem takes none of that."));
            return;
        }
        switch (kind) {
            case "energybottle" -> {
                int slot = inventoryGemSlot(p, g -> gems.getEnergy(g) < 10); // a Broken gem (0) can drink it too: out of Broken (D11)
                if (slot < 0) {
                    if (onlyGold(p)) p.sendMessage(ChatColor.GOLD + SmallCaps.of("The Gold Gem takes none of that."));
                    else if (inventoryGemSlot(p, g -> true) >= 0) p.sendMessage(ChatColor.RED + "Cannot absorb: your gem is already Pristine +5.");
                    else p.sendMessage(ChatColor.RED + "Keep a gem in your inventory to absorb this.");
                    return;
                }
                ItemStack gem = p.getInventory().getItem(slot);
                int en = gems.getEnergy(gem);
                gems.setEnergy(gem, en + 1);
                consumeOne(p, inHand);
                p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1, 1.4f);
                p.sendMessage(ChatColor.YELLOW + "Absorbed +1 energy (" + EnergyStage.name(gems.getEnergy(gem)) + ")");
            }
            case "upgrader" -> {
                // The target is the first Tier 1 gem anywhere in the inventory (held or not).
                int slot = inventoryGemSlot(p, g -> gems.getTier(g) < 2);
                if (slot < 0) {
                    if (onlyGold(p)) p.sendMessage(ChatColor.GOLD + SmallCaps.of("The Gold Gem takes none of that."));
                    else if (inventoryGemSlot(p, g -> true) >= 0) p.sendMessage(ChatColor.GRAY + "Your gem is already Tier 2.");
                    else p.sendMessage(ChatColor.RED + "Keep a Tier 1 gem somewhere in your inventory to upgrade it.");
                    return;
                }
                ItemStack gem = p.getInventory().getItem(slot);
                gems.setTier(gem, 2);
                consumeOne(p, inHand);
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1, 1);
                p.sendMessage(ChatColor.YELLOW + "Upgraded your gem to Tier 2! Check tablist glow.");
            }
            case "trader" -> {
                int slot = inventoryGemSlot(p, g -> { GemType t = gems.getType(g); return t != null && !t.isMythic(); });
                if (slot < 0) { // mythics are one of a kind: no trading them (the Trader isn't used up)
                    if (onlyGold(p)) p.sendMessage(ChatColor.GOLD + SmallCaps.of("The Gold Gem takes none of that."));
                    else if (inventoryGemSlot(p, g -> true) >= 0) p.sendMessage(ChatColor.RED + "Mythic gems can't be traded.");
                    else p.sendMessage(ChatColor.RED + "Keep a gem in your inventory to trade it.");
                    return;
                }
                ItemStack gem = p.getInventory().getItem(slot);
                GemType cur = gems.getType(gem);
                List<GemType> pool = GemType.tradePool(cur); // standard gems only: a Trader never makes a mythic
                if (pool.isEmpty()) return;
                GemType next = pool.get((int) (Math.random() * pool.size()));
                int tier = gems.getTier(gem);
                int en = gems.getEnergy(gem);
                ItemStack replacement = gems.createGem(next, tier, en);
                p.getInventory().setItem(slot, replacement);
                consumeOne(p, inHand);
                p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_TRADE, 1, 1);
                p.sendMessage(ChatColor.AQUA + "Time for a change: " + cur.shown() + " → " + next.shown());
            }
            case "repairkit" -> {
                ItemStack gem = offOrMainGem(p);
                // A standing Pedestal claims all repairs as its ritual (PedestalRitual: drop the kit there).
                if (plugin.pedestal().exists()) {
                    plugin.pedestal().repairHint(p);
                    return;
                }
                if (gem == null) {
                    p.sendMessage(ChatColor.RED + "Hold a gem or keep one in offhand to repair.");
                    return;
                }
                int en = gems.getEnergy(gem);
                if (en <= 0) {
                    p.sendMessage(ChatColor.RED + "Broken gems need a Restoration (not a Repair Kit).");
                    return;
                }
                if (en >= 5) {
                    p.sendMessage(ChatColor.GRAY + "Already Pristine or higher. No repair needed.");
                    return;
                }
                gems.setEnergy(gem, en + 1);
                // if repair kit was in main hand and gem in offhand, consume from offhand? we consumed inHand which is main;
                // handle offhand case below
                if (p.getInventory().getItemInOffHand().equals(inHand)) {
                    consumeOffhand(p);
                } else {
                    // inHand is main but gem might be offhand: we already consumed? main hand IS the kit then, ok
                    if (!gems.isGem(inHand)) consumeOne(p, inHand);
                }
                p.playSound(p.getLocation(), Sound.BLOCK_ANVIL_USE, 0.7f, 1.2f);
                p.sendMessage(ChatColor.GREEN + "Repaired +1 energy (" + EnergyStage.name(gems.getEnergy(gem)) + ")");
            }
            default -> { }
        }
    }


    /**
     * The slot of the first gem (not the Gold Gem) that {@code ok} accepts: the main hand, then the offhand, then the
     * rest of the inventory (hotbar and storage). -1 if there's none. The slot numbers work with getItem / setItem.
     */
    int inventoryGemSlot(Player p, java.util.function.Predicate<ItemStack> ok) {
        org.bukkit.inventory.PlayerInventory inv = p.getInventory();
        List<Integer> order = new ArrayList<>();
        order.add(inv.getHeldItemSlot());
        order.add(40); // the offhand
        for (int i = 0; i < 36; i++) if (i != inv.getHeldItemSlot()) order.add(i);
        for (int i : order) {
            ItemStack it = inv.getItem(i);
            if (gems.isGem(it) && !gems.isGold(it) && ok.test(it)) return i;
        }
        return -1;
    }

    /** The player's only gem is the Gold Gem. */
    private boolean onlyGold(Player p) {
        boolean gold = false;
        for (int i = 0; i <= 40; i++) {
            ItemStack it = p.getInventory().getItem(i);
            if (!gems.isGem(it)) continue;
            if (!gems.isGold(it)) return false;
            gold = true;
        }
        return gold;
    }

    private ItemStack offOrMainGem(Player p) {
        ItemStack off = p.getInventory().getItemInOffHand();
        if (gems.isGem(off)) return off;
        ItemStack main = p.getInventory().getItemInMainHand();
        if (gems.isGem(main)) return main;
        return findGem(p);
    }

    private void consumeOne(Player p, ItemStack stack) {
        if (stack.getAmount() > 1) stack.setAmount(stack.getAmount() - 1);
        else {
            // remove from whichever hand holds it
            if (p.getInventory().getItemInMainHand().equals(stack)) p.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
            else if (p.getInventory().getItemInOffHand().equals(stack)) p.getInventory().setItemInOffHand(new ItemStack(Material.AIR));
            else p.getInventory().remove(stack);
        }
    }

    private void consumeOffhand(Player p) {
        ItemStack off = p.getInventory().getItemInOffHand();
        if (off.getAmount() > 1) off.setAmount(off.getAmount() - 1);
        else p.getInventory().setItemInOffHand(new ItemStack(Material.AIR));
    }

    /**
     * Inside a cobweb (or behind grass, a flower, any block you walk through) the client's crosshair stops at that block,
     * so a mob or player right behind it can't be hit or right-clicked: every hit power and every "right-click an entity"
     * power would do nothing. When a gem click lands on such a block with a mob or player in reach behind it (the
     * server's ray passes through it), the click is what it would have been: a left-click is your hit (so Blur, Frailer,
     * Heart Lock, Unbounded... land), a right-click is the entity click. abilities.through-webs turns it off.
     */
    private boolean throughPassable(PlayerInteractEvent e, Player p, boolean left) {
        Block b = e.getClickedBlock();
        if (b == null || !ClickMath.seeThrough(b.isPassable(), b.getType().isAir())) return false;
        if (!plugin.getConfig().getBoolean("abilities.through-webs", true)) return false;
        LivingEntity target = entityInReach(p);
        if (target == null) return false;
        e.setCancelled(true); // no mining the web, no using the item on it: it was a click on them
        if (left) p.attack(target);
        else onEntityInteract(new PlayerInteractEntityEvent(p, target, EquipmentSlot.HAND));
        return true;
    }

    /**
     * A cobweb wipes your speed every tick, so a power that launches you (Dash, Double Jump, Thunder Step, Drift, the
     * beam's kick, Bloodlinking...) would go nowhere inside one. Called right after the launch: the webs you're in are
     * torn down (not on protected land or in an event; abilities.cut-webs, abilities.web-blocks) and, with
     * {@code reapply}, the same speed is given again next tick, the first tick the client moves without the web.
     * True when a web went.
     */
    boolean throughWebs(Player p, boolean reapply) {
        if (!plugin.getConfig().getBoolean("abilities.cut-webs", true)) return false;
        if (plugin.inPantheonEvent(p) || plugin.isInSoulboundEvent(p)) return false;
        java.util.Set<Material> kinds = java.util.EnumSet.noneOf(Material.class);
        for (String n : plugin.getConfig().getStringList("abilities.web-blocks")) {
            Material m = Material.matchMaterial(n);
            if (m != null) kinds.add(m);
        }
        if (kinds.isEmpty()) return false;
        org.bukkit.util.BoundingBox box = p.getBoundingBox();
        boolean cut = false;
        for (int x = (int) Math.floor(box.getMinX()); x <= (int) Math.floor(box.getMaxX() - 1e-6); x++)
            for (int y = (int) Math.floor(box.getMinY()); y <= (int) Math.floor(box.getMaxY() - 1e-6); y++)
                for (int z = (int) Math.floor(box.getMinZ()); z <= (int) Math.floor(box.getMaxZ() - 1e-6); z++) {
                    Block b = p.getWorld().getBlockAt(x, y, z);
                    if (!kinds.contains(b.getType()) || plugin.land() != null && plugin.land().protectedSpot(b)) continue;
                    p.getWorld().spawnParticle(Particle.BLOCK, b.getLocation().add(0.5, 0.5, 0.5), 12, 0.3, 0.3, 0.3, 0, b.getBlockData());
                    b.setType(Material.AIR);
                    cut = true;
                }
        if (!cut) return false;
        p.getWorld().playSound(p.getLocation(), org.bukkit.Sound.BLOCK_WOOL_BREAK, 0.8f, 1.2f);
        if (reapply) {
            Vector v = p.getVelocity().clone();
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline() && !p.isDead()) p.setVelocity(v); }, 1L);
        }
        return true;
    }

    // ---------- combat tweaks ----------

    @EventHandler
    public void onHit(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        ItemStack gem = heldGem(p);
        if (gem == null) return;
        if (isGemDisabled(p)) return;
        GemType gtype = gems.getType(gem);
        if (gtype == GemType.WEALTH) return; // Unfortune and Durability Chip: WealthPower
        if (gtype == GemType.SPEED) return; // Blur is armed by a left-click and lands on your next hit (SpeedPower)
        if (gtype == GemType.PUFF) return; // Breezy Bash's hit: PuffPower (the combo float is gone, P3)
        if (gtype == GemType.ASTRA) return; // Unbounded, Phasing and the daggers' hits: AstraPower
        if (gtype == GemType.LIFE) return; // Heart Lock and Radiant Fist: LifePower
        if (gtype == GemType.FLUX) return; // Ground, Flow State's hits and Overdrive's points: FluxPower
        // Strength: Frailer and Chad Strength's hits are StrengthPower's; Bloodthorns stays off, as in Bliss (ST1)
    }

    /** Right-clicking an entity: Wealth's Amplification, Strength's and Speed's group powers, Overdrive, Astral Void. */
    @EventHandler
    public void onEntityInteract(PlayerInteractEntityEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (!(e.getRightClicked() instanceof LivingEntity)) return;
        Player p = e.getPlayer();
        ItemStack inHand = p.getInventory().getItemInMainHand();
        if (!gems.isGem(inHand)) return;
        if (gems.getType(inHand) == GemType.WEALTH) {
            if (gems.getTier(inHand) >= 2 && EnergyStage.allowsPowers(gems.getEnergy(inHand)) && !isGemDisabled(p) && plugin.wealth() != null)
                plugin.wealth().amplification(p, gems.getEnergy(inHand), e.getRightClicked()); // Chapter 3: right-click an entity
            return;
        }
        // Strength T2: the group Chad Strength (Chapter 3: right-click an entity); StrengthPower guards the double click
        if (gems.getType(inHand) == GemType.STRENGTH) {
            if (gems.getTier(inHand) < 2 || !EnergyStage.allowsPowers(gems.getEnergy(inHand)) || isGemDisabled(p) || plugin.strength() == null) return;
            plugin.strength().chad(p, gems.getEnergy(inHand), e.getRightClicked());
            return;
        }
        // Speed T2: the group Speedy Storm (Chapter 3: right-click an entity); onInteract may see the same click (SpeedPower guards it)
        if (gems.getType(inHand) == GemType.SPEED) {
            if (gems.getTier(inHand) < 2 || !EnergyStage.allowsPowers(gems.getEnergy(inHand)) || isGemDisabled(p) || plugin.speed() == null) return;
            plugin.speed().storm(p, gems.getEnergy(inHand), e.getRightClicked());
            return;
        }
        // Flux T2: Kinetic Overdrive (Chapter 3: right-click an entity), on its own cooldown (FluxPower)
        if (gems.getType(inHand) == GemType.FLUX) {
            if (gems.getTier(inHand) < 2 || !EnergyStage.allowsPowers(gems.getEnergy(inHand)) || isGemDisabled(p) || plugin.flux() == null) return;
            if (plugin.eventRefuses(p, "overdrive-speed")) return; // no cooldown spent
            plugin.flux().overdrive(p, (LivingEntity) e.getRightClicked(), gems.getEnergy(inHand));
            return;
        }
        // Life T2: Privilege Precinct (Chapter 3: right-click an entity), Life Circle's cooldown (LifePower guards the double click)
        if (gems.getType(inHand) == GemType.LIFE) {
            if (gems.getTier(inHand) >= 2 && EnergyStage.allowsPowers(gems.getEnergy(inHand)) && !isGemDisabled(p) && plugin.life() != null)
                plugin.life().rightClick(p, e.getRightClicked(), gems.getEnergy(inHand));
            return;
        }
        // Astra T2: Astral Void (Chapter 3: right-click an entity), Projection's cooldown (AstraPower guards the double click)
        if (gems.getType(inHand) == GemType.ASTRA && gems.getTier(inHand) >= 2
                && EnergyStage.allowsPowers(gems.getEnergy(inHand)) && !isGemDisabled(p) && plugin.astra() != null) {
            plugin.astra().rightClick(p, e.getRightClicked(), gems.getEnergy(inHand));
        }
    }

    /** Mythic gems (Heretic/Auratus) use a command block material; never let them be placed as blocks. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMythicPlace(BlockPlaceEvent e) {
        ItemStack inHand = e.getItemInHand();
        if (gems.isGem(inHand) && gems.isMythic(inHand)) {
            e.setBuild(false);
            e.setCancelled(true);
        }
    }

    /** Flux Tireless, Charged, Flow State, Conduction and Shocking Chance: FluxPower (Chapter 3's energy thresholds). */

    // ---------- Puff's flight trick: allowFlight only to catch the double-tap, never real flight ----------

    /** Marks allowFlight that Puff turned on (saved with the player, so a crash can't leave it on). */
    static final org.bukkit.NamespacedKey PUFF_FLIGHT = new org.bukkit.NamespacedKey("soulboundgems", "puff_flight");
    /** Set once a player has had the one-time clean-up of flight an older version of Puff left on. */
    private static final org.bukkit.NamespacedKey FLIGHT_CHECKED = new org.bukkit.NamespacedKey("soulboundgems", "puff_flight_checked");

    /** This player's allowFlight is Puff's (not /fly, creative or another plugin's). */
    static boolean puffGranted(Player p) {
        return p.getPersistentDataContainer().has(PUFF_FLIGHT, org.bukkit.persistence.PersistentDataType.BYTE);
    }

    private static boolean survivalLike(Player p) {
        return p.getGameMode() == org.bukkit.GameMode.SURVIVAL || p.getGameMode() == org.bukkit.GameMode.ADVENTURE;
    }

    /**
     * Every pass for every online player: Puff's allowFlight is turned on only on the ground while the double jump is
     * usable (PuffMath.flightWanted), off the moment it isn't (swapped out, cooldown, disabled, Broken, a blocking
     * event), and a player it was given to is never left flying. Creative and spectator players are never touched.
     */
    private void puffFlightTick(Player p, ItemStack gem) {
        clearOldFlight(p); // players already online at enable (a reload) get the one-time clean-up too
        boolean granted = puffGranted(p);
        if (!survivalLike(p)) { if (granted) p.getPersistentDataContainer().remove(PUFF_FLIGHT); return; }
        boolean puff = gem != null && gems.getType(gem) == GemType.PUFF;
        boolean wanted = PuffMath.flightWanted(true, puff, puff && EnergyStage.allowsPowers(gems.getEnergy(gem)), puff && isGemDisabled(p),
                puff && plugin.eventBlocks(p, "double-jump"), puff && cdRemain(p, "doublejump") <= 0);
        if (granted && !wanted) { puffFlightOff(p); return; }
        if (granted && p.isFlying()) p.setFlying(false); // the safety net: never real flight
        if (PuffMath.grantNow(wanted, p.isOnGround(), p.getAllowFlight())) {
            p.getPersistentDataContainer().set(PUFF_FLIGHT, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            p.setAllowFlight(true);
        }
    }

    /** Puff's allowFlight off (and any flight with it). Never touches flight Puff didn't give. */
    void puffFlightOff(Player p) {
        if (!puffGranted(p)) return;
        p.getPersistentDataContainer().remove(PUFF_FLIGHT);
        if (!survivalLike(p)) return;
        p.setFlying(false);
        p.setAllowFlight(false);
    }

    /**
     * Once per player (puff.clear-old-flight): an older Puff left allowFlight on, so a survival player could fly. It's
     * turned off unless they may fly anyway (soulbound.flight.keep, essentials.fly, op).
     */
    private void clearOldFlight(Player p) {
        var pdc = p.getPersistentDataContainer();
        if (pdc.has(FLIGHT_CHECKED, org.bukkit.persistence.PersistentDataType.BYTE)) return;
        pdc.set(FLIGHT_CHECKED, org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
        if (!plugin.getConfig().getBoolean("puff.clear-old-flight", true) || !survivalLike(p) || !p.getAllowFlight() || puffGranted(p)) return;
        if (p.isOp() || p.hasPermission("soulbound.flight.keep") || p.hasPermission("essentials.fly")) return;
        p.setFlying(false);
        p.setAllowFlight(false);
        plugin.getLogger().info("Turned off flight an older Puff gem left on for " + p.getName() + ".");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPuffFlightJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        puffFlightOff(p); // a crash with it on: off (the tick gives it back on the ground if they still hold Puff)
        clearOldFlight(p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPuffFlightDeath(org.bukkit.event.entity.PlayerDeathEvent e) { puffFlightOff(e.getEntity()); }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPuffFlightWorld(org.bukkit.event.player.PlayerChangedWorldEvent e) { puffFlightOff(e.getPlayer()); }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onPuffFlightQuit(PlayerQuitEvent e) { puffFlightOff(e.getPlayer()); }

    /** A game mode change sets flight itself (creative on, survival off): Puff just forgets its part. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPuffFlightMode(org.bukkit.event.player.PlayerGameModeChangeEvent e) {
        e.getPlayer().getPersistentDataContainer().remove(PUFF_FLIGHT);
    }

    /**
     * Double-tap space Double Jump for Puff holders (consumes the ability cooldown). Puff's allowFlight only ever
     * catches the double-tap: the flight is always cancelled and allowFlight goes off until they land again. Flight
     * from /fly, creative or another plugin is never touched here.
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onToggleFlight(org.bukkit.event.player.PlayerToggleFlightEvent e) {
        Player p = e.getPlayer();
        if (!survivalLike(p) || !puffGranted(p)) return;
        e.setCancelled(true);
        puffFlightOff(p);
        ItemStack gem = findGem(p);
        if (gem == null || gems.getType(gem) != GemType.PUFF || !EnergyStage.allowsPowers(gems.getEnergy(gem)) || isGemDisabled(p)) return;
        if (cdRemain(p, "doublejump") > 0 || plugin.eventRefuses(p, "double-jump") || plugin.puff() == null) return;
        plugin.puff().doubleJump(p, gems.getEnergy(gem)); // Chapter 3: its cooldown starts when you land
    }

    /** Crop Tramp-Less: Puff holders never trample farmland. */
    @EventHandler(priority = org.bukkit.event.EventPriority.LOWEST)
    public void onTrample(PlayerInteractEvent e) {
        if (e.getAction() != Action.PHYSICAL) return;
        if (e.getClickedBlock() == null || e.getClickedBlock().getType() != Material.FARMLAND) return;
        ItemStack gem = findGem(e.getPlayer());
        if (gem != null && gems.getType(gem) == GemType.PUFF && EnergyStage.allowsPassives(gems.getEnergy(gem))) {
            e.setCancelled(true);
        }
    }

    /** Sculk Silence: Puff holders don't set off sculk sensors. */
    @EventHandler
    public void onSculkHear(org.bukkit.event.block.BlockReceiveGameEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        ItemStack gem = findGem(p);
        if (gem != null && gems.getType(gem) == GemType.PUFF && EnergyStage.allowsPassives(gems.getEnergy(gem))) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL) return;
        if (!(e.getEntity() instanceof Player p)) return;
        if (isProjecting(p)) { e.setCancelled(true); return; }
        if (!plugin.getConfig().getBoolean("passives.puff-no-fall", true)) return;
        ItemStack gem = findGem(p);
        if (gem != null && gems.getType(gem) == GemType.PUFF && EnergyStage.allowsPassives(gems.getEnergy(gem))) {
            e.setCancelled(true);
        }
    }

    // ---------- energy kill/death ----------

    /** A standard gem: energy rules apply (never a mythic or the Gold Gem). */
    private boolean standardGem(ItemStack it) { return gems.isGem(it) && !gems.isMythic(it) && !gems.isGold(it); }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        Player killer = victim.getKiller();
        // Inside a running Pantheon event: no Soulbound death effects at all (no energy lost or gained, the held
        // mythic stays put). The gems are still protected the usual way below.
        boolean inEvent = plugin.inPantheonEvent(victim);
        deathInEvent.put(victim.getUniqueId(), inEvent);

        ItemStack heldMythic = null;
        ItemStack mainHeld = victim.getInventory().getItemInMainHand();
        ItemStack offHeld = victim.getInventory().getItemInOffHand();
        if (gems.isMythic(mainHeld)) heldMythic = mainHeld.clone();
        else if (gems.isMythic(offHeld)) heldMythic = offHeld.clone();
        if (!inEvent && heldMythic != null && plugin.getConfig().getBoolean("mythics.drop-on-death", true)) {
            boolean inDrops = false;
            for (ItemStack d : e.getDrops()) {
                if (gems.isMythic(d) && gems.getType(d) == gems.getType(heldMythic)) { inDrops = true; break; }
            }
            if (!inDrops) e.getDrops().add(heldMythic);
            mythicTakenAtDeath.put(victim.getUniqueId(), heldMythic);
            mythicTakenFromOffhand.put(victim.getUniqueId(), !gems.isMythic(mainHeld));
            if (gems.isMythic(mainHeld)) victim.getInventory().setItemInMainHand(new ItemStack(Material.AIR));
            if (gems.isMythic(offHeld)) victim.getInventory().setItemInOffHand(new ItemStack(Material.AIR));
        }

        // keep standard gems (soulbound): every one of them, not only the first
        if (plugin.getConfig().getBoolean("protection.keep-on-death", true)) {
            List<ItemStack> toKeep = new ArrayList<>();
            for (ItemStack d : new ArrayList<>(e.getDrops())) {
                if (gems.isGem(d) && !gems.isMythic(d)) {
                    toKeep.add(d.clone());
                    e.getDrops().remove(d);
                }
            }
            if (!toKeep.isEmpty()) {
                pendingRespawnGem.put(victim.getUniqueId(), toKeep);
                saveRespawnGems();
            }
        }
        // The energy loss is in onDeathKeptInventory (MONITOR), once keepInventory is final.

        if (!inEvent && killer != null && !killer.getUniqueId().equals(victim.getUniqueId()) && !plugin.inPantheonEvent(killer)) {
            ItemStack kGem = findGem(killer);
            if (kGem != null && !gems.isMythic(kGem) && !gems.isGold(kGem) && !plugin.mythics().hasMythic(killer)) { // the Gold Gem: no energy gain
                int en = gems.getEnergy(kGem);
                if (en >= plugin.getConfig().getInt("energy.max", 10)
                        && plugin.getConfig().getBoolean("energy.drop-bottle-at-max", true)) {
                    e.getDrops().add(gems.createEnergyBottle());
                    killer.sendMessage(ChatColor.YELLOW + "Max energy: your victim dropped an Energy Bottle.");
                } else {
                    gems.setEnergy(kGem, en + plugin.getConfig().getInt("energy.kill-gain", 1));
                    killer.sendMessage(ChatColor.YELLOW + "+1 energy (" + EnergyStage.name(gems.getEnergy(kGem)) + ")");
                }
            }
        }
    }

    /**
     * Once keepInventory is final (MONITOR):
     * <ul>
     *   <li>something after us turned it on (a Pantheon event, another plugin): the gems never left the inventory, so no
     *   copy may come back on respawn (that was a second gem), and a held mythic taken out of the hand goes back unless
     *   it's still in the drops;</li>
     *   <li>outside Pantheon events, every standard gem the player carried loses energy.death-loss, wherever it was.</li>
     * </ul>
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeathKeptInventory(PlayerDeathEvent e) {
        UUID id = e.getEntity().getUniqueId();
        ItemStack mythic = mythicTakenAtDeath.remove(id);
        Boolean fromOffhand = mythicTakenFromOffhand.remove(id);
        boolean inEvent = Boolean.TRUE.equals(deathInEvent.remove(id));
        if (e.getKeepInventory() && pendingRespawnGem.remove(id) != null) saveRespawnGems();
        if (!inEvent) deathEnergyLoss(e);
        if (!e.getKeepInventory() || mythic == null) return;
        for (ItemStack d : e.getDrops()) if (gems.isMythic(d) && gems.getType(d) == gems.getType(mythic)) return; // it drops: nothing lost
        org.bukkit.inventory.PlayerInventory inv = e.getEntity().getInventory();
        if (Boolean.TRUE.equals(fromOffhand) && inv.getItemInOffHand().getType().isAir()) inv.setItemInOffHand(mythic);
        else if (!Boolean.TRUE.equals(fromOffhand) && inv.getItemInMainHand().getType().isAir()) inv.setItemInMainHand(mythic);
        else inv.addItem(mythic).values().forEach(left -> e.getEntity().getWorld().dropItemNaturally(e.getEntity().getLocation(), left));
    }

    /**
     * Dying costs every standard gem the player carried energy.death-loss, wherever it was (main hand, off hand, hotbar,
     * inventory, armour slots): the copies that come back on respawn, or the inventory itself under keepInventory, or
     * the drops when protection.keep-on-death is off. Not holding the gem is never a way out. The player is told.
     */
    private void deathEnergyLoss(PlayerDeathEvent e) {
        Player victim = e.getEntity();
        int loss = plugin.getConfig().getInt("energy.death-loss", 1);
        if (loss <= 0) return;
        List<ItemStack> kept = pendingRespawnGem.get(victim.getUniqueId());
        List<ItemStack> losing = new ArrayList<>();
        if (kept != null) for (ItemStack g : kept) if (standardGem(g)) losing.add(g);
        if (e.getKeepInventory()) { for (ItemStack it : victim.getInventory().getContents()) if (standardGem(it)) losing.add(it); }
        else for (ItemStack d : e.getDrops()) if (standardGem(d)) losing.add(d);
        boolean changed = false;
        for (ItemStack g : losing) {
            int before = gems.getEnergy(g);
            gems.setEnergy(g, before - loss);
            int after = gems.getEnergy(g);
            if (after == before) continue; // already Broken
            changed = true;
            GemType t = gems.getType(g);
            victim.sendMessage(ChatColor.RED + "-" + (before - after) + " energy (" + EnergyStage.name(after) + ")"
                    + (losing.size() > 1 && t != null ? ChatColor.GRAY + " (" + t.shown() + ")" : ""));
        }
        if (changed && kept != null) saveRespawnGems();
    }

    /** Every gem kept through a death goes back in the inventory (anything that doesn't fit drops at their feet). */
    private void giveKept(Player p, List<ItemStack> kept) {
        for (ItemStack g : kept) for (ItemStack left : p.getInventory().addItem(g).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
    }

    /** Logged out on the death screen, or in those few ticks after respawning: the saved gems come on their next join. */
    @EventHandler
    public void onSavedGemJoin(org.bukkit.event.player.PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!pendingRespawnGem.containsKey(p.getUniqueId())) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || p.isDead()) return; // still dead: the respawn gives them
            List<ItemStack> kept = pendingRespawnGem.remove(p.getUniqueId());
            if (kept == null) return;
            saveRespawnGems();
            giveKept(p, kept);
        }, 10L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        if (!pendingRespawnGem.containsKey(p.getUniqueId())) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return; // still saved: they get them when they're back
            List<ItemStack> kept = pendingRespawnGem.remove(p.getUniqueId());
            if (kept == null) return;
            saveRespawnGems(); // only now that they're back with them
            giveKept(p, kept);
        }, 5L);
    }

    // ---------- protection ----------

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (fluxCharge(e)) return; // Flux's Q: the Energy Beam's charge, not a drop
        ItemStack dropped = e.getItemDrop().getItemStack();
        if (!plugin.getConfig().getBoolean("protection.prevent-drop", true)) return;
        if (!gems.isGem(dropped)) return;
        if (LooseMythics.droppable(gems, dropped)) return; // Auratus and Heretic can be dropped and handed over now
        if (plugin.finale() != null && plugin.finale().claimsDrop(e.getPlayer(), dropped)) return; // a pedestal drop: the finale's alone
        e.setCancelled(true);
        e.getPlayer().sendMessage(ChatColor.RED + "Gems are soulbound and cannot be dropped.");
    }

    /** Flux T2: Q starts (or pauses) charging the Energy Beam from the watt bank; the gem never leaves your hand. */
    private boolean fluxCharge(PlayerDropItemEvent e) {
        ItemStack dropped = e.getItemDrop().getItemStack();
        if (!gems.isGem(dropped) || gems.getType(dropped) != GemType.FLUX || gems.getTier(dropped) < 2 || plugin.flux() == null
                || !EnergyStage.allowsPowers(gems.getEnergy(dropped)) || isGemDisabled(e.getPlayer())) return false;
        e.setCancelled(true);
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> { if (p.isOnline()) plugin.flux().toggle(p); }); // once it's back in hand
        return true;
    }

    /** Container inventories a gem may not go into. */
    static boolean storage(InventoryType t) {
        return switch (t) {
            case CHEST, ENDER_CHEST, BARREL, SHULKER_BOX, HOPPER, DISPENSER, DROPPER, CRAFTER, FURNACE, BLAST_FURNACE, SMOKER -> true;
            default -> false;
        };
    }

    /** A soulbound gem: every gem except Auratus and Heretic (the Prophet's, which may be handed over). */
    private boolean bound(ItemStack it) { return gems.isGem(it) && !LooseMythics.droppable(gems, it); }

    /**
     * Gems stay out of containers however they're moved: a click in the container, a shift-click from your own
     * inventory, a number key or the offhand key into a container slot, or a drag. They never go into a bundle either
     * (a bundle could then be stored or dropped).
     */
    @EventHandler(priority = EventPriority.LOW)
    public void onChestStore(InventoryClickEvent e) {
        if (!plugin.getConfig().getBoolean("protection.prevent-chest-store", true)) return;
        if (e.getClickedInventory() == null || !(e.getWhoClicked() instanceof Player p)) return;
        if (pluginMenu(e.getView().getTopInventory())) return; // our own menus show gem icons and cancel every click themselves
        boolean bundle = isBundle(e.getCursor()) && bound(e.getCurrentItem()) || isBundle(e.getCurrentItem()) && bound(e.getCursor());
        InventoryType top = e.getView().getTopInventory().getType();
        // Containers keep out soulbound gems (Auratus and Heretic are the Prophet's: they go in and he pulls them back
        // out); workstations keep out every gem, mythics too, since crafting, trims, trades or payment would use it up.
        java.util.function.Predicate<ItemStack> kept = storage(top) ? this::bound : workstation(top) ? gems::isGem : it -> false;
        boolean clickedTop = e.getClickedInventory().equals(e.getView().getTopInventory());
        boolean into = false;
        if (clickedTop) {
            into = kept.test(e.getCurrentItem()) || kept.test(e.getCursor())
                    || e.getHotbarButton() >= 0 && kept.test(p.getInventory().getItem(e.getHotbarButton()))
                    || e.getClick() == org.bukkit.event.inventory.ClickType.SWAP_OFFHAND && kept.test(p.getInventory().getItemInOffHand());
        } else if (e.isShiftClick() && top != InventoryType.CRAFTING) {
            into = kept.test(e.getCurrentItem()); // shift-click from your inventory into the open one
        }
        if (into || bundle) {
            e.setCancelled(true);
            p.sendMessage(ChatColor.RED + (bundle ? "Gems cannot go into bundles." : storage(top) ? "Gems cannot be stored in containers." : "Gems cannot be used here."));
        }
    }

    /** A menu of this plugin's (not the bounty offering, which takes real items): it handles its own clicks. */
    static boolean pluginMenu(Inventory top) {
        org.bukkit.inventory.InventoryHolder h = top.getHolder(false);
        if (h == null) return false; // Pockets, and plain inventories: still guarded
        String n = h.getClass().getName();
        return n.startsWith("dev.soulbound.") && !n.startsWith("dev.soulbound.BountyHunt$Offer"); // the offering takes real items
    }

        private static boolean isBundle(ItemStack it) {
        return it != null && it.getItemMeta() instanceof org.bukkit.inventory.meta.BundleMeta;
    }

    /** Inventories that would use an item up: crafting grids, smithing (trims), looms (dye), trades, beacons and the rest. */
    static boolean workstation(InventoryType t) {
        return switch (t) {
            case WORKBENCH, CRAFTING, SMITHING, LOOM, MERCHANT, BEACON, CARTOGRAPHY, STONECUTTER, GRINDSTONE, ENCHANTING, BREWING -> true;
            default -> false;
        };
    }

    /** A gem in a crafting grid (or a crafter) never makes anything: no gem is ever crafted away. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onGemCraft(org.bukkit.event.inventory.PrepareItemCraftEvent e) {
        for (ItemStack it : e.getInventory().getMatrix()) {
            if (gems.isGem(it)) { e.getInventory().setResult(null); return; }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onGemSmith(org.bukkit.event.inventory.PrepareSmithingEvent e) {
        for (ItemStack it : e.getInventory().getContents()) {
            if (gems.isGem(it) && it != e.getResult()) { e.setResult(null); return; }
        }
    }

    /** An anvil never uses a gem as its repair material (Auratus is a gold ingot). Renaming a gem is GemNameListener's. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onGemAnvilMaterial(org.bukkit.event.inventory.PrepareAnvilEvent e) {
        if (gems.isGem(e.getInventory().getItem(1))) e.setResult(null);
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onChestDrag(org.bukkit.event.inventory.InventoryDragEvent e) {
        if (!plugin.getConfig().getBoolean("protection.prevent-chest-store", true)) return;
        InventoryType topType = e.getView().getTopInventory().getType();
        if (!(storage(topType) && bound(e.getOldCursor()) || workstation(topType) && gems.isGem(e.getOldCursor()))) return;
        int topSize = e.getView().getTopInventory().getSize();
        for (int raw : e.getRawSlots()) {
            if (raw < topSize) {
                e.setCancelled(true);
                return;
            }
        }
    }

    /** No gem goes into an item frame, an allay's hand or an armour stand, which anyone could then take it from. */
    @EventHandler(priority = EventPriority.LOW)
    public void onGemToEntity(PlayerInteractEntityEvent e) {
        Entity en = e.getRightClicked();
        ItemStack hand = e.getHand() == EquipmentSlot.OFF_HAND ? e.getPlayer().getInventory().getItemInOffHand() : e.getPlayer().getInventory().getItemInMainHand();
        if (!gems.isGem(hand)) return;
        // A sheep, a pet's collar or a piglin would use the gem up (a mythic's dye or gold), droppable mythics included
        if (ClickMath.entityTakes(en.getType(), hand.getType())) { e.setCancelled(true); return; }
        if (!plugin.getConfig().getBoolean("protection.prevent-chest-store", true)) return;
        if (!(en instanceof org.bukkit.entity.ItemFrame || en instanceof org.bukkit.entity.Allay)) return;
        if (bound(hand)) e.setCancelled(true); // an ability on that click (Astra, Wealth) still runs: onEntityInteract doesn't skip cancelled clicks
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onGemToStand(org.bukkit.event.player.PlayerArmorStandManipulateEvent e) {
        if (plugin.getConfig().getBoolean("protection.prevent-chest-store", true) && bound(e.getPlayerItem())) e.setCancelled(true);
    }

    /** Blocks that take the item from your hand without a menu: a decorated pot, and the shelves (1.21.9). */
    static boolean handInBlock(Material m) { return m == Material.DECORATED_POT || m.name().endsWith("_SHELF"); }

    /** A decorated pot (or a shelf) takes the item from your hand without a menu. */
    @EventHandler(priority = EventPriority.LOW)
    public void onGemToPot(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        if (gems.isGem(e.getItem()) && ClickMath.signTakes(e.getClickedBlock().getType(), e.getItem().getType())) { // a mythic's dye on a sign
            e.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
            return;
        }
        if (!handInBlock(e.getClickedBlock().getType())) return;
        if (plugin.getConfig().getBoolean("protection.prevent-chest-store", true) && bound(e.getItem())) e.setCancelled(true);
    }
}
