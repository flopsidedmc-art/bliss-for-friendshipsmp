package dev.soulbound;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Energy Games, the parts that need no server (EnergyGamesTest): who is in which group, who an elimination or a
 * combat log takes out, who wins, who a tracker can point at, what a kill gives, the preset rules and their timers,
 * and the rule requests.
 */
final class EnergyMath {
    private EnergyMath() {}

    // ------------------------------------------------------------------ the two groups

    /** A player in the running game: still in it, or out of it. Not in the game at all: null. */
    enum Status {
        PARTICIPANT, ELIMINATED;

        static Status of(String s) {
            if (s == null) return null;
            try { return valueOf(s.trim().toUpperCase(Locale.ROOT)); } catch (IllegalArgumentException e) { return null; }
        }
    }

    /**
     * The two groups live in separate worlds: a participant and an eliminated player never affect each other, either
     * way. Two players of the same group (or anyone not in the game) are unaffected by this.
     */
    static boolean apart(Status a, Status b) { return a != null && b != null && a != b; }

    /** Any death of a participant takes them out (every cause), except a death inside a Pantheon event (the event's own). */
    static boolean deathEliminates(Status s, boolean inPantheonEvent) { return s == Status.PARTICIPANT && !inPantheonEvent; }

    /** Logging out while combat-tagged takes a participant out; out of combat they stay in. */
    static boolean combatLogEliminates(Status s, boolean tagged) { return s == Status.PARTICIPANT && tagged; }

    /** Who is still in, in the order they joined. */
    static List<UUID> alive(Map<UUID, Status> status) {
        List<UUID> out = new ArrayList<>();
        for (Map.Entry<UUID, Status> e : status.entrySet()) if (e.getValue() == Status.PARTICIPANT) out.add(e.getKey());
        return out;
    }

    /** The game ends by itself when exactly one participant is left. */
    static boolean lastStanding(Map<UUID, Status> status) { return alive(status).size() == 1; }

    // ------------------------------------------------------------------ the winner

    /**
     * Best first among {@code alive}: most energy, then most participant kills, then a coin flip ({@code rnd} shuffles
     * before a stable sort, so only a true tie is left to chance; null keeps the given order).
     */
    static List<UUID> ranking(Collection<UUID> alive, Map<UUID, Integer> energy, Map<UUID, Integer> kills, Random rnd) {
        List<UUID> out = new ArrayList<>(alive);
        if (rnd != null) Collections.shuffle(out, rnd);
        out.sort(Comparator.<UUID>comparingInt(id -> -energy.getOrDefault(id, 0)).thenComparingInt(id -> -kills.getOrDefault(id, 0)));
        return out;
    }

    /** /eg end: the best living participant, or null if nobody is left. */
    static UUID winner(Collection<UUID> alive, Map<UUID, Integer> energy, Map<UUID, Integer> kills, Random rnd) {
        List<UUID> r = ranking(alive, energy, kills, rnd);
        return r.isEmpty() ? null : r.get(0);
    }

    // ------------------------------------------------------------------ trackers

    /** What the tracker menu shows: the other living participants who are online. Never yourself, never the eliminated. */
    static List<UUID> trackerTargets(UUID self, Map<UUID, Status> status, Collection<UUID> online) {
        List<UUID> out = new ArrayList<>();
        for (UUID id : online) if (!id.equals(self) && status.get(id) == Status.PARTICIPANT) out.add(id);
        return out;
    }

    /** A tracker counts down only while both its owner and its target are online. */
    static long trackerLeft(long left, long elapsedMs, boolean ownerOnline, boolean targetOnline) {
        if (!ownerOnline || !targetOnline) return left;
        return Math.max(0, left - Math.max(0, elapsedMs));
    }

    /** Why a running tracker stops, or null while it keeps going. */
    enum TrackerEnd { TIME, TARGET_OUT, GAME_OVER }

    static TrackerEnd trackerEnds(long left, Status target, boolean running) {
        if (!running) return TrackerEnd.GAME_OVER;
        if (target != Status.PARTICIPANT) return TrackerEnd.TARGET_OUT;
        if (left <= 0) return TrackerEnd.TIME;
        return null;
    }

    // ------------------------------------------------------------------ energy

    /** A kill's energy: the configured gain, twice that under double-energy. */
    static int killGain(int base, boolean doubleEnergy) { return Math.max(0, base) * (doubleEnergy ? 2 : 1); }

    /**
     * Adding {@code gain} energy to a gem at {@code energy}: each point that doesn't fit under {@code max} becomes an
     * Energy Bottle (as at max energy today). Returns {new energy, bottles}.
     */
    static int[] addEnergy(int energy, int max, int gain) {
        int en = energy, bottles = 0;
        for (int i = 0; i < gain; i++) { if (en >= max) bottles++; else en++; }
        return new int[] {en, bottles};
    }

    /** What a trade costs in Energy Bottles: nothing under free-tracker for the tracker. */
    static int cost(int base, boolean free) { return free ? 0 : Math.max(0, base); }

    // ------------------------------------------------------------------ preset rules

    /** The rules the plugin enforces itself. {@code BAN_GEM} takes a gem type. */
    enum Preset {
        GLOWING("glowing"), DOUBLE_ENERGY("double-energy"), FREE_TRACKER("free-tracker"), REVEAL_LEADER("reveal-leader"),
        TRUCE("truce"), NO_GEMS("no-gems"), BAN_GEM("ban-gem"), BLOODTHIRST("bloodthirst");

        final String id;

        Preset(String id) { this.id = id; }

        static Preset of(String s) {
            if (s == null) return null;
            String k = s.trim().toLowerCase(Locale.ROOT);
            for (Preset p : values()) if (p.id.equals(k)) return p;
            return null;
        }

        static List<String> ids() {
            List<String> out = new ArrayList<>();
            for (Preset p : values()) out.add(p.id);
            return out;
        }
    }

    /** The key a running preset is kept under: "ban-gem:fire" for a banned gem, else the preset's id. */
    static String key(Preset p, String arg) {
        return p == Preset.BAN_GEM && arg != null && !arg.isBlank() ? p.id + ":" + arg.trim().toLowerCase(Locale.ROOT) : p.id;
    }

    /** A running preset: its time left counts down while the server runs (a restart resumes it with what was left). */
    static final class Active {
        final Preset preset;
        final String arg;
        long leftMs;

        Active(Preset preset, String arg, long leftMs) {
            this.preset = preset;
            this.arg = arg;
            this.leftMs = Math.max(0, leftMs);
        }

        String key() { return EnergyMath.key(preset, arg); }
    }

    /** Counts every running preset down by {@code elapsedMs}; returns the ones that just ran out (removed). */
    static List<Active> tickRules(Map<String, Active> rules, long elapsedMs) {
        List<Active> ended = new ArrayList<>();
        for (var it = rules.values().iterator(); it.hasNext();) {
            Active a = it.next();
            a.leftMs = Math.max(0, a.leftMs - Math.max(0, elapsedMs));
            if (a.leftMs == 0) { ended.add(a); it.remove(); }
        }
        return ended;
    }

    /** Starting a preset that already runs gives it the new duration (never two copies). */
    static Active start(Map<String, Active> rules, Preset p, String arg, long ms) {
        Active a = new Active(p, arg, ms);
        rules.put(a.key(), a);
        return a;
    }

    static boolean on(Map<String, Active> rules, Preset p) {
        for (Active a : rules.values()) if (a.preset == p) return true;
        return false;
    }

    /** A gem type is banned (ban-gem with that type is running). */
    static boolean banned(Map<String, Active> rules, String gemType) {
        return gemType != null && rules.containsKey(key(Preset.BAN_GEM, gemType));
    }

    /** reveal-leader: the participant with the most energy (ties: most participant kills, then the join order). */
    static UUID leader(Collection<UUID> alive, Map<UUID, Integer> energy, Map<UUID, Integer> kills) {
        return winner(alive, energy, kills, null);
    }

    // ------------------------------------------------------------------ rule requests

    /** One player's rule, waiting for an admin. */
    record Request(int id, UUID player, String name, String text, long at) {}

    /** The pending requests and the rules approved this game (RuleBook: each request is decided once). */
    static final class RuleBook {
        final Map<Integer, Request> pending = new LinkedHashMap<>();
        final List<String> approved = new ArrayList<>();
        int next = 1;

        Request submit(UUID player, String name, String text, long at) {
            Request r = new Request(next++, player, name, clean(text), at);
            pending.put(r.id(), r);
            return r;
        }

        /** Approved: off the pending list and onto the rules. Null if there's no such request (or it was decided). */
        Request approve(int id) {
            Request r = pending.remove(id);
            if (r != null) approved.add(r.text());
            return r;
        }

        /** Denied: off the pending list (the caller gives the paper back). Null if there's no such request. */
        Request deny(int id) { return pending.remove(id); }

        void clear() { pending.clear(); approved.clear(); next = 1; }
    }

    /** A typed rule: one line, no formatting codes, at most 200 characters. */
    static String clean(String text) {
        if (text == null) return "";
        String t = text.replace('§', ' ').replaceAll("\\s+", " ").trim();
        return t.length() > 200 ? t.substring(0, 200) : t;
    }

    /** "cancel" (any case) gives up on writing a rule. */
    static boolean cancels(String typed) { return typed != null && typed.trim().equalsIgnoreCase("cancel"); }

    // ------------------------------------------------------------------ text

    /** mm:ss, or h:mm:ss from an hour up. */
    static String clock(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        long h = s / 3600, m = (s % 3600) / 60, sec = s % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, sec) : String.format(Locale.ROOT, "%d:%02d", m, sec);
    }

    /** Bar progress 0..1 for {@code left} of {@code total}. */
    static float progress(long left, long total) {
        if (total <= 0) return 0f;
        return (float) Math.max(0, Math.min(1, left / (double) total));
    }
}
