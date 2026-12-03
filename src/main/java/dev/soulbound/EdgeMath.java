package dev.soulbound;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The Prismatic Edge, the parts that need no server (EdgeTest): mana, the drill's charge, double-taps, the dash, the
 * Shrine slash's arc, the never-break list, the parry, the drill's path, and the particle arcs.
 */
final class EdgeMath {
    private EdgeMath() {}

    /** The six rainbow colours, in order (red, orange, yellow, green, blue, violet). */
    static final int[] RAINBOW = {0xFF3B3B, 0xFF9A2E, 0xFFE14D, 0x4CD964, 0x3B82FF, 0x9B5CFF};

    static int rainbow(int i) { return RAINBOW[Math.floorMod(i, RAINBOW.length)]; }

    // ------------------------------------------------------------------ mana

    /** Mana after {@code seconds} of refilling at {@code perSecond}, never past {@code max}. */
    static double regen(double mana, double max, double perSecond, double seconds) {
        return Math.min(max, mana + Math.max(0, perSecond) * Math.max(0, seconds));
    }

    static boolean canPay(double mana, double cost) { return mana + 1e-9 >= cost; }

    static double pay(double mana, double cost) { return Math.max(0, mana - Math.max(0, cost)); }

    static double refund(double mana, double amount, double max) { return Math.min(max, mana + Math.max(0, amount)); }

    /** How long until full: what the hotbar sweep would have shown ((max - mana) / regen). */
    static double secondsToFull(double mana, double max, double perSecond) {
        if (perSecond <= 0) return Double.POSITIVE_INFINITY;
        return Math.max(0, (max - mana) / perSecond);
    }

    /** The XP bar's fill for this much mana (0 to 1). */
    static float barFill(double mana, double max) {
        if (max <= 0) return 0f;
        return (float) Math.max(0, Math.min(1, mana / max));
    }

    // ------------------------------------------------------------------ the drill: READY

    /** READY: mana is full and the drill is off its own cooldown. */
    static boolean drillReady(double mana, double max, long cooldownLeftMs) {
        return mana >= max - 1e-9 && cooldownLeftMs <= 0;
    }

    /** What the name and glint show: "ready", "cd:<seconds left, rounded up>" while the drill cools down, else "". */
    static String state(boolean ready, long cooldownLeftMs) {
        if (ready) return "ready";
        return cooldownLeftMs > 0 ? "cd:" + (cooldownLeftMs + 999) / 1000 : "";
    }

    /** " (ʀᴇᴀᴅʏ)", " (32ꜱ)" or nothing, after "ᴘʀɪꜱᴍᴀᴛɪᴄ ᴇᴅɢᴇ". */
    static String nameSuffix(String state) {
        if ("ready".equals(state)) return " (ʀᴇᴀᴅʏ)";
        if (state != null && state.startsWith("cd:")) return " (" + state.substring(3) + "ꜱ)";
        return "";
    }

    /** It has just become ready (it wasn't a moment ago): the chime, once per readiness. */
    static boolean rising(boolean wasReady, boolean ready) { return ready && !wasReady; }

    // ------------------------------------------------------------------ double-taps (PlayerInputEvent)

    /** One key's double-tap detector: press, release, press within the window. */
    static final class DoubleTap {
        private long lastPress = Long.MIN_VALUE / 2, lastRelease = Long.MIN_VALUE / 2;
        private boolean down;

        /** The key's state now; true exactly when this press completes a double-tap. */
        boolean update(boolean pressed, long now, long windowMs) {
            if (pressed && !down) {
                down = true;
                boolean dbl = lastRelease > lastPress && now - lastPress <= windowMs;
                lastPress = dbl ? Long.MIN_VALUE / 2 : now; // a third tap starts a new pair
                return dbl;
            }
            if (!pressed && down) {
                down = false;
                lastRelease = now;
            }
            return false;
        }
    }

    enum Key { FORWARD, BACK, LEFT, RIGHT }

    /** The flat direction (x, z) a key dashes, relative to where you face (Minecraft yaw, degrees). */
    static double[] dashDir(Key k, float yaw) {
        double r = Math.toRadians(yaw);
        double fx = -Math.sin(r), fz = Math.cos(r); // forward
        return switch (k) {
            case FORWARD -> new double[] {fx, fz};
            case BACK -> new double[] {-fx, -fz};
            case RIGHT -> new double[] {-fz, fx};
            case LEFT -> new double[] {fz, -fx};
        };
    }

    /** Dashes left this airtime: all back the moment you're on the ground. */
    static int charges(int left, boolean onGround, int max) { return onGround ? Math.max(0, max) : Math.max(0, left); }

    // ------------------------------------------------------------------ the Shrine slash

    static double[] norm(double[] v) {
        double l = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
        return l < 1e-9 ? new double[] {0, 0, 0} : new double[] {v[0] / l, v[1] / l, v[2] / l};
    }

    /** The look vector for a yaw and pitch (Minecraft degrees). */
    static double[] look(float yaw, float pitch) {
        double y = Math.toRadians(yaw), p = Math.toRadians(pitch);
        return new double[] {-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p)};
    }

    /** Your flat right, at right angles to the look (from the yaw, so it works looking straight up or down too). */
    static double[] right(float yaw) {
        double y = Math.toRadians(yaw);
        return new double[] {-Math.cos(y), 0, -Math.sin(y)};
    }

    /**
     * The slash's cut: an arc in the swing plane (your look and your flat right), {@code radius} from your eye, its
     * middle where you look and {@code length} blocks long along the curve, from your right to your left, a point every
     * {@code step} blocks.
     */
    static List<double[]> arc(double[] eye, double[] look, double[] right, double radius, double length, double step) {
        double r = Math.max(0.5, radius), half = Math.max(0, length) / 2 / r, dt = Math.max(0.01, step) / r;
        List<double[]> out = new ArrayList<>();
        for (double t = half; t >= -half - 1e-9; t -= dt) {
            double c = Math.cos(t), s = Math.sin(t);
            out.add(new double[] {eye[0] + r * (c * look[0] + s * right[0]), eye[1] + r * (c * look[1] + s * right[1]),
                    eye[2] + r * (c * look[2] + s * right[2])});
        }
        return out;
    }

    /**
     * The cut made {@code thickness} blocks thick: the arc's points copied a block apart along the swing plane's
     * normal (your look crossed with your right), centred on the arc. 1 = just the arc.
     */
    static List<double[]> thick(List<double[]> points, double[] look, double[] right, int thickness) {
        int t = Math.max(1, thickness);
        if (t == 1) return points;
        double[] n = norm(new double[] {look[1] * right[2] - look[2] * right[1], look[2] * right[0] - look[0] * right[2], look[0] * right[1] - look[1] * right[0]});
        List<double[]> out = new ArrayList<>();
        for (int k = 0; k < t; k++) {
            double off = k - (t - 1) / 2.0;
            for (double[] p : points) out.add(new double[] {p[0] + n[0] * off, p[1] + n[1] * off, p[2] + n[2] * off});
        }
        return out;
    }

    /** The distinct blocks the points pass through, in order. */
    static List<int[]> blocks(List<double[]> points) {
        Set<String> seen = new LinkedHashSet<>();
        List<int[]> out = new ArrayList<>();
        for (double[] p : points) {
            int[] b = {(int) Math.floor(p[0]), (int) Math.floor(p[1]), (int) Math.floor(p[2])};
            if (seen.add(b[0] + ":" + b[1] + ":" + b[2])) out.add(b);
        }
        return out;
    }

    // ------------------------------------------------------------------ the never-break list

    private static final Set<String> UNBREAKABLE = Set.of("BEDROCK", "BARRIER", "COMMAND_BLOCK", "CHAIN_COMMAND_BLOCK", "REPEATING_COMMAND_BLOCK",
            "END_PORTAL_FRAME", "END_PORTAL", "END_GATEWAY", "STRUCTURE_BLOCK", "STRUCTURE_VOID", "JIGSAW", "LIGHT", "MOVING_PISTON",
            "REINFORCED_DEEPSLATE", "TEST_BLOCK", "TEST_INSTANCE_BLOCK", "NETHER_PORTAL");

    /** Blocks nothing breaks: bedrock, barriers, command and structure blocks, portals, light blocks (and any with no hardness). */
    static boolean unbreakable(String material, float hardness) {
        return hardness < 0 || UNBREAKABLE.contains(material == null ? "" : material.toUpperCase(Locale.ROOT));
    }

    enum Cut { PASS, BREAK, NEVER }

    /**
     * What the slash or the drill does to a block: passes through air and liquids, never breaks an unbreakable block
     * or a protected spot (the land keep-out: land.protected boxes, the spawn radius, Pantheon arena points, running
     * capture points, Rift areas, the finale arena; and the repair Pedestal, Halo reliquaries, land a gem changed for a
     * while), breaks anything else.
     */
    static Cut cut(boolean airOrLiquid, boolean unbreakable, boolean protectedSpot) {
        if (airOrLiquid) return Cut.PASS;
        return unbreakable || protectedSpot ? Cut.NEVER : Cut.BREAK;
    }

    /** Which tool a block is mined with, for its drops. */
    enum Tool { PICKAXE, AXE, SHOVEL, HOE, SWORD }

    static Tool tool(boolean pickaxe, boolean axe, boolean shovel, boolean hoe) {
        if (pickaxe) return Tool.PICKAXE;
        if (axe) return Tool.AXE;
        if (shovel) return Tool.SHOVEL;
        if (hoe) return Tool.HOE;
        return Tool.SWORD;
    }

    // ------------------------------------------------------------------ the parry

    static boolean inWindow(long until, long now) { return until > 0 && now <= until; }

    static double reflect(double damage, double fraction) { return Math.max(0, damage) * Math.max(0, fraction); }

    /** The tiny anti-spam gap between two uses (slash 1 s, parry 0.75 s). */
    static boolean gapOk(long last, long now, long gapMs) { return now - last >= gapMs; }

    // ------------------------------------------------------------------ the drill

    /** Two unit vectors at right angles to {@code dir} (and to each other). */
    static double[][] perpendicular(double[] dir) {
        double[] d = norm(dir);
        double[] up = Math.abs(d[1]) > 0.9 ? new double[] {1, 0, 0} : new double[] {0, 1, 0};
        double[] u = norm(new double[] {d[1] * up[2] - d[2] * up[1], d[2] * up[0] - d[0] * up[2], d[0] * up[1] - d[1] * up[0]});
        double[] v = norm(new double[] {d[1] * u[2] - d[2] * u[1], d[2] * u[0] - d[0] * u[2], d[0] * u[1] - d[1] * u[0]});
        return new double[][] {u, v};
    }

    /** The 3x3 cross-section of the tunnel at {@code center}, at right angles to {@code dir}: 9 points, one a block apart. */
    static List<double[]> crossSection(double[] center, double[] dir) { return crossSection(center, dir, 3); }

    /** The size x size cross-section (an odd size: 3 is 3x3, 5 is 5x5) at right angles to {@code dir}. */
    static List<double[]> crossSection(double[] center, double[] dir, int size) {
        double[][] uv = perpendicular(dir);
        int h = Math.max(0, (Math.max(1, size) - 1) / 2);
        List<double[]> out = new ArrayList<>();
        for (int i = -h; i <= h; i++) for (int j = -h; j <= h; j++)
            out.add(new double[] {center[0] + i * uv[0][0] + j * uv[1][0], center[1] + i * uv[0][1] + j * uv[1][1], center[2] + i * uv[0][2] + j * uv[1][2]});
        return out;
    }

    /** The drill's centre tick by tick: {@code speed} blocks a tick along {@code dir}, up to {@code distance} and {@code maxTicks}. */
    static List<double[]> drillPath(double[] start, double[] dir, double speed, double distance, int maxTicks) {
        double[] d = norm(dir);
        List<double[]> out = new ArrayList<>();
        double s = Math.max(0.05, speed);
        for (int t = 1; t <= maxTicks && t * s <= distance + 1e-9; t++)
            out.add(new double[] {start[0] + d[0] * s * t, start[1] + d[1] * s * t, start[2] + d[2] * s * t});
        return out;
    }

    /** The distance from point {@code p} to the line through {@code a} along unit {@code d}. */
    static double toLine(double[] p, double[] a, double[] d) {
        double[] ap = {p[0] - a[0], p[1] - a[1], p[2] - a[2]};
        double along = ap[0] * d[0] + ap[1] * d[1] + ap[2] * d[2];
        double[] off = {ap[0] - along * d[0], ap[1] - along * d[1], ap[2] - along * d[2]};
        return Math.sqrt(off[0] * off[0] + off[1] * off[1] + off[2] * off[2]);
    }

    // ------------------------------------------------------------------ the particle arcs

    /**
     * A flat (horizontal) arc of {@code points} points, {@code radius} around (cx, cz), {@code degrees} wide, centred on
     * the yaw you face, from your right to your left. Returns {x, z} pairs.
     */
    static double[][] flatArc(double cx, double cz, float yaw, double radius, double degrees, int points) {
        int n = Math.max(2, points);
        double[][] out = new double[n][];
        double half = Math.toRadians(degrees) / 2, base = Math.toRadians(yaw);
        for (int i = 0; i < n; i++) {
            double a = base + half - (2 * half) * i / (n - 1); // yaw + 90 is your right (yaw 0 faces south, 90 west)
            out[i] = new double[] {cx - Math.sin(a) * radius, cz + Math.cos(a) * radius};
        }
        return out;
    }
}
