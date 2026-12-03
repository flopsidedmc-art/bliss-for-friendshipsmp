package dev.soulbound;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Blur's clones as Citizens NPCs: the type chosen with Citizens present, absent and failing; one startup warning; the config move. */
class CitizensCloneTest {
    private static String read(String f) throws Exception { return Files.readString(Path.of("src/main/java/dev/soulbound/" + f)); }

    @Test void theCloneTypeChosen() {
        assertEquals("citizens", BlurMath.cloneType("citizens", true, true), "Citizens present: a Citizens NPC");
        assertEquals("fallback", BlurMath.cloneType("citizens", false, true), "Citizens absent or disabled: the armour stand");
        assertEquals("citizens", BlurMath.cloneType(null, true, false), "citizens is the default");
        assertEquals("mannequin", BlurMath.cloneType("mannequin", true, true), "mannequin stays an option");
        assertEquals("fallback", BlurMath.cloneType("mannequin", true, false));
        assertEquals("fallback", BlurMath.cloneType("fallback", true, true));
    }

    @Test void aFailingCitizensCloneFallsBackAndTheHitStillLands() throws Exception {
        StringBuilder log = new StringBuilder();
        assertNull(BlurClones.safely("citizens", () -> { throw new IllegalStateException("npc spawn failed"); }, log::append));
        assertTrue(log.toString().contains("Blur clone (citizens) couldn't spawn"), "logged (at most once a minute, logFail)");
        String b = read("BlurClones.java");
        assertTrue(b.contains("if (c == null) c = safely(\"fallback\", () -> standClone(owner, at), l -> logFail(\"fallback\", l));"), "the armour stand for that hit");
        assertTrue(b.contains("if (c == null) return; // logged; the hit itself is untouched"), "no clone at all: the hit still lands");
    }

    @Test void oneWarningAtStartup() throws Exception {
        String b = read("BlurClones.java");
        int a = b.indexOf("static void startupCheck(SoulboundGemsPlugin plugin) {");
        String check = b.substring(a, b.indexOf("\n    }", a));
        assertTrue(check.contains("\"Citizens not found: Blur uses armour stand clones\""));
        assertTrue(read("SoulboundGemsPlugin.java").contains("BlurClones.startupCheck(this);"), "once, at startup");
        String spawn = b.substring(b.indexOf("private LivingEntity spawn(Player owner, Location at) {"));
        assertFalse(spawn.substring(0, spawn.indexOf("\n    }")).contains("Citizens not found"), "never once per hit");
    }

    @Test void onlyCitizensCloneTouchesCitizens() throws Exception {
        try (Stream<Path> files = Files.list(Path.of("src/main/java/dev/soulbound"))) {
            for (Path f : files.toList()) {
                if (f.getFileName().toString().equals("CitizensClone.java")) continue;
                assertFalse(Files.readString(f).contains("import net.citizensnpcs"), f.getFileName() + " imports Citizens");
            }
        }
        String b = read("BlurClones.java");
        assertTrue(b.contains("citizensIds.remove(c.getUniqueId()) && citizensEnabled() && CitizensClone.remove(c)"), "CitizensClone is only touched for its own clones, while Citizens is enabled");
        assertTrue(b.contains("if (citizensUsed && citizensEnabled()) CitizensClone.shutdown();"), "plugin disable: every NPC destroyed");
        String c = read("CitizensClone.java");
        for (String s : new String[] {"SkinTrait.class", "setSkinPersistent", "Equipment.EquipmentSlot.HAND", "NPC.Metadata.NAMEPLATE_VISIBLE, false",
                "NPC.Metadata.COLLIDABLE, false", "setUseMinecraftAI(false)", "setProtected(true)", "PlayerAnimation.ARM_SWING", "registry.deregister(npc)"})
            assertTrue(c.contains(s), s);
        String pom = Files.readString(Path.of("pom.xml"));
        assertTrue(pom.contains("<scope>system</scope>") && pom.contains("lib/Citizens-2.0.44-b4278.jar"), "compile-only, never shaded");
        assertTrue(Files.exists(Path.of("lib/Citizens-2.0.44-b4278.jar")));
    }

    @Test void theConfigMove() throws Exception {
        assertEquals("citizens", YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml")).getString("abilities.blur.clone-type"));
        assertTrue(read("SoulboundGemsPlugin.java").contains("if (\"fallback\".equalsIgnoreCase(c.getString(\"abilities.blur.clone-type\", \"citizens\"))) { c.set(\"abilities.blur.clone-type\", \"citizens\");"),
                "fallback moves to citizens once");
    }
}
