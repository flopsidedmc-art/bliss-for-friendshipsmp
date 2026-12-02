package dev.soulbound;

/** The off-hand ability hold (AbilityHold), the parts that need no server (HoldTest). */
final class HoldMath {
    private HoldMath() {}

    enum State { CHARGING, FIRE, DONE, RELEASED }

    /**
     * Where a hold stands on tick {@code now}. It started on {@code start}; the client repeats the right-click about
     * every 4 ticks while it's held, and the last one came on {@code last}. No click for more than
     * {@code releaseTicks}: let go (RELEASED: it costs nothing). Held {@code holdTicks}: FIRE, exactly once; after
     * that DONE until it's let go, so holding on never fires again.
     */
    static State state(int start, int last, int now, int holdTicks, int releaseTicks, boolean fired) {
        if (now - last > Math.max(1, releaseTicks)) return State.RELEASED;
        if (fired) return State.DONE;
        return now - start >= Math.max(1, holdTicks) ? State.FIRE : State.CHARGING;
    }

    /** 0..1 of the way to firing. */
    static double progress(int start, int now, int holdTicks) {
        return Math.max(0, Math.min(1, (now - start) / (double) Math.max(1, holdTicks)));
    }

    /**
     * A right-click that is really something else never starts or fills a hold: the main hand eating, drinking,
     * placing a block or using an item (bow, shield, trident, ...), an item already in use, a door, container or other
     * block that does something, or a click on an entity.
     */
    static boolean ignored(boolean mainUsable, boolean placingBlock, boolean usingItem, boolean interactableBlock, boolean entityClick) {
        return mainUsable || placingBlock || usingItem || interactableBlock || entityClick;
    }

    /** "▮▮▮▮▯▯▯▯▯▯": {@code cells} cells, filled to {@code progress}. */
    static String bar(double progress, int cells) {
        int n = Math.max(1, cells), full = (int) Math.round(Math.max(0, Math.min(1, progress)) * n);
        return "▮".repeat(full) + "▯".repeat(n - full);
    }
}
