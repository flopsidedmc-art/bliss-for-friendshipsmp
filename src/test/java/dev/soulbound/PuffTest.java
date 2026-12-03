package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Puff: Dash's contact hit and distance, the Breezy Bash wind blast, and the hit combo. */
class PuffTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static YamlConfiguration config() { return YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")); }

    private static double[] player(double x, double y, double z) { return new double[] {x - 0.3, y, z - 0.3, x + 0.3, y + 1.8, z + 0.3}; }

    // ------------------------------------------------------------------ Dash: contact

    @Test void onlyATouchHurts() {
        double[] me = player(0, 64, 0);
        assertTrue(PuffMath.touching(me, player(0.5, 64, 0)), "hitboxes overlapping");
        assertTrue(PuffMath.touching(me, player(0.6, 64, 0)), "just touching");
        assertFalse(PuffMath.touching(me, player(1.5, 64, 0)), "dashing past a little to the side: no damage");
        assertFalse(PuffMath.touching(me, player(0, 67, 0)), "above you");
    }

    @Test void aFastDashCantSkipPastSomeone() {
        double[] before = player(0, 64, 0), after = player(2, 64, 0); // 2 blocks in one tick
        double[] target = player(1, 64, 0);
        assertFalse(PuffMath.touching(before, target), "where you were doesn't touch them");
        assertFalse(PuffMath.touching(after, target), "nor where you are now");
        assertTrue(PuffMath.sweptTouch(before, after, target), "the path between catches them");
    }

    @Test void onlyThePathYouReallyTookHurts() {
        // a diagonal: 2 blocks east and 2 south in one tick
        double[] before = player(0, 64, 0), after = player(2, 64, 2);
        assertTrue(PuffMath.sweptTouch(before, after, player(1, 64, 1)), "someone on the path");
        assertFalse(PuffMath.sweptTouch(before, after, player(2, 64, 0)), "someone beside the path's corner: not touched");
        assertFalse(PuffMath.sweptTouch(before, after, player(0, 64, 2)), "nor the other corner");
        // a lag spike: 8 blocks in one tick, someone 2 blocks to the side
        assertFalse(PuffMath.sweptTouch(player(0, 64, 0), player(8, 64, 0), player(4, 64, 2)), "a long jump doesn't widen the box");
        assertTrue(PuffMath.sweptTouch(player(0, 64, 0), player(8, 64, 0), player(4, 64, 0.4)), "but still hits who's on the line");
        // a teleport (a pearl mid-dash): only where you are now
        assertFalse(PuffMath.sweptTouch(player(0, 64, 0), player(30, 64, 0), player(15, 64, 0)));
        assertTrue(PuffMath.sweptTouch(player(0, 64, 0), player(30, 64, 0), player(30.4, 64, 0)));
        assertTrue(PuffMath.sweptTouch(player(0, 64, 0), player(0, 64, 0), player(0.5, 64, 0)), "standing still: your own box");
    }

    @Test void theDashBumpNeverLaunchesAndSparesYourOwn() throws Exception {
        String g = read("GemListener.java");
        assertTrue(g.contains("if (gems.getTier(gem) >= 2 && EnergyStage.allowsPowers(gems.getEnergy(gem)) && meleeHit && abilityHits <= 0"),
                "Breezy Bash [Hit]: only your own melee hits");
        int i = g.indexOf("private void dashContact(");
        String body = g.substring(i, g.indexOf("private static double[] box(", i));
        assertTrue(body.contains("PuffMath.sweptTouch(box(from), box(to), box(le.getBoundingBox()))"));
        assertTrue(body.contains("e.equals(p.getVehicle()) || p.getPassengers().contains(e)"), "not your mount or passengers");
        assertTrue(body.contains("pet.getOwner().getUniqueId().equals(p.getUniqueId())"), "not your own pets");
    }

    @Test void oncePerTargetEvery10Ticks() {
        assertTrue(PuffMath.contactReady(null, 100, 10), "the first touch");
        assertFalse(PuffMath.contactReady(100L, 105, 10), "not again within 10 ticks");
        assertTrue(PuffMath.contactReady(100L, 110, 10), "a hit each pass");
    }

    @Test void trustedAreNeverHurtAndTheOldDotIsGone() throws Exception {
        String g = read("GemListener.java");
        int i = g.indexOf("private void dashContact(");
        String body = g.substring(i, i + 900);
        assertTrue(body.contains("if (e instanceof Player o && isTrusted(p, o)) continue;"));
        assertTrue(body.contains("PuffMath.contactReady(dashHits.get(k), tick, 10)"));
        assertFalse(g.contains("dashHurt("), "no more hurting once a second after you pass");
        assertFalse(g.contains("PotionEffectType.SLOW_FALLING, 60"), "no Slow Falling");
    }

    // ------------------------------------------------------------------ Dash: distance and the rise cap

    @Test void sixteenBlocksAndNoTripToSpace() {
        YamlConfiguration c = config();
        double distance = c.getDouble("abilities.dash.distance"), maxRise = c.getDouble("abilities.dash.max-rise");
        int ticks = c.getInt("abilities.dash.ticks");
        assertEquals(16, distance, 1e-9);
        assertEquals(16, maxRise, 1e-9);
        assertEquals(40, c.getInt("cooldowns.dash"), "the 40 s cooldown stays");
        // straight up, in the air: the one impulse, flown with vanilla physics, ends 16 up after 8 ticks
        double[] up = fly(PuffMath.dashImpulse(0, 16, 0, ticks), null, ticks, false);
        assertEquals(16, up[1], 1e-6, "looking straight up: 16 blocks up, and it stops there");
        assertArrayEquals(new double[] {0, 16, 0}, PuffMath.dashTarget(0, 1, 0, distance, maxRise, false), 1e-9);
        assertEquals(10, PuffMath.dashTarget(0, 1, 0, distance, 10, false)[1], 1e-9, "never above max-rise");
        // flat, in the air
        double[] flat = fly(PuffMath.dashImpulse(16, 0, 0, ticks), null, ticks, false);
        assertEquals(16, flat[0], 1e-6, "16 blocks, not 40");
        assertEquals(0, flat[1], 1e-6, "back at the height it started (a small hop on the way)");
        // a 30-degree climb
        double[] t30 = PuffMath.dashTarget(Math.cos(Math.PI / 6), Math.sin(Math.PI / 6), 0, distance, maxRise, false);
        double[] climb = fly(PuffMath.dashImpulse(t30[0], t30[1], t30[2], ticks), null, ticks, false);
        assertEquals(t30[0], climb[0], 1e-6);
        assertEquals(t30[1], climb[1], 1e-6);
        // from the ground: the first tick has the ground's friction; the one top-up a tick in makes it up
        double[] target = PuffMath.dashTarget(1, 0, 0, distance, maxRise, true);
        double[] imp = PuffMath.dashImpulse(target[0], target[1], target[2], ticks);
        double[] noTopUp = fly(imp, null, ticks, true);
        assertTrue(noTopUp[0] < 11, "without it the ground eats a third of the dash: " + noTopUp[0]);
        double[] ground = fly(imp, PuffMath.dashTopUp(target, imp, ticks), ticks, true);
        assertEquals(16, ground[0], 1e-6, "with it: 16 blocks from the ground too");
        // looking down from the ground: level, never into the floor; in the air it still goes down
        assertEquals(0, PuffMath.dashTarget(1, -1, 0, distance, maxRise, true)[1], 1e-9);
        assertTrue(PuffMath.dashImpulse(0, -16, 0, ticks)[1] < 0, "looking down in the air still dashes down");
        // never a speed the motion packet can't carry (3.9 a tick at most on each axis)
        for (double[] r : new double[][] {{16, 0, 0}, {0, 16, 0}, {11.3, 11.3, 0}, {0, -16, 0}})
            for (double v : PuffMath.dashImpulse(r[0], r[1], r[2], ticks)) assertTrue(Math.abs(v) < 3.9, "speed " + v);
        assertTrue(PuffMath.dashOver(3, 16, 0, 16, 8, 8), "blocked by a wall: it ends on time");
        assertTrue(PuffMath.dashOver(16, 16, 0, 16, 3, 8), "the distance covered: it ends");
        assertFalse(PuffMath.dashOver(10, 16, 0, 16, 5, 8));
    }

    /**
     * Vanilla player air physics over {@code ticks}: move, then sideways x0.91 (x0.546 on the first tick from the
     * ground) and up/down (v - 0.08) x 0.98. {@code topUp}, if given, replaces the velocity after the first tick.
     */
    private static double[] fly(double[] v0, double[] topUp, int ticks, boolean fromGround) {
        double x = 0, y = 0, z = 0, vx = v0[0], vy = v0[1], vz = v0[2];
        for (int t = 0; t < ticks; t++) {
            x += vx; y += vy; z += vz;
            double drag = t == 0 && fromGround ? PuffMath.GROUND_DRAG : PuffMath.AIR_DRAG;
            vx *= drag; vz *= drag; vy = (vy - PuffMath.GRAVITY) * PuffMath.FALL_DRAG;
            if (t == 0 && topUp != null) { vx = topUp[0]; vy = topUp[1]; vz = topUp[2]; }
        }
        return new double[] {x, y, z};
    }

    @Test void theDashIsOneImpulse() throws Exception {
        String g = read("GemListener.java");
        int a = g.indexOf("private void useDash(Player p, int energy) {");
        String dash = g.substring(a, g.indexOf("private final Map<String, Long> dashHits", a));
        assertEquals(3, dash.split("setVelocity\\(", -1).length - 1, "the impulse, the one ground top-up, the stop: nothing per tick");
        assertTrue(dash.contains("p.setVelocity(new Vector(impulse[0], impulse[1], impulse[2])); // the one impulse"));
        assertTrue(dash.contains("if (tick == 1 && fromGround) {"), "the top-up only from the ground, only once");
        assertFalse(dash.contains("dashStep") || dash.contains("dashSpeed"), "no speed re-set every tick");
    }

    @Test void theSlamIsOnlyFallDamage() throws Exception {
        String g = read("GemListener.java");
        int a = g.indexOf("private void useBreezyHit(Player attacker, LivingEntity victim) {");
        String hit = g.substring(a, g.indexOf("usedOn(attacker", a));
        assertFalse(hit.contains("abilityDamage") || hit.contains(".damage("), "no hit of its own");
        assertTrue(hit.contains("victim.setVelocity(new Vector(0, 1.8, 0));") && hit.contains("victim.setVelocity(new Vector(0, -2.5, 0))"),
                "the launch and the slam stay");
        assertTrue(hit.contains("victim.setFallDistance(0); // the fall counts from the top"));
        // launched 1.8 up for 15 ticks: about 16 blocks, so vanilla fall damage of about 13 HP before Feather Falling/Protection
        double y = 0, v = 1.8;
        for (int t = 0; t < 15; t++) { y += v; v = (v - 0.08) * 0.98; }
        assertEquals(16, y, 0.5);
    }

    @Test void itStopsInsteadOfCarryingOn() throws Exception {
        String g = read("GemListener.java");
        assertTrue(g.contains("p.setVelocity(new Vector(v.getX() * 0.2, Math.min(0, v.getY()), v.getZ() * 0.2)); // it stops here"));
    }

    // ------------------------------------------------------------------ Breezy Bash: the wind blast

    @Test void shovedAwayNotUp() {
        double[] v = PuffMath.repel(2, 0, 6, 1.8, 0.35);
        assertTrue(v[0] > 0 && v[2] == 0, "straight away from you");
        assertTrue(v[1] > 0 && v[1] < 0.5, "a little lift, not into the sky");
        assertTrue(v[0] > 3 * v[1], "mostly sideways");
        double[] back = PuffMath.repel(-3, -3, 6, 1.8, 0.35);
        assertTrue(back[0] < 0 && back[2] < 0, "whichever side they're on");
        assertArrayEquals(new double[] {0, 0, 0}, PuffMath.repel(7, 0, 6, 1.8, 0.35), "outside the radius: nothing");
    }

    @Test void strongerTheCloserTheyAre() {
        double near = PuffMath.repel(0.5, 0, 6, 1.8, 0.35)[0], mid = PuffMath.repel(3, 0, 6, 1.8, 0.35)[0], far = PuffMath.repel(6, 0, 6, 1.8, 0.35)[0];
        assertTrue(near > mid && mid > far);
        assertEquals(1.8 * 0.4, far, 1e-9, "40% at the edge");
        assertEquals(1.0, PuffMath.falloff(0, 6), 1e-9);
        YamlConfiguration c = config();
        assertEquals(6, c.getDouble("abilities.breezy-bash.radius"), 1e-9);
        assertEquals(1.8, c.getDouble("abilities.breezy-bash.push"), 1e-9);
        assertEquals(0.35, c.getDouble("abilities.breezy-bash.up"), 1e-9);
        assertEquals(2.0, c.getDouble("abilities.breezy-bash.damage"), 1e-9);
        assertEquals(60, c.getInt("cooldowns.bash"), "its 60 s cooldown stays");
    }

    @Test void bothBreezyBashesAndTheLore() throws Exception {
        String g = read("GemListener.java");
        assertTrue(g.contains("useWindBlast(p);"), "left-click: the wind blast");
        assertTrue(g.contains("private void useBreezyHit(Player attacker, LivingEntity victim) {"), "hit: the launch and slam, as before");
        String lore = read("GemManager.java");
        assertTrue(lore.contains("[Left-click: a wind blast that repels]") && lore.contains("[Hit: launch them up and slam]"));
        assertTrue(read("GemType.java").contains("Breezy Bash has two versions"));
    }

    // ------------------------------------------------------------------ the combo

    @Test void fiveQuickHitsLevitate() {
        PuffMath.Combo c = new PuffMath.Combo();
        UUID friend = UUID.randomUUID();
        long t = 0;
        for (int i = 0; i < 4; i++) assertFalse(c.hit(friend, t += 500, 5, 1500, 6000), "hit " + (i + 1));
        assertTrue(c.hit(friend, t += 500, 5, 1500, 6000), "the 5th: they float");
        for (int i = 0; i < 5; i++) assertFalse(c.hit(friend, t += 500, 5, 1500, 6000), "again right away: no levitation for 6 s");
        t += 4000;
        for (int i = 0; i < 4; i++) c.hit(friend, t += 300, 5, 1500, 6000);
        assertTrue(c.hit(friend, t += 300, 5, 1500, 6000), "after the cooldown, again");
    }

    @Test void slowHitsOrSwitchingTargetsStartsOver() {
        PuffMath.Combo c = new PuffMath.Combo();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        long t = 0;
        for (int i = 0; i < 4; i++) c.hit(a, t += 500, 5, 1500, 6000);
        assertFalse(c.hit(a, t += 1600, 5, 1500, 6000), "more than 1.5 s since the last: starts over");
        assertEquals(1, c.count());
        for (int i = 0; i < 3; i++) c.hit(a, t += 500, 5, 1500, 6000);
        c.hit(b, t += 500, 5, 1500, 6000);
        assertEquals(1, c.count(), "another target: starts over");
    }

    @Test void beingHitByThemResets() throws Exception {
        PuffMath.Combo c = new PuffMath.Combo();
        UUID a = UUID.randomUUID(), other = UUID.randomUUID();
        for (int i = 0; i < 4; i++) c.hit(a, i * 100L, 5, 1500, 6000);
        c.hitBy(other);
        assertEquals(4, c.count(), "someone else hitting you changes nothing");
        c.hitBy(a);
        assertEquals(0, c.count(), "they hit you: your combo starts over");
        assertFalse(c.hit(a, 500, 5, 1500, 6000));
        assertTrue(read("GemListener.java").contains("public void onPuffComboBroken(EntityDamageByEntityEvent e)"));
        assertFalse(read("GemListener.java").contains("Math.random() < 0.25) {\n                if (Math.random() < 0.5) le.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION"),
                "the random levitation is gone");
        YamlConfiguration cfg = config();
        assertEquals(5, cfg.getInt("puff.combo.hits"));
        assertEquals(20, cfg.getInt("puff.combo.levitation-ticks"));
        assertEquals(6, cfg.getInt("puff.combo.cooldown-seconds"));
    }

    @Test void theRestOfPuffIsUntouched() throws Exception {
        String g = read("GemListener.java");
        for (String s : List.of("private void useDoubleJump(Player p) {", "public void onToggleFlight(", "passives.puff-no-fall"))
            assertTrue(g.contains(s), s);
    }

    @Test void everyPuffParticleIsWhiteDust() throws Exception {
        String g = read("GemListener.java");
        assertTrue(g.contains("PUFF_DUST = new Particle.DustOptions(org.bukkit.Color.WHITE, 1.0f)"));
        for (String m : new String[] {"private void useDoubleJump(", "private void useBreezyHit(", "private void useWindBlast(", "private void windRing(", "private void useDash("}) {
            int a = g.indexOf(m);
            assertTrue(a > 0, m);
            String body = g.substring(a, g.indexOf("\n    private ", a + 1));
            String[] parts = body.split("spawnParticle\\(");
            for (int i = 1; i < parts.length; i++)
                assertTrue(parts[i].startsWith("Particle.DUST,") && parts[i].contains("PUFF_DUST"), m + " particle " + i);
            assertFalse(body.contains("Particle.CLOUD") || body.contains("Particle.GUST"), m);
        }
        int c = g.indexOf("// Hit combo (both tiers)");
        String combo = g.substring(c, g.indexOf("// Breezy Bash [Hit] T2", c));
        assertTrue(combo.contains("spawnParticle(Particle.DUST,") && combo.contains("PUFF_DUST") && !combo.contains("Particle.CLOUD"), "the combo float");
    }
}
