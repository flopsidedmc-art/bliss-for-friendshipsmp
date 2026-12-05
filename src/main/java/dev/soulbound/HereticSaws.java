package dev.soulbound;

/** The Heretic's Bloodsaws and Spore (MythicListener), the parts that need no server (HereticSawTest). */
final class HereticSaws {
    private HereticSaws() {}

    /**
     * A Bloodsaw click makes the Spore's fountain (and throws nothing) only when a saw is still waiting to fly from a
     * click just before, and the other charge is ready to go with it.
     */
    static boolean fountain(boolean sawWaiting, boolean chargeReady) { return sawWaiting && chargeReady; }
}
