package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;

import static org.junit.jupiter.api.Assertions.*;

/** Flux as in Chapter 3 (GEM-PARITY.md, Phase 2): the watt bank, charging, Overcharge, the beam, Ground, Burst, Overdrive, passives. */
class FluxTest {
    private static final double MAX = 2_000_000;

    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    private static Map<String, Long> table() {
        var sec = config().getConfigurationSection("flux.watts.deposit");
        Map<String, Long> t = new java.util.HashMap<>();
        for (String k : sec.getKeys(false)) t.put(k, sec.getLong(k));
        return t;
    }

    // ------------------------------------------------------------------ the watt bank (FX2, B1, B2, B22)

    @Test void depositTableIsRarsWithTheTyposFixed() {
        Map<String, Long> t = table();
        assertEquals(17_352, FluxMath.depositWatts("DIAMOND_BLOCK", t), "B1: a diamond block is 17,352, not 0");
        assertEquals(106, FluxMath.depositWatts("IRON_INGOT", t), "B2: an iron ingot is 106, not 0");
        assertEquals(1_928, FluxMath.depositWatts("DIAMOND", t));
        assertEquals(46_819, FluxMath.depositWatts("NETHERITE_INGOT", t));
        assertEquals(421_378, FluxMath.depositWatts("NETHERITE_BLOCK", t));
        assertEquals(723, FluxMath.depositWatts("EMERALD", t));
        assertEquals(6_507, FluxMath.depositWatts("EMERALD_BLOCK", t));
        assertEquals(1_067, FluxMath.depositWatts("IRON_BLOCK", t));
        assertEquals(112_047, FluxMath.depositWatts("WITHER_SKELETON_SKULL", t));
        assertEquals(0, FluxMath.depositWatts("COPPER_INGOT", t), "the old ingot feeding is gone");
        assertEquals(0, FluxMath.depositWatts("GOLD_INGOT", t));
        assertEquals(9, t.size());
        assertEquals(MAX, config().getDouble("flux.watts.max"), 1e-9);
        assertFalse(config().contains("flux.watts.per-ingot"));
    }

    @Test void oneFormulaForTheBankPercent() {
        assertEquals(100, FluxMath.bankPercent(MAX, MAX), 1e-9);
        assertEquals(0.8676, FluxMath.bankPercent(17_352, MAX), 1e-9, "B22: watts / 2,000,000 x 100 (= watts / 20,000)");
        assertEquals(17_352 / 20_000.0, FluxMath.bankPercent(17_352, MAX), 1e-12, "the GUI's /20,000 gives the same");
        assertEquals(0, FluxMath.bankPercent(-5, MAX), 1e-9);
    }

    @Test void depositsStopAtAFullBank() {
        assertEquals(MAX, FluxMath.deposit(MAX - 10, 17_352, MAX), 1e-9, "capped");
        assertEquals(17_352, FluxMath.deposit(0, 17_352, MAX), 1e-9);
        assertEquals(64, FluxMath.itemsTaken(0, 17_352, 64, MAX), "a stack of blocks fits an empty bank");
        assertEquals(1, FluxMath.itemsTaken(MAX - 1, 17_352, 64, MAX), "one more fills it; the rest comes back");
        assertEquals(0, FluxMath.itemsTaken(MAX, 17_352, 64, MAX), "full: nothing is taken");
        assertEquals(0, FluxMath.itemsTaken(0, 0, 64, MAX), "not in the table: nothing is taken");
        assertEquals(5, FluxMath.itemsTaken(MAX - 421_378 * 4.5, 421_378, 10, MAX));
    }

    // ------------------------------------------------------------------ charging (FX1)

    @Test void chargingMovesTheBankIntoTheCharge() {
        FluxMath.Charge c = FluxMath.charge(0, MAX, MAX, 0.667);
        assertEquals(FluxMath.Step.CHARGED, c.step());
        assertEquals(0.667, c.charge(), 1e-9);
        assertEquals(MAX - 13_340, c.watts(), 1e-6, "0.667% of the bank");
        double charge = 0, watts = MAX;
        int seconds = 0;
        while (charge <= 100 && seconds < 400) { FluxMath.Charge s = FluxMath.charge(charge, watts, MAX, 0.667); charge = s.charge(); watts = s.watts(); seconds++; }
        assertEquals(150, seconds, 1, "0 to 100% in about 150 s");
        assertEquals(0.667, config().getDouble("flux.charge.per-second"), 1e-9);
    }

    @Test void runningOutAndOvercharge() {
        FluxMath.Charge out = FluxMath.charge(40, 10_000, MAX, 0.667); // 0.5% left
        assertEquals(FluxMath.Step.RAN_OUT, out.step());
        assertEquals(40.5, out.charge(), 1e-9, "what's left goes in");
        assertEquals(0, out.watts(), 1e-9);
        FluxMath.Charge over = FluxMath.charge(100.05, MAX, MAX, 0.667);
        assertEquals(FluxMath.Step.OVERCHARGE, over.step(), "past 100%: Overcharge takes over");
        assertEquals(100.05, over.charge(), 1e-9);
        assertFalse(FluxMath.canCharge(0), "\"You don't have enough energy to charge!\"");
        assertTrue(FluxMath.canCharge(1));
    }

    @Test void overchargeClimbsHurtsAndJumpsTo200() {
        FluxMath.Over a = FluxMath.overcharge(100.05, 0.667, 115, 2, 10);
        assertEquals(100.717, a.charge(), 1e-9);
        assertEquals(0, a.damage(), 1e-9, "no damage until past 101%");
        FluxMath.Over b = FluxMath.overcharge(105, 0.667, 115, 2, 10);
        assertEquals(2, b.damage(), 1e-9, "1 heart a step");
        assertFalse(b.jumped());
        FluxMath.Over c = FluxMath.overcharge(114.5, 0.667, 115, 2, 10);
        assertTrue(c.jumped());
        assertEquals(200, c.charge(), 1e-9);
        assertEquals(12, c.damage(), 1e-9, "the step and the 5-heart jump");
        FluxMath.Over d = FluxMath.overcharge(200, 0.667, 115, 2, 10);
        assertEquals(10, d.damage(), 1e-9, "held at 200%: 5 hearts every step until you fire");
        var o = config().getConfigurationSection("flux.overcharge");
        assertEquals(5, o.getInt("warning-seconds"));
        assertEquals(1.5, o.getDouble("step-seconds"), 1e-9);
        assertEquals(115, o.getInt("jump-at"));
    }

    // ------------------------------------------------------------------ the Energy Beam (FX3, FX4, B3)

    @Test void bands() {
        assertEquals(FluxMath.Band.EMPTY, FluxMath.band(0));
        assertEquals(FluxMath.Band.LOW, FluxMath.band(5));
        assertEquals(FluxMath.Band.LOW, FluxMath.band(41));
        assertEquals(FluxMath.Band.MID, FluxMath.band(56));
        assertEquals(FluxMath.Band.HIGH, FluxMath.band(100.05), "150 steps of 0.667 still fire a beam");
        assertEquals(FluxMath.Band.OVERLOAD, FluxMath.band(100.2));
        assertEquals(FluxMath.Band.OVERLOAD, FluxMath.band(150));
        assertEquals(FluxMath.Band.FULL, FluxMath.band(200));
    }

    @Test void rangeFromTheBands() {
        NavigableMap<Double, Double> b = FluxMath.bands(config().getStringList("flux.beam.range-bands"));
        assertEquals(8, b.size());
        assertEquals(5, FluxMath.range(0, b), 1e-9);
        assertEquals(10, FluxMath.range(8, b), 1e-9);
        assertEquals(80, FluxMath.range(100, b), 1e-9);
        assertEquals(132, FluxMath.range(200, b), 1e-9, "the 200% beam: 120 ticks at 1.1 blocks");
        assertEquals(132, FluxMath.range(500, b), 1e-9, "past the end: the last band");
        assertEquals(2, FluxMath.bands(List.of("1=2", "junk", "3=x", "4=5")).size(), "bad lines are skipped");
        assertEquals(5.0, config().getDouble("flux.beam.radius"), 1e-9);
    }

    @Test void damageIsAShareOfCurrentHealth() {
        assertEquals(10, FluxMath.beamDamage(20, 50), 1e-9);
        assertEquals(40, FluxMath.beamDamage(20, 200), 1e-9, "200% of their health");
        assertEquals(0, FluxMath.beamDamage(20, 0), 1e-9);
        assertEquals(144, FluxMath.shred(100, 44), "charge + 44 durability");
        assertEquals(44, FluxMath.shred(0, 44));
        assertEquals(144, FluxMath.wear(0, 144, 363));
        assertEquals(362, FluxMath.wear(300, 144, 363), "never past broken-but-there");
        assertEquals(0, FluxMath.wear(50, -144, 363), "a trusted player's armour mends");
    }

    @Test void eachArmourPieceWearsOnItsOwn() throws Exception {
        String f = read("FluxPower.java");
        int i = f.indexOf("private void wearArmour(LivingEntity le, int amount) {");
        String body = f.substring(i, f.indexOf("\n    }\n", i));
        assertTrue(body.contains("for (ItemStack a : armour)"), "B3: each piece from its own durability");
        assertTrue(body.contains("dm.setDamage(FluxMath.wear(dm.getDamage(), amount,"));
        assertFalse(body.contains("getHelmet"));
    }

    @Test void overloadAndTheFullBeam() throws Exception {
        String f = read("FluxPower.java");
        assertTrue(f.contains("if (band == FluxMath.Band.OVERLOAD) { overload(p); return; }"), "100-200%: no beam");
        assertTrue(f.contains("gems().setEnergy(hand, Math.max(0, gems().getEnergy(hand) - loss));"), "an energy lost");
        assertTrue(f.contains("p.setHealth(Math.max(0.5, Math.min(p.getHealth(), cfg(\"beam.full.caster-health\", 1.0))));"), "200%: half a heart");
        assertEquals(1.0, config().getDouble("flux.beam.full.caster-health"), 1e-9);
        assertEquals(2.0, config().getDouble("flux.beam.full.launch-up"), 1e-9);
        assertEquals(4.0, config().getDouble("flux.beam.full.launch-back"), 1e-9);
        assertTrue(f.contains("if (trustedPlayer(p, e)) { wearArmour(le, -shred); continue; }"), "never hits a trusted player");
        assertTrue(f.contains("gl().beamHit(le, FluxMath.beamDamage(le.getHealth(), c), p);"), "vanilla damage, armour counts");
    }

    // ------------------------------------------------------------------ Ground (FX7), Burst and Conduction (FX5), true damage (B4)

    @Test void groundAndBurstDamage() {
        assertEquals(10, FluxMath.groundDamage(20, 100), 1e-9, "half the charge as a % of current health");
        assertEquals(0, FluxMath.groundDamage(20, 0), 1e-9);
        assertEquals(2.0, FluxMath.banked(12, 3), 1e-9, "12 HP taken = 6 hearts, a third banked");
        assertEquals(5, FluxMath.burstDamage(20, 10, 5), 1e-9, "(10 x 5)% of 20, halved");
        assertEquals(0, FluxMath.burstDamage(20, 0, 5), 1e-9);
        var g = config().getConfigurationSection("flux.ground");
        assertEquals(4, g.getInt("stun-seconds"));
        assertEquals(3, g.getInt("area-radius"));
        assertTrue(g.getBoolean("players-only"));
        assertEquals(35, config().getInt("cooldowns.burst"));
        assertEquals(30, config().getInt("cooldowns.beam"));
        assertEquals(120, config().getInt("cooldowns.overdrive"));
    }

    @Test void conductionsBankRunsOutPartByPart() {
        FluxMath.Bank b = new FluxMath.Bank();
        b.add(2, 0, 15_000);
        b.add(3, 10_000, 15_000);
        assertEquals(5, b.total(14_999), 1e-9);
        assertEquals(3, b.total(15_000), 1e-9, "the first part is gone after 15 s");
        assertEquals(0, b.total(25_000), 1e-9);
        b.add(4, 30_000, 15_000);
        b.clear();
        assertEquals(0, b.total(31_000), 1e-9, "spent: nothing left to run out later");
    }

    @Test void groundSharesTheBeamCooldownAndTrueHitsPopTotems() throws Exception {
        String f = read("FluxPower.java");
        int i = f.indexOf("public void onGround(EntityDamageByEntityEvent e) {");
        String body = f.substring(i, f.indexOf("\n    }\n", i));
        assertTrue(body.contains("gl().fluxCooldownLeft(p, \"beam\")") && body.contains("gl().fluxCooldownStart(p, \"beam\","), "S3: the beam's cooldown");
        assertTrue(body.contains("e.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK || gl().abilityHitting()"), "a real hit, not the beam");
        assertTrue(body.indexOf("trustedPlayer(p, v)") < body.indexOf("fluxCooldownStart"), "an ally costs no cooldown");
        int t = f.indexOf("void trueHit(LivingEntity v, double hp, Player source) {"); // package-visible: the Fireball uses it too
        String hit = f.substring(t, f.indexOf("\n    }\n", t));
        assertTrue(hit.contains("TOTEM_OF_UNDYING"), "B4: a totem pops");
        assertTrue(hit.contains("v.setKiller(source);"), "the credit");
        assertTrue(f.contains("e.deathMessage(Component.translatable(t.format,"), "Chapter 3's death messages, CombatRules can still hide names");
        assertEquals("%s was obliterated by %s", config().getString("flux.beam.death-message"));
        assertEquals("%s experienced high voltage from %s", config().getString("flux.ground.death-message"));
    }

    // ------------------------------------------------------------------ Kinetic Overdrive (FX6)

    @Test void overdrivePoints() {
        assertEquals(1.0, FluxMath.attackMultiplier(2), 1e-9);
        assertEquals(1.1, FluxMath.attackMultiplier(3), 1e-9);
        assertEquals(1.2, FluxMath.attackMultiplier(8), 1e-9);
        assertEquals(1.3, FluxMath.attackMultiplier(9), 1e-9);
        assertEquals(1.4, FluxMath.attackMultiplier(14), 1e-9);
        assertEquals(1.5, FluxMath.attackMultiplier(15), 1e-9);
        assertEquals(1.5, FluxMath.attackMultiplier(22), 1e-9, "past 15 still x1.5 (Chapter 3 gave nothing)");
        assertTrue(FluxMath.attackMilestone(3) && FluxMath.attackMilestone(15));
        assertFalse(FluxMath.attackMilestone(4) || FluxMath.attackMilestone(18));
        assertEquals(1, FluxMath.miningHaste(5));
        assertEquals(5, FluxMath.miningHaste(25));
        assertEquals(0, FluxMath.miningHaste(26));
        assertEquals(0, FluxMath.miningHaste(7));
        assertEquals(4.0, FluxMath.overdriveRadius(5, 4.0, 3.0), 1e-9);
        assertEquals(4.0, FluxMath.overdriveRadius(4, 4.0, 3.0), 1e-9);
        assertEquals(3.0, FluxMath.overdriveRadius(3, 4.0, 3.0), 1e-9);
    }

    @Test void overdriveIsARightClickOnAnEntity() throws Exception {
        String g = read("GemListener.java");
        int i = g.indexOf("public void onEntityInteract(PlayerInteractEntityEvent e) {");
        String body = g.substring(i, g.indexOf("\n    }\n", i));
        assertTrue(body.contains("if (plugin.eventRefuses(p, \"overdrive-speed\")) return; // no cooldown spent"));
        assertTrue(body.contains("plugin.flux().overdrive(p, (LivingEntity) e.getRightClicked(), gems.getEnergy(inHand));"));
        String f = read("FluxPower.java");
        assertTrue(f.contains("marks.put(o.getUniqueId(), new Mark(p.getUniqueId(), until)); // all at once (B6)"));
        assertFalse(f.contains("Meter"), "the old meter is gone");
    }

    // ------------------------------------------------------------------ Flow State, Shocking Chance, Tireless, Charged (S2)

    @Test void flowState() {
        assertEquals(0, FluxMath.flowStep(99.5));
        assertEquals(1, FluxMath.flowStep(100));
        assertEquals(20, FluxMath.flowStep(2_000));
        assertEquals(20, FluxMath.flowStep(9_000), "+200% at most");
        assertEquals(0, FluxMath.flowHaste(5));
        assertEquals(1, FluxMath.flowHaste(6));
        assertEquals(1, FluxMath.flowHaste(10));
        assertEquals(2, FluxMath.flowHaste(11));
        assertEquals(10, FluxMath.flowHaste(51));
        assertEquals(10, FluxMath.flowHaste(500));
        List<Double> bonus = config().getDoubleList("flux.flow.hit-bonus");
        assertEquals(List.of(1.6, 1.8, 2.0, 2.2, 2.4, 3.0), bonus, "Chapter 3's 0.8-1.5 hearts");
        assertEquals(1.6, FluxMath.flowHitBonus(1, bonus), 1e-9);
        assertEquals(1.6, FluxMath.flowHitBonus(3, bonus), 1e-9, "no double bonus at 3 (Chapter 3's overlapping ranges)");
        assertEquals(1.8, FluxMath.flowHitBonus(4, bonus), 1e-9);
        assertEquals(2.4, FluxMath.flowHitBonus(14, bonus), 1e-9);
        assertEquals(3.0, FluxMath.flowHitBonus(15, bonus), 1e-9);
        assertEquals(3.0, FluxMath.flowHitBonus(40, bonus), 1e-9);
        assertEquals(0, FluxMath.flowHitBonus(0, bonus), 1e-9);
    }

    @Test void passiveThresholdsAndHands() throws Exception {
        var c = config();
        assertEquals(2, c.getInt("flux.flow.min-energy"), "e>1");
        assertEquals(4, c.getInt("flux.shock.min-energy"), "e>3");
        assertEquals(5, c.getInt("flux.tireless.min-energy"), "e>4");
        assertEquals(5, c.getInt("flux.charged.min-energy"), "e>4");
        assertEquals(0.10, c.getDouble("flux.shock.chance-tier1"), 1e-9);
        assertEquals(0.20, c.getDouble("flux.shock.chance-tier2"), 1e-9);
        assertEquals(1.0, c.getDouble("flux.shock.damage"), 1e-9, "0.5 hearts");
        assertEquals(2, c.getInt("flux.shock.stun-seconds"));
        String f = read("FluxPower.java");
        assertTrue(f.contains("ItemStack off = offFlux(p, (int) cfg(\"shock.min-energy\", 4));"), "Shocking Chance: off hand");
        assertTrue(f.contains("if (eitherFlux(p, (int) cfg(\"tireless.min-energy\", 5)) == null) return;"), "Tireless: either hand");
        assertTrue(f.contains("strikeLightningEffect("), "the lightning is only a look");
        assertFalse(f.contains(".strikeLightning("));
        assertTrue(f.contains("if (trustedPlayer(p, v)) return;"), "trusted players are never shocked");
        assertTrue(f.contains("!(e.getDamager() instanceof Creeper c) || !c.isPowered()"), "Charged");
        String g = read("GemListener.java");
        assertFalse(g.contains("public void onFluxImmune("), "Tireless clears every 2 s instead of blocking (Chapter 3)");
        assertTrue(g.contains("/** Flux Tireless"), "the marker other tests slice on");
    }

    // ------------------------------------------------------------------ text, wiring, saving

    @Test void text() {
        assertEquals("17352", FluxMath.fmt(17_352));
        assertEquals("0.87", FluxMath.fmt(0.8676));
        assertEquals("100", FluxMath.fmt(100.0));
        assertEquals("§x§0§3§e§a§f§f🔮 §aok", FluxMath.colour("&#03EAFF🔮 &aok"));
        assertEquals("&#XYZ", FluxMath.colour("&#XYZ"), "not a colour: left alone");
        assertEquals("35s", FluxMath.time(34_200));
        assertEquals("2:00", FluxMath.time(120_000));
        assertEquals("&9Watt Deposit ({watts} watts)", config().getString("flux.messages.deposit-title"));
        assertEquals("&cYou don't have enough energy to charge!", config().getString("flux.messages.no-watts"));
    }

    @Test void wiring() throws Exception {
        String g = read("GemListener.java");
        int i = g.indexOf("private boolean fluxCharge(PlayerDropItemEvent e) {");
        String body = g.substring(i, i + 700);
        assertTrue(body.contains("e.setCancelled(true);"), "the gem is never dropped");
        assertTrue(body.contains("plugin.flux().toggle(p)"));
        assertFalse(g.contains("tryIngotCollect"), "FX2: no ingot feeding");
        assertTrue(g.contains("plugin.flux().tryDeposit(p, inHand)") && g.contains("e.setCancelled(true); // the item went into the watt bank"));
        assertTrue(g.contains("if (type == GemType.FLUX && plugin.flux() != null) plugin.flux().burst(p, energy);"));
        assertTrue(g.contains("case \"burst\" -> 35;") && g.contains("case \"beam\" -> 30;"));
        String f = read("FluxPower.java");
        assertTrue(f.contains("e.getAction() != InventoryAction.DROP_ONE_SLOT"), "Q on the gem in your inventory: the Watt Deposit");
        assertTrue(f.contains("new File(plugin.getDataFolder(), \"flux.yml\")"), "Q2: watts and charge are saved");
        assertTrue(read("SoulboundGemsPlugin.java").contains("if (version < 19) {"));
        assertTrue(read("BlissCommand.java").contains("case \"flux\" -> {"));
        for (String s : List.of("energy-beam", "beam-windup", "beam-windup-strong", "beam-empty", "beam-max", "overload", "deposit", "overcharge-warning", "shock"))
            assertTrue(config().contains("sounds.flux." + s), s);
        assertFalse(config().contains("sounds.flux.ingot-to-watts"));
    }

    @Test void loreHasChapterThreeNames() throws Exception {
        String m = read("GemManager.java");
        int i = m.indexOf("if (type == GemType.FLUX) {");
        String lore = m.substring(i, m.indexOf("m.setLore(", i));
        for (String s : List.of("EVERYTHING IS A FLUCTUATION", "Flow State", "Shocking Chance", "Tireless", "Conduction", "Charged",
                "Kinetic Burst", "☄ §bENERGY BEAM", "☄ §bGROUND", "🌀 §bKINETIC OVERDRIVE"))
            assertTrue(lore.contains(s), s);
        assertTrue(lore.contains("if (tier >= 2) lore.add(\"§7— Charged\");"), "Charged is Tier 2 only");
        assertFalse(lore.contains("OVERCHARGE"), "not a power of its own in Chapter 3");
    }

    // ------------------------------------------------------------------ the beam's look (beams.sk)

    @Test void looksFollowChapter3sFinerBands() {
        assertEquals(FluxMath.Look.ZERO, FluxMath.look(0));
        assertEquals(FluxMath.Look.SPARK, FluxMath.look(3));
        assertEquals(FluxMath.Look.FLICKER, FluxMath.look(10));
        assertEquals(FluxMath.Look.BOLT, FluxMath.look(15));
        assertEquals(FluxMath.Look.ARC, FluxMath.look(30));
        assertEquals(FluxMath.Look.SURGE, FluxMath.look(50));
        assertEquals(FluxMath.Look.BEAM, FluxMath.look(60));
        assertEquals(FluxMath.Look.BEAM_PLUS, FluxMath.look(70));
        assertEquals(FluxMath.Look.RAY, FluxMath.look(80));
        assertEquals(FluxMath.Look.RAY_PLUS, FluxMath.look(100));
        assertNull(FluxMath.look(150), "100-200%: no beam");
        assertEquals(FluxMath.Look.MAX, FluxMath.look(200));
    }

    @Test void onlyThe200BeamHitsOnEverySweep() {
        assertEquals(7, FluxMath.Look.MAX.sweeps().length);
        assertEquals(7, FluxMath.Look.MAX.hittingSweeps());
        assertArrayEquals(new int[] {0, 16, 34}, FluxMath.Look.BEAM.sweeps());
        for (FluxMath.Look l : FluxMath.Look.values()) if (l != FluxMath.Look.MAX) assertEquals(1, l.hittingSweeps(), l.name());
        assertEquals(6, FluxMath.Look.SPARK.bursts);
        assertEquals(8, FluxMath.Look.ARC.bursts);
    }

    @Test void theBeamHitsAlongItsWholeLineAtOnce() {
        double[] s = {0, 0, 0}, d = {1, 0, 0};
        assertEquals(0, FluxMath.distanceToBeam(s, d, 40, new double[] {30, 0, 0}), 1e-9);
        assertEquals(4, FluxMath.distanceToBeam(s, d, 40, new double[] {30, 4, 0}), 1e-9);
        assertEquals(5, FluxMath.distanceToBeam(s, d, 40, new double[] {45, 0, 0}), 1e-9, "past the end: from the end");
        assertEquals(3, FluxMath.distanceToBeam(s, d, 40, new double[] {-3, 0, 0}), 1e-9, "behind you: from the start");
    }

    @Test void coneAndPulseRadii() {
        assertEquals(0.3, FluxMath.coneRadius(0), 1e-9);
        assertEquals(2.6, FluxMath.coneRadius(9), 1e-9);
        assertEquals(2.6, FluxMath.coneRadius(30), 1e-9);
        assertEquals(5.0, FluxMath.pulseRadius(0), 1e-9);
        assertEquals(2.8, FluxMath.pulseRadius(3.3), 1e-9);
    }

    @Test void thePainterKeepsEveryBeamUnderTheBudget() {
        for (FluxMath.Look l : FluxMath.Look.values()) {
            Map<String, Integer> plan = FluxBeamFx.plan(l, 132, 120);
            assertTrue(plan.get("peak") <= 120, l + " peak " + plan.get("peak"));
            assertTrue(plan.get("jobs") > 0, l.name());
        }
        FluxBeamFx.Painter p = new FluxBeamFx.Painter(10);
        int[] ran = {0};
        for (int i = 0; i < 5; i++) p.at(0, 4, () -> ran[0]++);
        p.at(1, 4, () -> ran[0] += 100);
        assertEquals(8, p.tick());
        assertEquals(2, ran[0]);
        assertEquals(8, p.tick(), "the carried-over jobs go first");
        assertEquals(4, ran[0]);
        assertEquals(8, p.tick());
        assertTrue(p.done());
    }

    @Test void theBeamNoLongerTravels() throws Exception {
        String src = read("FluxPower.java");
        assertFalse(src.contains("blocks-per-tick"));
        assertTrue(src.contains("hitLine("));
        assertNull(config().get("flux.beam.blocks-per-tick"));
        assertEquals(1.0, config().getDouble("particles.budget"), 1e-9);
    }
}
