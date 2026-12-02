package dev.soulbound;

/** Speed's Thunderstep dash, the part that needs no server (ThunderstepTest): how far you get before a wall. */
final class ThunderstepMath {
    private ThunderstepMath() {}

    /** A block's solid top (world Y), or NaN when you pass through it (air, grass, flowers, thin snow, ...). */
    interface Solid { double top(int x, int y, int z); }

    /**
     * How far (up to {@code max}) you can go from your feet along the flat direction (dx, dz) before your body
     * (feet to 1.8 up) would be inside something solid. A block whose top is at or below your feet is what you stand
     * on, never a wall; so are the block you're in and grass, flowers or snow layers ({@code solid} says NaN).
     */
    static double reach(double x, double y, double z, double dx, double dz, double max, Solid solid) {
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-6) return 0;
        dx /= len;
        dz /= len;
        double best = 0;
        for (double d = 0.25; d <= max + 1e-9; d += 0.25) {
            double cx = x + dx * d, cz = z + dz * d;
            if (blocked(cx, y, cz, solid)) break;
            best = d;
        }
        return best;
    }

    /** Anything solid overlapping a body standing at (x, y, z): its top above the feet, its bottom below the head. */
    static boolean blocked(double x, double y, double z, Solid solid) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        for (int by = (int) Math.floor(y); by <= (int) Math.floor(y + 1.79); by++) {
            double top = solid.top(bx, by, bz);
            if (!Double.isNaN(top) && top > y + 0.01 && by < y + 1.8) return true;
        }
        return false;
    }
}
