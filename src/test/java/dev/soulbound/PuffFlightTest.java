package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Puff's Double Jump uses allowFlight only to catch the double-tap: never real flight, never left on, never someone else's. */
class PuffFlightTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    private static String section(String s, String from, String to) {
        int a = s.indexOf(from);
        assertTrue(a >= 0, from);
        int b = s.indexOf(to, a + from.length());
        return s.substring(a, b < 0 ? s.length() : b);
    }

    @Test void flightOnlyWhileTheDoubleJumpIsUsable() {
        assertTrue(PuffMath.flightWanted(true, true, true, false, false, true));
        assertFalse(PuffMath.flightWanted(false, true, true, false, false, true), "creative or spectator: never Puff's business");
        assertFalse(PuffMath.flightWanted(true, false, true, false, false, true), "Puff not in either hand");
        assertFalse(PuffMath.flightWanted(true, true, false, false, false, true), "energy doesn't allow powers (Broken, Damaged)");
        assertFalse(PuffMath.flightWanted(true, true, true, true, false, true), "gem disabled");
        assertFalse(PuffMath.flightWanted(true, true, true, false, true, true), "an event blocks double-jump (Motion)");
        assertFalse(PuffMath.flightWanted(true, true, true, false, false, false), "the double jump is on cooldown");
    }

    @Test void grantedOnlyOnTheGroundAndNeverOverSomeoneElsesFlight() {
        assertTrue(PuffMath.grantNow(true, true, false));
        assertFalse(PuffMath.grantNow(true, false, false), "only on the ground");
        assertFalse(PuffMath.grantNow(true, true, true), "/fly or another plugin already gave it: not Puff's");
        assertFalse(PuffMath.grantNow(false, true, false));
    }

    @Test void theToggleIsAlwaysCancelledAndPuffsFlightGoesOff() throws Exception {
        String g = read("GemListener.java");
        String t = section(g, "public void onToggleFlight(org.bukkit.event.player.PlayerToggleFlightEvent e) {", "useDoubleJump(p);");
        assertTrue(t.contains("if (!survivalLike(p) || !puffGranted(p)) return;"), "only flight Puff gave is ever touched");
        assertTrue(t.indexOf("e.setCancelled(true);") < t.indexOf("findGem(p)"), "cancelled before anything else: whatever the gem, energy or cooldown");
        assertTrue(t.contains("puffFlightOff(p);"));
        String off = section(g, "void puffFlightOff(Player p) {", "/**");
        assertTrue(off.contains("p.setFlying(false);") && off.contains("p.setAllowFlight(false);"));
        assertTrue(off.contains("if (!survivalLike(p)) return;"), "creative and spectator are never touched");
        String tick = section(g, "private void puffFlightTick(Player p, ItemStack gem) {", "/** Puff's allowFlight off");
        assertTrue(tick.contains("if (granted && !wanted) { puffFlightOff(p); return; }"), "off the moment it isn't needed");
        assertTrue(tick.contains("if (granted && p.isFlying()) p.setFlying(false);"), "the safety net");
        assertTrue(g.contains("puffFlightTick(p, gem); // everyone, every pass"), "every online player, not only Puff holders (the cause)");
        assertFalse(g.contains("else if (!blockedJump && p.isOnGround() && !p.getAllowFlight()) p.setAllowFlight(true);"), "the old grant is gone");
    }

    @Test void offOnEveryWayOut() throws Exception {
        String g = read("GemListener.java");
        for (String s : List.of("public void onPuffFlightDeath(", "public void onPuffFlightWorld(", "public void onPuffFlightQuit(",
                "public void onPuffFlightJoin(", "public void onPuffFlightMode(",
                "for (Player p : Bukkit.getOnlinePlayers()) puffFlightOff(p); // nobody keeps Puff's allowFlight past the plugin"))
            assertTrue(g.contains(s), s);
        assertTrue(g.contains("static final org.bukkit.NamespacedKey PUFF_FLIGHT"), "marked on the player: survives a crash with the flag");
        String old = section(g, "private void clearOldFlight(Player p) {", "@EventHandler");
        assertTrue(old.contains("p.isOp() || p.hasPermission(\"soulbound.flight.keep\") || p.hasPermission(\"essentials.fly\")"), "admins and /fly keep theirs");
        assertTrue(YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")).getBoolean("puff.clear-old-flight"));
    }

    @Test void otherSystemsNeverSaveAndRestorePuffsFlight() throws Exception {
        assertTrue(read("TemporalFlow.java").contains("s.allowFlight=p.getAllowFlight()&&!GemListener.puffGranted(p);"), "Relay's air-swim");
        assertTrue(read("TemporalDomain.java").contains("allowFlight=p.getAllowFlight()&&!GemListener.puffGranted(p);"), "Time Dilate's domain");
        assertTrue(read("RevenantMace.java").contains("s.allowFlight = p.getAllowFlight() && !GemListener.puffGranted(p);"), "the Revenant's suspension");
        assertTrue(read("HereticGames.java").contains("s.allowFlight = p.getAllowFlight() && !GemListener.puffGranted(p);"), "the Heretic's Games stash");
    }
}
