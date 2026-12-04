package dev.soulbound;

import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Astra Daggers: a volley of five before the cooldown, and the flying dagger points where it's going. */
class AstraDaggerTest {
    /** The cooldown starts after the fifth throw (1:30) or when they go unthrown (4:35), never on the summoning click. */
    @Test void theCooldownStartsAfterTheFifth() throws Exception {
        String s = Files.readString(Path.of("src/main/java/dev/soulbound/AstraPower.java"));
        int sum = s.indexOf("private void summon(");
        assertFalse(s.substring(sum, s.indexOf("\n    }\n", sum)).contains("cooldownStart"), "summoning starts no cooldown");
        int t = s.indexOf("private void throwNext(");
        String th = s.substring(t, s.indexOf("\n    }\n", t));
        assertTrue(th.contains("if (v.thrown >= AstraMath.DAGGERS) { // the fifth: 1:30") && th.contains("gl().cooldownStart(p, \"daggers\", v.energy);"));
        int e = s.indexOf("private void endVolley(");
        assertTrue(s.substring(e, s.indexOf("\n    }\n", e)).contains("gl().cooldownStart(p, \"daggers\", \"daggers-unused\", v.energy)"));
    }

    @Test void flyingDaggerPointsAlongItsFlight() {
        for (Vector v : new Vector[] {new Vector(1, 0, 0), new Vector(0, 0, -3), new Vector(2, 1, -1), new Vector(0.01, -3, 0.01)}) {
            Transformation t = AstraPower.daggerPose(v, 1f);
            Vector3f tip = new Vector3f(0, 1, 0).rotate(t.getLeftRotation());
            Vector3f want = new Vector3f((float) v.getX(), (float) v.getY(), (float) v.getZ()).normalize();
            assertEquals(1.0, tip.dot(want), 1e-4, "the blade points along " + v);
            Vector3f face = new Vector3f(0, 0, 1).rotate(t.getLeftRotation());
            if (Math.abs(want.y) < 0.99) assertEquals(0, face.y, 1e-4, "the flat face is turned sideways for " + v);
        }
    }
}
