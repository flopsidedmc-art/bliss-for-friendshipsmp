package dev.soulbound;

import dev.soulbound.EnergyMath.Active;
import dev.soulbound.EnergyMath.Preset;
import dev.soulbound.EnergyMath.Status;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.entity.EntityDamageEvent;
import org.junit.jupiter.api.Test;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The Energy Games (events.energy-games): one life, the two separate worlds, the merchant, trackers, rule requests,
 * the preset rules, the winner, and the save. Server behaviour is checked through EnergyMath and the source itself.
 */
class EnergyGamesTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static String section(String s, String from, String to) {
        int a = s.indexOf(from);
        assertTrue(a >= 0, from);
        int b = s.indexOf(to, a + from.length());
        return s.substring(a, b < 0 ? s.length() : b);
    }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    private static final UUID A = new UUID(0, 1), B = new UUID(0, 2), C = new UUID(0, 3), D = new UUID(0, 4);

    private static Map<UUID, Status> game(Status... s) {
        Map<UUID, Status> m = new LinkedHashMap<>();
        UUID[] ids = {A, B, C, D};
        for (int i = 0; i < s.length; i++) m.put(ids[i], s[i]);
        return m;
    }

    // ------------------------------------------------------------------ one life

    @Test void everyKindOfDeathEliminatesAParticipant() throws Exception {
        for (EntityDamageEvent.DamageCause cause : EntityDamageEvent.DamageCause.values()) {
            assertTrue(EnergyMath.deathEliminates(Status.PARTICIPANT, false), cause + ": a participant is out");
        }
        assertFalse(EnergyMath.deathEliminates(Status.ELIMINATED, false), "already out");
        assertFalse(EnergyMath.deathEliminates(null, false), "not in the game");
        assertFalse(EnergyMath.deathEliminates(Status.PARTICIPANT, true), "a Pantheon event's death is the event's own");
        String death = section(read("EnergyGames.java"), "public void onDeath(PlayerDeathEvent e)", "// ------------------------------------------------------------------ events: separate worlds");
        assertFalse(death.contains("getCause"), "no cause is ever left out: players, mobs, falling, lava, anything");
        assertFalse(death.contains("getKiller() == null") || death.contains("killer == null) return"), "a death without a killer counts too");
        assertTrue(death.contains("if (EnergyMath.deathEliminates(vs, inEvent)) eliminate(v.getUniqueId(), \"died\");"));
        assertTrue(death.contains("e.deathMessage(null)"), "the death message would name them");
    }

    @Test void theEliminationBroadcastIsAnonymous() throws Exception {
        String elim = section(read("EnergyGames.java"), "void eliminate(UUID id, String why) {", "/** /eg revive");
        assertTrue(elim.contains("line(\"eliminated\", \"A player has been eliminated ({left} remain)\""));
        String broadcast = elim.substring(elim.indexOf("Bukkit.broadcast("), elim.indexOf(";", elim.indexOf("Bukkit.broadcast(")));
        assertFalse(broadcast.contains("getName") || broadcast.contains("nameOf") || broadcast.contains("{player}"), "never named");
        assertEquals("ᴀ ᴘʟᴀʏᴇʀ ʜᴀꜱ ʙᴇᴇɴ ᴇʟɪᴍɪɴᴀᴛᴇᴅ (3 ʀᴇᴍᴀɪɴ)", SmallCaps.of("A player has been eliminated (") + "3" + SmallCaps.of(" remain)"));
    }

    @Test void combatLogging() throws Exception {
        assertTrue(EnergyMath.combatLogEliminates(Status.PARTICIPANT, true), "tagged: out");
        assertFalse(EnergyMath.combatLogEliminates(Status.PARTICIPANT, false), "out of combat: still in");
        assertFalse(EnergyMath.combatLogEliminates(Status.ELIMINATED, true));
        assertFalse(EnergyMath.combatLogEliminates(null, true));
        String eg = read("EnergyGames.java");
        String quit = section(eg, "public void onQuit(PlayerQuitEvent e)", "/** One life:");
        assertTrue(eg.contains("@EventHandler(priority = EventPriority.LOW)\n    public void onQuit(PlayerQuitEvent e)"), "before CombatRules ends the fight (MONITOR)");
        assertTrue(quit.contains("plugin.inCombat(p) || hitAt.containsKey(id)"), "the combat rule's tag, and the game's own window");
        assertTrue(quit.contains("Bukkit.isStopping()"), "a server stop is never a combat log");
        assertTrue(read("CombatRules.java").contains("boolean tagged(Player p) { return p != null && core.inFight(p); }"));
    }

    // ------------------------------------------------------------------ separate worlds

    @Test void theTwoWorldsAreApartBothWays() {
        assertTrue(EnergyMath.apart(Status.PARTICIPANT, Status.ELIMINATED));
        assertTrue(EnergyMath.apart(Status.ELIMINATED, Status.PARTICIPANT), "both directions");
        assertFalse(EnergyMath.apart(Status.PARTICIPANT, Status.PARTICIPANT), "participants fight each other");
        assertFalse(EnergyMath.apart(Status.ELIMINATED, Status.ELIMINATED), "the eliminated fight each other");
        assertFalse(EnergyMath.apart(null, Status.PARTICIPANT), "not in the game: untouched by the game");
        assertFalse(EnergyMath.apart(null, null));
    }

    @Test void meleeProjectilesPetsAndPotionsDontCross() throws Exception {
        String eg = read("EnergyGames.java");
        assertTrue(eg.contains("@EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)\n    public void onHit(EntityDamageByEntityEvent e)"), "melee and every damage with a source");
        String behind = section(eg, "private static Player behind(", "/** True when this hit");
        assertTrue(behind.contains("ds.getCausingEntity()"), "ability damage carries its caster");
        assertTrue(behind.contains("CombatRules.attacker(damager)"), "shooters, TNT lighters, pet owners, cloud throwers");
        assertTrue(eg.contains("public void onProjectile(ProjectileHitEvent e)"), "arrows pass through");
        assertTrue(eg.contains("public void onFish(PlayerFishEvent e)"), "no rod pulls");
        assertTrue(eg.contains("public void onKnockback("));
        assertTrue(eg.contains("public void onSplash(PotionSplashEvent e)") && eg.contains("e.setIntensity(le, 0)"));
        assertTrue(eg.contains("public void onCloud(AreaEffectCloudApplyEvent e)"));
        assertTrue(eg.contains("public void onPetTarget(EntityTargetLivingEntityEvent e)"), "pets never go for the other side");
        assertTrue(eg.contains("public void onBlockHurt(EntityDamageByBlockEvent e)") && eg.contains("public void onBucket(PlayerBucketEmptyEvent e)")
                && eg.contains("public void onIgnite(BlockIgniteEvent e)"), "placed fire and lava");
        assertTrue(section(eg, "private Status groupOf(Entity e)", "/**").contains("t.getOwnerUniqueId()"), "a pet is in its owner's world");
    }

    @Test void hitEffectsSkipABlockedHit() throws Exception {
        assertTrue(section(read("GemListener.java"), "public void onHit(EntityDamageByEntityEvent e) {", "// Fireball deals no damage to self")
                .contains("plugin.energyGames().blockedHit(e)) return;"), "GemListener's hit effects (daggers, procs) ignore cancellation, so they skip it");
        assertTrue(section(read("PrismaticEdge.java"), "public void onParry(", "parryUntil.remove").contains("blockedHit(event)) return;"));
    }

    @Test void aGemAbilityAndAnAreaAbilitySkipTheOtherWorld() throws Exception {
        String gl = read("GemListener.java");
        assertTrue(gl.contains("private boolean spared(Player caster, Player o) { return isTrusted(caster, o) || plugin.apart(caster, o); }"));
        assertTrue(section(gl, "if (!(e instanceof Player o) || o.getUniqueId().equals(p.getUniqueId()) || spared(p, o)) continue;", "lockHearts")
                .contains("double base = heartOrig"), "the heart lock (a gem ability)");
        assertTrue(section(gl, "private void fireballBlastDamage(", "private void").contains("if (caster != null && plugin.apart(caster, near)) continue;"), "the Fireball blast (an area ability)");
        assertTrue(section(gl, "public boolean isTrusted(Player owner, Player other) {", "public boolean addTrust").contains("if (plugin.apart(owner, other)) return false;"),
                "no buff crosses either (buffs go to the trusted only)");
        assertTrue(section(read("AuratusGem.java"), "private boolean isEnemy(Player p, LivingEntity v) {", "return v instanceof Enemy;").contains("plugin.apart(p, v)"), "the Auratus");
        assertTrue(section(read("RevenantMace.java"), "private boolean isEnemy(Player p, LivingEntity v) {", "return v instanceof Enemy;").contains("plugin.apart(p, v)"), "the Revenant");
        assertTrue(read("GoldGem.java").contains("if (plugin.apart(holder, target)) return target.getName() + \" is in the other Energy Games world.\";"), "Gold Gem marks");
        assertTrue(read("GoldGem.java").contains("if (plugin.apart(p, o)) excluded.add(o.getUniqueId());"), "Snap");
        assertTrue(read("BountyHunt.java").contains("if (plugin.apart(p, target)) {"), "bounty hunts");
        assertTrue(gl.contains("if (plugin.apart(p, host)) return; // the Energy Games: never into the other world"), "Unbounded");
    }

    /** Every place an ability looks for targets checks the two worlds (directly, through spared/isEnemy, or the trust list for buffs). */
    @Test void everyTargetSearchChecksTheTwoWorlds() throws Exception {
        Pattern search = Pattern.compile("getNearbyEntities|getNearbyPlayers|getNearbyLivingEntities|rayTraceEntities");
        // Not abilities: item smelting, the Wealth passive on block breaks, a dilation field's own scan (its exempt() checks), the rift's landing spots,
        // the Prismatic Edge's reach marker (particles only).
        Set<String> notAbilities = Set.of("GemListener:smelted", "GemListener:WEALTH && gems.getTier", "TemporalFlow:scanned", "TemporalFlow:Projectile pr",
                "RelayRift:offsetsRadius", "PrismaticEdge:reach marker");
        for (String f : List.of("GemListener", "MythicListener", "AuratusGem", "RevenantMace", "RelayRift", "PrismaticEdge", "FluxPower", "TemporalDomain", "TemporalFlow")) {
            String src = read(f + ".java");
            String[] lines = src.split("\n");
            for (int i = 0; i < lines.length; i++) {
                if (!search.matcher(lines[i]).find()) continue;
                StringBuilder ahead = new StringBuilder();
                for (int k = Math.max(0, i - 12); k < Math.min(lines.length, i + 9); k++) ahead.append(lines[k]).append('\n');
                String a = ahead.toString();
                boolean exempt = false;
                for (String n : notAbilities) if (n.startsWith(f + ":") && a.contains(n.substring(f.length() + 1))) exempt = true;
                if (exempt) continue;
                boolean checked = a.contains("apart(") || a.contains("spared(") || a.contains("isEnemy(") || a.contains("isTrusted(");
                assertTrue(checked, f + ".java:" + (i + 1) + " looks for targets without checking the Energy Games' two worlds: " + lines[i].trim());
            }
        }
    }

    @Test void relayDoesntTreatTheGameTeamAsYourSide() throws Exception {
        assertTrue(read("RelayGem.java").contains("!team.getName().startsWith(\"sg_eg_\")"));
        String eg = read("EnergyGames.java");
        assertTrue(eg.contains("TEAM_ALIVE = \"sg_eg_participant\", TEAM_OUT = \"sg_eg_eliminated\""));
        assertTrue(eg.contains("t.setCanSeeFriendlyInvisibles(false)"), "an invisible participant stays hidden from the others");
    }

    // ------------------------------------------------------------------ the merchant

    @Test void merchantCosts() throws Exception {
        assertEquals(3, EnergyMath.cost(3, false));
        assertEquals(0, EnergyMath.cost(3, true), "free-tracker");
        assertEquals(0, EnergyMath.cost(-2, false));
        ConfigurationSection c = config().getConfigurationSection("events.energy-games");
        assertEquals(3, c.getInt("costs.tracker"));
        assertEquals(2, c.getInt("costs.rule-request"));
        assertEquals(30, c.getInt("trade-cooldown-seconds"));
        String eg = read("EnergyGames.java");
        assertTrue(eg.contains("\"energybottle\".equals(plugin.gems().getKind(it))"), "any Energy Bottle counts, old or new (by its kind)");
        assertTrue(eg.contains("public void onMerchantVanilla(PlayerTradeEvent e)") && eg.contains("if (isMerchant(e.getVillager())) e.setCancelled(true);"), "vanilla never trades");
        String trade = section(eg, "String trade(Player p) {", "private int trackerCost()");
        for (String must : List.of("setInvulnerable(true)", "setSilent(true)", "setCollidable(false)", "setPersistent(false)", "Villager.Profession.TOOLSMITH", "setVillagerLevel(5)", "merchant-seconds"))
            assertTrue(trade.contains(must), must);
        assertTrue(trade.contains("if (!participant(p))"), "participants only");
        assertTrue(eg.contains("public void onClose(InventoryCloseEvent e)"), "it leaves when the menu closes, not mid-trade");
        assertTrue(eg.contains("public void onTouchMerchant(PlayerInteractEntityEvent e)"), "nobody else trades with it");
    }

    // ------------------------------------------------------------------ the tracker

    @Test void trackerTargetsAreOnlyOtherLivingParticipantsOnline() {
        Map<UUID, Status> s = game(Status.PARTICIPANT, Status.PARTICIPANT, Status.ELIMINATED, Status.PARTICIPANT);
        assertEquals(List.of(B), EnergyMath.trackerTargets(A, s, List.of(A, B, C)), "never yourself, never the eliminated, D is offline");
        assertEquals(List.of(B, D), EnergyMath.trackerTargets(A, s, List.of(A, B, C, D, new UUID(9, 9))), "someone not in the game isn't listed either");
        assertTrue(EnergyMath.trackerTargets(C, game(Status.ELIMINATED, Status.ELIMINATED, Status.ELIMINATED), List.of(A, B, C)).isEmpty());
    }

    @Test void trackerTimeAndEnds() {
        assertEquals(59_500, EnergyMath.trackerLeft(60_000, 500, true, true));
        assertEquals(60_000, EnergyMath.trackerLeft(60_000, 500, true, false), "a target who logged out pauses it");
        assertEquals(60_000, EnergyMath.trackerLeft(60_000, 500, false, true));
        assertEquals(0, EnergyMath.trackerLeft(200, 500, true, true));
        assertEquals(EnergyMath.TrackerEnd.TIME, EnergyMath.trackerEnds(0, Status.PARTICIPANT, true));
        assertEquals(EnergyMath.TrackerEnd.TARGET_OUT, EnergyMath.trackerEnds(5000, Status.ELIMINATED, true));
        assertEquals(EnergyMath.TrackerEnd.GAME_OVER, EnergyMath.trackerEnds(5000, Status.PARTICIPANT, false));
        assertNull(EnergyMath.trackerEnds(5000, Status.PARTICIPANT, true));
        String eg = read0("EnergyGames.java");
        assertTrue(eg.contains("task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 10L, 10L);"), "one task for everything, every 10 ticks");
        assertFalse(section(eg, "private void openTracker(", "// ------------------------------------------------------------------ the Energy Merchant").contains("runTaskTimer"), "no task per tracker");
        assertTrue(eg.contains("if (!hidden) sm.setOwningPlayer(o); // invisible: faceless"));
        assertTrue(eg.contains("text(\"hunted\", \"You are being tracked {time}\""), "the target sees the time, never who");
    }

    private static String read0(String f) { try { return read(f); } catch (Exception e) { throw new RuntimeException(e); } }

    // ------------------------------------------------------------------ rule requests

    @Test void ruleRequestsApproveDenyRefund() throws Exception {
        EnergyMath.RuleBook book = new EnergyMath.RuleBook();
        var r1 = book.submit(A, "Alex", "  No   building§c above y 100 ", 1);
        var r2 = book.submit(B, "Bo", "Only bows", 2);
        assertEquals("No building c above y 100", r1.text(), "one line, no formatting codes");
        assertNotEquals(r1.id(), r2.id());
        assertNotNull(book.approve(r1.id()));
        assertEquals(List.of("No building c above y 100"), book.approved);
        assertNull(book.approve(r1.id()), "decided once");
        assertNull(book.deny(r1.id()), "an approved request can't be denied after");
        assertEquals(B, book.deny(r2.id()).player(), "denied: whose paper goes back");
        assertTrue(book.pending.isEmpty());
        assertEquals(1, book.approved.size(), "a denied rule is never added");
        assertTrue(EnergyMath.cancels(" Cancel "));
        assertFalse(EnergyMath.cancels("cancel the truce"));
        assertEquals(200, EnergyMath.clean("x".repeat(500)).length());
        String eg = read("EnergyGames.java");
        String deny = section(eg, "String deny(String admin, int id) {", "/** A new rule for everyone");
        assertTrue(deny.contains("give(p, ruleRequest())") && deny.contains("owe(r.player(), \"rule\")"), "the paper comes back (now, or on their next join)");
        String submit = section(eg, "private void submitRule(Player p, String typed) {", "private static Component button(");
        assertTrue(submit.contains("paper.setAmount(paper.getAmount() - 1)"), "the paper is used up on submit");
        assertTrue(submit.contains("ClickEvent") || eg.contains("ClickEvent.runCommand(command)"), "clickable for admins");
        assertTrue(submit.contains("o.hasPermission(ADMIN)"));
        assertTrue(submit.contains("log(\"REQUEST #"), "energy-games.log");
        assertTrue(eg.contains("Title.title(Component.text(text(\"new-rule\", \"New rule\"), gold())"), "the ɴᴇᴡ ʀᴜʟᴇ title");
    }

    // ------------------------------------------------------------------ preset rules

    @Test void everyPresetParsesAndHasConfig() {
        ConfigurationSection c = config().getConfigurationSection("events.energy-games.presets");
        for (Preset p : Preset.values()) {
            assertEquals(p, Preset.of(p.id));
            assertTrue(c.getDouble(p.id + ".minutes", 0) > 0, p.id + " has a default duration");
        }
        assertEquals(List.of("glowing", "double-energy", "free-tracker", "reveal-leader", "truce", "no-gems", "ban-gem", "bloodthirst"), Preset.ids());
        assertNull(Preset.of("nonsense"));
    }

    @Test void presetsRunOutAndRestartReplaces() {
        Map<String, Active> rules = new LinkedHashMap<>();
        EnergyMath.start(rules, Preset.GLOWING, null, 5 * 60_000L);
        EnergyMath.start(rules, Preset.DOUBLE_ENERGY, null, 10 * 60_000L);
        EnergyMath.start(rules, Preset.BAN_GEM, "Fire", 60_000L);
        assertTrue(EnergyMath.on(rules, Preset.GLOWING));
        assertTrue(EnergyMath.banned(rules, "FIRE"), "ban-gem fire");
        assertFalse(EnergyMath.banned(rules, "SPEED"));
        List<Active> ended = EnergyMath.tickRules(rules, 60_000L);
        assertEquals(1, ended.size(), "ban-gem ran out first");
        assertFalse(EnergyMath.banned(rules, "FIRE"));
        ended = EnergyMath.tickRules(rules, 4 * 60_000L);
        assertEquals(Preset.GLOWING, ended.get(0).preset, "glowing's 5 minutes are over");
        assertFalse(EnergyMath.on(rules, Preset.GLOWING));
        assertTrue(EnergyMath.on(rules, Preset.DOUBLE_ENERGY));
        EnergyMath.start(rules, Preset.DOUBLE_ENERGY, null, 60_000L);
        assertEquals(1, rules.size(), "never two copies");
        assertEquals(60_000L, rules.get("double-energy").leftMs, "the new duration");
        assertEquals(1, EnergyMath.tickRules(rules, 61_000L).size());
        assertTrue(rules.isEmpty());
    }

    @Test void doubleEnergyActuallyDoubles() throws Exception {
        assertEquals(1, EnergyMath.killGain(1, false));
        assertEquals(2, EnergyMath.killGain(1, true), "+2 instead of +1");
        assertArrayEquals(new int[] {7, 0}, EnergyMath.addEnergy(5, 10, 2));
        assertArrayEquals(new int[] {10, 1}, EnergyMath.addEnergy(9, 10, 2), "the point that doesn't fit becomes a bottle");
        assertArrayEquals(new int[] {10, 2}, EnergyMath.addEnergy(10, 10, 2));
        String gl = read("GemListener.java");
        assertTrue(gl.contains("int gain = plugin.energyGames() != null ? plugin.energyGames().killGain(killer, base) : base; // double-energy"));
        assertTrue(read("EnergyGames.java").contains("return EnergyMath.killGain(base, participant(killer) && EnergyMath.on(rules, Preset.DOUBLE_ENERGY));"), "participant kills only");
    }

    @Test void theOtherPresetsAreEnforced() throws Exception {
        String eg = read("EnergyGames.java");
        String glow = section(eg, "if (EnergyMath.on(rules, Preset.GLOWING)) {", "if (EnergyMath.on(rules, Preset.REVEAL_LEADER))");
        assertTrue(glow.contains("new PotionEffect(PotionEffectType.GLOWING, 40, 0, true, false, false)"), "a short refreshed glow, like the mythic glow");
        assertFalse(eg.contains("setGlowing(false)") || eg.contains("removePotionEffect(PotionEffectType.GLOWING)"), "it never turns anyone's glow off: mythic and Gold Gem glow stay right");
        assertTrue(eg.contains("private int trackerCost() { return EnergyMath.cost(cfgI(\"costs.tracker\", 3), EnergyMath.on(rules, Preset.FREE_TRACKER)); }"));
        assertTrue(section(eg, "boolean blockedHit(", "@EventHandler").contains("Preset.TRUCE"), "truce");
        assertTrue(section(eg, "boolean gemsOff(Player p) {", "/** How long").contains("Preset.NO_GEMS") && eg.contains("EnergyMath.banned(rules, plugin.gems().getType(gem).name())"));
        assertTrue(read("GemListener.java").contains("if (plugin.energyGames() != null && plugin.energyGames().gemsOff(p)) return true; // no-gems / ban-gem (nothing stored)"), "the existing gem disable");
        assertTrue(section(eg, "if (EnergyMath.on(rules, Preset.BLOODTHIRST)) {", "if (EnergyMath.deathEliminates").contains("k.setHealth(max.getValue())"));
        assertTrue(eg.contains("revealLeader();"));
        assertEquals(B, EnergyMath.leader(List.of(A, B, C), Map.of(A, 4, B, 9, C, 9), Map.of(B, 2, C, 1)), "reveal-leader: most energy, then kills");
        assertTrue(eg.contains("BossBar.bossBar(Component.empty(), 1f, BossBar.Color.YELLOW, BossBar.Overlay.PROGRESS)"), "each preset shows in a boss bar");
    }

    // ------------------------------------------------------------------ the winner

    @Test void theLastOneStandingWins() {
        assertTrue(EnergyMath.lastStanding(game(Status.ELIMINATED, Status.PARTICIPANT, Status.ELIMINATED)));
        assertFalse(EnergyMath.lastStanding(game(Status.PARTICIPANT, Status.PARTICIPANT, Status.ELIMINATED)));
        assertFalse(EnergyMath.lastStanding(game(Status.ELIMINATED, Status.ELIMINATED)), "nobody left isn't a win");
        assertEquals(List.of(B), EnergyMath.alive(game(Status.ELIMINATED, Status.PARTICIPANT, Status.ELIMINATED)));
    }

    @Test void endingEarlyMostEnergyThenKillsThenACoinFlip() {
        assertEquals(C, EnergyMath.winner(List.of(A, B, C), Map.of(A, 3, B, 5, C, 8), Map.of(), new Random(1)), "most energy");
        assertEquals(A, EnergyMath.winner(List.of(A, B), Map.of(A, 6, B, 6), Map.of(A, 3, B, 1), new Random(1)), "tie: most participant kills");
        Set<UUID> seen = new HashSet<>();
        Random rnd = new Random(42); // the game keeps one Random for its whole life
        for (int i = 0; i < 40; i++) seen.add(EnergyMath.winner(List.of(A, B), Map.of(A, 6, B, 6), Map.of(A, 2, B, 2), rnd));
        assertEquals(Set.of(A, B), seen, "a true tie: a coin flip (either can win)");
        assertNull(EnergyMath.winner(List.of(), Map.of(), Map.of(), new Random()));
    }

    @Test void theWinIsGivenAndEverythingIsCleanedUp() throws Exception {
        String eg = read("EnergyGames.java");
        String fin = section(eg, "private void finish(UUID winner, String how) {", "/** The gold-and-cyan burst");
        assertTrue(fin.contains("plugin.shownNameComponent(wp)"), "scrambled if invisible");
        assertTrue(fin.contains("text(\"wins\", \"wins the Energy Games\")"));
        assertTrue(fin.contains("giveEdge(wp)") && fin.contains("owe(winner, \"edge\")"), "the Prismatic Edge (now, or when they're back)");
        assertTrue(section(eg, "private void giveEdge(Player p) {", "// ----").contains("pe.createEdge()"), "made the normal way");
        assertTrue(fin.contains("awardEventPoints(winner, TRACK, cfgI(\"points.win\", 10))") && fin.contains("e.getValue() * per"), "Pantheon season points");
        assertTrue(eg.contains("static final String TRACK = \"energy-games\";"));
        for (String gone : List.of("removeMerchant", "hideBars()", "clearTeam(id, true)", "dropTeams()", "takeGameItems(p)", "rules.clear()", "trackers.clear()"))
            assertTrue(fin.contains(gone), gone);
        String sd = section(eg, "void shutdown() {", "private void startTask()");
        for (String gone : List.of("task.cancel()", "removeMerchant", "hideBars()", "dropTeams()")) assertTrue(sd.contains(gone), "on disable: " + gone);
        assertTrue(section(eg, "String startGame(boolean force) {", "/** Survival or adventure").contains("String e = edgeExists();"), "refuses while a Prismatic Edge exists, unless force");
        String start = section(eg, "String startGame(boolean force) {", "/** Survival or adventure");
        assertTrue(start.contains("plugin.games().phase() != GamesMath.Phase.IDLE") && start.contains("plugin.finale().isActive()"), "never during another big event");
        assertEquals(1, count(start, "Bukkit.broadcast("), "one \"begins\", not one per player");
        assertTrue(read("HereticGames.java").contains("The Energy Games are running (/eg end first).") && read("Finale.java").contains("The Energy Games are running (/eg end first)."));
    }

    private static int count(String s, String what) { int n = 0, i = 0; while ((i = s.indexOf(what, i)) >= 0) { n++; i += what.length(); } return n; }

    // ------------------------------------------------------------------ the save

    @Test void aRestartResumesEverything() throws Exception {
        String eg = read("EnergyGames.java");
        String save = section(eg, "void save() {", "private void load() {");
        String load = section(eg, "private void load() {", "private static UUID uuid(");
        Matcher m = Pattern.compile("y\\.set\\(\"([a-z-]+)\"").matcher(save);
        Set<String> keys = new HashSet<>();
        while (m.find()) keys.add(m.group(1));
        Matcher m2 = Pattern.compile("y\\.set\\(b \\+ \"([a-z-]+)\"").matcher(save);
        while (m2.find()) keys.add(m2.group(1));
        assertTrue(keys.containsAll(Set.of("running", "game", "edge-awarded", "status", "name", "kills", "energy", "preset", "left", "approved", "next-request", "target", "item", "spent")), keys.toString());
        for (String k : keys) assertTrue(load.contains("\"" + k + "\"") || load.contains("\"." + k + "\"") || load.contains(k + "\""), "loaded back: " + k);
        for (String sec : List.of("\"players\"", "\"rules\"", "\"requests\"", "\"trackers\"", "\"owed\"")) assertTrue(load.contains(sec), sec);
        assertTrue(section(eg, "void start() {", "/** On disable").contains("startTask();"), "the game's task runs again");
        assertTrue(read("SoulboundGemsPlugin.java").contains("if (energy != null) energy.start();"));
        assertTrue(read("SoulboundGemsPlugin.java").contains("if (energy != null) energy.shutdown();"));
    }

    // ------------------------------------------------------------------ config, commands, the other plugin

    @Test void configCommandsAndPantheon() throws Exception {
        YamlConfiguration c = config();
        ConfigurationSection eg = c.getConfigurationSection("events.energy-games");
        assertNotNull(eg);
        assertTrue(eg.getBoolean("kill-points"), "kill points count as normal by default");
        assertEquals(60, eg.getInt("tracker-minutes"));
        assertEquals(10, eg.getInt("points.win"));
        assertEquals(1, eg.getInt("points.per-kill"));
        Matcher m = Pattern.compile("text\\(\"([a-z0-9-]+)\", \"").matcher(read("EnergyGames.java"));
        while (m.find()) if (!m.group(1).startsWith("preset-")) assertTrue(eg.isString("messages." + m.group(1)), "messages." + m.group(1) + " is in config.yml");
        for (String s : List.of("start", "eliminated", "win", "merchant", "buy", "track", "tracked", "request", "rule"))
            assertTrue(c.isConfigurationSection("sounds.energy-games." + s), "sounds.energy-games." + s);
        YamlConfiguration pl = YamlConfiguration.loadConfiguration(new File("src/main/resources/plugin.yml"));
        assertEquals(List.of("energygames"), pl.getStringList("commands.eg.aliases"));
        assertEquals("op", pl.getString("permissions.soulbound.eg.admin.default"));
        String plugin = read("SoulboundGemsPlugin.java");
        assertTrue(plugin.contains("if (energy != null && energy.noKillPoints(p)) return true;"), "isInSoulboundEvent: only with kill-points off");
        assertTrue(plugin.contains("public boolean isInSoulboundEvent(Player p) {"), "Pantheon reads it by reflection: same signature");
        assertTrue(read("GemListener.java").contains("public boolean isTrusted(Player owner, Player other) {"), "Pantheon reads it by reflection: same signature");
        List<String> admin = EnergyCommand.ADMIN, player = EnergyCommand.PLAYER;
        assertEquals(List.of("trade", "rules"), player, "players only see trade and rules");
        assertTrue(admin.containsAll(List.of("start", "end", "rule", "give", "status", "eliminate", "revive")));
        List<String> unknown = new ArrayList<>();
        for (String s : player) if (!admin.contains(s)) unknown.add(s);
        assertTrue(unknown.isEmpty());
    }

    @Test void theSkriptsLookIsKept() {
        ConfigurationSection items = config().getConfigurationSection("events.energy-games.items");
        assertEquals("<#E30000>ᴘʟᴀʏ<#6B0202>ᴇʀ ᴛʀᴀ<#360000>ᴄᴋᴇʀ", items.getString("tracker-name"), "the skript's <##E30000>... in MiniMessage");
        assertEquals("<#FFE359>ʀᴜʟ<#E8C517>ᴇ ʀᴇǫᴜᴇꜱᴛ", items.getString("rule-request-name"));
        assertEquals("<gold>ᴇɴᴇʀɢʏ ᴍᴇʀᴄʜᴀɴᴛ", items.getString("merchant-name"));
        assertEquals("1:00:00", EnergyMath.clock(3_600_000));
        assertEquals("4:05", EnergyMath.clock(245_000));
        assertEquals(0.5f, EnergyMath.progress(30, 60));
    }
}
