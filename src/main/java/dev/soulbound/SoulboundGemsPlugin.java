package dev.soulbound;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.plugin.java.JavaPlugin;

/** Main class: original Bliss-inspired implementation. */
public class SoulboundGemsPlugin extends JavaPlugin {
    private GemManager gemManager;
    private GemListener listener;
    private MythicListener mythics;
    private RelayGem relay;
    private ProgressionManager progression;
    private MenuGUI menu;
    private Pedestal pedestal;
    private ConfigGUI configGui;
    private BuildManager builds;
    private ShadowStalkerListener stalker;
    private PrismaticEdge edge;
    private Turmoil turmoil;
    private Finale finale;
    private RevenantMace revenant;
    private CaptureManager captures;
    private CameraOverlay overlay;
    private AuratusGem auratus;

    public GemManager gems() { return gemManager; }
    public GemListener listener() { return listener; }
    public MythicListener mythics() { return mythics; }
    public RelayGem relay() { return relay; }
    public ProgressionManager progression() { return progression; }
    public MenuGUI menu() { return menu; }
    public Pedestal pedestal() { return pedestal; }
    public ConfigGUI configGui() { return configGui; }
    public BuildManager builds() { return builds; }
    public ShadowStalkerListener stalker() { return stalker; }
    public PrismaticEdge prismaticEdge() { return edge; }
    public Turmoil turmoil() { return turmoil; }
    public Finale finale() { return finale; }
    public RevenantMace revenant() { return revenant; }
    public AuratusGem auratus() { return auratus; }
    public CaptureManager captures() { return captures; }
    CameraOverlay overlay() { return overlay; }
    private LooseMythics loose;
    private Prophet prophet;
    private AstralSpectate astral;
    AstralSpectate astral() { return astral; }
    private LandWorks land;
    private StarterGem starter;
    StarterGem starter() { return starter; }
    LandWorks land() { return land; }
    private CrispLand crisp;
    CrispLand crisp() { return crisp; }
    private VortexDrain vortex;
    VortexDrain vortex() { return vortex; }
    private LifePower life;
    LifePower life() { return life; }
    private CombatRules combatRules;
    private ItemProvenanceListener provenance;
    ItemProvenanceListener provenance() { return provenance; }
    private BountyHunt bounty;
    BountyHunt bounty() { return bounty; }
    private Amplification amplification;
    Amplification amplification() { return amplification; }
    private FluxPower flux;
    FluxPower flux() { return flux; }
    private GemChat chat;
    GemChat chat() { return chat; }
    private SpeedPower speed;
    SpeedPower speed() { return speed; }
    private StrengthPower strength;
    StrengthPower strength() { return strength; }
    private FirePower fire;
    FirePower fire() { return fire; }
    private WealthPower wealth;
    WealthPower wealth() { return wealth; }
    private PuffPower puff;
    PuffPower puff() { return puff; }
    private AstraPower astra;
    AstraPower astra() { return astra; }
    private GoldGem gold;
    GoldGem gold() { return gold; }
    private MaceRules maceRules;
    private PantheonLink pantheon;
    PantheonLink pantheon() { return pantheon; }
    private EventBlock eventBlock;
    EventBlock eventBlock() { return eventBlock; }
    private HaloHunt halo;
    HaloHunt halo() { return halo; }
    private SupplyDrops supply;
    SupplyDrops supply() { return supply; }
    private HereticGames games;
    HereticGames games() { return games; }

    /** In a Pantheon event where this power is blocked: says so (at most every 2 s) and returns true. */
    boolean eventRefuses(Player p, String power) { return eventBlock != null && eventBlock.refuse(p, power); }

    /** The same without a message (passives, and players a power would move). */
    boolean eventBlocks(Player p, String power) { return eventBlock != null && eventBlock.blockedFor(p, power); }

    /**
     * In any running Pantheon event, or playing in the Heretic's Games: the same rules either way (no Soulbound death
     * effects, never pulled in or out by a power).
     */
    boolean inPantheonEvent(Player p) { return pantheon != null && pantheon.inEvent(p) || games != null && games.playing(p); }
    private final ActionBarHold actionBarHold = new ActionBarHold();

    // ------------------------------------------------------------------ public API (Pantheon reads it by reflection)

    /** The gem, mythic, Revenant and Gold Gem HUDs leave this player's action bar alone for {@code ms} (a one-off message). */
    public void holdActionBar(Player p, long ms) {
        if (p != null) actionBarHold.hold(p.getUniqueId(), ms, System.currentTimeMillis());
    }

    /**
     * In a Soulbound event: the Finale battle (inside its area), the Revenant boss fight, or the Heretic's Games.
     * Capture points don't count.
     */
    public boolean isInSoulboundEvent(Player p) {
        if (p == null) return false;
        return finale != null && finale.inBattle(p) || revenant != null && revenant.inBossFight(p) || games != null && games.playing(p);
    }

    /** Our HUDs skip a draw: a one-off message holds the bar, or the player's Pantheon event draws its own HUD. */
    boolean hudHeld(Player p) {
        if (actionBarHold.held(p.getUniqueId(), System.currentTimeMillis())) return true;
        return pantheon != null && pantheon.eventHud(p);
    }

    void forgetHold(java.util.UUID id) { actionBarHold.forget(id); }

    /** How a message names this player: a scramble while they're invisible (rules.invisibility), else their name. */
    String shownName(Player p) { return combatRules == null ? p.getName() : combatRules.shownName(p); }

    /** The same, as a component (obfuscated while invisible). */
    net.kyori.adventure.text.Component shownNameComponent(Player p) {
        return combatRules == null ? net.kyori.adventure.text.Component.text(p.getName()) : combatRules.shown(p);
    }

    /** Invisible with the invisibility rule on: messages scramble their name. */
    boolean nameHidden(Player p) { return combatRules != null && combatRules.invisible(p); }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        getConfig().options().copyDefaults(true);
        for (String bad : GemSounds.unknown(this)) getLogger().warning("config.yml: unknown sound " + bad + " (it will be silent)");
        migrateBalance();
        saveConfig();
        GemNames.use(GemNames.load(new java.io.File(getDataFolder(), "names.yml"))); // before any gem item is made
        pantheon = new PantheonLink(this); // soft link: events, arenas and the season leader (nothing if Pantheon isn't there)
        eventBlock = new EventBlock(this); // powers blocked in Pantheon events (event-blocked-powers)
        gemManager = new GemManager(this);
        overlay = new CameraOverlay(this);
        mythics = new MythicListener(this);
        auratus = new AuratusGem(this);
        listener = new GemListener(this);
        relay = new RelayGem(this);
        progression = new ProgressionManager(this);
        menu = new MenuGUI(this);
        pedestal = new Pedestal(this);
        configGui = new ConfigGUI(this);
        builds = new BuildManager(this);
        edge = new PrismaticEdge(this);
        stalker = new ShadowStalkerListener(this);
        turmoil = new Turmoil(this);
        finale = new Finale(this);
        finale.recoverAfterCrash();
        revenant = new RevenantMace(this);
        captures = new CaptureManager(this);

        Bukkit.getPluginManager().registerEvents(listener, this);
        Bukkit.getPluginManager().registerEvents(listener.abilityHold(), this); // off-hand abilities fire on a held right-click
        Bukkit.getPluginManager().registerEvents(new SwingClick(), this); // a swing Paper gives no left-click (a mob past reach)
        Bukkit.getPluginManager().registerEvents(mythics, this);
        Bukkit.getPluginManager().registerEvents(auratus, this);
        Bukkit.getPluginManager().registerEvents(relay, this);
        Bukkit.getPluginManager().registerEvents(progression, this);
        Bukkit.getPluginManager().registerEvents(menu, this);
        Bukkit.getPluginManager().registerEvents(pedestal, this);
        pedestal.start(); // an old-style Pedestal is rebuilt once; otherwise its saved state (open with its beam, or closed)
        Bukkit.getPluginManager().registerEvents(configGui, this);
        provenance = new ItemProvenanceListener(this);
        Bukkit.getPluginManager().registerEvents(provenance, this);
        bounty = new BountyHunt(this); // Strength's Bounty Hunter: the board, offerings and hunts
        Bukkit.getPluginManager().registerEvents(bounty, this);
        bounty.start();
        amplification = new Amplification(this); // Wealth's Amplification: the buff and getting every item back to normal
        Bukkit.getPluginManager().registerEvents(amplification, this);
        amplification.start();
        starter = new StarterGem(this); // a starter gem on a player's first join (starter-gem: in config.yml)
        Bukkit.getPluginManager().registerEvents(starter, this);
        starter.start();
        gold = new GoldGem(this); // the Gold Gem: sockets, marks, repurposing, the ritual, Snap and Golden Drill
        Bukkit.getPluginManager().registerEvents(gold, this);
        GoldCommand goldCommand = new GoldCommand(this);
        if (getCommand("goldgem") != null) {
            getCommand("goldgem").setExecutor(goldCommand);
            getCommand("goldgem").setTabCompleter(goldCommand);
        }
        if (getConfig().getBoolean("events.halo.enabled", true)) { // the Lost Halo: how the Auratus enters a season
            halo = new HaloHunt(this);
            Bukkit.getPluginManager().registerEvents(halo, this);
            halo.start(); // a restart: the hunt goes on, the reliquaries come back
        }
        supply = new SupplyDrops(this); // supply drops: crates of gear parachuting in (supply-drops, supplydrops.yml)
        Bukkit.getPluginManager().registerEvents(supply, this);
        supply.start();
        HaloCommand haloCommand = new HaloCommand(this);
        if (getCommand("halo") != null) {
            getCommand("halo").setExecutor(haloCommand);
            getCommand("halo").setTabCompleter(haloCommand);
        }
        chat = new GemChat(this); // Chapter 3's chat lines and per-power death messages for the standard gems
        Bukkit.getPluginManager().registerEvents(chat, this);
        flux = new FluxPower(this); // Flux as in Chapter 3: the watt bank, charge, beam, Ground, Overdrive, its passives
        Bukkit.getPluginManager().registerEvents(flux, this);
        flux.start();
        speed = new SpeedPower(this); // Speed as in Chapter 3: Thunder Step, the armed Blur, both Speedy Storms
        Bukkit.getPluginManager().registerEvents(speed, this);
        speed.start();
        strength = new StrengthPower(this); // Strength as in Chapter 3: Frailer, Nullify, both Chad Strengths
        Bukkit.getPluginManager().registerEvents(strength, this);
        strength.start();
        fire = new FirePower(this); // Fire as in Chapter 3: Fireball, Meteor Shower, Cozy Campfire, Crisp, Autosmelt
        Bukkit.getPluginManager().registerEvents(fire, this);
        fire.start();
        wealth = new WealthPower(this); // Wealth as in Chapter 3: Unfortune, Item Lock, Rich Rush, Amplification, the off-hand passives
        Bukkit.getPluginManager().registerEvents(wealth, this);
        wealth.start();
        puff = new PuffPower(this); // Puff as in Chapter 3: Breezy Bash, Dash, Double Jump, the bow enchants
        Bukkit.getPluginManager().registerEvents(puff, this);
        astra = new AstraPower(this); // Astra as in Chapter 3: Daggers, Unbounded, Projection's Spook, Void, Drift, the souls
        Bukkit.getPluginManager().registerEvents(astra, this);
        astra.start();
        Bukkit.getPluginManager().registerEvents(edge, this);
        Bukkit.getPluginManager().registerEvents(edge.slash, this);
        Bukkit.getPluginManager().registerEvents(edge.drill, this);
        try { // the air dash reads movement keys (PlayerInputEvent, Paper 1.21.3+)
            Class.forName("org.bukkit.event.player.PlayerInputEvent");
            Bukkit.getPluginManager().registerEvents(edge.moves, this);
        } catch (ClassNotFoundException ex) {
            getLogger().warning("This server has no PlayerInputEvent: the Prismatic Edge's air dash and parry are off.");
        }
        Bukkit.getPluginManager().registerEvents(stalker, this);
        Bukkit.getPluginManager().registerEvents(turmoil, this);
        Bukkit.getPluginManager().registerEvents(finale, this);
        Bukkit.getPluginManager().registerEvents(revenant, this);
        Bukkit.getPluginManager().registerEvents(captures, this);
        Bukkit.getPluginManager().registerEvents(overlay, this);
        loose = new LooseMythics(this);
        Bukkit.getPluginManager().registerEvents(loose, this);
        loose.start();
        prophet = new Prophet(this);
        Bukkit.getPluginManager().registerEvents(prophet, this);
        astral = new AstralSpectate(this);
        Bukkit.getPluginManager().registerEvents(astral, this);
        astral.start();
        land = new LandWorks(this); // shared by Crisp and Vitality Vortex
        Bukkit.getPluginManager().registerEvents(land, this);
        land.start(); // land a restart left changed goes back now
        if (getConfig().getBoolean("events.heretic-games.enabled", true)) { // the Heretic's Games: how the Heretic enters a season
            games = new HereticGames(this); // after the land: a crash's rising lava is already back
            Bukkit.getPluginManager().registerEvents(games, this);
            Bukkit.getPluginManager().registerEvents(games.kits, this);
            games.start(); // a tournament a restart cut off is cancelled cleanly
        }
        GamesCommand gamesCommand = new GamesCommand(this);
        if (getCommand("hgames") != null) {
            getCommand("hgames").setExecutor(gamesCommand);
            getCommand("hgames").setTabCompleter(gamesCommand);
        }
        crisp = new CrispLand(this, land);
        vortex = new VortexDrain(this, land);
        life = new LifePower(this); // Life as in Chapter 3: Heart Drainer, Heart Lock, Life Circle, Privilege Precinct, the passives
        Bukkit.getPluginManager().registerEvents(life, this);
        life.start(); // a reload: nobody keeps max health from before
        RuleCore rules = new RuleCore(this); // the combat rules module (rules: in config.yml)
        combatRules = new CombatRules(this, rules);
        Bukkit.getPluginManager().registerEvents(combatRules, this);
        combatRules.start();
        Bukkit.getPluginManager().registerEvents(new ItemRules(this, rules), this);
        maceRules = new MaceRules(this, rules, combatRules);
        Bukkit.getPluginManager().registerEvents(maceRules, this);
        RulesCommand rulesCommand = new RulesCommand(this, rules, maceRules);
        if (getCommand("rules") != null) {
            getCommand("rules").setExecutor(rulesCommand);
            getCommand("rules").setTabCompleter(rulesCommand);
        }

        NamesCommand namesCommand = new NamesCommand(this);
        Bukkit.getPluginManager().registerEvents(new GemNameListener(this, namesCommand), this);
        for (String c : new String[] {"gems", "gem"}) {
            if (getCommand(c) == null) continue;
            getCommand(c).setExecutor(namesCommand);
            getCommand(c).setTabCompleter(namesCommand);
        }

        BlissCommand cmd = new BlissCommand(this);
        if (getCommand("bliss") != null) {
            getCommand("bliss").setExecutor(cmd);
            getCommand("bliss").setTabCompleter(cmd);
        }
        if (getCommand("progression") != null) {
            getCommand("progression").setExecutor(cmd);
            getCommand("progression").setTabCompleter(cmd);
        }
        if (getCommand("givegem") != null) {
            getCommand("givegem").setExecutor(cmd);
            getCommand("givegem").setTabCompleter(cmd);
        }

        BlissOpCommand opCmd = new BlissOpCommand(this, edge);
        if (getCommand("blissop") != null) {
            getCommand("blissop").setExecutor(opCmd);
            getCommand("blissop").setTabCompleter(opCmd);
        }
        if (getCommand("mythicconfig") != null) { // the live tuner (also reachable from /bliss config)
            getCommand("mythicconfig").setExecutor((s, c, l, a) -> {
                if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
                String which = a.length > 0 ? a[0].toLowerCase(java.util.Locale.ROOT) : "heretic";
                mythics.openMythicConfig(p, which.startsWith("a") ? "mythics.auratus." : "mythics.heretic.");
                return true;
            });
            getCommand("mythicconfig").setTabCompleter((s, c, l, a) -> a.length == 1
                    ? java.util.stream.Stream.of("heretic", "auratus").filter(o -> o.startsWith(a[0].toLowerCase(java.util.Locale.ROOT))).toList()
                    : java.util.List.of());
        }
        TurmoilCommand turmoilCommand = new TurmoilCommand(this);
        if (getCommand("turmoil") != null) {
            getCommand("turmoil").setExecutor(turmoilCommand);
            getCommand("turmoil").setTabCompleter(turmoilCommand);
        }
        if (getCommand("revenant") != null) {
            getCommand("revenant").setExecutor(revenant);
            getCommand("revenant").setTabCompleter(revenant);
        }
        if (getCommand("stalker") != null) {
            getCommand("stalker").setExecutor(stalker);
        }
        CaptureCommand captureCommand = new CaptureCommand(this);
        if (getCommand("capture") != null) {
            getCommand("capture").setExecutor(captureCommand);
            getCommand("capture").setTabCompleter(captureCommand);
        }
        captures.enable(); // loads capture-points.yml; a capture left running by a restart is stopped and reported

        int tickSec = getConfig().getInt("passives.tick-seconds", 2);
        int actionTicks = getConfig().getInt("actionbar.update-ticks", 10);
        int period = Math.min(tickSec * 20, actionTicks);
        if (period <= 0) period = 20;
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            listener.tick();
            mythics.tick();
            progression.tick();
            pedestal.tick();
        }, 20L, period);

        Bukkit.getScheduler().runTaskTimer(this, () -> relay.tick(), 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, () -> revenant.tick(), 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(this, () -> auratus.tick(), 1L, 1L);

        registerRecipes();
        BlurClones.startupCheck(this); // clone-type citizens without Citizens: one warning, then armour stands
        getLogger().info("Soulbound Gems enabled.");
    }

    @Override
    public void onDisable() {
        if (astral != null) astral.shutdown(); // first: anyone projected or Unbounded is back in their body and game mode
        if (astra != null) astra.shutdown(); // no daggers, ghost horses or hidden (phasing) players left behind
        if (games != null) games.shutdown(); // every player's things, game mode and gem back, the rising lava gone
        if (halo != null) halo.shutdown();
        if (supply != null) supply.shutdown(); // open editors save; crates and their loot saved to supplydrops.yml
        if (edge != null) edge.shutdown(); // no drill, crumbs or mana bar left behind // a claim in progress is given; the reliquary displays go (rebuilt on enable)
        if (land != null) land.shutdown(); // every Crisp and Vitality Vortex change goes back at once
        if (life != null) life.shutdown(); // every Life max-health change comes off
        if (captures != null) captures.shutdown(); // removes every capture display and boss bar
        if (pedestal != null) pedestal.shutdown(); // a wave in progress finishes in its target state
        if (listener != null) listener.shutdown(); // removes the Astra dagger models
        if (revenant != null) revenant.shutdown(); // pauses a running fight and gives the holder their own movement back
        if (relay != null) relay.shutdown();
        if (mythics != null) mythics.shutdown(); // Bloodsaws in flight
        if (auratus != null) auratus.shutdown(); // removes chains, halos and slam rings, and lets go of anyone on a Flagpole
        if (finale != null) finale.shutdown();
        if (turmoil != null && turmoil.isActive()) turmoil.stop();
        if (stalker != null) stalker.shutdown();
        if (overlay != null) overlay.clearAll(); // everyone's real helmet back
        if (loose != null) loose.shutdown();
        if (prophet != null) prophet.save();
        if (combatRules != null) combatRules.shutdown(); // everyone hidden from the tab list is back on it
        if (bounty != null) bounty.shutdown(); // open offerings go back to their players, every hunt ends
        if (amplification != null) amplification.shutdown(); // no item stays enchanted higher
        if (speed != null) speed.shutdown(); // the group storm's attack speed off
        if (strength != null) strength.shutdown(); // every Frailer and Nullify bar hidden
        if (fire != null) fire.shutdown(); // campfires taken down, charges dropped
        if (wealth != null) wealth.shutdown(); // Unfortunate and Item Lock bars hidden
        if (flux != null) flux.shutdown(); // watts and charge saved (flux.yml), every stun and speed boost off
        if (gold != null) gold.shutdown(); // every repurpose finishes, every ritual stops, gold.yml saved
    }

    /** Migration 28: the messages that gained (or changed) a power icon, with the default they had before. */
    static final String[][] ICON_MESSAGES_28 = {
            {"fire.messages.fireball", "&#FE8120🔮 &#B8FFFBYou have launched a &#FE8120fireball!"},
            {"fire.messages.meteor", "&#FE8120🔮 &#B8FFFBYou have summoned a &#FE8120Meteor Shower &#B8FFFBon {player}!"},
            {"fire.messages.meteor-affected", "&#FE8120🔮 {player} &#B8FFFBis raining a &#FE8120Meteor Shower &#B8FFFBon you!"},
            {"wealth.messages.amplification", "&#0EC912🔮 &#B8FFFBYou have used &#0EC912Amplification &#B8FFFBon &#0EC912{player}"},
            {"wealth.messages.amplification-affected", "&#0EC912🔮 &#B8FFFBYou have been affected with &#0EC912Amplification &#B8FFFBby &#0EC912{player}"},
            {"flux.messages.beam-cooldown", "&#03EAFF🔮 &#FF686FYour Energy Beam is on cooldown for &#0EC912{time}"},
            {"flux.messages.ground-used", "&#03EAFF🔮 You have used Ground on &#0EC912{target}"},
            {"flux.messages.ground-affected", "&#03EAFF🔮 You have been affected with Ground by &#0EC912&b{caster}"},
            {"flux.messages.ground-cooldown", "&#03EAFF🔮 &#FF686FYour Ground is on cooldown for &#0EC912{time}"},
            {"flux.messages.overdrive", "&#03EAFF🔮 You have activated Kinetic Overdrive!"},
            {"flux.messages.overdrive-affected", "&#03EAFF🔮 You have been affected with {caster}'s Kinetic Overdrive! &7Radius {radius}"},
            {"flux.messages.overdrive-cooldown", "&#03EAFF🔮 &#FF686FYour Kinetic Energy is on cooldown for &#0EC912{time}"},
            {"speed.messages.blur-unarmed", "&#FEFD17Blur Unreadied, You took too long"},
            {"speed.messages.blur-used", "&#FEFD17🔮 &#B8FFFBYou have used &#FEFD17Blur &#B8FFFBon &#FEFD17{player}"},
            {"speed.messages.blur-affected", "&#FEFD17🔮 &#B8FFFBYou have been affected by &#FEFD17Blur &#B8FFFBby &#FEFD17{player}"},
            {"speed.messages.blur-cooldown", "&#FEFD17🔮 &#FFADADYour &#FEFD17Blur &#FFADADskill is on cooldown for &#FEFD17{time}"},
            {"strength.messages.chad", "&#F10303🔮 &#B8FFFBYou have activated &f⚔&#F10303Chad Strength"},
            {"strength.messages.chad-group", "&#F10303🔮 &#B8FFFBYou have used group &f⚔&#F10303Chad Strength &7(radius {radius})"},
            {"strength.messages.chad-cooldown", "&#F10303🔮 &cYour &f⚔&#F10303Chad Strength &cskill is on cooldown for &#F10303{time}"},
            {"supply-drops.messages.locked", "&c🔒 &7It unlocks in &f{time}"},
            {"supply-drops.messages.label-locked", "&c🔒 &7Unlocks in &f{time}"},
    };

    /**
     * Balance 2: ability hits pierce armour, and the Heretic's weakest numbers go up. A server still on the old
     * defaults gets the new ones once; numbers someone changed are left alone.
     */
    private void migrateBalance() {
        var c = getConfig();
        int version = c.getInt("balance-version", 1);
        if (version >= 32) return;
        java.util.List<String> changed = new java.util.ArrayList<>();
        String link = "mythics.heretic.bloodlinking.";
        if (version < 2) {
            if (c.getDouble("mythics.heretic.bloodsaws.damage", 5.0) == 5.0) { c.set("mythics.heretic.bloodsaws.damage", 7.0); changed.add("Bloodsaw damage 5 -> 7"); }
            if (c.getDouble(link + "damage", 6.0) == 6.0) c.set(link + "damage", 9.0); // and on to 11 below
        }
        if (version < 3) { // Balance 3: a stronger Bloodlinking (instant bounces on contact).
            if (c.getDouble(link + "launch-y", 1.35) == 1.35) { c.set(link + "launch-y", 1.9); changed.add("Bloodlinking launch 1.35 -> 1.9"); }
            if (c.getDouble(link + "damage", 9.0) == 9.0) { c.set(link + "damage", 11.0); changed.add("Bloodlinking damage -> 11"); }
            if (c.getInt(link + "max-victims", 2) == 2) { c.set(link + "max-victims", 4); changed.add("Bloodlinking max victims 2 -> 4"); }
        }
        if (version < 4) { // Balance 4: the Bloodlinking dive is one strong push the way you look (no steering).
            if (c.getDouble(link + "dive-speed", 1.3) == 1.3) { c.set(link + "dive-speed", 2.0); changed.add("Bloodlinking dive push 1.3 -> 2.0"); }
            c.set(link + "dive-follows-look", null); // steering was taken out again
        }
        // Balance 5: the fireball cools down in 120 s (was 180).
        if (version < 5 && c.getInt("cooldowns.fireball", 180) == 180) { c.set("cooldowns.fireball", 120); changed.add("Fireball cooldown 180 -> 120 s"); }
        // Balance 6: Auratus damage is raw HP set against full diamond, and Protection no longer counts. Only a config
        // with the old Auratus section (it had flagpole.finisher-damage) is converted; old defaults get the new numbers,
        // numbers someone changed keep the same raw damage (x the ability multiplier they were scaled by).
        String aur = "mythics.auratus.";
        if (c.contains(aur + "flagpole.finisher-damage", true)) {
            double mult = c.getDouble("ability-damage.multiplier", 3.0);
            String[][] keys = {{"chain.hit-damage", "3.0", "14.495"}, {"aegis.strike-damage", "5.0", "20.0"},
                    {"slam.damage-center", "6.0", "18.0"}, {"slam.damage-edge", "3.0", "9.0"}};
            for (String[] k : keys) {
                if (!c.contains(aur + k[0], true)) continue;
                double old = c.getDouble(aur + k[0]), now = old == Double.parseDouble(k[1]) ? Double.parseDouble(k[2]) : old * mult;
                c.set(aur + k[0], now);
                changed.add("Auratus " + k[0] + " " + old + " -> " + now + " (raw HP)");
            }
            c.set(aur + "flagpole.finisher-damage", null); // the launch is worked out from the three now
        }
        // Balance 7: the Energy Beam is charged now (Q), so its cooldown is short.
        if (version < 7 && c.getInt("cooldowns.beam", 120) == 120) { c.set("cooldowns.beam", 8); changed.add("Energy Beam cooldown 120 -> 8 s (charging is the cost now)"); }
        // Balance 8: Astral Projection cools down in 60 s (its tags lock gems); a /config override still at the old 20 moves too.
        if (version < 8 && c.contains("cooldowns.projection", true) && c.getInt("cooldowns.projection") == 20) { c.set("cooldowns.projection", 60); changed.add("Projection cooldown 20 -> 60 s"); }
        // 9: the Gold Gem repurpose has no chains or lightning any more: their settings go; the absorb is a deep chime
        // and the rise gets its soft chime (only where they were still the old defaults).
        if (version < 9) {
            for (String k : new String[] {"gold.repurpose.lightning", "gold.repurpose.chains", "sounds.gold.chains", "sounds.gold.chains-snap"}) {
                if (c.contains(k, true)) { c.set(k, null); changed.add("removed " + k); }
            }
            if ("ENTITY_ZOMBIE_VILLAGER_CURE".equals(c.getString("sounds.gold.absorb.event"))) copyDefault(c, "sounds.gold.absorb");
            if (!c.contains("sounds.gold.repurpose.layer", true)) copyDefault(c, "sounds.gold.repurpose");
        }
        // 10: the repurpose overlay is animated (gold.repurpose.overlay.style ...): the per-gem texture keys go.
        if (version < 10) {
            for (GemType t : GemType.values()) {
                String k = "gold.repurpose.overlay." + t.name().toLowerCase(java.util.Locale.ROOT);
                if (!t.isMythic() && c.contains(k, true)) { c.set(k, null); changed.add("removed " + k); }
            }
        }
        // 11: copper is cheap, so it feeds Flux 3 W an ingot (was 12): a full beam took only 9 ingots.
        if (version < 11 && c.getInt("flux.watts.per-ingot.copper", 12) == 12) { c.set("flux.watts.per-ingot.copper", 3); changed.add("Flux copper 12 -> 3 W"); }
        // 12: Dimensional Drift cools down 45 s (was a fixed 15); Blur is one lightning clone per hit (7 HP, armour counting).
        if (version < 12) {
            if (c.getInt("cooldowns.drift", 45) == 15) { c.set("cooldowns.drift", 45); changed.add("Drift cooldown 15 -> 45 s"); }
            if (c.getDouble("abilities.blur.clone-damage", 7.0) == 1.0) { c.set("abilities.blur.clone-damage", 7.0); changed.add("Blur clone damage 1 -> 7 HP (armour counts now)"); }
            for (String k : new String[] {"abilities.blur.combo-window-seconds", "abilities.blur.clone-delay-step-ticks", "cooldowns.blur"})
                if (c.contains(k, true)) { c.set(k, null); changed.add("removed " + k); }
        }
        // 13: Dash contact damage 4 -> 3.7 (2 hearts through Protection IV, armour-piercing); Blur only from the main hand.
        if (version < 13) {
            if (c.getDouble("abilities.dash.contact-damage", 3.7) == 4.0) { c.set("abilities.dash.contact-damage", 3.7); changed.add("Dash contact damage 4 -> 3.7"); }
            if ("either-hand".equalsIgnoreCase(c.getString("abilities.blur.trigger", "main-hand"))) { c.set("abilities.blur.trigger", "main-hand"); changed.add("Blur trigger -> main-hand"); }
        }
        // 14: the Prismatic Edge rebuilt: Dismantle, Cleave, the aim tracer, reach markers and orbit are gone with their keys.
        if (version < 14) {
            for (String k : new String[] {"cleave-damage-hp", "cleave-cooldown-seconds", "dismantle-damage-hp", "dismantle-cooldown-seconds",
                    "parry-window-ms", "parry-reflect-hp", "parry-cooldown-seconds", "marker-interval-ticks"})
                if (c.contains("prismatic-edge." + k, true)) { c.set("prismatic-edge." + k, null); changed.add("removed prismatic-edge." + k); }
            if (c.contains("prismatic-edge.reach", true) && !c.isConfigurationSection("prismatic-edge.reach")) {
                c.set("prismatic-edge.reach", null); // was a number (6.5); now a section
                copyDefault(c, "prismatic-edge.reach");
                changed.add("prismatic-edge.reach is a section now");
            }
        }
        // 15: the drill is READY at full mana and off its own cooldown (no more 20 hits); Blur clones are Citizens NPCs.
        if (version < 15) {
            if (c.contains("prismatic-edge.drill.hits-needed", true)) { c.set("prismatic-edge.drill.hits-needed", null); changed.add("removed prismatic-edge.drill.hits-needed"); }
            if ("fallback".equalsIgnoreCase(c.getString("abilities.blur.clone-type", "citizens"))) { c.set("abilities.blur.clone-type", "citizens"); changed.add("Blur clone-type fallback -> citizens"); }
        }
        // 16: the air dash is one velocity impulse (horizontal-speed, vertical-speed), not distance/rise over ticks.
        if (version < 16) {
            for (String k : new String[] {"prismatic-edge.dash.distance", "prismatic-edge.dash.rise", "prismatic-edge.dash.ticks"})
                if (c.contains(k, true)) { c.set(k, null); changed.add("removed " + k); }
        }
        // 17: Life's free Absorption refill is gone (its bonuses come from food).
        if (version < 17 && c.contains("life.absorption", true)) { c.set("life.absorption", null); changed.add("removed life.absorption"); }
        // 18: holding an off-hand ability shows no action-bar bar and plays no sound.
        if (version < 18 && c.contains("sounds.general.hold-charge", true)) { c.set("sounds.general.hold-charge", null); changed.add("removed sounds.general.hold-charge"); }
        // 19: Flux as in Chapter 3 (the watt bank, % damage, Ground on a hit, Overdrive's marks): its old settings go.
        if (version < 19) {
            if (c.contains("flux.watts.per-ingot", true) || c.contains("flux.beam.charge-per-second", true)) { copyDefault(c, "flux"); changed.add("flux: Chapter 3 settings"); }
            if (c.contains("sounds.flux.ingot-to-watts", true)) { copyDefault(c, "sounds.flux"); changed.add("Flux sounds"); }
            if (c.getInt("cooldowns.burst", 35) == 10) { c.set("cooldowns.burst", 35); changed.add("Kinetic Burst cooldown 10 -> 35"); }
            if (c.getInt("cooldowns.beam", 30) == 8) { c.set("cooldowns.beam", 30); changed.add("Energy Beam cooldown 8 -> 30"); }
        }
        if (version < 20) { // Speed as Chapter 3 had it
            if (c.getInt("cooldowns.thunderstep", 33) == 15) { c.set("cooldowns.thunderstep", 33); changed.add("Thunder Step cooldown 15 -> 33"); }
            if (c.getInt("cooldowns.storm", 150) == 120) { c.set("cooldowns.storm", 150); changed.add("Speedy Storm cooldown 120 -> 150"); }
            if ("ITEM_TRIDENT_RIPTIDE_1".equals(c.getString("sounds.speed.blur.event"))) { copyDefault(c, "sounds.speed"); changed.add("Speed sounds"); }
            String clone = c.getString("abilities.blur.clone-type", "citizens");
            for (String k : new String[] {"abilities.thunderstep", "abilities.storm", "abilities.blur", "passives.speed-level"}) c.set(k, null);
            c.set("abilities.blur.clone-type", clone);
            changed.add("Speed: Chapter 3 settings (speed: in config.yml)");
        }
        if (version < 21) { // Strength as Chapter 3 had it
            if (c.getInt("cooldowns.chad", 150) == 120) { c.set("cooldowns.chad", 150); changed.add("Chad Strength cooldown 120 -> 150"); }
            if (c.getInt("cooldowns.bounty", 180) == 35) { c.set("cooldowns.bounty", 180); changed.add("Bounty Hunter cooldown 35 -> 180"); }
            if (c.contains("passives.strength-level", true)) { c.set("passives.strength-level", null); changed.add("Strength: Strength I as in Chapter 3"); }
        }
        if (version < 22) { // Fire as Chapter 3 had it: the old fireball, autosmelt and campfire settings go; Crisp's land is kept
            if (c.contains("fire.fireball.charge-seconds", true) || c.contains("fire.fireball.explosion-power-max", true)) {
                java.util.Map<String, Object> land = new java.util.LinkedHashMap<>();
                for (String k : new String[] {"land", "radius", "chance", "blocks", "fire-chance", "lava-pits-max", "lava-pit-chance", "evaporate", "restore-after-seconds"})
                    if (c.contains("fire.crisp." + k, true)) land.put(k, c.get("fire.crisp." + k));
                copyDefault(c, "fire");
                for (var en : land.entrySet()) c.set("fire.crisp." + en.getKey(), en.getValue());
                if (c.getInt("fire.crisp.restore-after-seconds", 18) == 30) c.set("fire.crisp.restore-after-seconds", 18);
                changed.add("fire: Chapter 3 settings (Crisp's land kept)");
            }
            if (c.getInt("cooldowns.crisp", 30) == 15) { c.set("cooldowns.crisp", 30); changed.add("Crisp cooldown 15 -> 30 (after its 18 s)"); }
            if (c.getInt("cooldowns.fireball", 150) == 120) { c.set("cooldowns.fireball", 150); changed.add("Fireball cooldown 120 -> 150"); }
            if (c.getInt("cooldowns.cozy", 60) == 180) { c.set("cooldowns.cozy", 60); changed.add("Cozy Campfire cooldown 180 -> 60"); }
        }
        if (version < 23) { // Wealth as Chapter 3 had it
            if (!c.contains("wealth.unfortunate", true)) { copyDefault(c, "wealth"); changed.add("wealth: Chapter 3 settings (Amplification radius 2.5 round who you click, 50 s)"); }
            if (c.getInt("cooldowns.itemlock", 70) == 120) { c.set("cooldowns.itemlock", 70); changed.add("Item Lock cooldown 120 -> 70"); }
            if (c.getInt("cooldowns.amp", 180) == 240) { c.set("cooldowns.amp", 180); changed.add("Amplification cooldown 240 -> 180"); }
            if (c.getInt("cooldowns.richrush", 600) == 300) { c.set("cooldowns.richrush", 600); changed.add("Rich Rush cooldown 300 -> 600"); }
            if (c.getInt("cooldowns.pockets", 0) == 10) { c.set("cooldowns.pockets", 0); changed.add("Pockets cooldown 10 -> none"); }
        }
        if (version < 24) { // Puff as Chapter 3 had it: the old dash, wind blast and combo settings go
            if (c.contains("abilities.dash", true) || c.contains("abilities.breezy-bash", true) || c.contains("puff.combo", true)) {
                boolean clear = c.getBoolean("puff.clear-old-flight", true);
                c.set("abilities.dash", null);
                c.set("abilities.breezy-bash", null);
                copyDefault(c, "puff");
                c.set("puff.clear-old-flight", clear);
                changed.add("puff: Chapter 3 settings (the combo float is gone)");
            }
            if (c.getInt("cooldowns.bash", 75) == 60) { c.set("cooldowns.bash", 75); changed.add("Breezy Bash cooldown 60 -> 75"); }
            if (c.getInt("cooldowns.dash", 45) == 40) { c.set("cooldowns.dash", 45); changed.add("Dash cooldown 40 -> 45"); }
        }
        if (version < 25) { // Astra as Chapter 3 had it: the old tag, leash and linger settings go
            if (c.contains("astra.dagger-speed", true) || c.contains("astra.projection.max-tags", true) || c.contains("astra.daggers.linger-seconds", true)) {
                copyDefault(c, "astra");
                changed.add("astra: Chapter 3 settings (Spook, Unbounded 15 s, Void zone, the souls)");
            }
            if (c.getInt("cooldowns.projection", 225) == 60) { c.set("cooldowns.projection", 225); changed.add("Astral Projection cooldown 60 -> 225"); }
            if (c.getInt("cooldowns.void", 150) == 120) { c.set("cooldowns.void", 150); changed.add("Astral Void cooldown 120 -> 150"); }
            if (c.getInt("cooldowns.drift", 40) == 45) { c.set("cooldowns.drift", 40); changed.add("Dimensional Drift cooldown 45 -> 40"); }
        }
        if (version < 26) { // Life as Chapter 3 had it: the blessing, the food bonus and the Regeneration go
            if (c.contains("life.circle-of-life", true) || c.contains("life.food", true)) {
                org.bukkit.configuration.ConfigurationSection vortex = c.getConfigurationSection("life.vitality-vortex");
                java.util.Map<String, Object> keep = vortex == null ? java.util.Map.of() : vortex.getValues(true);
                copyDefault(c, "life");
                for (java.util.Map.Entry<String, Object> en : keep.entrySet())
                    if (!(en.getValue() instanceof org.bukkit.configuration.ConfigurationSection)) c.set("life.vitality-vortex." + en.getKey(), en.getValue());
                changed.add("life: Chapter 3 settings (Heart Drainer 60 s, Life Circle, Privilege Precinct; your Vitality Vortex kept)");
            }
            if (c.getInt("cooldowns.circle", 180) == 120) { c.set("cooldowns.circle", 180); changed.add("Life Circle cooldown 120 -> 180"); }
            c.set("sounds.life.siphon", null);
        }
        if (version < 27) { // Chapter 3's damage: Dash, the daggers and Broken (numbers someone changed stay)
            if (c.getDouble("puff.dash.player-damage", 4) == 2) { c.set("puff.dash.player-damage", 4); changed.add("Dash 2 -> 4 HP to players"); }
            if (c.getDouble("puff.dash.mob-damage", 5) == 2.5) { c.set("puff.dash.mob-damage", 5); changed.add("Dash 2.5 -> 5 HP to mobs"); }
            if (c.getDouble("astra.daggers.damage", 5) == 2.5) { c.set("astra.daggers.damage", 5.0); changed.add("Astra daggers 2.5 -> 5 HP"); }
            if (c.contains("energy.broken.ability-damage-multiplier", true)) {
                double old = c.getDouble("energy.broken.ability-damage-multiplier");
                c.set("energy.broken.ability-damage-multiplier", null);
                if (old != 2.0) { c.set("energy.broken.damage-multiplier", old); c.set("energy.broken.all-damage", false); }
                else changed.add("Broken: x2 on abilities -> x1.5 on every hit");
            }
            if (c.getDouble("energy.broken.max-damage", 0) == 40.0) c.set("energy.broken.max-damage", 0.0);
        }
        if (version < 28) { // the pack's own icons in chat: a message still on its old default gets the new one
            int n = 0;
            for (String[] m : ICON_MESSAGES_28)
                if (m[1].equals(c.getString(m[0])) && c.getDefaults() != null && c.getDefaults().getString(m[0]) != null) { c.set(m[0], c.getDefaults().getString(m[0])); n++; }
            if (n > 0) changed.add(n + " chat lines now show the pack's power icons");
        }
        if (version < 29) { // Blur is a replica combo now; webs are traps again
            for (String k : new String[] {"speed.blur.damage", "speed.blur.strike-gap-ticks", "abilities.cut-webs", "abilities.web-blocks"}) c.set(k, null);
            if (c.getInt("speed.blur.clone-ticks", 8) == 5) c.set("speed.blur.clone-ticks", 8);
            changed.add("Blur: one more replica of you every uninterrupted hit; powers no longer break cobwebs");
        }
        if (version < 30) c.set("speed.blur.strike-delay-ticks", null); // replicas strike as they appear now
        if (version < 31) c.set("speed.blur.idle-ticks", null); // replicas strike with your swing now: no turns to wait
        if (version < 32 && c.getInt("speed.blur.max-replicas", 6) == 0) { // the old "no cap" default
            c.set("speed.blur.max-replicas", 6);
            changed.add("Blur: at most 6 replicas a hit");
        }
        c.set("balance-version", 32);
        if (!changed.isEmpty()) getLogger().info("Balance update: " + String.join(", ", changed) + " (see CHANGELOG.md).");
    }

    /** Puts the shipped default of one config section back (every value under it). */
    private static void copyDefault(org.bukkit.configuration.file.FileConfiguration c, String path) {
        var d = c.getDefaults() == null ? null : c.getDefaults().getConfigurationSection(path);
        if (d == null) return;
        c.set(path, null);
        for (String k : d.getKeys(true)) if (!d.isConfigurationSection(k)) c.set(path + "." + k, d.get(k));
    }

    private void registerRecipes() {
        // Progression-gated recipes (upgrader/trader/repairkit) are owned by the
        // ProgressionManager and registered once the configured progression allows them.
        progression.applyProgressionState();
    }
}
