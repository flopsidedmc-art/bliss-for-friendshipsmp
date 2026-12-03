package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The Prismatic Edge: mana, the drill's charge and path, the dash, the Shrine slash's arc, the never-break list, the parry. */
class EdgeTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    private static String section(String s, String from, String to) {
        int a = s.indexOf(from);
        assertTrue(a >= 0, from);
        int b = s.indexOf(to, a + from.length());
        return s.substring(a, b < 0 ? s.length() : b);
    }

    // ------------------------------------------------------------------ mana

    @Test void manaCostsRegenAndRefund() throws Exception {
        YamlConfiguration c = config();
        assertEquals(100, c.getInt("prismatic-edge.mana.max"));
        assertEquals(10, c.getInt("prismatic-edge.mana.regen-per-second"));
        assertEquals(15, c.getInt("prismatic-edge.mana.cost.dash"));
        assertEquals(35, c.getInt("prismatic-edge.mana.cost.slash"));
        assertEquals(15, c.getInt("prismatic-edge.mana.cost.parry"));
        assertEquals(10, c.getInt("prismatic-edge.mana.parry-refund"));
        assertEquals(100, EdgeMath.regen(0, 100, 10, 10), 1e-9, "empty to full in 10 s");
        assertEquals(100, EdgeMath.regen(95, 100, 10, 5), 1e-9, "never past the max");
        assertTrue(EdgeMath.canPay(35, 35));
        assertFalse(EdgeMath.canPay(34.9, 35), "too little: nothing happens");
        assertEquals(65, EdgeMath.pay(100, 35), 1e-9);
        assertEquals(95, EdgeMath.refund(85, 10, 100), 1e-9);
        assertEquals(100, EdgeMath.refund(95, 10, 100), 1e-9);
        assertEquals(6.5, EdgeMath.secondsToFull(35, 100, 10), 1e-9, "what the hotbar sweep would have shown");
        assertEquals(0.35f, EdgeMath.barFill(35, 100), 1e-6);
        assertEquals(1f, EdgeMath.barFill(100, 100), 1e-6);
        String e = read("PrismaticEdge.java");
        assertTrue(e.contains("p.sendExperienceChange(EdgeMath.barFill(mana(p), max), p.getLevel());"), "the bar's fill is mana, the level stays real");
        assertTrue(e.contains("p.sendExperienceChange(p.getExp(), p.getLevel()); // the real bar back"));
        assertTrue(section(e, "public void onJoin(PlayerJoinEvent e) {", "}").contains("mana.put(e.getPlayer().getUniqueId(), max())"), "full on join");
    }

    // ------------------------------------------------------------------ the drill's charge

    @Test void readyOnlyAtFullManaAndOffCooldown() throws Exception {
        assertTrue(EdgeMath.drillReady(100, 100, 0), "full mana, off cooldown: READY, no hits needed");
        assertFalse(EdgeMath.drillReady(99.5, 100, 0), "below full: not ready");
        assertFalse(EdgeMath.drillReady(100, 100, 1), "on cooldown: not ready");
        assertEquals(45, config().getInt("prismatic-edge.drill.cooldown-seconds"));
        String d = read("EdgeDrill.java");
        String end = section(d, "void end(Player p, boolean burst) {", "/** No damage");
        assertTrue(end.contains("edge.startCooldown(it); // the cooldown starts when the drill ends"), "the cooldown starts when the drill ends");
        assertTrue(read("PrismaticEdge.java").contains("PersistentDataType.LONG, System.currentTimeMillis() + cooldownMs()"), "on the Edge itself");
        String m = read("EdgeMoves.java");
        assertTrue(m.indexOf("boolean wasReady = edge.drillReady(p,") < m.indexOf("edge.spend(p, edge.cfg(\"mana.cost.dash\""), "READY is checked before the backstep pays");
        assertTrue(d.contains("if (!wasReady) return;"), "not ready: the backstep is just a dash");
    }

    @Test void theChimeFiresOncePerReadiness() {
        boolean was = false;
        int chimes = 0;
        // full, then 99 (a dash), refilling to full, then staying full for a while: two readinesses, two chimes
        boolean[] states = {true, true, true, false, false, true, true, true, true};
        for (boolean ready : states) {
            if (EdgeMath.rising(was, ready)) chimes++;
            was = ready;
        }
        assertEquals(2, chimes, "once each time it becomes ready, never while it stays ready");
        assertFalse(EdgeMath.rising(true, true), "no chime on every regen tick while full");
    }

    @Test void theNameStates() throws Exception {
        assertEquals("ready", EdgeMath.state(true, 0));
        assertEquals("cd:32", EdgeMath.state(false, 31_200), "seconds rounded up");
        assertEquals("", EdgeMath.state(false, 0));
        assertEquals(" (ʀᴇᴀᴅʏ)", EdgeMath.nameSuffix("ready"));
        assertEquals(" (32ꜱ)", EdgeMath.nameSuffix("cd:32"));
        assertEquals("", EdgeMath.nameSuffix(""), "normally just ᴘʀɪꜱᴍᴀᴛɪᴄ ᴇᴅɢᴇ");
        String e = read("PrismaticEdge.java");
        assertTrue(e.contains("if (!want.equals(now)) style(it, want);"), "the item is only rewritten when what it shows changes (once a second at most)");
        assertTrue(e.contains("m.setEnchantmentGlintOverride(ready); // the shimmer only ever means READY"));
        assertTrue(e.contains("Prismatic Drill [full mana: backstep, then double left-click · "), "the lore line");
        assertFalse(e.contains("countHit") || e.contains("hits-needed"), "no hit counter left");
    }

    @Test void theOldChargeKeyIsGone() throws Exception {
        assertFalse(config().contains("prismatic-edge.drill.hits-needed"));
        assertTrue(read("SoulboundGemsPlugin.java").contains("c.set(\"prismatic-edge.drill.hits-needed\", null)"), "removed from old configs once");
        assertTrue(read("SoulboundGemsPlugin.java").contains("if (version < 15) {"));
        assertTrue(read("PrismaticEdge.java").contains("m.getPersistentDataContainer().remove(keyCharge); // the old 20-hit charge"), "and from old Edges");
    }

    // ------------------------------------------------------------------ the drill's path

    @Test void drillPathAndTunnel() {
        List<double[]> path = EdgeMath.drillPath(new double[] {0, 64, 0}, new double[] {1, 0, 0}, 0.6, 20, 40);
        assertEquals(33, path.size(), "20 blocks at 0.6 a tick");
        assertEquals(19.8, path.get(path.size() - 1)[0], 1e-9);
        assertEquals(40, EdgeMath.drillPath(new double[] {0, 0, 0}, new double[] {0, 1, 0}, 0.1, 20, 40).size(), "never past 40 ticks");
        List<double[]> cs = EdgeMath.crossSection(new double[] {0.5, 64.5, 0.5}, new double[] {1, 0, 0});
        assertEquals(9, cs.size(), "3x3, at most 9 blocks a tick");
        assertEquals(9, EdgeMath.blocks(cs).size(), "nine different blocks");
        for (double[] p : cs) assertEquals(0.5, p[0], 1e-9, "at right angles to the way it goes");
        List<double[]> down = EdgeMath.crossSection(new double[] {0.5, 64.5, 0.5}, new double[] {0, -1, 0});
        for (double[] p : down) assertEquals(64.5, p[1], 1e-9, "straight down: a flat 3x3");
        assertEquals(2.0, EdgeMath.toLine(new double[] {0, 2, 0}, new double[] {0, 0, 0}, new double[] {1, 0, 0}), 1e-9, "pull radius measure");
    }

    @Test void drillTunnelIsFiveByFive() throws Exception {
        assertEquals(5, config().getInt("prismatic-edge.drill.tunnel-size"));
        List<double[]> cs = EdgeMath.crossSection(new double[] {0.5, 64.5, 0.5}, new double[] {1, 0, 0}, 5);
        assertEquals(25, cs.size(), "5x5, at most 25 blocks a tick");
        assertEquals(25, EdgeMath.blocks(cs).size(), "25 different blocks");
        double minY = 1e9, maxY = -1e9, minZ = 1e9, maxZ = -1e9;
        for (double[] p : cs) {
            assertEquals(0.5, p[0], 1e-9, "at right angles to the way it goes");
            minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]); minZ = Math.min(minZ, p[2]); maxZ = Math.max(maxZ, p[2]);
        }
        assertEquals(4.0, maxY - minY, 1e-9, "5 blocks tall, centred");
        assertEquals(4.0, maxZ - minZ, 1e-9, "5 blocks wide, centred");
        assertEquals(9, EdgeMath.crossSection(new double[] {0.5, 64.5, 0.5}, new double[] {1, 0, 0}, 3).size(), "3 is still 3x3");
        assertTrue(read("EdgeDrill.java").contains("int size = (int) edge.cfg(\"drill.tunnel-size\", 5);"), "the drill uses the size");
    }

    // ------------------------------------------------------------------ the dash

    @Test void dashIsOneImpulse() throws Exception {
        String m = read("EdgeMoves.java");
        String dash = section(m, "private void dash(Player p, EdgeMath.Key key) {", "\n    }\n");
        assertEquals(1, dash.split("setVelocity\\(", -1).length - 1, "one velocity set per dash");
        assertTrue(dash.contains("p.setVelocity(impulse);"));
        assertTrue(dash.indexOf("p.setFallDistance(0);") >= 0 && dash.indexOf("p.setFallDistance(0);") < dash.indexOf("p.setVelocity(impulse);"),
                "fall distance reset at the start");
        assertFalse(m.contains("teleport("), "never a teleport");
        String watch = section(m, "private void watch(Player p, Vector impulse) {", "\n    }\n");
        assertEquals(1, watch.split("setVelocity\\(", -1).length - 1, "the watch only ever cuts speed at a wall");
        assertTrue(watch.contains("stopped[0] = true;\n                p.setVelocity(new Vector(0, p.getVelocity().getY(), 0));"),
                "a wall cuts the sideways speed once, the vertical kept");
        assertTrue(watch.contains("if (stopped[0] || flat.lengthSquared() < 1e-6) return;"), "and only once");
        assertTrue(watch.contains("n[0]++ >= 4"), "breadcrumbs for 4 ticks, from the real path");
        assertTrue(watch.contains("crumbsAlong(last[0], body, impulse);"));
    }

    @Test void dashSpeedsReachTheDistance() {
        YamlConfiguration c = config();
        double h = c.getDouble("prismatic-edge.dash.horizontal-speed"), v = c.getDouble("prismatic-edge.dash.vertical-speed");
        assertEquals(1.0, h);
        assertEquals(0.62, v);
        for (String k : new String[] {"distance", "rise", "ticks"}) assertFalse(c.contains("prismatic-edge.dash." + k), k + " is gone");
        // vanilla air physics: across x0.91 a tick; up (v - 0.08) x0.98 a tick
        double x = 0, y = 0, vx = h, vy = v, top = 0, xAtTop = 0;
        int t = 0;
        do {
            x += vx; y += vy; vx *= 0.91; vy = (vy - 0.08) * 0.98; t++;
            if (y > top) { top = y; xAtTop = x; }
        } while (y > 0 && t < 100);
        assertEquals(2.5, top, 0.1, "about a 2.5-block rise");
        assertEquals(6.0, xAtTop, 0.2, "about 6 blocks across by the top");
        assertEquals(8.7, x, 0.3, "about 8.7 by the time you're back at your starting height");
    }

    @Test void doubleTaps() {
        EdgeMath.DoubleTap d = new EdgeMath.DoubleTap();
        assertFalse(d.update(true, 0, 250));
        assertFalse(d.update(false, 80, 250));
        assertTrue(d.update(true, 200, 250), "press, release, press within 250 ms");
        d.update(false, 260, 250);
        assertFalse(d.update(true, 320, 250), "a third tap starts a new pair");
        EdgeMath.DoubleTap slow = new EdgeMath.DoubleTap();
        slow.update(true, 0, 250);
        slow.update(false, 100, 250);
        assertFalse(slow.update(true, 400, 250), "too slow");
        EdgeMath.DoubleTap held = new EdgeMath.DoubleTap();
        held.update(true, 0, 250);
        assertFalse(held.update(true, 100, 250), "held down is no double-tap");
        // each key has its own detector, so W then D is never a double-tap (EdgeMoves keeps one per key)
    }

    @Test void dashChargesDirectionAndAirOnly() throws Exception {
        assertEquals(2, config().getInt("prismatic-edge.dash.charges"));
        assertEquals(2, EdgeMath.charges(0, true, 2), "back the moment you land");
        assertEquals(0, EdgeMath.charges(0, false, 2), "no third dash in the air");
        assertArrayEquals(new double[] {0, 1}, EdgeMath.dashDir(EdgeMath.Key.FORWARD, 0f), 1e-9, "facing south, W goes south");
        assertArrayEquals(new double[] {0, -1}, EdgeMath.dashDir(EdgeMath.Key.BACK, 0f), 1e-9);
        assertArrayEquals(new double[] {-1, 0}, EdgeMath.dashDir(EdgeMath.Key.RIGHT, 0f), 1e-9, "facing south, your right is west");
        assertArrayEquals(new double[] {1, 0}, EdgeMath.dashDir(EdgeMath.Key.LEFT, 0f), 1e-9);
        assertArrayEquals(new double[] {-1, 0}, EdgeMath.dashDir(EdgeMath.Key.FORWARD, 90f), 1e-9, "facing west");
        String m = read("EdgeMoves.java");
        assertTrue(m.contains("if (p.isOnGround() || p.isInWater() || p.isInLava() || p.isGliding() || p.isInsideVehicle()) return;"), "air only");
        assertTrue(m.contains("plugin.eventRefuses(p, \"edge-dash\")"));
        assertTrue(read("EventBlock.java").contains("\"edge-dash\", \"edge-drill\""), "movement powers: blocked in Motion");
    }

    // ------------------------------------------------------------------ the Shrine slash

    private static double dist(double[] a, double[] b) { return Math.sqrt(Math.pow(a[0] - b[0], 2) + Math.pow(a[1] - b[1], 2) + Math.pow(a[2] - b[2], 2)); }

    @Test void slashArcLevel() throws Exception {
        double[] eye = {0, 65.6, 0}, look = EdgeMath.look(0, 0), right = EdgeMath.right(0);
        List<double[]> arc = EdgeMath.arc(eye, look, right, 5, 10, 0.25);
        for (double[] p : arc) {
            assertEquals(5.0, dist(p, eye), 1e-9, "every point at the radius");
            assertEquals(65.6, p[1], 1e-9, "level: a flat cut");
        }
        double len = 0;
        for (int i = 1; i < arc.size(); i++) len += dist(arc.get(i), arc.get(i - 1));
        assertEquals(10, len, 0.3, "10 blocks along the curve");
        double[] mid = arc.get(arc.size() / 2);
        assertEquals(0, mid[0], 0.2, "the middle is where you look");
        assertTrue(arc.get(0)[0] < 0, "it starts on your right (west, facing south)");
    }

    @Test void slashArcFollowsYourPitch() {
        double[] eye = {0, 70, 0};
        List<double[]> down = EdgeMath.arc(eye, EdgeMath.look(0, 45), EdgeMath.right(0), 5, 10, 0.25);
        double[] mid = down.get(down.size() / 2), end = down.get(0);
        assertEquals(70 - 5 * Math.sin(Math.toRadians(45)), mid[1], 0.05, "45 down: deepest at the middle");
        assertTrue(end[1] > mid[1] && end[1] < 70, "its ends curve back up toward eye level");
        List<double[]> up = EdgeMath.arc(eye, EdgeMath.look(0, -45), EdgeMath.right(0), 5, 10, 0.25);
        assertTrue(up.get(up.size() / 2)[1] > 70, "45 up: tilted the other way");
        List<int[]> blocks = EdgeMath.blocks(EdgeMath.arc(new double[] {0.5, 65.6, 0.5}, EdgeMath.look(0, 0), EdgeMath.right(0), 5, 10, 0.25));
        assertTrue(blocks.size() >= 10 && blocks.size() <= 16, "about one block a block along 10 blocks, got " + blocks.size());
        for (int i = 1; i < blocks.size(); i++) {
            int[] a = blocks.get(i - 1), b = blocks.get(i);
            assertTrue(Math.abs(a[0] - b[0]) <= 1 && Math.abs(a[1] - b[1]) <= 1 && Math.abs(a[2] - b[2]) <= 1, "no gaps");
        }
    }

    @Test void neverBreakAndKeepOut() throws Exception {
        for (String m : List.of("BEDROCK", "BARRIER", "COMMAND_BLOCK", "END_PORTAL_FRAME", "STRUCTURE_BLOCK", "JIGSAW", "LIGHT"))
            assertTrue(EdgeMath.unbreakable(m, 1f), m);
        assertTrue(EdgeMath.unbreakable("ANYTHING", -1f), "no hardness: unbreakable");
        assertFalse(EdgeMath.unbreakable("STONE", 1.5f));
        assertEquals(EdgeMath.Cut.PASS, EdgeMath.cut(true, false, false), "air and liquids: passed through");
        assertEquals(EdgeMath.Cut.NEVER, EdgeMath.cut(false, true, false));
        assertEquals(EdgeMath.Cut.NEVER, EdgeMath.cut(false, false, true), "a protected spot");
        assertEquals(EdgeMath.Cut.BREAK, EdgeMath.cut(false, false, false));
        String b = read("EdgeBreak.java");
        for (String s : List.of("plugin.land().protectedSpot(b)", "plugin.pedestal().isPart(b)", "plugin.halo().isShrine(b)", "plugin.land().owns(b)"))
            assertTrue(b.contains(s), s);
        assertEquals(EdgeMath.Tool.PICKAXE, EdgeMath.tool(true, false, false, false), "stone and ores: a pickaxe's drops");
        assertEquals(EdgeMath.Tool.SHOVEL, EdgeMath.tool(false, false, true, false));
        assertEquals(EdgeMath.Tool.AXE, EdgeMath.tool(false, true, false, false));
        assertEquals(EdgeMath.Tool.SWORD, EdgeMath.tool(false, false, false, false));
        assertTrue(b.contains("Enchantment.FORTUNE") && b.contains("Enchantment.SILK_TOUCH"), "only the Edge's own Fortune or Silk Touch");
        assertTrue(read("EdgeDrill.java").contains("if (cut == EdgeMath.Cut.NEVER) { end(p, true); return; }"), "a never-break block stops the drill");
    }

    @Test void slashIsThreeBlocksThick() throws Exception {
        assertEquals(3, config().getInt("prismatic-edge.slash.thickness"));
        double[] eye = {0, 65.6, 0}, look = EdgeMath.look(0, 0), right = EdgeMath.right(0);
        List<double[]> arc = EdgeMath.arc(eye, look, right, 5, 10, 0.25);
        assertSame(arc, EdgeMath.thick(arc, look, right, 1), "1 = just the arc");
        List<double[]> thick = EdgeMath.thick(arc, look, right, 3);
        assertEquals(arc.size() * 3, thick.size());
        for (double[] p : thick) assertTrue(Math.abs(p[1] - 64.6) < 1e-9 || Math.abs(p[1] - 65.6) < 1e-9 || Math.abs(p[1] - 66.6) < 1e-9,
                "a level swing is 3 blocks tall, centred on the arc");
        int thin = EdgeMath.blocks(arc).size(), cut = EdgeMath.blocks(thick).size();
        assertEquals(thin * 3, cut, "three times the blocks");
        // looking straight down, the swing plane stands up: the thickness goes sideways, never along your look
        double[] down = EdgeMath.look(0, 90);
        for (double[] p : EdgeMath.thick(List.of(new double[] {0, 60, 0}), down, right, 3)) assertEquals(60, p[1], 1e-9);
        assertTrue(read("ShrineSlash.java").contains("cut(p, w, EdgeMath.blocks(EdgeMath.thick(points, look, right, (int) edge.cfg(\"slash.thickness\", 3))));"));
    }

    @Test void slashHitsOncePerTarget() throws Exception {
        String s = read("ShrineSlash.java");
        String cut = section(s, "private void cut(Player p, World w, List<int[]> blocks) {", "\n    }\n}");
        assertTrue(cut.contains("Set<UUID> hit = new HashSet<>(); // once per slash") && cut.contains("!hit.add(le.getUniqueId())"));
        assertTrue(cut.contains("new BoundingBox(b[0], b[1], b[2], b[0] + 1, b[1] + 2, b[2] + 1)"), "the cut and the block above it");
        assertTrue(cut.contains("le.equals(p)"), "never you");
        assertTrue(cut.contains("plugin.listener().rawAbilityHit(le, dmg, p)"), "an ability hit: the cap and Broken apply");
        assertEquals(10.0, config().getDouble("prismatic-edge.slash.damage"));
        assertEquals(10, config().getInt("prismatic-edge.slash.length"));
    }

    // ------------------------------------------------------------------ the parry

    @Test void parryWindowReflectAndGaps() throws Exception {
        assertTrue(EdgeMath.inWindow(1500, 1400));
        assertFalse(EdgeMath.inWindow(1500, 1501), "too early: the hit lands");
        assertFalse(EdgeMath.inWindow(0, 0));
        assertEquals(4.0, EdgeMath.reflect(8, 0.5), 1e-9);
        assertTrue(EdgeMath.gapOk(0, 750, 750) && !EdgeMath.gapOk(0, 749, 750));
        YamlConfiguration c = config();
        assertEquals(500, c.getInt("prismatic-edge.parry.window-ms"));
        assertEquals(0.5, c.getDouble("prismatic-edge.parry.reflect"));
        assertEquals(750, c.getInt("prismatic-edge.parry.gap-ms"));
        assertEquals(1000, c.getInt("prismatic-edge.slash.gap-ms"));
        String m = read("EdgeMoves.java");
        assertTrue(m.contains("@EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)\n    public void onParry("), "never on a hit already cancelled");
        assertTrue(m.contains("edge.refund(p, edge.cfg(\"mana.parry-refund\", 10));"));
    }

    // ------------------------------------------------------------------ the item, uniqueness, the old keys

    @Test void theItemAndItsProtections() throws Exception {
        String e = read("PrismaticEdge.java");
        assertTrue(e.contains("new NamespacedKey(\"blissgems\", \"prismatic_edge\")"));
        assertTrue(e.contains("new NamespacedKey(plugin, \"prismatic\")"), "the same tag as before: anything that recognised an Edge still does");
        assertTrue(e.contains("EquipmentSlotGroup.MAINHAND") && e.contains("Attribute.ENTITY_INTERACTION_RANGE") && e.contains("Attribute.BLOCK_INTERACTION_RANGE"));
        assertTrue(e.contains("NamespacedKey.minecraft(\"base_attack_damage\"), 7.0"), "the sword's own damage kept");
        assertFalse(e.contains("Deleted a Prismatic Edge"), "any number of Edges may exist");
        assertTrue(e.contains("now holds the "), "picking it up is announced");
        assertTrue(e.contains("item.setUnlimitedLifetime(true);") && e.contains("m.setDamageResistant(org.bukkit.tag.DamageTypeTags.IS_FIRE);"), "on the ground: no despawn, lava, fire");
        assertTrue(e.contains("e.getCause() != EntityRemoveEvent.Cause.OUT_OF_WORLD"), "the void: world spawn");
        assertTrue(e.contains("top != InventoryType.ENCHANTING && top != InventoryType.ANVIL"), "never in a container, but it can be enchanted");
        assertEquals(1.5, config().getDouble("prismatic-edge.reach.bonus"));
        assertEquals(5.0, config().getDouble("prismatic-edge.reach.max"));
        assertTrue(read("AuratusGem.java").contains("plugin.prismaticEdge().holds(p)"), "the Auratus' reach never stacks past the max");
    }

    @Test void theOldDashKeysAreMigrated() throws Exception {
        String s = read("SoulboundGemsPlugin.java");
        assertTrue(s.contains("if (version >= 16) return;") && s.contains("c.set(\"balance-version\", 16);"));
        String v16 = section(s, "if (version < 16) {", "c.set(\"balance-version\", 16);");
        for (String k : new String[] {"distance", "rise", "ticks"}) assertTrue(v16.contains("\"prismatic-edge.dash." + k + "\""), k);
        assertTrue(v16.contains("c.set(k, null)"));
    }

    @Test void noEnergyOutOfTenAnywhere() throws Exception {
        try (var files = Files.list(Path.of("src/main/java/dev/soulbound"))) {
            for (Path f : (Iterable<Path>) files::iterator) {
                String src = Files.readString(f);
                assertFalse(src.matches("(?s).*[Ee]nergy[^\n]{0,80}\"/10.*"), f.getFileName() + ": no n/10 energy text");
            }
        }
        String gm = read("GemManager.java");
        assertTrue(gm.contains("LORE_VERSION = 14"), "old lore is rebuilt once");
        assertTrue(gm.contains("\"Tier \" + tier + \" • \" + EnergyStage.name(energy)"), "the lore shows the stage");
    }

    @Test void oldKeysAreGone() throws Exception {
        YamlConfiguration c = config();
        for (String k : List.of("cleave-damage-hp", "cleave-cooldown-seconds", "dismantle-damage-hp", "dismantle-cooldown-seconds",
                "parry-window-ms", "parry-reflect-hp", "parry-cooldown-seconds", "marker-interval-ticks"))
            assertFalse(c.contains("prismatic-edge." + k), k);
        assertTrue(c.isConfigurationSection("prismatic-edge.reach"), "reach is a section now (was 6.5)");
        String m = read("SoulboundGemsPlugin.java");
        assertTrue(m.contains("if (version < 14) {") && m.contains("\"dismantle-damage-hp\""), "old configs cleaned once");
        String e = read("PrismaticEdge.java");
        for (String gone : List.of("useDismantle", "useCleave", "drawAimLine", "drawSukunaAmbient")) assertFalse(e.contains(gone), gone);
    }
}
