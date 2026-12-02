package dev.soulbound;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiPredicate;

/** Life's revamp, the parts that need no server (LifeTest): which Circle of Life, who's blessed, and the blessing's timer. */
final class LifeMath {
    private LifeMath() {}

    enum Circle { STEAL, BLESSING }

    /**
     * Circle of Life: an untrusted player in front of you is the steal (as before); anything else (the air, a block,
     * nobody, or a trusted player) is the blessing.
     */
    static Circle circle(boolean playerInFront, boolean trusted) {
        return playerInFront && !trusted ? Circle.STEAL : Circle.BLESSING;
    }

    /** Who the blessing reaches: you, and every player inside the ring you trust. Untrusted players get nothing. */
    static <T> List<T> blessed(T caster, List<T> inRing, BiPredicate<T, T> trusts) {
        List<T> out = new ArrayList<>();
        out.add(caster);
        for (T o : inRing) if (!o.equals(caster) && trusts.test(caster, o) && !out.contains(o)) out.add(o);
        return out;
    }

    /**
     * The blessing's extra hearts. One entry a player, so a second blessing only refreshes the timer (they never stack:
     * the hearts are one keyed modifier). They come off when the time's up, and on death, logout and rejoin (and the
     * modifier is never saved, so a restart can't keep them).
     */
    static final class Hearts {
        private final Map<UUID, Long> until = new HashMap<>();

        /** True if they already had it (the modifier is replaced, not added again). */
        boolean give(UUID id, long now, long ms) { return until.put(id, now + ms) != null; }

        boolean has(UUID id) { return until.containsKey(id); }

        /** Time's up (now or later than the newest blessing's end). */
        boolean due(UUID id, long now) {
            Long u = until.get(id);
            return u != null && now >= u;
        }

        /** Off (time up, death, logout, rejoin, server stop). True if there was something to take off. */
        boolean take(UUID id) { return until.remove(id) != null; }

        /** The extra max health they have now: 8 (4 hearts) or none, never more. */
        double bonus(UUID id) { return has(id) ? 8.0 : 0.0; }
    }

    // ------------------------------------------------------------------ the passive's Regeneration and Absorption

    /** How often vanilla Regeneration heals: every 50 ticks at level I, 25 at II, and so on (50 >> amplifier). */
    static int healInterval(int amplifier) { return Math.max(1, 50 >> Math.max(0, amplifier)); }

    /**
     * Life's Regeneration I is added again only when there is none, or the passive's own level I is about to run out
     * ({@code remaining} ticks). Re-adding it every passive tick reset its countdown, so it never reached a heal tick.
     * A stronger Regeneration from something else (a Cozy Campfire, a potion) is left alone.
     */
    static boolean regenDue(boolean has, int amplifier, int remaining) {
        return !has || amplifier <= 0 && remaining >= 0 && remaining <= 5;
    }

    /**
     * Life's Absorption II comes back only once every yellow heart is gone and the player hasn't been hurt for
     * {@code refillMs}: never during a fight.
     */
    static boolean absorptionDue(double absorption, long sinceHurtMs, long refillMs) {
        return absorption <= 0 && sinceHurtMs >= refillMs;
    }

    /**
     * Heals a Regeneration effect gives over {@code ticks} when it's re-added with {@code duration} every
     * {@code every} ticks (always, or with {@code onlyWhenDue} only when regenDue says so), as vanilla counts them: a
     * heal on each tick whose remaining duration is a multiple of the interval; a re-add only lengthens it.
     */
    static int heals(int duration, int every, int amplifier, int ticks, boolean onlyWhenDue) {
        int left = 0, n = 0, interval = healInterval(amplifier);
        for (int t = 0; t < ticks; t++) {
            boolean add = t % Math.max(1, every) == 0 && (!onlyWhenDue || regenDue(left > 0, amplifier, left));
            if (add && duration > left) left = duration;
            if (left > 0) {
                if (left % interval == 0) n++;
                left--;
            }
        }
        return n;
    }
}
