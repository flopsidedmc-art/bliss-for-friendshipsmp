package dev.soulbound;

import org.bukkit.Location;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Speed (SP1-SP4): the passives by energy, Thunder Step, the Blur replica combo, both Speedy Storms. */
class SpeedTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }
    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    private static String section(String s, String from, String to) {
        int a = s.indexOf(from);
        assertTrue(a >= 0, from);
        int b = s.indexOf(to, a + from.length());
        return s.substring(a, b < 0 ? s.length() : b);
    }

    // ------------------------------------------------------------------ passives (S2: Chapter 3's thresholds)

    @Test void efficiencyAndSoulSpeedByTierAndEnergy() {
        assertArrayEquals(new int[] {0, 0, 2, 3, 4, 5, 5}, levels(2, true), "Tier 2 Efficiency: II at 2 up to V at 5+");
        assertArrayEquals(new int[] {0, 0, 1, 2, 2, 2, 2}, levels(1, true), "Tier 1 Efficiency: I at 2, II above");
        assertArrayEquals(new int[] {0, 0, 0, 1, 2, 3, 3}, levels(2, false), "Tier 2 Soul Speed: I at 3 up to III at 5+");
        assertArrayEquals(new int[] {0, 0, 0, 1, 1, 1, 1}, levels(1, false), "Tier 1 Soul Speed: I from 3");
    }

    private static int[] levels(int tier, boolean eff) {
        int[] out = new int[7];
        for (int e = 0; e <= 6; e++) out[e] = eff ? SpeedMath.efficiency(tier, e) : SpeedMath.soulSpeed(tier, e);
        return out;
    }

    @Test void passivesAsChapterThree() throws Exception {
        String s = section(read("SpeedPower.java"), "void passives(Player p, int tier, int energy, boolean offhand) {", "// ------------------------------------------------------------------ Thunder Step");
        assertTrue(s.contains("PotionEffectType.SPEED, ticks, t2 ? 1 : 0"), "Speed II at Tier 2");
        assertTrue(s.contains("if (energy > 3) // SP2: with any boots"), "Dolphin's Grace from energy 4, any boots");
        assertTrue(s.contains("for (ItemStack it : p.getInventory().getContents())"), "the whole inventory, not just the hands");
        assertTrue(s.contains("Enchantment.DEPTH_STRIDER"), "the swim trail skips Depth Strider boots");
        assertTrue(read("GemListener.java").contains("plugin.speed().passives(p, tier, energy, gem == p.getInventory().getItemInOffHand())"));
        assertFalse(config().contains("passives.speed-level"), "the level comes from the tier now");
    }

    // ------------------------------------------------------------------ Thunder Step (SP3)

    @Test void thunderStepSwapsOrPushes() throws Exception {
        String t = section(read("SpeedPower.java"), "void thunderStep(Player p, int energy) {", "/** Chapter 3 swaps with any entity");
        assertTrue(t.indexOf("plugin.eventRefuses(p, \"thunderstep\")") < t.indexOf("gl().cooldownStart(p, \"thunderstep\", energy)"), "an event refusal costs no cooldown");
        assertTrue(t.contains("p.getTargetEntity(Math.max(1, cfgI(\"thunder-step.target-range\", 20)))"));
        assertTrue(t.contains("target.teleport(mine);") && t.contains("p.teleport(to);"), "a swap");
        assertTrue(t.contains("multiply(cfg(\"thunder-step.push\", 1.5))"), "or a push");
        assertFalse(t.contains("8000") || t.contains("hit"), "SP3: no Chapter 1-2 cooldown cut on a hit");
        String sw = section(read("SpeedPower.java"), "private boolean swappable(Entity e) {", "/** A ring of cloud");
        assertTrue(sw.contains("!plugin.inPantheonEvent(o)") && sw.contains("GameMode.SPECTATOR") && sw.contains("isClone(e)"));
        YamlConfiguration c = config();
        assertEquals(20, c.getInt("speed.thunder-step.target-range"));
        assertEquals(1.5, c.getDouble("speed.thunder-step.push"), 1e-9);
        assertEquals(33, c.getInt("cooldowns.thunderstep"));
        assertTrue(read("GemListener.java").contains("plugin.speed().thunderStep(p, energy)"), "the off hand's held right-click");
    }

    // ------------------------------------------------------------------ Blur (the replica combo)

    @Test void oneMoreReplicaEveryHit() {
        assertEquals(1, SpeedMath.replicas(1, 0), "the first hit: one replica");
        assertEquals(2, SpeedMath.replicas(2, 0));
        assertEquals(12, SpeedMath.replicas(12, 0), "no cap by default");
        assertEquals(4, SpeedMath.replicas(9, 4), "max-replicas caps it");
        assertEquals(1, SpeedMath.replicas(0, 0));
        assertEquals(6, config().getInt("speed.blur.max-replicas"), "capped at 6");
        assertEquals(6, SpeedMath.replicas(9, 6), "1, 2 ... 6, then 6 a hit");
    }

    @Test void replicasRingTheTargetFacingItAndLeaveYourSideClear() {
        Location v = new Location(null, 0, 64, 0), you = new Location(null, 3, 64, 0);
        for (int n = 1; n <= 6; n++) {
            Location[] spots = SpeedMath.replicaSpots(v, you, n, 2.0);
            assertEquals(n, spots.length);
            for (Location at : spots) {
                assertEquals(2.0, Math.hypot(at.getX(), at.getZ()), 1e-9, "2 blocks out");
                assertEquals(64, at.getY(), 1e-9, "at its height");
                org.bukkit.util.Vector to = v.toVector().subtract(at.toVector()).normalize();
                assertEquals(1.0, at.getDirection().dot(to), 1e-6, "facing the target");
                assertTrue(at.getX() < 1.99, "never on your side, between you and it");
            }
        }
        Location[] one = SpeedMath.replicaSpots(v, you, 1, 2.0);
        assertEquals(-2, one[0].getX(), 1e-9, "one replica: straight across from you");
        Location[] three = SpeedMath.replicaSpots(v, you, 3, 2.0);
        assertEquals(0, three[1].getX() + 2, 1e-9, "three: evenly round, the middle one across from you");
    }

    @Test void theBoltIsJaggedButJoinsYouToTheReplica() {
        org.bukkit.util.Vector a = new org.bukkit.util.Vector(0, 65, 0), b = new org.bukkit.util.Vector(5, 65, 0);
        List<org.bukkit.util.Vector> pts = SpeedMath.jagged(a, b, 0.7, 0.35, new java.util.Random(7));
        assertEquals(a, pts.get(0));
        assertEquals(b, pts.get(pts.size() - 1));
        assertEquals(9, pts.size(), "a kink every 0.7 blocks");
        boolean bent = false;
        for (org.bukkit.util.Vector p : pts) {
            double off = Math.hypot(p.getY() - 65, p.getZ());
            assertTrue(off <= 0.35 + 1e-9, "never more than bolt-jag off the line");
            if (off > 0.05) bent = true;
        }
        assertTrue(bent, "jagged, not straight");
    }

    @Test void sweepsCount() {
        assertTrue(SpeedMath.blurHit("ENTITY_ATTACK"));
        assertTrue(SpeedMath.blurHit("ENTITY_SWEEP_ATTACK"), "a sweep counts");
        assertFalse(SpeedMath.blurHit("PROJECTILE"));
        assertFalse(SpeedMath.blurHit("THORNS"));
        assertFalse(config().contains("speed.blur.strike-delay-ticks"), "no delay: a replica strikes as it appears");
        assertFalse(config().contains("speed.blur.idle-ticks"), "no turns: replicas strike with your swing");
    }

    // ------------------------------------------------------------------ the cap and the spam-click fix

    @Test void sixReplicasEndBeforeYourNextFullSwing() throws Exception {
        assertEquals(11, SpeedMath.streamEnd(6, 2), "six replicas, 2 ticks apart: +1 ... +11");
        assertTrue(SpeedMath.streamEnd(6, config().getInt("speed.blur.replica-gap-ticks")) < 12.5, "before a full-charge sword swing (12.5 ticks)");
        assertTrue(SpeedMath.streamEnd(6, 2) <= Math.ceil(SpeedMath.FULL_CHARGE * 12.5 - 0.5), "even before the earliest swing that counts (0.9 charge)");
        Sim s = new Sim();
        for (int hit = 0; hit < 10; hit++) {
            assertEquals(0, s.queue, "the line is empty when your next full swing comes: nothing piles up");
            assertEquals(7.0, s.swing(), 1e-9, "every full-charge swing lands in full");
            s.run(13);
        }
        assertEquals(10, s.hits);
        assertEquals(1 + 2 + 3 + 4 + 5 + 6 * 5, s.struck, "1, 2, 3, 4, 5, then 6 a hit");
        String mig = read("SoulboundGemsPlugin.java");
        assertTrue(mig.contains("if (version < 32 && c.getInt(\"speed.blur.max-replicas\", 6) == 0) {"), "an old 'no cap' config becomes 6");
    }

    @Test void spamClicksDuringAStreamAddNothing() throws Exception {
        assertTrue(SpeedMath.fullCharge(0.9f) && SpeedMath.fullCharge(1f));
        assertFalse(SpeedMath.fullCharge(0.89f));
        assertFalse(SpeedMath.clearReplicaFrames(true, 0.4f), "a spam click never clears a replica's frames");
        assertTrue(SpeedMath.clearReplicaFrames(true, 0.95f));
        assertFalse(SpeedMath.clearReplicaFrames(false, 1f), "your own hit's frames are never cleared");
        assertTrue(SpeedMath.countedSwing(40, 40) && !SpeedMath.countedSwing(39, 40) && !SpeedMath.countedSwing(null, 40));

        Sim s = new Sim();
        s.run(30);
        for (int i = 0; i < 4; i++) { assertEquals(7.0, s.swing(), 1e-9); s.run(13); } // hits 1-4: 1+2+3+4 replicas
        assertEquals(4, s.hits);
        int queuedBefore = s.struck + s.queue;
        assertEquals(7.0, s.swing(), 1e-9, "hit 5");
        int spamLanded = 0;
        for (int i = 0; i < 5; i++) { s.run(2); if (s.swing() > 0) spamLanded++; } // spam clicks into the stream of 5
        assertEquals(5, s.hits, "spam clicks during the stream add no hits");
        assertEquals(queuedBefore + 5, s.struck + s.queue, "...and no replicas");
        s.run(13);
        assertEquals(0, s.queue);
        assertEquals(7.0, s.swing(), 1e-9, "a full-charge swing right after still lands in full");
        assertEquals(6, s.hits);
        String sp = read("SpeedPower.java");
        String hit = section(sp, "public void onBlurHit(EntityDamageByEntityEvent e) {", "/** Hit back by Blur's target");
        assertTrue(hit.contains("boolean full = SpeedMath.countedSwing(fullSwing.get(id), tick);"));
        assertTrue(hit.contains("if (!full) return; // a weak hit doesn't start it"));
        assertTrue(hit.indexOf("c.lastHit = System.currentTimeMillis();") < hit.indexOf("if (!full || c.countedTick == tick) return;"),
                "a weaker hit still keeps the combo alive, but adds nothing");
        String swing = section(sp, "public void onBlurSwing(io.papermc.paper.event.player.PrePlayerAttackEntityEvent e) {", "/**\n     * The thunder");
        assertTrue(swing.indexOf("getAttackCooldown()") < swing.indexOf("chains.get(id)"), "the charge is read before the attack resets it");
        assertTrue(swing.contains("fullSwing.put(id, Bukkit.getCurrentTick()); else fullSwing.remove(id);"));
    }

    /**
     * Blur against vanilla's frames, tick by tick, through SpeedMath's own rules: a diamond sword (7, 12.5 ticks), the
     * plugin's line of replicas (half the hit, replica-gap-ticks 2, max 6), Paper's frames (20 ticks; for the first 10
     * a hit no bigger than the last is blocked and a bigger one deals the difference; a fully blocked hit fires no event).
     */
    private static final class Sim {
        int tick, since = 99, ndt, hits, queue, wait, struck, countedTick = -1;
        double last, queuedDamage;
        Integer fullSwingTick;
        boolean replicaLast;

        double damage(double amount) {
            if (ndt > 10) { if (amount <= last) return 0; double d = amount - last; last = amount; return d; }
            last = amount; ndt = 20; return amount;
        }

        /** One swing at the target: the damage it dealt. */
        double swing() {
            float charge = (float) Math.min(1, (since + 0.5) / 12.5);
            since = 0;
            if (SpeedMath.fullCharge(charge)) fullSwingTick = tick; else fullSwingTick = null;
            if (SpeedMath.clearReplicaFrames(replicaLast, charge)) { ndt = 0; replicaLast = false; }
            double dealt = damage(7 * (0.2 + charge * charge * 0.8));
            if (dealt <= 0) return 0; // no event
            if (!SpeedMath.countedSwing(fullSwingTick, tick) || countedTick == tick) return dealt;
            countedTick = tick;
            hits++;
            int n = SpeedMath.replicas(hits, 6);
            replicaLast = false;
            if (queue == 0) wait = 1;
            queue += n;
            queuedDamage = SpeedMath.replicaDamage(dealt, 0.5);
            return dealt;
        }

        void run(int ticks) {
            for (int i = 0; i < ticks; i++) {
                tick++; since++;
                if (ndt > 0) ndt--;
                if (queue > 0 && --wait <= 0) { queue--; struck++; ndt = 0; damage(queuedDamage); replicaLast = true; wait = 2; }
            }
        }
    }

    @Test void eachReplicaHitsForHalf() {
        assertEquals(4.0, SpeedMath.replicaDamage(8.0, 0.5), 1e-9, "half your hit");
        assertEquals(8.0, SpeedMath.replicaDamage(8.0, 1.0), 1e-9);
        assertEquals(0.0, SpeedMath.replicaDamage(8.0, -1), 1e-9, "never negative");
        assertEquals(0.0, SpeedMath.replicaDamage(-3, 0.5), 1e-9);
        assertEquals(0.5, config().getDouble("speed.blur.replica-damage"), 1e-9);
    }

    @Test void blurThunder() throws Exception {
        assertEquals("victim", SpeedMath.thunderMode(null), "a bolt on the target by default");
        assertEquals("victim", SpeedMath.thunderMode("nonsense"));
        assertEquals("replicas", SpeedMath.thunderMode(" Replicas "));
        assertEquals("off", SpeedMath.thunderMode("off"));
        assertEquals("off", SpeedMath.thunderMode("false"), "YAML's false reads as off");
        assertEquals("victim", config().getString("speed.blur.thunder"));
        String sp = read("SpeedPower.java");
        String t = section(sp, "private void thunder(LivingEntity v, Location replica, boolean first) {", "/** The yellow electric bolt");
        assertTrue(t.contains("if (first) v.getWorld().strikeLightningEffect(v.getLocation());") && t.contains("strikeLightningEffect(replica)"),
                "on the target with each hit's first replica, or on every replica");
        assertFalse(t.contains("strikeLightning("), "for show: never a real, damaging bolt");
        assertTrue(section(sp, "private void replica(Player p, LivingEntity v, Chain c, int n, int k, double damage) {", "private void thunder(").contains("thunder(v, at, k == 0);"), "with the replicas");
    }

    @Test void blurArmsThenScalesUntilYoureHitBack() throws Exception {
        String sp = read("SpeedPower.java");
        String arm = section(sp, "void armBlur(Player p, int energy) {", "boolean blurArmed(");
        assertTrue(arm.contains("cfg(\"blur.armed-seconds\", 5)") && arm.contains("\"blur-unarmed\""), "armed 5 s, then told it's gone");
        assertTrue(arm.contains("if (chains.containsKey(p.getUniqueId())) return;"), "no re-arming mid-combo");
        assertFalse(arm.contains("cooldownStart"), "arming doesn't start the cooldown");
        String hit = section(sp, "public void onBlurHit(EntityDamageByEntityEvent e) {", "/** Hit back by Blur's target");
        assertTrue(hit.contains("!SpeedMath.blurHit(e.getCause().name())") && hit.contains("gl().abilityHitting()"), "a melee hit or its sweep (the replicas' own hits don't count)");
        assertTrue(hit.contains("gl().isTrusted(p, o)) { chat().ally(p, GEM); return; } // stays armed"), "never on an ally");
        assertTrue(hit.contains("} else if (!c.victim.equals(v.getUniqueId())) return;"), "only its target counts");
        assertTrue(hit.contains("c.hits++;") && hit.contains("int n = SpeedMath.replicas(c.hits, cfgI(\"blur.max-replicas\", 6));")
                && hit.contains("SpeedMath.replicaDamage(e.getDamage(), cfg(\"blur.replica-damage\", 0.5))")
                && hit.contains("for (int k = 0; k < n; k++) c.queue.add(new double[] {n, k, damage});"), "n replicas in line, each half that hit");
        assertTrue(hit.contains("if (c.queue.isEmpty()) c.wait = 1;"), "the first one the tick after your hit");
        assertFalse(hit.contains("cooldownStart"), "no cooldown while it runs");
        assertTrue(sp.contains("@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)\n    public void onBlurHit("), "the hit as it finally lands");
        String back = section(sp, "public void onBlurHitBack(EntityDamageByEntityEvent e) {", "/** Blur is over");
        assertTrue(back.contains("DamageCause.THORNS") && back.contains("pr.getShooter()") && back.contains("\"blur-interrupted\""), "hit back (arrows too, not Thorns): it ends");
        String end = section(sp, "private void endBlur(", "/**\n     * Every tick");
        assertTrue(end.contains("gl().cooldownStart(p, \"blur\", c.energy);"), "the cooldown starts when it ends, at the armed energy");
        String tick = section(sp, "private void blurTick() {", "/**\n     * One replica, in its turn");
        assertTrue(tick.contains("if (--c.wait <= 0 && v instanceof LivingEntity lv) {") && tick.contains("c.queue.poll()")
                && tick.contains("c.wait = Math.max(1, cfgI(\"blur.replica-gap-ticks\", 2));"), "one after another, replica-gap-ticks apart");
        assertTrue(tick.indexOf("continue;") < tick.indexOf("now - c.lastHit > gap"), "no timing out while replicas are still to come");
        assertTrue(tick.contains("cfg(\"blur.combo-gap-seconds\", 3)") && tick.contains("v.isDead()") && tick.contains("p.isDead()"), "a pause or a death ends it");
        assertTrue(sp.contains("runTaskTimer(plugin, this::blurTick, 1L, 1L)"));
        assertTrue(section(sp, "public void onQuit(PlayerQuitEvent e) {", "/** /bliss info").contains("endBlur(id, \"blur-ended\""), "leaving ends it, cooldown and all");
        String rep = section(sp, "private void replica(Player p, LivingEntity v, Chain c, int n, int k, double damage) {", "/**\n     * Right before an attack");
        assertTrue(rep.contains("gl().blurClones().strikeAt(p, v, at,"), "the replica (Citizens, armour stand fallback)");
        assertTrue(rep.contains("bolt(p.getLocation().add(0, 1.1, 0), at.clone().add(0, 1.1, 0));"), "a bolt from you to it");
        assertTrue(rep.indexOf("strikeAt(") < rep.indexOf("gl().beamHit(v, damage, p);"), "it strikes the moment it's there");
        assertTrue(rep.contains("v.setNoDamageTicks(0);\n        gl().beamHit(v, damage, p);"), "it always lands");
        String after = rep.substring(rep.indexOf("gl().beamHit(v, damage, p);"));
        assertFalse(after.contains("setNoDamageTicks") || rep.contains("setVelocity"), "knockback kept; its frames stay");
        assertTrue(rep.contains("c.replicaLast = true;") && rep.contains("chat().tagDeath(v, p,"), "marked as a replica's frames; the death message");
        String swing = section(sp, "public void onBlurSwing(io.papermc.paper.event.player.PrePlayerAttackEntityEvent e) {", "/**\n     * The thunder");
        assertTrue(swing.contains("SpeedMath.clearReplicaFrames(c.replicaLast, charge)") && swing.contains("c.victim.equals(v.getUniqueId())") && swing.contains("v.setNoDamageTicks(0);"),
                "your swing at the target clears only a replica's frames: your hits land in full");
        assertEquals(2, config().getInt("speed.blur.replica-gap-ticks"));
        String bolt = section(sp, "private void bolt(Location a, Location b) {", "// ------------------------------------------------------------------ Speedy Storm");
        assertTrue(bolt.contains("SpeedMath.jagged(") && bolt.contains("new Particle.DustOptions(YELLOW") && bolt.contains("Particle.ELECTRIC_SPARK"), "yellow and electric");
        {
            String g = read("GemListener.java");
            assertTrue(g.contains("if (left) { if (!aimingAtEntity(p)) plugin.speed().armBlur(p, energy); return; }"), "left-click arms it");
            assertTrue(ClickMath.leftClickPower(GemType.SPEED), "and the left-click filter lets Speed through (ClickTest)");
            assertTrue(g.contains("plugin.speed().blurring(id)"), "the HUD shows it running");
        }
        YamlConfiguration c = config();
        assertEquals(90, c.getInt("cooldowns.blur"));
        assertEquals(5, c.getInt("speed.blur.armed-seconds"));
        assertEquals(3.0, c.getDouble("speed.blur.combo-gap-seconds"), 1e-9);
        assertEquals(8, c.getInt("speed.blur.clone-ticks"));
        assertFalse(c.contains("speed.blur.strike-gap-ticks"));
        for (String k : List.of("blur-interrupted", "blur-ended")) assertTrue(c.getString("speed.messages." + k).contains("{hits}"), k);
        String mig = read("SoulboundGemsPlugin.java");
        assertTrue(mig.contains("\"speed.blur.damage\", \"speed.blur.strike-gap-ticks\", \"abilities.cut-webs\", \"abilities.web-blocks\"}) c.set(k, null);"), "old keys go");
    }

    @Test void theClonesAreOnlyAnEffectAndNeverLinger() throws Exception {
        String b = read("BlurClones.java");
        for (String s : List.of("setInvulnerable(true)", "setSilent(true)", "setCollidable(false)", "Team.OptionStatus.NEVER",
                "c.setPersistent(false)", "MannequinBody.available()", "ArmorStand.class")) assertTrue(b.contains(s), s);
        String at = section(b, "void strikeAt(Player owner, LivingEntity target, Location at, int lifeTicks) {", "/** Gone with the bolt");
        assertFalse(at.contains("strikeLightning"), "no bolt on a Blur clone");
        assertTrue(at.contains("vanish(id, c), Math.max(2, lifeTicks)"));
        String g = read("GemListener.java");
        for (String s : List.of("onBlurCloneHurt(", "onBlurCloneShot(", "onBlurCloneTarget(", "e.getDrops().clear()",
                "blurClones.removeOwner(e.getEntity().getUniqueId())", "if (blurClones != null) blurClones.removeAll();")) assertTrue(g.contains(s), s);
        assertEquals("citizens", config().getString("abilities.blur.clone-type"));
        assertEquals("citizens", BlurMath.cloneType(null, true, false));
        assertEquals("fallback", BlurMath.cloneType("citizens", false, true), "Citizens missing: the armour stand");
        assertEquals("mannequin", BlurMath.cloneType("Mannequin", false, true));
    }

    // ------------------------------------------------------------------ Speedy Storm (SP4)

    @Test void theLightningStorm() throws Exception {
        String sp = read("SpeedPower.java");
        assertTrue(sp.contains("plugin.eventRefuses(p, \"speedy-storm\")"));
        String struck = section(sp, "public void onStruck(", "@EventHandler");
        assertTrue(struck.contains("PotionEffectType.SPEED") && struck.contains(", 5, true"), "Speed VI for the caster");
        assertTrue(struck.contains("gl().isTrusted("), "trusted players are never hurt");
        assertTrue(struck.contains("plugin.flux().stun(v,"), "everyone else is stunned");
        assertTrue(sp.contains("public void onIgnite(") && sp.contains("BlockIgniteEvent.IgniteCause.LIGHTNING"), "no fires");
        assertTrue(sp.contains("public void onCombust("), "nobody set alight");
        YamlConfiguration c = config();
        assertEquals(20, c.getInt("speed.storm.seconds"));
        assertEquals(3, c.getInt("speed.storm.stun-seconds"));
        assertEquals(150, c.getInt("cooldowns.storm"));
        assertFalse(c.contains("abilities.storm"), "the old cursor strike and its charges are gone");
    }

    @Test void theGroupStorm() throws Exception {
        String sp = read("SpeedPower.java");
        assertTrue(sp.contains("AttributeModifier.Operation.ADD_NUMBER") && sp.contains("cfg(\"storm.attack-speed\", 6) - 4"), "attack speed 6");
        assertTrue(read("GemListener.java").contains("plugin.speed().storm(p, gems.getEnergy(inHand), e.getRightClicked())"), "right-click an entity");
        assertEquals(4, config().getInt("speed.storm.group-radius"));
        assertEquals(30, config().getInt("speed.storm.group-seconds"));
    }

    // ------------------------------------------------------------------ chat, lore, migration

    @Test void chapterThreeMessages() throws Exception {
        YamlConfiguration c = config();
        for (String k : List.of("thunderstep", "thunderstep-cooldown", "blur-armed", "blur-unarmed", "blur-used", "blur-affected", "blur-cooldown",
                "storm", "storm-group", "storm-cooldown")) assertNotNull(c.getString("speed.messages." + k), k);
        assertEquals("&f🎯&#FEFD17Blur Unreadied, You took too long", c.getString("speed.messages.blur-unarmed"), "B19 fixed");
        String chat = read("GemChat.java");
        assertTrue(chat.contains("now - last < 1000"), "the cooldown line at most once a second");
        assertTrue(chat.contains("Component.translatable(t.format"), "the death message keeps its names apart");
    }

    @Test void loreNamesAndMigration() throws Exception {
        String m = read("GemManager.java");
        assertTrue(m.contains("§f§lBECOME A BLUR") && m.contains("§7— §eThunder Step") && m.contains("SPEEDY STORM §4🤼"));
        assertTrue(m.matches("(?s).*LORE_VERSION = (1[7-9]|[2-9][0-9]);.*"), "17: Speed (or later)");
        assertEquals("Thunder Step", GemNames.DEFAULTS.get(GemType.SPEED).get("thunderstep"));
        String p = read("SoulboundGemsPlugin.java");
        assertTrue(p.contains("if (c.getInt(\"cooldowns.thunderstep\", 33) == 15) { c.set(\"cooldowns.thunderstep\", 33);"));
        assertTrue(p.contains("if (c.getInt(\"cooldowns.storm\", 150) == 120) { c.set(\"cooldowns.storm\", 150);"));
        assertTrue(p.contains("if (version < 20) { // Speed as Chapter 3 had it"));
    }
}
