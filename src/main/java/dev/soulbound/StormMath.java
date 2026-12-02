package dev.soulbound;

/** Speedy Storm's strike where you aim, the part that needs no server (StormTest): the stacking Slowness. */
final class StormMath {
    private StormMath() {}

    /**
     * The Slowness amplifier a strike leaves: one level more than they have now ({@code current} is the amplifier,
     * -1 for none), never past {@code maxLevel} (3 = Slowness III, amplifier 2).
     */
    static int stackedSlowness(int current, int maxLevel) {
        int cap = Math.max(1, maxLevel) - 1;
        return Math.min(cap, Math.max(-1, current) + 1);
    }
}
