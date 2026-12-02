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

    /**
     * The dash: up to {@code max} along the flat direction (dx, dz), stepping up onto anything up to {@code 1} block
     * higher (a slab, a path edge, a step in the ground) when the body fits on top, so only a wall 2 or more blocks
     * high (or a low ceiling) stops it. The floor you stand on, the block you're in, grass, flowers and thin snow never
     * do. Returns {distance, feet Y there}.
     */
    static double[] path(double x, double y, double z, double dx, double dz, double max, Solid solid) {
        double len = Math.sqrt(dx * dx + dz * dz);
        if (len < 1e-6) return new double[] {0, y};
        dx /= len;
        dz /= len;
        double best = 0, cy = y;
        for (double d = 0.25; d <= max + 1e-9; d += 0.25) {
            double cx = x + dx * d, cz = z + dz * d;
            if (blocked(cx, cy, cz, solid)) {
                double up = standTop(cx, cy, cz, solid);
                if (Double.isNaN(up) || up - cy > 1.0 + 1e-6 || blocked(cx, up, cz, solid)) break; // a real wall
                cy = up;
            }
            best = d;
        }
        return new double[] {best, cy};
    }

    /** The highest solid top in the body's lower block at (x, z), at most a block above the feet: where you'd step onto. */
    private static double standTop(double x, double y, double z, Solid solid) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        double top = Double.NaN;
        for (int by = (int) Math.floor(y); by <= (int) Math.floor(y + 1.0); by++) {
            double t = solid.top(bx, by, bz);
            if (!Double.isNaN(t) && t > y + 0.01 && t <= y + 1.0 + 1e-6 && (Double.isNaN(top) || t > top)) top = t;
        }
        return top;
    }
}
