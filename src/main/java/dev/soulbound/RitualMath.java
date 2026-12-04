package dev.soulbound;

/** The Pedestal's rituals as rar's Bliss script had them (PedestalRitual), the parts that need no server (PedestalTest). */
final class RitualMath {
    private RitualMath() {}

    /** Energy deposits a ritual needs (rar: "N/5 energy deposited!"). */
    static final int DEPOSITS = 5;

    /** What a deposit does: one of the first four (cooldown after), or the fifth (the ritual moves on). */
    enum Deposit { NEXT, FULFILLED, REFUSED }

    /** A Bottle of Energy dropped by the Pedestal: taken only while a ritual runs, it's off cooldown and not all 5 are in. */
    static Deposit deposit(boolean running, int count, int cooldown) {
        if (!running || cooldown > 0 || count >= DEPOSITS) return Deposit.REFUSED;
        return count == DEPOSITS - 1 ? Deposit.FULFILLED : Deposit.NEXT;
    }

    /**
     * Who a repair pulse lifts: rar's energy 2 to 5 (of 6) is +1. Here energy counts from 0 (Broken), so 1 to 4:
     * never a Broken gem (that's the restoration's), never past Pristine.
     */
    static boolean repairs(int energy) { return energy >= 1 && energy <= 4; }

    /** What a break attempt on the beacon heart does. */
    enum Hit { COUNTED, WAIT, BROKEN }

    /**
     * Rar's durability: above 1, an attempt takes 1 off and starts a 10 s wait (attempts meanwhile only say so); at 1
     * (or less) the next attempt breaks it, wait or not.
     */
    static Hit hit(int durability, int waitLeft) {
        if (durability <= 1) return Hit.BROKEN;
        return waitLeft > 0 ? Hit.WAIT : Hit.COUNTED;
    }

    // ------------------------------------------------------------------ the restoration's timeline (ticks)

    /** Standing on the centre: a second, then 200 ticks floating up 0.02 a tick (4 blocks), lightning every 40. */
    static final int LIFT_START = 20, LIFT_TICKS = 200;
    /** Then the eight gems rise from 3 below the floor to 3 above, 6 blocks out (60 ticks). */
    static final int GEMS_RISE = 60;
    /** Then they circle you for 380 ticks, 1 degree a tick; your energy climbs at these. */
    static final int CIRCLE_TICKS = 380;
    static final int[] ENERGY_AT = {230, 240, 250, 260, 270};

    /** The tick of the whole restoration (from standing on the centre) it ends at. */
    static int end() { return LIFT_START + LIFT_TICKS + GEMS_RISE + CIRCLE_TICKS; }

    /** A lightning tick while you float up (rar: after the first 40, then every 40). */
    static boolean liftLightning(int t) {
        int s = t - LIFT_START;
        return s >= 40 && s < LIFT_TICKS && s % 40 == 0;
    }

    /** How many energy steps are due by circling tick {@code c}. */
    static int energySteps(int c) {
        int n = 0;
        for (int at : ENERGY_AT) if (c >= at) n++;
        return n;
    }

    /** Gem {@code i} (of 8) on the ring at circling tick {@code c}: its angle in degrees (rar: 45 apart, 1 degree a tick). */
    static double gemAngle(int i, int c) { return c + 45.0 * i; }
}
