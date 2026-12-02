package dev.soulbound;

import dev.soulbound.EnergyMath.Active;
import dev.soulbound.EnergyMath.Preset;
import dev.soulbound.EnergyMath.Request;
import dev.soulbound.EnergyMath.Status;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.event.player.PlayerTradeEvent;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.AreaEffectCloud;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockSpreadEvent;
import org.bukkit.event.entity.AreaEffectCloudApplyEvent;
import org.bukkit.event.entity.EntityCombustByBlockEvent;
import org.bukkit.event.entity.EntityCombustByEntityEvent;
import org.bukkit.event.entity.EntityDamageByBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.PotionSplashEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Vector;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.PrintWriter;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * The Energy Games (events.energy-games; EnergyGamesTest), the port of the team's energy_games.sk: open-world PvP with
 * one life. /eg start makes everyone a participant (light blue); any death takes a participant out for good (red),
 * and so does logging out in combat. Participants and the eliminated live in separate worlds: nothing either group does
 * reaches the other (hits, projectiles, abilities, pets, fire and lava they placed). Kill for energy, spend Energy
 * Bottles at the Energy Merchant (/eg trade) on Player Trackers and Rule Requests; admins approve rules, and can start
 * preset rules the plugin enforces. The last participant standing wins the Prismatic Edge. energy-games.yml keeps it
 * all: a restart resumes the game exactly.
 */
final class EnergyGames implements Listener {
    static final String ADMIN = "soulbound.eg.admin";
    static final String TEAM_ALIVE = "sg_eg_participant", TEAM_OUT = "sg_eg_eliminated";
    static final String TRACK = "energy-games";
    static final String ITEM_TRACKER = "tracker", ITEM_RULE = "rule";
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private static final long TICK_MS = 500L; // the game's task runs every 10 ticks

    private final SoulboundGemsPlugin plugin;
    private final NamespacedKey kItem, kGame, kTracker, kMerchant;
    private final File file, logFile;
    private final Random rnd = new Random();

    // ------------------------------------------------------------------ the saved game

    private boolean running;
    private String game; // a new id each game: items from another game are taken away when seen
    private boolean edgeAwarded; // an Energy Games already gave out a Prismatic Edge
    private final LinkedHashMap<UUID, Status> status = new LinkedHashMap<>();
    private final Map<UUID, String> names = new HashMap<>();
    private final Map<UUID, Integer> kills = new HashMap<>(), energy = new HashMap<>();
    private final Map<UUID, String> prevTeams = new HashMap<>(); // the team someone was on before the game's
    private final Map<String, Active> rules = new LinkedHashMap<>();
    private final EnergyMath.RuleBook book = new EnergyMath.RuleBook();
    private final Map<UUID, Tracking> trackers = new LinkedHashMap<>(); // owner -> their running tracker
    private final Map<UUID, List<String>> owed = new HashMap<>(); // given on join: "edge", "rule"
    private final Set<String> spent = new HashSet<>(); // trackers used up while their owner was away
    private long revealLeft;

    /** One running Player Tracker. */
    static final class Tracking {
        final UUID target;
        final String item;
        long left;
        final long total;

        Tracking(UUID target, String item, long left, long total) {
            this.target = target;
            this.item = item;
            this.left = left;
            this.total = total;
        }
    }

    // ------------------------------------------------------------------ only while the server runs

    private final Map<UUID, Long> tradeReady = new HashMap<>();
    private final Map<UUID, UUID> merchantOf = new HashMap<>(); // player -> their Energy Merchant
    private final Map<UUID, Long> merchantUntil = new HashMap<>(); // merchant -> when it leaves anyway
    private final Map<UUID, Long> writing = new java.util.concurrent.ConcurrentHashMap<>(); // player -> until when their next chat line is a rule (read by async chat)
    private final Map<UUID, BossBar> huntBars = new HashMap<>(), huntedBars = new HashMap<>();
    private final Map<String, BossBar> ruleBars = new HashMap<>();
    private final Map<UUID, Long> hitAt = new HashMap<>(); // the last hit by another player (the combat-log window)
    private final Map<String, Placed> placed = new HashMap<>(); // fire and lava a player in the game put down
    private BukkitTask task;
    private long lastTick;
    private int saveIn;

    private record Placed(UUID owner, long until) {}

    EnergyGames(SoulboundGemsPlugin plugin) {
        this.plugin = plugin;
        kItem = new NamespacedKey(plugin, "eg_item");
        kGame = new NamespacedKey(plugin, "eg_game");
        kTracker = new NamespacedKey(plugin, "eg_tracker");
        kMerchant = new NamespacedKey(plugin, "eg_merchant");
        file = new File(plugin.getDataFolder(), "energy-games.yml");
        logFile = new File(plugin.getDataFolder(), "energy-games.log");
    }

    // ------------------------------------------------------------------ config

    private ConfigurationSection cfg() {
        ConfigurationSection c = plugin.getConfig().getConfigurationSection("events.energy-games");
        return c != null ? c : plugin.getConfig().createSection("events.energy-games");
    }

    private int cfgI(String k, int def) { return cfg().getInt(k, def); }

    private boolean cfgB(String k, boolean def) { return cfg().getBoolean(k, def); }

    private TextColor colour(String k, String def) {
        TextColor c = TextColor.fromHexString(cfg().getString("colours." + k, def));
        return c != null ? c : TextColor.fromHexString(def);
    }

    private TextColor gold() { return colour("main", "#FFAA00"); }

    private TextColor cyan() { return colour("accent", "#55FFFF"); }

    private TextColor bad() { return colour("bad", "#FF5555"); }

    /**
     * A message from events.energy-games.messages: its words in small caps, the {placeholders} filled in as they are
     * (names stay names). Pairs: "{left}", "3".
     */
    String text(String key, String def, String... kv) {
        String t = cfg().getString("messages." + key, def);
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < t.length()) {
            int a = t.indexOf('{', i);
            int b = a < 0 ? -1 : t.indexOf('}', a);
            if (a < 0 || b < 0) { out.append(SmallCaps.of(t.substring(i))); break; }
            out.append(SmallCaps.of(t.substring(i, a)));
            String ph = t.substring(a, b + 1), val = null;
            for (int k = 0; k + 1 < kv.length; k += 2) if (kv[k].equals(ph)) val = kv[k + 1];
            out.append(val != null ? val : ph);
            i = b + 1;
        }
        return out.toString();
    }

    private Component line(String key, String def, TextColor c, String... kv) { return Component.text(text(key, def, kv), c); }

    private void say(Player p, String key, String def, TextColor c, String... kv) { if (p != null) p.sendMessage(line(key, def, c, kv)); }

    private static String name(Player p) { return p.getName(); }

    private String nameOf(UUID id) {
        Player p = Bukkit.getPlayer(id);
        if (p != null) return p.getName();
        String n = names.get(id);
        return n != null ? n : id.toString().substring(0, 8);
    }

    // ------------------------------------------------------------------ what others ask

    boolean running() { return running; }

    Status statusOf(UUID id) { return running ? status.get(id) : null; }

    boolean participant(Player p) { return p != null && statusOf(p.getUniqueId()) == Status.PARTICIPANT; }

    /** Which group an entity belongs to: a player's own, a tamed animal its owner's, else none. */
    private Status groupOf(Entity e) {
        if (!running || e == null) return null;
        if (e instanceof Player p) return status.get(p.getUniqueId());
        if (e instanceof Tameable t && t.isTamed() && t.getOwnerUniqueId() != null) return status.get(t.getOwnerUniqueId());
        return null;
    }

    /** {@code a} and {@code b} are in separate worlds (one a participant, the other eliminated): nothing passes between them. */
    boolean apart(Entity a, Entity b) { return running && EnergyMath.apart(groupOf(a), groupOf(b)); }

    /** isInSoulboundEvent: only with energy-games.kill-points off, for anyone in the game (Pantheon gives no kill points). */
    boolean noKillPoints(Player p) { return running && !cfgB("kill-points", true) && p != null && status.containsKey(p.getUniqueId()); }

    /** The energy a participant's kill gives: double under double-energy. */
    int killGain(Player killer, int base) {
        return EnergyMath.killGain(base, participant(killer) && EnergyMath.on(rules, Preset.DOUBLE_ENERGY));
    }

    /** no-gems (every participant) or ban-gem (that type, participants): their gem powers are off. */
    boolean gemsOff(Player p) {
        if (!running || rules.isEmpty() || !participant(p)) return false;
        if (EnergyMath.on(rules, Preset.NO_GEMS)) return true;
        if (!EnergyMath.on(rules, Preset.BAN_GEM)) return false;
        ItemStack gem = plugin.listener() == null ? null : plugin.listener().findGem(p);
        if (gem == null || !plugin.gems().isGem(gem)) gem = standardGem(p);
        return gem != null && EnergyMath.banned(rules, plugin.gems().getType(gem).name());
    }

    /** How long gemsOff lasts for this player (the longest rule that does it), for the HUD. */
    long gemsOffLeft(Player p) {
        long left = 0;
        for (Active a : rules.values()) if (a.preset == Preset.NO_GEMS || a.preset == Preset.BAN_GEM) left = Math.max(left, a.leftMs);
        return left;
    }

    // ------------------------------------------------------------------ enable / disable

    /** On enable: the saved game resumes (teams, bars, the task); a stray Energy Merchant from a crash goes. */
    void start() {
        load();
        for (World w : Bukkit.getWorlds()) for (Villager v : w.getEntitiesByClass(Villager.class)) if (isMerchant(v)) v.remove();
        if (!running) { dropTeams(); return; }
        for (Player p : Bukkit.getOnlinePlayers()) arrive(p);
        startTask();
        plugin.getLogger().info("Energy Games resumed (" + EnergyMath.alive(status).size() + " participants left).");
    }

    /** On disable: saved first; then every bar, merchant, compass and team colour goes (they come back on enable). */
    void shutdown() {
        if (running) save();
        if (task != null) { task.cancel(); task = null; }
        for (UUID v : new ArrayList<>(merchantOf.values())) removeMerchant(v);
        hideBars();
        for (UUID owner : trackers.keySet()) { Player p = Bukkit.getPlayer(owner); if (p != null) p.setCompassTarget(p.getWorld().getSpawnLocation()); }
        if (running) for (UUID id : status.keySet()) clearTeam(id, false);
        dropTeams();
        writing.clear();
    }

    private void startTask() {
        if (task != null) task.cancel();
        lastTick = System.currentTimeMillis();
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 10L, 10L);
    }

    // ------------------------------------------------------------------ starting and ending

    /** /eg start [force]: an error for the admin, or null. */
    String startGame(boolean force) {
        if (!cfgB("enabled", true)) return "The Energy Games are turned off (events.energy-games.enabled).";
        if (running) return "The Energy Games are already running.";
        if (plugin.games() != null && plugin.games().phase() != GamesMath.Phase.IDLE) return "The Heretic's Games are running.";
        if (plugin.finale() != null && plugin.finale().isActive()) return "The Finale is running.";
        List<Player> in = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) if (playable(p)) in.add(p);
        int min = Math.max(2, cfgI("min-players", 2));
        if (in.size() < min) return "At least " + min + " players in survival have to be online (" + in.size() + " now).";
        if (!force) {
            String e = edgeExists();
            if (e != null) return e + " Add 'force' to start anyway.";
        }
        running = true;
        game = UUID.randomUUID().toString();
        status.clear(); names.clear(); kills.clear(); energy.clear(); prevTeams.clear(); rules.clear(); book.clear();
        trackers.clear(); spent.clear(); placed.clear(); hitAt.clear();
        revealLeft = cfgI("reveal-leader-minutes", 5) * 60_000L;
        for (Player p : in) join(p, false);
        Title t = Title.title(Component.text(text("title", "The Energy Games"), gold()),
                Component.text(text("subtitle", "Kill for energy. Last one standing wins."), cyan()),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(800)));
        for (Player p : Bukkit.getOnlinePlayers()) { p.showTitle(t); GemSounds.playTo(plugin, "energy-games.start", p); }
        Bukkit.broadcast(line("begins", "The Energy Games begin ({count} participants)", gold(), "{count}", String.valueOf(in.size())));
        log("START " + in.size() + " participants" + (force ? " (forced)" : ""));
        startTask();
        save();
        return null;
    }

    /** Survival or adventure, alive: can be in the game. */
    private static boolean playable(Player p) {
        return !p.isDead() && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
    }

    /** Why a Prismatic Edge already exists (online, in an ender chest, on the ground, or given out before), or null. */
    private String edgeExists() {
        if (edgeAwarded) return "An earlier Energy Games already gave out the Prismatic Edge.";
        PrismaticEdge pe = plugin.prismaticEdge();
        if (pe == null) return null;
        for (Player p : Bukkit.getOnlinePlayers()) {
            for (ItemStack it : p.getInventory().getContents()) if (pe.isEdge(it)) return p.getName() + " has a Prismatic Edge.";
            for (ItemStack it : p.getEnderChest().getContents()) if (pe.isEdge(it)) return p.getName() + " has a Prismatic Edge in their ender chest.";
        }
        for (World w : Bukkit.getWorlds()) for (org.bukkit.entity.Item it : w.getEntitiesByClass(org.bukkit.entity.Item.class)) {
            if (pe.isEdge(it.getItemStack())) return "A Prismatic Edge is lying in " + w.getName() + ".";
        }
        return null;
    }

    /** /eg end [none]: the living participant with the most energy wins (none: nobody). */
    String endGame(boolean noWinner) {
        if (!running) return "The Energy Games aren't running.";
        refreshEnergy();
        UUID w = noWinner ? null : EnergyMath.winner(EnergyMath.alive(status), energy, kills, rnd);
        finish(w, noWinner ? "ended by an admin, no winner" : "ended by an admin");
        return null;
    }

    /** The end: the win (title, burst, the Prismatic Edge, season points), then everything the game put on anyone goes. */
    private void finish(UUID winner, String how) {
        if (!running) return;
        running = false; // first: nothing below starts it again
        if (task != null) { task.cancel(); task = null; }
        String wName = winner == null ? null : nameOf(winner);
        Player wp = winner == null ? null : Bukkit.getPlayer(winner);
        if (winner != null) {
            Component shown = wp != null ? plugin.shownNameComponent(wp).color(cyan()) : Component.text(wName, cyan());
            Title t = Title.title(shown.append(Component.text(" " + text("wins", "wins the Energy Games"), gold())),
                    Component.text(text("wins-sub", "The Prismatic Edge is theirs"), cyan()),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofSeconds(1)));
            for (Player p : Bukkit.getOnlinePlayers()) { p.showTitle(t); GemSounds.playTo(plugin, "energy-games.win", p); }
            Bukkit.broadcast(shown.append(Component.text(" " + text("wins", "wins the Energy Games"), gold())));
            if (wp != null) { burst(wp.getLocation()); giveEdge(wp); } else owe(winner, "edge");
            edgeAwarded = true;
            plugin.pantheon().awardEventPoints(winner, TRACK, cfgI("points.win", 10));
        } else {
            Bukkit.broadcast(line("ended-none", "The Energy Games have ended with no winner", gold()));
        }
        int per = cfgI("points.per-kill", 1);
        if (per != 0) for (Map.Entry<UUID, Integer> e : kills.entrySet()) if (e.getValue() > 0) plugin.pantheon().awardEventPoints(e.getKey(), TRACK, e.getValue() * per);
        log("END " + how + (wName == null ? ", no winner" : ", winner " + wName));

        // Everything the game put on anyone goes now.
        for (UUID v : new ArrayList<>(merchantOf.values())) removeMerchant(v);
        hideBars();
        for (UUID owner : trackers.keySet()) { Player p = Bukkit.getPlayer(owner); if (p != null) p.setCompassTarget(p.getWorld().getSpawnLocation()); }
        for (UUID id : status.keySet()) clearTeam(id, true);
        dropTeams();
        for (Player p : Bukkit.getOnlinePlayers()) takeGameItems(p);
        writing.clear();
        status.clear(); kills.clear(); energy.clear(); prevTeams.clear(); rules.clear(); book.clear(); trackers.clear();
        spent.clear(); placed.clear(); hitAt.clear(); tradeReady.clear();
        game = null;
        save();
    }

    /** The gold-and-cyan burst over the winner. */
    private void burst(Location at) {
        World w = at.getWorld();
        if (w == null) return;
        Particle.DustTransition gc = new Particle.DustTransition(Color.fromRGB(0xFFAA00), Color.fromRGB(0x55FFFF), 1.6f);
        Particle.DustTransition cg = new Particle.DustTransition(Color.fromRGB(0x55FFFF), Color.fromRGB(0xFFAA00), 1.6f);
        Location c = at.clone().add(0, 1.2, 0);
        for (int wave = 0; wave < 3; wave++) {
            final int n = wave;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                double r = 1.2 + n * 1.1;
                for (int i = 0; i < 48; i++) {
                    double a = Math.PI * 2 * i / 48;
                    w.spawnParticle(Particle.DUST_COLOR_TRANSITION, c.clone().add(Math.cos(a) * r, Math.sin(a * 2) * 0.3, Math.sin(a) * r), 1, 0, 0, 0, 0, i % 2 == 0 ? gc : cg);
                }
                w.spawnParticle(Particle.END_ROD, c, 30, 0.4, 0.8, 0.4, 0.15);
                w.spawnParticle(Particle.TOTEM_OF_UNDYING, c, 40, 0.6, 0.9, 0.6, 0.4);
            }, wave * 6L);
        }
    }

    private void giveEdge(Player p) {
        PrismaticEdge pe = plugin.prismaticEdge();
        if (pe == null) return;
        ItemStack edge = pe.createEdge(); // the plugin's own item, made the normal way
        for (ItemStack left : p.getInventory().addItem(edge).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
        p.sendMessage(line("edge", "You won the Prismatic Edge", gold()));
    }

    // ------------------------------------------------------------------ joining, elimination, the teams

    /** Into the game as a participant (start, or someone new joining while it runs). */
    private void join(Player p, boolean late) {
        status.put(p.getUniqueId(), Status.PARTICIPANT);
        names.put(p.getUniqueId(), p.getName());
        setTeam(p, Status.PARTICIPANT);
        showRuleBars(p);
        if (late) {
            say(p, "joined", "You are now a part of the Energy Games", cyan());
            log("JOIN " + p.getName());
            save();
        }
    }

    /** Out of the game for good: red, an anonymous broadcast, their tracker ends; one participant left wins. */
    void eliminate(UUID id, String why) {
        if (!running || status.get(id) != Status.PARTICIPANT) return;
        status.put(id, Status.ELIMINATED);
        Player p = Bukkit.getPlayer(id);
        if (p != null) { setTeam(p, Status.ELIMINATED); GemSounds.playTo(plugin, "energy-games.eliminated", p); }
        else setTeamOffline(id, Status.ELIMINATED);
        int left = EnergyMath.alive(status).size();
        Bukkit.broadcast(line("eliminated", "A player has been eliminated ({left} remain)", bad(), "{left}", String.valueOf(left)));
        if (p != null) say(p, "you-eliminated", "You have been eliminated. You can still fight the other eliminated players", bad());
        Tracking own = trackers.remove(id);
        if (own != null) endTracking(id, own, EnergyMath.TrackerEnd.TARGET_OUT, false);
        log("ELIMINATED " + nameOf(id) + " (" + why + "), " + left + " left");
        save();
        if (EnergyMath.lastStanding(status)) {
            UUID w = EnergyMath.alive(status).get(0);
            Bukkit.getScheduler().runTask(plugin, () -> { if (running && status.get(w) == Status.PARTICIPANT && EnergyMath.lastStanding(status)) finish(w, "last one standing"); });
        } else if (left == 0) {
            Bukkit.getScheduler().runTask(plugin, () -> { if (running && EnergyMath.alive(status).isEmpty()) finish(null, "nobody left"); });
        }
    }

    /** /eg revive: an elimination by mistake, undone. */
    String revive(String who) {
        if (!running) return "The Energy Games aren't running.";
        UUID id = idOf(who);
        if (id == null || status.get(id) == null) return who + " isn't in the game.";
        if (status.get(id) == Status.PARTICIPANT) return who + " is still a participant.";
        status.put(id, Status.PARTICIPANT);
        Player p = Bukkit.getPlayer(id);
        if (p != null) { setTeam(p, Status.PARTICIPANT); say(p, "revived", "An admin brought you back into the Energy Games", cyan()); }
        else setTeamOffline(id, Status.PARTICIPANT);
        log("REVIVED " + nameOf(id));
        save();
        return null;
    }

    /** /eg eliminate: by hand (an admin's call). */
    String eliminateCmd(String who) {
        if (!running) return "The Energy Games aren't running.";
        UUID id = idOf(who);
        if (id == null || status.get(id) != Status.PARTICIPANT) return who + " isn't a participant.";
        eliminate(id, "by an admin");
        return null;
    }

    private UUID idOf(String who) {
        Player p = Bukkit.getPlayerExact(who);
        if (p != null) return p.getUniqueId();
        for (Map.Entry<UUID, String> e : names.entrySet()) if (e.getValue().equalsIgnoreCase(who)) return e.getKey();
        return null;
    }

    private Team team(Status s, boolean create) {
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        String n = s == Status.PARTICIPANT ? TEAM_ALIVE : TEAM_OUT;
        Team t = sb.getTeam(n);
        if (t == null && create) {
            t = sb.registerNewTeam(n);
            t.color(s == Status.PARTICIPANT ? NamedTextColor.AQUA : NamedTextColor.RED);
            t.setCanSeeFriendlyInvisibles(false); // a teammate's invisibility hides them too
            t.setAllowFriendlyFire(true); // participants fight each other
        }
        return t;
    }

    private static boolean ours(String team) { return TEAM_ALIVE.equals(team) || TEAM_OUT.equals(team); }

    /**
     * Their name and glow in the group's colour. A player marked by the Gold Gem keeps the mark's red until it ends,
     * then goes back to the game's team (the Gold Gem remembers it for them).
     */
    private void setTeam(Player p, Status s) {
        UUID id = p.getUniqueId();
        Team t = team(s, true);
        GoldGem g = plugin.gold();
        if (g != null && g.marked(id)) {
            String back = g.returnTeamOf(id);
            if (back != null && !ours(back) && !prevTeams.containsKey(id)) prevTeams.put(id, back);
            g.returnTeam(id, t.getName());
            return;
        }
        Team cur = Bukkit.getScoreboardManager().getMainScoreboard().getEntryTeam(p.getName());
        if (cur != null && !ours(cur.getName()) && !prevTeams.containsKey(id)) prevTeams.put(id, cur.getName());
        t.addEntry(p.getName());
    }

    private void setTeamOffline(UUID id, Status s) {
        String n = names.get(id);
        if (n == null) return;
        GoldGem g = plugin.gold();
        if (g != null && g.marked(id)) { g.returnTeam(id, team(s, true).getName()); return; }
        Team cur = Bukkit.getScoreboardManager().getMainScoreboard().getEntryTeam(n);
        if (cur != null && ours(cur.getName())) team(s, true).addEntry(n);
    }

    /** Back to the team they had before the game (if any); {@code forget}: the game is over, so is the memory of it. */
    private void clearTeam(UUID id, boolean forget) {
        String n = names.get(id);
        String prev = forget ? prevTeams.remove(id) : prevTeams.get(id);
        GoldGem g = plugin.gold();
        if (g != null && g.marked(id)) {
            String back = g.returnTeamOf(id);
            if (back != null && ours(back)) g.returnTeam(id, prev);
            return;
        }
        if (n == null) return;
        Scoreboard sb = Bukkit.getScoreboardManager().getMainScoreboard();
        Team cur = sb.getEntryTeam(n);
        if (cur == null || !ours(cur.getName())) return;
        cur.removeEntry(n);
        Team back = prev == null ? null : sb.getTeam(prev);
        if (back != null) back.addEntry(n);
    }

    /** The game's two teams are unregistered (no colour outlives the game or the plugin). */
    private void dropTeams() {
        for (Status s : Status.values()) { Team t = team(s, false); if (t != null) t.unregister(); }
    }

    // ------------------------------------------------------------------ the game's task (every 10 ticks)

    private void tick() {
        if (!running) return;
        long now = System.currentTimeMillis();
        long dt = Math.max(0, Math.min(5000, now - lastTick)); // a lag spike never eats minutes
        lastTick = now;
        refreshEnergy();

        for (Active a : EnergyMath.tickRules(rules, dt)) ruleEnded(a, true);
        for (Map.Entry<String, Active> e : rules.entrySet()) updateRuleBar(e.getKey(), e.getValue());
        if (EnergyMath.on(rules, Preset.GLOWING)) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (!participant(p)) continue;
                PotionEffect cur = p.getPotionEffect(PotionEffectType.GLOWING);
                // a short, refreshed glow (like the mythic glow): when the rule ends it runs out by itself and nothing
                // anyone else gave (the mythic glow, a Gold Gem mark, a spectral arrow) is ever taken away
                if (cur == null || (!cur.isInfinite() && cur.getDuration() < 30)) p.addPotionEffect(new PotionEffect(PotionEffectType.GLOWING, 40, 0, true, false, false));
            }
        }
        if (EnergyMath.on(rules, Preset.REVEAL_LEADER)) {
            revealLeft -= dt;
            if (revealLeft <= 0) { revealLeft = cfgI("reveal-leader-minutes", 5) * 60_000L; revealLeader(); }
        }

        tickTrackers(dt);

        for (Iterator<Map.Entry<UUID, Long>> it = merchantUntil.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Long> e = it.next();
            if (e.getValue() <= now) { it.remove(); removeMerchant(e.getKey()); }
        }
        writing.entrySet().removeIf(e -> {
            if (e.getValue() > now) return false;
            say(Bukkit.getPlayer(e.getKey()), "rule-timeout", "You took too long; right-click the Rule Request again", bad());
            return true;
        });
        placed.values().removeIf(pl -> pl.until() <= now);
        long window = cfgI("combat-log-seconds", 15) * 1000L;
        hitAt.values().removeIf(t -> now - t > window);
        if (--saveIn <= 0) { saveIn = 20; save(); } // every 10 s while it runs (and at once on anything important)
    }

    /** Last-known energy of everyone online in the game (their standard gem, wherever it is). */
    private void refreshEnergy() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!status.containsKey(p.getUniqueId())) continue;
            ItemStack g = standardGem(p);
            energy.put(p.getUniqueId(), g == null ? 0 : plugin.gems().getEnergy(g));
        }
    }

    /** The player's standard gem (not a mythic, not the Gold Gem), wherever it is; the highest energy if there are more. */
    private ItemStack standardGem(Player p) {
        ItemStack best = null;
        for (ItemStack it : p.getInventory().getContents()) {
            if (it == null || !plugin.gems().isGem(it) || plugin.gems().isMythic(it) || plugin.gems().isGold(it)) continue;
            if (best == null || plugin.gems().getEnergy(it) > plugin.gems().getEnergy(best)) best = it;
        }
        return best;
    }

    private void revealLeader() {
        List<UUID> online = new ArrayList<>();
        for (UUID id : EnergyMath.alive(status)) if (Bukkit.getPlayer(id) != null) online.add(id);
        UUID lead = EnergyMath.leader(online, energy, kills);
        Player p = lead == null ? null : Bukkit.getPlayer(lead);
        if (p == null) return;
        Location l = p.getLocation();
        Bukkit.broadcast(Component.text(text("leader", "The energy leader is "), gold()).append(plugin.shownNameComponent(p).color(cyan()))
                .append(Component.text(" " + text("leader-at", "({energy} energy) at {x}, {y}, {z} in {world}",
                        "{energy}", String.valueOf(energy.getOrDefault(lead, 0)), "{x}", String.valueOf(l.getBlockX()),
                        "{y}", String.valueOf(l.getBlockY()), "{z}", String.valueOf(l.getBlockZ()), "{world}", l.getWorld().getName()), gold())));
    }

    // ------------------------------------------------------------------ events: the game's own

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (running) arrive(p);
        else { takeGameItems(p); deliver(p); } // a winner who was away gets the Prismatic Edge now
    }

    /** Someone online again (or the plugin back): their team, bars and anything owed; someone new joins the game. */
    private void arrive(Player p) {
        UUID id = p.getUniqueId();
        takeGameItems(p);
        Status s = status.get(id);
        if (s == null) {
            boolean late = cfgB("late-joiners", true);
            if (late && playable(p)) join(p, true); // as the skript: someone new to this game is in it
            else if (!late) { // late-joiners off: they watch from the eliminated side (never in the participants' world)
                status.put(id, Status.ELIMINATED);
                names.put(id, p.getName());
                setTeam(p, Status.ELIMINATED);
                showRuleBars(p);
                save();
            }
            return; // in creative or spectator: not in the game (they join when they come back in survival)
        }
        names.put(id, p.getName());
        setTeam(p, s);
        showRuleBars(p);
        deliver(p);
        if (p.hasPermission(ADMIN) && !book.pending.isEmpty()) {
            p.sendMessage(Component.text(text("pending", "{n} rule requests are waiting: /eg status", "{n}", String.valueOf(book.pending.size())), gold()));
        }
    }

    /** What the game owes someone who was away: the Prismatic Edge, a denied Rule Request (only while that game runs). */
    private void deliver(Player p) {
        List<String> mine = owed.remove(p.getUniqueId());
        if (mine == null) return;
        for (String what : mine) {
            if (what.equals("edge")) giveEdge(p);
            else if (what.equals("rule") && running) give(p, ruleRequest());
        }
        save();
    }

    private void owe(UUID id, String what) {
        owed.computeIfAbsent(id, k -> new ArrayList<>()).add(what);
        save();
    }

    /** Combat logging: a participant who leaves while tagged is out. Runs before the combat tag is cleared (MONITOR). */
    @EventHandler(priority = EventPriority.LOW)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        writing.remove(id);
        UUID m = merchantOf.get(id);
        if (m != null) removeMerchant(m);
        BossBar a = huntBars.remove(id), b = huntedBars.remove(id);
        if (a != null) p.hideBossBar(a);
        if (b != null) p.hideBossBar(b);
        for (BossBar bar : ruleBars.values()) p.hideBossBar(bar);
        if (!running) return;
        if (Bukkit.isStopping()) { save(); return; } // a server stop kicks everyone: that's never a combat log
        boolean tagged = plugin.inCombat(p) || hitAt.containsKey(id);
        hitAt.remove(id);
        if (EnergyMath.combatLogEliminates(status.get(id), tagged)) eliminate(id, "logged out in combat");
        else save();
    }

    /** One life: any death of a participant (every cause) takes them out, except inside a Pantheon event. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        if (!running) return;
        Player v = e.getEntity();
        Status vs = status.get(v.getUniqueId());
        if (vs == null) return;
        boolean inEvent = plugin.inPantheonEvent(v);
        if (vs == Status.PARTICIPANT && !inEvent && cfgB("hide-death-messages", true)) e.deathMessage(null); // anonymous
        Player k = v.getKiller();
        if (k != null && !k.equals(v) && participant(k) && vs == Status.PARTICIPANT && !inEvent) {
            kills.merge(k.getUniqueId(), 1, Integer::sum);
            if (EnergyMath.on(rules, Preset.BLOODTHIRST)) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!k.isOnline() || k.isDead()) return;
                    var max = k.getAttribute(Attribute.MAX_HEALTH);
                    if (max != null) k.setHealth(max.getValue());
                    say(k, "bloodthirst", "Bloodthirst: you are healed", bad());
                });
            }
        }
        if (EnergyMath.deathEliminates(vs, inEvent)) eliminate(v.getUniqueId(), "died");
    }

    // ------------------------------------------------------------------ events: separate worlds

    /** The player behind some damage or effect: the damage source's cause, a shooter, a TNT lighter, a pet's owner, a cloud's thrower. */
    private static Player behind(Entity damager, org.bukkit.damage.DamageSource ds) {
        if (ds != null && ds.getCausingEntity() instanceof Player p) return p;
        Player p = CombatRules.attacker(damager);
        if (p != null) return p;
        if (damager instanceof org.bukkit.entity.EvokerFangs f && f.getOwner() instanceof Player o) return o;
        return null;
    }

    /** True when this hit is between the two worlds (GemListener's and the Prismatic Edge's hit effects skip it too). */
    boolean blockedHit(EntityDamageByEntityEvent e) {
        if (!running) return false;
        Entity by = behind(e.getDamager(), e.getDamageSource());
        if (by == null && e.getDamager() instanceof Tameable t) by = t;
        if (by == null) return false;
        if (apart(by, e.getEntity())) return true;
        // truce: no participant hurts another participant
        return EnergyMath.on(rules, Preset.TRUCE) && e.getEntity() instanceof Player v && !by.equals(v) && participant(v)
                && by instanceof Player bp && participant(bp);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent e) {
        if (isMerchantEntity(e.getEntity())) { e.setCancelled(true); return; }
        if (!running) return;
        if (blockedHit(e)) { e.setCancelled(true); return; }
    }

    /** The combat-log window: a real hit by another player (MONITOR, so a blocked hit never counts). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHitLanded(EntityDamageByEntityEvent e) {
        if (!running || !(e.getEntity() instanceof Player v)) return;
        Player by = behind(e.getDamager(), e.getDamageSource());
        if (by == null || by.equals(v)) return;
        long now = System.currentTimeMillis();
        hitAt.put(v.getUniqueId(), now);
        hitAt.put(by.getUniqueId(), now);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onMerchantHurt(EntityDamageEvent e) {
        if (isMerchantEntity(e.getEntity())) e.setCancelled(true);
    }

    /** A projectile from the other world passes through (no hit, no knockback, no arrow stuck in them, no rod pull). */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onProjectile(ProjectileHitEvent e) {
        if (!running || e.getHitEntity() == null) return;
        if (isMerchantEntity(e.getHitEntity())) { e.setCancelled(true); return; }
        if (e.getEntity().getShooter() instanceof Entity shooter && apart(shooter, e.getHitEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onFish(PlayerFishEvent e) {
        if (running && e.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && e.getCaught() != null && apart(e.getPlayer(), e.getCaught())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onKnockback(com.destroystokyo.paper.event.entity.EntityKnockbackByEntityEvent e) {
        if (isMerchantEntity(e.getEntity())) { e.setCancelled(true); return; }
        if (!running) return;
        Entity by = behind(e.getHitBy(), null);
        if (by == null) by = e.getHitBy();
        if (apart(by, e.getEntity())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onSplash(PotionSplashEvent e) {
        if (!running || !(e.getPotion().getShooter() instanceof Entity thrower)) return;
        for (LivingEntity le : e.getAffectedEntities()) if (apart(thrower, le)) e.setIntensity(le, 0);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCloud(AreaEffectCloudApplyEvent e) {
        if (!running) return;
        AreaEffectCloud c = e.getEntity();
        if (c.getSource() instanceof Entity src) e.getAffectedEntities().removeIf(le -> apart(src, le));
    }

    /** A pet never goes for someone in the other world. */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onPetTarget(EntityTargetLivingEntityEvent e) {
        if (running && e.getEntity() instanceof Tameable t && t.isTamed() && e.getTarget() != null && apart(t, e.getTarget())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onIgniteEntity(EntityCombustByEntityEvent e) {
        if (!running) return;
        Entity by = behind(e.getCombuster(), null);
        if (by != null && apart(by, e.getEntity())) e.setCancelled(true);
    }

    // Fire and lava: Bukkit doesn't say who's behind block damage, so the game remembers what players in it put down.

    private static String blockKey(Block b) { return b.getWorld().getUID() + ":" + b.getX() + ":" + b.getY() + ":" + b.getZ(); }

    private void remember(Block b, UUID owner) {
        if (b == null || owner == null || placed.size() > 20_000) return;
        placed.put(blockKey(b), new Placed(owner, System.currentTimeMillis() + cfgI("fire-memory-seconds", 300) * 1000L));
    }

    private UUID placer(Block b) {
        if (b == null) return null;
        Placed pl = placed.get(blockKey(b));
        return pl == null || pl.until() <= System.currentTimeMillis() ? null : pl.owner();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBucket(PlayerBucketEmptyEvent e) {
        if (running && status.containsKey(e.getPlayer().getUniqueId()) && e.getBucket() == Material.LAVA_BUCKET) remember(e.getBlock(), e.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        if (!running) return;
        UUID owner = e.getPlayer() != null ? e.getPlayer().getUniqueId() : placer(e.getIgnitingBlock());
        if (owner == null && e.getIgnitingEntity() != null) { Player p = behind(e.getIgnitingEntity(), null); if (p != null) owner = p.getUniqueId(); }
        if (owner != null && status.containsKey(owner)) remember(e.getBlock(), owner);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSpread(BlockSpreadEvent e) {
        if (running && e.getSource().getType() == Material.FIRE) { UUID o = placer(e.getSource()); if (o != null) remember(e.getBlock(), o); }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        if (running && e.getBlock().getType() == Material.LAVA) { UUID o = placer(e.getBlock()); if (o != null) remember(e.getToBlock(), o); }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockHurt(EntityDamageByBlockEvent e) {
        if (!running) return;
        UUID o = placer(e.getDamager());
        if (o != null && EnergyMath.apart(status.get(o), groupOf(e.getEntity()))) {
            e.setCancelled(true);
            e.getEntity().setFireTicks(0); // and it doesn't keep burning them
        }
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onBlockIgnitesEntity(EntityCombustByBlockEvent e) {
        if (!running || e.getCombuster() == null) return;
        UUID o = placer(e.getCombuster());
        if (o != null && EnergyMath.apart(status.get(o), groupOf(e.getEntity()))) e.setCancelled(true);
    }

    // ------------------------------------------------------------------ the items

    private ItemStack gameItem(Material m, String kind, String nameKey, String nameDef, String loreKey, String loreDef) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(MM.deserialize(cfg().getString("items." + nameKey, nameDef)).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(Component.text(text(loreKey, loreDef, "{minutes}", String.valueOf(cfgI("tracker-minutes", 60))), NamedTextColor.GRAY)
                .decoration(TextDecoration.ITALIC, false)));
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(kItem, PersistentDataType.STRING, kind);
        if (game != null) pdc.set(kGame, PersistentDataType.STRING, game);
        it.setItemMeta(meta);
        return it;
    }

    /** The skript's Player Tracker: a compass, its red-to-dark name in small caps. */
    ItemStack tracker() {
        return gameItem(Material.COMPASS, ITEM_TRACKER, "tracker-name", "<#E30000>ᴘʟᴀʏ<#6B0202>ᴇʀ ᴛʀᴀ<#360000>ᴄᴋᴇʀ",
                "tracker-lore", "Right-click: track a participant for {minutes} minutes");
    }

    /** The skript's Rule Request: a paper, its gold name in small caps. */
    ItemStack ruleRequest() {
        return gameItem(Material.PAPER, ITEM_RULE, "rule-request-name", "<#FFE359>ʀᴜʟ<#E8C517>ᴇ ʀᴇǫᴜᴇꜱᴛ",
                "rule-lore", "Right-click: write a rule for the admins");
    }

    private String kind(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(kItem, PersistentDataType.STRING);
    }

    private boolean current(ItemStack it) {
        return game != null && it != null && it.hasItemMeta() && game.equals(it.getItemMeta().getPersistentDataContainer().get(kGame, PersistentDataType.STRING));
    }

    private String trackerId(ItemStack it) {
        return it == null || !it.hasItemMeta() ? null : it.getItemMeta().getPersistentDataContainer().get(kTracker, PersistentDataType.STRING);
    }

    /** Trackers and Rule Requests from a game that's over (or a used-up tracker) are taken away when seen. */
    private void takeGameItems(Player p) {
        PlayerInventory inv = p.getInventory();
        ItemStack[] c = inv.getContents();
        boolean changed = false;
        for (int i = 0; i < c.length; i++) {
            if (kind(c[i]) == null) continue;
            String tid = trackerId(c[i]);
            if (!running || !current(c[i]) || tid != null && spent.remove(tid)) { inv.setItem(i, null); changed = true; }
        }
        if (changed) say(p, "items-gone", "Items from an Energy Games that's over were taken away", NamedTextColor.GRAY);
    }

    private static void give(Player p, ItemStack it) {
        for (ItemStack left : p.getInventory().addItem(it).values()) p.getWorld().dropItemNaturally(p.getLocation(), left);
    }

    /** /eg give tracker|rule <player>. */
    String giveItem(String what, String who) {
        if (!running) return "The Energy Games aren't running.";
        Player p = Bukkit.getPlayerExact(who);
        if (p == null) return who + " isn't online.";
        if (what.equalsIgnoreCase("tracker")) give(p, tracker());
        else if (what.equalsIgnoreCase("rule")) give(p, ruleRequest());
        else return "Give tracker or rule.";
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack it = e.getItem();
        String k = kind(it);
        if (k == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (e.getHand() == EquipmentSlot.OFF_HAND && kind(p.getInventory().getItemInMainHand()) != null) return; // once per click
        if (!running || !current(it)) { takeGameItems(p); return; }
        if (k.equals(ITEM_TRACKER)) openTracker(p, it, e.getHand());
        else if (k.equals(ITEM_RULE)) beginRule(p);
    }

    // ------------------------------------------------------------------ the Player Tracker

    /** The menu of heads: the other living participants online (an invisible one is a faceless head with a scrambled name). */
    private static final class TrackerMenu implements InventoryHolder {
        final String item;
        final Map<Integer, UUID> slots = new HashMap<>();
        Inventory inv;

        TrackerMenu(String item) { this.item = item; }

        @Override public Inventory getInventory() { return inv; }
    }

    private void openTracker(Player p, ItemStack it, EquipmentSlot hand) {
        if (!participant(p)) { say(p, "tracker-out", "Only participants can track", bad()); return; }
        String id = trackerId(it);
        Tracking mine = trackers.get(p.getUniqueId());
        if (mine != null) {
            if (mine.item.equals(id)) say(p, "tracker-running", "Your tracker is pointing at its target ({time} left)", gold(), "{time}", EnergyMath.clock(mine.left));
            else say(p, "tracker-busy", "You are already tracking someone", bad());
            return;
        }
        if (id == null) {
            id = UUID.randomUUID().toString();
            ItemMeta m = it.getItemMeta();
            m.getPersistentDataContainer().set(kTracker, PersistentDataType.STRING, id);
            it.setItemMeta(m);
            if (hand != null) p.getInventory().setItem(hand, it);
        }
        List<UUID> targets = new ArrayList<>();
        List<UUID> online = new ArrayList<>();
        for (Player o : Bukkit.getOnlinePlayers()) online.add(o.getUniqueId());
        targets.addAll(EnergyMath.trackerTargets(p.getUniqueId(), status, online));
        if (targets.isEmpty()) { say(p, "tracker-nobody", "There is nobody to track", bad()); return; }
        TrackerMenu menu = new TrackerMenu(id);
        int size = Math.min(54, ((targets.size() + 8) / 9) * 9);
        menu.inv = Bukkit.createInventory(menu, size, Component.text(text("tracker-menu", "Select a target"), cyan()));
        int slot = 0;
        for (UUID t : targets) {
            if (slot >= size) break;
            Player o = Bukkit.getPlayer(t);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            SkullMeta sm = (SkullMeta) head.getItemMeta();
            boolean hidden = plugin.nameHidden(o);
            if (!hidden) sm.setOwningPlayer(o); // invisible: faceless
            sm.displayName(plugin.shownNameComponent(o).color(NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            sm.lore(List.of(Component.text(text("tracker-head", "Click to track this player"), NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
            head.setItemMeta(sm);
            menu.inv.setItem(slot, head);
            menu.slots.put(slot, t);
            slot++;
        }
        p.openInventory(menu.inv);
    }

    private void pick(Player p, TrackerMenu menu, UUID target) {
        Player t = Bukkit.getPlayer(target);
        if (t == null || status.get(target) != Status.PARTICIPANT) { say(p, "tracker-gone", "That player can't be tracked any more", bad()); return; }
        if (!participant(p) || trackers.containsKey(p.getUniqueId())) return;
        int slot = trackerSlot(p, menu.item);
        if (slot < 0) return; // the compass left their inventory
        ItemStack item = p.getInventory().getItem(slot);
        ItemMeta m = item.getItemMeta();
        m.setEnchantmentGlintOverride(true); // the skript's enchant glint, without a fake enchant
        item.setItemMeta(m);
        p.getInventory().setItem(slot, item);
        long total = cfgI("tracker-minutes", 60) * 60_000L;
        trackers.put(p.getUniqueId(), new Tracking(target, menu.item, total, total));
        p.setCompassTarget(t.getLocation());
        say(p, "tracker-started", "Your tracker now points at {player} for {time}", gold(), "{player}", name(t), "{time}", EnergyMath.clock(total));
        GemSounds.playTo(plugin, "energy-games.track", p);
        say(t, "tracked", "You are being tracked", bad());
        GemSounds.playTo(plugin, "energy-games.tracked", t);
        log("TRACK " + p.getName() + " -> " + t.getName());
        save();
    }

    /** The slot of the tracker with this id in the player's inventory, or -1. */
    private int trackerSlot(Player p, String id) {
        ItemStack[] c = p.getInventory().getContents();
        for (int i = 0; i < c.length; i++) if (c[i] != null && id.equals(trackerId(c[i]))) return i;
        return -1;
    }

    /** Every 10 ticks: one pass over every tracker (counts down, points the compass, ends it, the two boss bars). */
    private void tickTrackers(long dt) {
        Map<UUID, Long> huntedLeft = new HashMap<>();
        for (Iterator<Map.Entry<UUID, Tracking>> it = trackers.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, Tracking> e = it.next();
            Tracking tr = e.getValue();
            Player owner = Bukkit.getPlayer(e.getKey()), target = Bukkit.getPlayer(tr.target);
            tr.left = EnergyMath.trackerLeft(tr.left, dt, owner != null, target != null); // a target who logged out pauses it
            EnergyMath.TrackerEnd end = EnergyMath.trackerEnds(tr.left, status.get(tr.target), running);
            if (end != null) { it.remove(); endTracking(e.getKey(), tr, end, true); continue; }
            if (owner == null) continue;
            BossBar hb = huntBars.computeIfAbsent(e.getKey(), k -> { BossBar b = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS); owner.showBossBar(b); return b; });
            if (target == null) {
                hb.name(Component.text(text("hunt-paused", "Tracking: target offline (paused) {time}", "{time}", EnergyMath.clock(tr.left)), NamedTextColor.GRAY));
                continue;
            }
            if (target.getWorld().equals(owner.getWorld())) owner.setCompassTarget(target.getLocation());
            hb.name(Component.text(text("hunt", "Tracking {player} {time}", "{player}", name(target), "{time}", EnergyMath.clock(tr.left)), bad()));
            hb.progress(EnergyMath.progress(tr.left, tr.total));
            huntedLeft.merge(tr.target, tr.left, Math::max);
        }
        for (Iterator<Map.Entry<UUID, BossBar>> it = huntBars.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, BossBar> e = it.next();
            if (trackers.containsKey(e.getKey())) continue;
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) p.hideBossBar(e.getValue());
            it.remove();
        }
        // The target sees that they're tracked and for how long, never by whom.
        for (Map.Entry<UUID, Long> e : huntedLeft.entrySet()) {
            Player t = Bukkit.getPlayer(e.getKey());
            if (t == null) continue;
            BossBar b = huntedBars.computeIfAbsent(e.getKey(), k -> { BossBar nb = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10); t.showBossBar(nb); return nb; });
            b.name(Component.text(text("hunted", "You are being tracked {time}", "{time}", EnergyMath.clock(e.getValue())), bad()));
            b.progress(EnergyMath.progress(e.getValue(), cfgI("tracker-minutes", 60) * 60_000L));
        }
        for (Iterator<Map.Entry<UUID, BossBar>> it = huntedBars.entrySet().iterator(); it.hasNext();) {
            Map.Entry<UUID, BossBar> e = it.next();
            if (huntedLeft.containsKey(e.getKey())) continue;
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) p.hideBossBar(e.getValue());
            it.remove();
        }
    }

    /** A tracker is over: the compass is used up (time, or its target is out); its bar goes. */
    private void endTracking(UUID ownerId, Tracking tr, EnergyMath.TrackerEnd why, boolean tell) {
        Player owner = Bukkit.getPlayer(ownerId);
        if (owner != null) {
            int slot = trackerSlot(owner, tr.item);
            if (slot >= 0) owner.getInventory().setItem(slot, null); // used up
            owner.setCompassTarget(owner.getWorld().getSpawnLocation());
            BossBar b = huntBars.remove(ownerId);
            if (b != null) owner.hideBossBar(b);
            if (tell) {
                if (why == EnergyMath.TrackerEnd.TIME) say(owner, "tracker-expired", "Your tracker has expired", bad());
                else if (why == EnergyMath.TrackerEnd.TARGET_OUT) say(owner, "tracker-target-out", "Your target is out of the game; your tracker is used up", gold());
            }
        } else spent.add(tr.item);
        save();
    }

    // ------------------------------------------------------------------ the Energy Merchant

    /** /eg trade: the Energy Merchant appears in front of the player and opens its trades. */
    String trade(Player p) {
        if (!running) return text("not-running", "The Energy Games aren't running");
        if (!participant(p)) return text("trade-out", "Only participants can trade");
        if (merchantOf.containsKey(p.getUniqueId())) return text("trade-open", "Your Energy Merchant is already here");
        long now = System.currentTimeMillis(), ready = tradeReady.getOrDefault(p.getUniqueId(), 0L);
        if (ready > now) return text("trade-cooldown", "The Energy Merchant comes back in {s} s", "{s}", String.valueOf((ready - now + 999) / 1000));
        tradeReady.put(p.getUniqueId(), now + cfgI("trade-cooldown-seconds", 30) * 1000L);
        Location at = p.getLocation();
        Vector dir = at.getDirection().setY(0);
        if (dir.lengthSquared() < 1e-6) dir = new Vector(0, 0, 1);
        dir.normalize();
        Location spot = at.clone().add(dir.clone().multiply(1.2));
        spot.setDirection(dir.clone().multiply(-1)); // facing the player
        Vector nudge = dir.clone().multiply(0.4); // the skript's push forward
        Villager v = p.getWorld().spawn(spot, Villager.class, vl -> {
            vl.setPersistent(false); // never saved: a crash or stop can't leave it behind
            vl.setInvulnerable(true);
            vl.setSilent(true);
            vl.setCollidable(false);
            vl.setAware(false); // no wandering, no work, but it still falls and takes the nudge
            vl.setProfession(Villager.Profession.TOOLSMITH);
            vl.setVillagerLevel(5);
            vl.setVillagerExperience(250);
            vl.customName(MM.deserialize(cfg().getString("items.merchant-name", "<gold>ᴇɴᴇʀɢʏ ᴍᴇʀᴄʜᴀɴᴛ")));
            vl.setCustomNameVisible(true);
            vl.getPersistentDataContainer().set(kMerchant, PersistentDataType.STRING, p.getUniqueId().toString());
            vl.setRecipes(recipes());
        });
        v.setVelocity(nudge);
        merchantOf.put(p.getUniqueId(), v.getUniqueId());
        merchantUntil.put(v.getUniqueId(), now + cfgI("merchant-seconds", 60) * 1000L);
        GemSounds.playTo(plugin, "energy-games.merchant", p);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (v.isValid() && p.isOnline()) p.openMerchant(v, true);
            else removeMerchant(v.getUniqueId());
        }, 5L);
        return null;
    }

    private int trackerCost() { return EnergyMath.cost(cfgI("costs.tracker", 3), EnergyMath.on(rules, Preset.FREE_TRACKER)); }

    private int ruleCost() { return EnergyMath.cost(cfgI("costs.rule-request", 2), false); }

    /** The two trades; the price shows as Energy Bottles (or "free"), but the payment is taken by hand (onTradeClick). */
    private List<MerchantRecipe> recipes() {
        List<MerchantRecipe> out = new ArrayList<>();
        out.add(recipe(tracker(), trackerCost()));
        out.add(recipe(ruleRequest(), ruleCost()));
        return out;
    }

    private MerchantRecipe recipe(ItemStack result, int cost) {
        MerchantRecipe r = new MerchantRecipe(result, 0, 999_999, false, 0, 0f);
        ItemStack price;
        if (cost <= 0) {
            price = new ItemStack(Material.GOLD_NUGGET);
            ItemMeta m = price.getItemMeta();
            m.displayName(Component.text(text("free", "Free"), gold()).decoration(TextDecoration.ITALIC, false));
            price.setItemMeta(m);
        } else {
            price = plugin.gems().createEnergyBottle();
            price.setAmount(Math.min(64, cost));
        }
        r.addIngredient(price);
        r.setIgnoreDiscounts(true);
        return r;
    }

    private boolean isMerchant(Entity e) { return e instanceof Villager && e.getPersistentDataContainer().has(kMerchant, PersistentDataType.STRING); }

    private boolean isMerchantEntity(Entity e) { return e != null && isMerchant(e); }

    private UUID merchantOwner(Entity e) {
        String s = e.getPersistentDataContainer().get(kMerchant, PersistentDataType.STRING);
        try { return s == null ? null : UUID.fromString(s); } catch (IllegalArgumentException ex) { return null; }
    }

    private void removeMerchant(UUID villager) {
        merchantUntil.remove(villager);
        merchantOf.values().removeIf(v -> v.equals(villager));
        Entity e = Bukkit.getEntity(villager);
        if (e == null) return;
        if (e instanceof Villager vl && vl.getTrader() != null) vl.getTrader().closeInventory();
        e.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, e.getLocation().add(0, 1, 0), 12, 0.3, 0.5, 0.3, 0);
        e.remove();
    }

    /** Nobody else can trade with (or touch) someone's Energy Merchant; its owner only through the menu it opened. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onTouchMerchant(PlayerInteractEntityEvent e) {
        if (isMerchant(e.getRightClicked())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMerchantVanilla(PlayerTradeEvent e) {
        if (isMerchant(e.getVillager())) e.setCancelled(true); // the payment is taken by hand (onTradeClick)
    }

    /** Buying: a click on the result takes the bottles (from the trade slots, then the inventory) and gives the item. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onTradeClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (top.getHolder() instanceof TrackerMenu menu) {
            e.setCancelled(true);
            if (e.getClickedInventory() != top || !(e.getWhoClicked() instanceof Player p)) return;
            UUID t = menu.slots.get(e.getSlot());
            if (t == null) return;
            Bukkit.getScheduler().runTask(plugin, () -> { p.closeInventory(); pick(p, menu, t); });
            return;
        }
        if (!(top instanceof MerchantInventory mi) || !(mi.getMerchant() instanceof Villager v) || !isMerchant(v)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getRawSlot() != 2) {
            if (e.isShiftClick() && e.getClickedInventory() != top) return; // shift-moving bottles into the slots is fine
            return;
        }
        e.setCancelled(true);
        if (!running || !participant(p) || !p.getUniqueId().equals(merchantOwner(v))) return;
        int idx = mi.getSelectedRecipeIndex();
        boolean wantTracker = idx == 0;
        int cost = wantTracker ? trackerCost() : ruleCost();
        if (count(p, mi) < cost) {
            say(p, "trade-poor", "You need {n} Energy Bottles (/bliss withdraw)", bad(), "{n}", String.valueOf(cost));
            return;
        }
        take(p, mi, cost);
        give(p, wantTracker ? tracker() : ruleRequest());
        say(p, "bought", "Bought: {item}", gold(), "{item}", text(wantTracker ? "item-tracker" : "item-rule", wantTracker ? "Player Tracker" : "Rule Request"));
        GemSounds.playTo(plugin, "energy-games.buy", p);
        log("BUY " + p.getName() + " " + (wantTracker ? "tracker" : "rule") + " for " + cost);
        v.setRecipes(recipes()); // free-tracker might have started or ended
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMenuDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof TrackerMenu) e.setCancelled(true);
    }

    private boolean bottle(ItemStack it) { return it != null && "energybottle".equals(plugin.gems().getKind(it)); }

    /** Energy Bottles the player has: in the two trade slots and anywhere in their inventory (any bottle, old or new). */
    private int count(Player p, MerchantInventory mi) {
        int n = 0;
        for (int s = 0; s < 2; s++) if (bottle(mi.getItem(s))) n += mi.getItem(s).getAmount();
        for (ItemStack it : p.getInventory().getContents()) if (bottle(it)) n += it.getAmount();
        return n;
    }

    private void take(Player p, MerchantInventory mi, int cost) {
        int need = cost;
        for (int s = 0; s < 2 && need > 0; s++) {
            ItemStack it = mi.getItem(s);
            if (!bottle(it)) continue;
            int use = Math.min(need, it.getAmount());
            it.setAmount(it.getAmount() - use);
            mi.setItem(s, it.getAmount() <= 0 ? null : it);
            need -= use;
        }
        ItemStack[] c = p.getInventory().getContents();
        for (int i = 0; i < c.length && need > 0; i++) {
            if (!bottle(c[i])) continue;
            int use = Math.min(need, c[i].getAmount());
            c[i].setAmount(c[i].getAmount() - use);
            p.getInventory().setItem(i, c[i].getAmount() <= 0 ? null : c[i]);
            need -= use;
        }
    }

    /** Closing the merchant's menu sends it away (the bottles left in its slots come back to the player as usual). */
    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory() instanceof MerchantInventory mi && mi.getMerchant() instanceof Villager v && isMerchant(v)) {
            Bukkit.getScheduler().runTask(plugin, () -> removeMerchant(v.getUniqueId()));
        }
    }

    @EventHandler
    public void onLoad(EntitiesLoadEvent e) {
        for (Entity en : e.getEntities()) if (isMerchant(en) && !merchantUntil.containsKey(en.getUniqueId())) en.remove();
    }

    // ------------------------------------------------------------------ rule requests

    private void beginRule(Player p) {
        if (book.pending.values().stream().anyMatch(r -> r.player().equals(p.getUniqueId()))) {
            say(p, "rule-waiting", "Your last rule is still waiting for the admins", bad());
            return;
        }
        writing.put(p.getUniqueId(), System.currentTimeMillis() + cfgI("rule-request-seconds", 60) * 1000L);
        say(p, "rule-type", "Type your rule in chat (or cancel)", gold());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        if (!writing.containsKey(id)) return;
        e.setCancelled(true); // never shown in chat
        String typed = PLAIN.serialize(e.message());
        Bukkit.getScheduler().runTask(plugin, () -> submitRule(e.getPlayer(), typed));
    }

    private void submitRule(Player p, String typed) {
        if (writing.remove(p.getUniqueId()) == null || !p.isOnline()) return;
        if (EnergyMath.cancels(typed)) { say(p, "rule-cancelled", "Cancelled: you keep your Rule Request", NamedTextColor.GRAY); return; }
        String text = EnergyMath.clean(typed);
        if (text.isEmpty()) { say(p, "rule-empty", "That rule was empty", bad()); return; }
        if (!running) return;
        ItemStack[] c = p.getInventory().getContents();
        int slot = -1;
        for (int i = 0; i < c.length; i++) if (ITEM_RULE.equals(kind(c[i])) && current(c[i])) { slot = i; break; }
        if (slot < 0) { say(p, "rule-no-paper", "You need a Rule Request", bad()); return; }
        ItemStack paper = c[slot];
        paper.setAmount(paper.getAmount() - 1); // used up when submitted; a denied request gives it back
        p.getInventory().setItem(slot, paper.getAmount() <= 0 ? null : paper);
        Request r = book.submit(p.getUniqueId(), p.getName(), text, System.currentTimeMillis());
        log("REQUEST #" + r.id() + " " + p.getName() + ": " + r.text());
        say(p, "rule-sent", "Sent to the admins", gold());
        Component msg = Component.text(text("rule-admin", "Rule request #{id} from {player}: ", "{id}", String.valueOf(r.id()), "{player}", p.getName()), gold())
                .append(Component.text(r.text(), NamedTextColor.WHITE)).append(Component.text("  "))
                .append(button("[APPROVE]", NamedTextColor.GREEN, "/eg rule approve " + r.id(), true, "Approve and announce it"))
                .append(Component.text(" "))
                .append(button("[DENY]", NamedTextColor.RED, "/eg rule deny " + r.id(), true, "Deny it (the paper goes back)"))
                .append(Component.text(" "))
                .append(button("[AS PRESET]", NamedTextColor.GOLD, "/eg rule approve " + r.id() + " ", false, "Approve and start a preset: <preset> [minutes]"));
        for (Player o : Bukkit.getOnlinePlayers()) if (o.hasPermission(ADMIN)) { o.sendMessage(msg); GemSounds.playTo(plugin, "energy-games.request", o); }
        save();
    }

    private static Component button(String label, NamedTextColor c, String command, boolean run, String hover) {
        return Component.text(label, c, TextDecoration.BOLD)
                .clickEvent(run ? ClickEvent.runCommand(command) : ClickEvent.suggestCommand(command))
                .hoverEvent(HoverEvent.showText(Component.text(hover, NamedTextColor.GRAY)));
    }

    /** /eg rule approve <id> [preset [minutes]] [gem]: announced Kogane-style; a preset starts with it. */
    String approve(String admin, int id, String[] preset) {
        if (!running) return "The Energy Games aren't running.";
        if (!book.pending.containsKey(id)) return "There is no rule request #" + id + " waiting.";
        if (preset != null && preset.length > 0) {
            String err = checkPreset(preset);
            if (err != null) return err;
        }
        Request r = book.approve(id);
        announce(r.text());
        log("APPROVED #" + id + " by " + admin + ": " + r.text());
        say(Bukkit.getPlayer(r.player()), "rule-approved", "Your rule was approved", gold());
        if (preset != null && preset.length > 0) addPreset(admin, preset, false);
        save();
        return null;
    }

    String deny(String admin, int id) {
        if (!running) return "The Energy Games aren't running.";
        Request r = book.deny(id);
        if (r == null) return "There is no rule request #" + id + " waiting.";
        Player p = Bukkit.getPlayer(r.player());
        if (p != null) { give(p, ruleRequest()); say(p, "rule-denied", "Your rule was denied; your Rule Request is back", bad()); }
        else owe(r.player(), "rule");
        log("DENIED #" + id + " by " + admin + ": " + r.text());
        save();
        return null;
    }

    /** A new rule for everyone: the title "ɴᴇᴡ ʀᴜʟᴇ" and the rule in chat, gold. */
    private void announce(String rule) {
        Title t = Title.title(Component.text(text("new-rule", "New rule"), gold()), Component.text(rule, NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(800)));
        Component chat = Component.text(text("new-rule", "New rule") + ": ", gold(), TextDecoration.BOLD).append(Component.text(rule, gold()).decoration(TextDecoration.BOLD, false));
        for (Player p : Bukkit.getOnlinePlayers()) { p.showTitle(t); p.sendMessage(chat); GemSounds.playTo(plugin, "energy-games.rule", p); }
    }

    /** /eg rules: every rule added this game, and the presets running now. */
    List<String> rulesList() {
        List<String> out = new ArrayList<>();
        if (!running) { out.add("The Energy Games aren't running."); return out; }
        if (book.approved.isEmpty() && rules.isEmpty()) out.add(text("no-rules", "No rules have been added this game"));
        int i = 1;
        for (String r : book.approved) out.add(i++ + ". " + r);
        for (Active a : rules.values()) out.add("• " + presetName(a) + " (" + EnergyMath.clock(a.leftMs) + ")");
        return out;
    }

    // ------------------------------------------------------------------ preset rules

    private String presetName(Active a) {
        String n = cfg().getString("presets." + a.preset.id + ".name", defaultName(a.preset));
        return text("preset-" + a.preset.id, n, "{gem}", a.arg == null ? "" : GemNames.tx(cap(a.arg)));
    }

    private static String cap(String s) { return s.isEmpty() ? s : s.substring(0, 1).toUpperCase(Locale.ROOT) + s.substring(1).toLowerCase(Locale.ROOT); }

    private static String defaultName(Preset p) {
        return switch (p) {
            case GLOWING -> "Every participant glows";
            case DOUBLE_ENERGY -> "Double energy: kills give +2";
            case FREE_TRACKER -> "Trackers are free";
            case REVEAL_LEADER -> "The energy leader is revealed";
            case TRUCE -> "Truce: participants can't hurt each other";
            case NO_GEMS -> "No gem powers";
            case BAN_GEM -> "{gem} is banned";
            case BLOODTHIRST -> "Bloodthirst: a kill heals you to full";
        };
    }

    /** What's wrong with "<preset> [minutes] [gem]" (or "ban-gem <gem> [minutes]"), or null. */
    private String checkPreset(String[] a) {
        Preset p = Preset.of(a[0]);
        if (p == null) return "Unknown preset: " + a[0] + " (" + String.join(", ", Preset.ids()) + ").";
        if (p == Preset.BAN_GEM) {
            if (a.length < 2) return "Usage: ban-gem <gem> [minutes].";
            if (gemType(a[1]) == null) return "Not a standard gem: " + a[1] + ".";
        }
        String minutes = p == Preset.BAN_GEM ? (a.length >= 3 ? a[2] : null) : (a.length >= 2 ? a[1] : null);
        if (minutes != null) {
            try { if (Double.parseDouble(minutes) <= 0) return "Minutes must be more than 0."; } catch (NumberFormatException e) { return "Not a number of minutes: " + minutes + "."; }
        }
        return null;
    }

    private static GemType gemType(String s) {
        for (GemType t : GemType.values()) if (!t.isMythic() && t.name().equalsIgnoreCase(s)) return t;
        return null;
    }

    /** /eg rule add <preset> [minutes] (ban-gem <gem> [minutes]). */
    String addPreset(String admin, String[] a, boolean announce) {
        if (!running) return "The Energy Games aren't running.";
        String err = checkPreset(a);
        if (err != null) return err;
        Preset p = Preset.of(a[0]);
        String arg = p == Preset.BAN_GEM ? gemType(a[1]).name().toLowerCase(Locale.ROOT) : null;
        String minutes = p == Preset.BAN_GEM ? (a.length >= 3 ? a[2] : null) : (a.length >= 2 ? a[1] : null);
        double min = minutes != null ? Double.parseDouble(minutes) : cfg().getDouble("presets." + p.id + ".minutes", 10);
        Active act = EnergyMath.start(rules, p, arg, (long) (min * 60_000L));
        if (p == Preset.REVEAL_LEADER) { revealLeft = cfgI("reveal-leader-minutes", 5) * 60_000L; revealLeader(); }
        if (announce) announce(presetName(act));
        updateRuleBar(act.key(), act);
        for (Player o : Bukkit.getOnlinePlayers()) showRuleBars(o);
        for (UUID v : merchantOf.values()) { Entity e = Bukkit.getEntity(v); if (e instanceof Villager vl) vl.setRecipes(recipes()); }
        log("PRESET " + act.key() + " " + min + " min by " + admin);
        save();
        return null;
    }

    /** /eg rule end <preset> [gem]. */
    String endPreset(String[] a) {
        if (!running) return "The Energy Games aren't running.";
        Preset p = Preset.of(a[0]);
        if (p == null) return "Unknown preset: " + a[0] + ".";
        List<Active> gone = new ArrayList<>();
        for (Iterator<Active> it = rules.values().iterator(); it.hasNext();) {
            Active x = it.next();
            if (x.preset != p) continue;
            if (p == Preset.BAN_GEM && a.length >= 2 && !a[1].equalsIgnoreCase(x.arg)) continue;
            gone.add(x);
            it.remove();
        }
        if (gone.isEmpty()) return p.id + " isn't running.";
        for (Active x : gone) ruleEnded(x, true);
        save();
        return null;
    }

    private void ruleEnded(Active a, boolean tell) {
        BossBar b = ruleBars.remove(a.key());
        if (b != null) for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(b);
        if (tell) Bukkit.broadcast(Component.text(text("rule-ended", "Rule over: {rule}", "{rule}", presetName(a)), NamedTextColor.GRAY));
        for (UUID v : merchantOf.values()) { Entity e = Bukkit.getEntity(v); if (e instanceof Villager vl) vl.setRecipes(recipes()); }
        log("PRESET END " + a.key());
        save();
    }

    private void updateRuleBar(String key, Active a) {
        BossBar b = ruleBars.computeIfAbsent(key, k -> BossBar.bossBar(Component.empty(), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS));
        b.name(Component.text(presetName(a) + "  " + EnergyMath.clock(a.leftMs), gold()));
        double total = cfg().getDouble("presets." + a.preset.id + ".minutes", 10) * 60_000L;
        b.progress(EnergyMath.progress(a.leftMs, (long) Math.max(total, a.leftMs)));
    }

    private void showRuleBars(Player p) {
        for (Map.Entry<String, Active> e : rules.entrySet()) { updateRuleBar(e.getKey(), e.getValue()); p.showBossBar(ruleBars.get(e.getKey())); }
    }

    private void hideBars() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            for (BossBar b : ruleBars.values()) p.hideBossBar(b);
            BossBar a = huntBars.get(p.getUniqueId()), b = huntedBars.get(p.getUniqueId());
            if (a != null) p.hideBossBar(a);
            if (b != null) p.hideBossBar(b);
        }
        ruleBars.clear();
        huntBars.clear();
        huntedBars.clear();
    }

    // ------------------------------------------------------------------ /eg status

    List<String> statusLines() {
        List<String> out = new ArrayList<>();
        if (!running) { out.add("The Energy Games aren't running." + (edgeAwarded ? " (A Prismatic Edge was given out before: /eg start force.)" : "")); return out; }
        refreshEnergy();
        List<String> alive = new ArrayList<>(), out2 = new ArrayList<>();
        for (Map.Entry<UUID, Status> e : status.entrySet()) {
            String n = nameOf(e.getKey()) + (Bukkit.getPlayer(e.getKey()) == null ? " (offline)" : "") + " " + energy.getOrDefault(e.getKey(), 0) + "e"
                    + (kills.getOrDefault(e.getKey(), 0) > 0 ? " " + kills.get(e.getKey()) + "k" : "");
            (e.getValue() == Status.PARTICIPANT ? alive : out2).add(n);
        }
        out.add("Participants (" + alive.size() + "): " + (alive.isEmpty() ? "none" : String.join(", ", alive)));
        out.add("Eliminated (" + out2.size() + "): " + (out2.isEmpty() ? "none" : String.join(", ", out2)));
        List<String> act = new ArrayList<>();
        for (Active a : rules.values()) act.add(a.key() + " " + EnergyMath.clock(a.leftMs));
        out.add("Active rules: " + (act.isEmpty() ? "none" : String.join(", ", act)));
        out.add("Approved rules: " + book.approved.size() + ", waiting: " + book.pending.size() + ", trackers running: " + trackers.size());
        for (Request r : book.pending.values()) out.add("  #" + r.id() + " " + r.name() + ": " + r.text());
        return out;
    }

    /** Names for tab completion: participants and eliminated. */
    List<String> names(Status s) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<UUID, Status> e : status.entrySet()) if (s == null || e.getValue() == s) out.add(nameOf(e.getKey()));
        return out;
    }

    List<String> runningPresets() {
        List<String> out = new ArrayList<>();
        for (Active a : rules.values()) if (!out.contains(a.preset.id)) out.add(a.preset.id);
        return out;
    }

    List<Integer> pendingIds() { return new ArrayList<>(book.pending.keySet()); }

    // ------------------------------------------------------------------ saving

    private void log(String line) {
        try (PrintWriter w = new PrintWriter(new FileWriter(logFile, true))) {
            w.println("[" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + "] " + line);
        } catch (IOException ex) {
            plugin.getLogger().warning("Couldn't write energy-games.log: " + ex.getMessage());
        }
    }

    void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("running", running);
        y.set("game", game);
        y.set("edge-awarded", edgeAwarded);
        y.set("reveal-left", revealLeft);
        for (Map.Entry<UUID, Status> e : status.entrySet()) {
            String b = "players." + e.getKey() + ".";
            y.set(b + "status", e.getValue().name());
            y.set(b + "name", names.get(e.getKey()));
            y.set(b + "kills", kills.getOrDefault(e.getKey(), 0));
            y.set(b + "energy", energy.getOrDefault(e.getKey(), 0));
            if (prevTeams.containsKey(e.getKey())) y.set(b + "team", prevTeams.get(e.getKey()));
        }
        for (Active a : rules.values()) {
            String b = "rules." + a.key() + ".";
            y.set(b + "preset", a.preset.id);
            y.set(b + "arg", a.arg);
            y.set(b + "left", a.leftMs);
        }
        y.set("approved", new ArrayList<>(book.approved));
        y.set("next-request", book.next);
        for (Request r : book.pending.values()) {
            String b = "requests." + r.id() + ".";
            y.set(b + "player", r.player().toString());
            y.set(b + "name", r.name());
            y.set(b + "text", r.text());
            y.set(b + "at", r.at());
        }
        for (Map.Entry<UUID, Tracking> e : trackers.entrySet()) {
            String b = "trackers." + e.getKey() + ".";
            y.set(b + "target", e.getValue().target.toString());
            y.set(b + "item", e.getValue().item);
            y.set(b + "left", e.getValue().left);
            y.set(b + "total", e.getValue().total);
        }
        for (Map.Entry<UUID, List<String>> e : owed.entrySet()) y.set("owed." + e.getKey(), e.getValue());
        y.set("spent", new ArrayList<>(spent));
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("Couldn't save energy-games.yml: " + ex.getMessage());
        }
    }

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        running = y.getBoolean("running", false);
        game = y.getString("game");
        edgeAwarded = y.getBoolean("edge-awarded", false);
        revealLeft = y.getLong("reveal-left", cfgI("reveal-leader-minutes", 5) * 60_000L);
        ConfigurationSection ps = y.getConfigurationSection("players");
        if (ps != null) for (String k : ps.getKeys(false)) {
            UUID id = uuid(k);
            Status s = Status.of(ps.getString(k + ".status"));
            if (id == null || s == null) continue;
            status.put(id, s);
            String n = ps.getString(k + ".name");
            if (n != null) names.put(id, n);
            kills.put(id, ps.getInt(k + ".kills", 0));
            energy.put(id, ps.getInt(k + ".energy", 0));
            String t = ps.getString(k + ".team");
            if (t != null) prevTeams.put(id, t);
        }
        ConfigurationSection rs = y.getConfigurationSection("rules");
        if (rs != null) for (String k : rs.getKeys(false)) {
            Preset p = Preset.of(rs.getString(k + ".preset"));
            if (p != null) EnergyMath.start(rules, p, rs.getString(k + ".arg"), rs.getLong(k + ".left", 0));
        }
        book.approved.addAll(y.getStringList("approved"));
        book.next = Math.max(1, y.getInt("next-request", 1));
        ConfigurationSection qs = y.getConfigurationSection("requests");
        if (qs != null) for (String k : qs.getKeys(false)) {
            UUID pl = uuid(qs.getString(k + ".player"));
            if (pl == null) continue;
            try {
                int id = Integer.parseInt(k);
                book.pending.put(id, new Request(id, pl, qs.getString(k + ".name", "?"), qs.getString(k + ".text", ""), qs.getLong(k + ".at")));
                book.next = Math.max(book.next, id + 1);
            } catch (NumberFormatException ignored) { }
        }
        ConfigurationSection ts = y.getConfigurationSection("trackers");
        if (ts != null) for (String k : ts.getKeys(false)) {
            UUID owner = uuid(k), target = uuid(ts.getString(k + ".target"));
            String item = ts.getString(k + ".item");
            if (owner != null && target != null && item != null) trackers.put(owner, new Tracking(target, item, ts.getLong(k + ".left"), ts.getLong(k + ".total", ts.getLong(k + ".left"))));
        }
        ConfigurationSection os = y.getConfigurationSection("owed");
        if (os != null) for (String k : os.getKeys(false)) { UUID id = uuid(k); if (id != null) owed.put(id, new ArrayList<>(os.getStringList(k))); }
        spent.addAll(y.getStringList("spent"));
        if (running && game == null) running = false;
    }

    private static UUID uuid(String s) {
        try { return s == null ? null : UUID.fromString(s); } catch (IllegalArgumentException e) { return null; }
    }
}
