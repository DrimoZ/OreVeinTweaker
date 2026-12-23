package dev.drimoz.oreveintweaker;

/**
 * What turns `size`, `frequency` and a shape into thresholds on vanilla's vein noises, from measured tables.
 * No Minecraft class: plain JUnit tests it.
 */
final class VeinMath {
    private VeinMath() {}

    // How much of the vein heights (Y -60..50) has |vein_toggle| >= threshold, measured with
    // DevTools.measureToggle over 200,000 samples. Vanilla's veins sit above 0.40, i.e. 20.2%.
    // Linear scaling of the toggle got this badly wrong: size 0.5 meant a 0.80 threshold, 30x less vein.
    // The four entries below 0.10 (sizes up to 4.5) come from another world seed: the share at 0.10
    // differs by 0.8% between seeds, which is the precision of this table.
    private static final double[] THRESHOLD = {0.0, 0.025, 0.05, 0.075, 0.10, 0.15, 0.20, 0.25, 0.30, 0.35, 0.40, 0.45, 0.50,
            0.55, 0.60, 0.65, 0.70, 0.75, 0.80, 0.85, 0.90};
    private static final double[] SHARE = {1.0, 0.93883, 0.87884, 0.81793, 0.75246, 0.63629, 0.52831, 0.42922, 0.34179, 0.26574, 0.20220,
            0.14950, 0.10698, 0.07434, 0.05049, 0.03259, 0.02050, 0.01203, 0.00683, 0.00383, 0.00205};
    static final double VANILLA_THRESHOLD = 0.40;
    private static final double VANILLA_SHARE = 0.20220;
    static final double MAX_SHIFT = VANILLA_THRESHOLD - THRESHOLD[0];

    /**
     * The share of a vein zone that vanilla's veins fill: the 70% roll times the share where the ridged
     * noise is below 0, 0.0372, measured with DevTools.measureToggle over a million points (0.0384 inside
     * the zone itself, over 42,000: the two noises are independent). At size 1 a mass sits at |toggle|
     * 0.83 instead of 0.40; below size 0.4 it reaches the end of the measured table, and stays a little
     * bigger than asked.
     */
    static final double VANILLA_FILL = 0.0372;
    static final double MASS_FILL = 0.7 * VANILLA_FILL;

    // The share of the rock where both ribbon noises are within r of 0, max(|a|, |b|) < r, by r: vanilla's
    // ribbons are r = 0.08. Measured on vanilla's own NormalNoise over 4.5 million points, 3 seeds.
    static final double VANILLA_RADIUS = 0.08;
    private static final double[] RADIUS = {0, 0.02, 0.04, 0.06, 0.08, 0.10, 0.12, 0.14, 0.16, 0.18, 0.20, 0.24, 0.28, 0.32, 0.36,
            0.40, 0.45, 0.50, 0.55, 0.60, 0.70, 0.80, 0.90, 1.00, 1.10};
    private static final double[] FILLED = {0, 0.00235, 0.00943, 0.02116, 0.0372, 0.05772, 0.08209, 0.11012, 0.14140, 0.17564, 0.21231,
            0.29095, 0.37429, 0.45845, 0.54065, 0.61852, 0.70600, 0.78101, 0.84258, 0.89085, 0.95355, 0.98363, 0.99536, 0.99901, 0.99985};

    /** Up to this size, zones alone grow: how every version before 1.6.0 did it, so those veins never move. */
    static final double MAX_ZONE = 4.5;
    /** Past it, the zones go back to a size where they are still separate veins, and the ribbons fatten. */
    private static final double FAT_ZONE = 2.5;

    /**
     * How a vein reads the noises.
     *
     * @param shift     added to the toggle: a block is in a zone from 0.4 on
     * @param outer     the ribbons' limit on the ridged noise, 0 as vanilla; infinite = the whole zone
     * @param inner     the hollow core's limit, -infinite when there is none
     * @param keep      the share of blocks kept in a ribbon, 0.7 as vanilla
     * @param zoneScale the scale the toggle is read at, for `frequency`
     * @param filled    the share of a zone's blocks the vein takes, holes included
     * @param full      the volume asked for is more than there is rock
     */
    record Body(double shift, double outer, double inner, float keep, double zoneScale, double filled, boolean full) {
        boolean solid() {
            return outer == Double.POSITIVE_INFINITY;
        }

        /** Vanilla leaves the toggle's other half to iron; only a vein that outgrew its own half goes there. */
        boolean bothHalves() {
            return shift > MAX_SHIFT;
        }
    }

    static Body body(VeinShape s, double size, double frequency) {
        Body one = body(s, size), all = frequency == 1 ? one : body(s, size * frequency);
        return new Body(all.shift, all.outer, all.inner, all.keep, scaleFor(one.shift, all.shift, size, frequency), all.filled, all.full);
    }

    private static Body body(VeinShape s, double volume) {
        double keep = 1 - s.holes();
        boolean solid = s.fill() >= 1;
        boolean vanilla = s.fill() == VANILLA_FILL && s.hollow() == 0 && s.holes() == VeinShape.VANILLA_HOLES;
        double radius = solid ? Double.POSITIVE_INFINITY : vanilla ? VANILLA_RADIUS : radiusFor(s.fill());
        double part = solid ? 1 : ribbonPart(radius, s.hollow());
        double zone = vanilla ? volume : volume * MASS_FILL / (part * keep);
        if (zone > MAX_ZONE && !solid) {
            // More than zones alone can give: the same veins with fatter ribbons, as fat as it takes.
            double wanted = part * zone / FAT_ZONE, fattest = radius;
            // A hollow ribbon holds less again once its hollow alone fills the zone: stop at its best.
            for (double r = radius; r <= RADIUS[RADIUS.length - 1]; r += 0.01) {
                if (ribbonPart(r, s.hollow()) > ribbonPart(fattest, s.hollow())) fattest = r;
            }
            if (wanted < ribbonPart(fattest, s.hollow())) {
                double lo = radius, hi = fattest;
                for (int it = 0; it < 40; it++) {
                    double mid = (lo + hi) / 2;
                    if (ribbonPart(mid, s.hollow()) < wanted) lo = mid; else hi = mid;
                }
                radius = hi;
            } else {
                radius = s.hollow() == 0 ? Double.POSITIVE_INFINITY : fattest;
            }
            part = radius == Double.POSITIVE_INFINITY ? 1 : ribbonPart(radius, s.hollow());
            zone = volume * MASS_FILL / (part * keep);
        }
        double share = zone * VANILLA_SHARE;
        // Past the whole half, the rest of the share comes from the other one: 2 is every block of rock.
        double shift = share <= 1 ? shiftFor(zone, !vanilla) : VANILLA_THRESHOLD + thresholdAt(Math.max(2 - share, 1e-4));
        // The ridged noise has vanilla's 0.08 taken off already: 0 is vanilla's own test, to the bit.
        double outer = radius == VANILLA_RADIUS ? 0 : radius - VANILLA_RADIUS;
        double inner = s.hollow() == 0 || radius == Double.POSITIVE_INFINITY ? Double.NEGATIVE_INFINITY : radius * s.hollow() - VANILLA_RADIUS;
        return new Body(shift, outer, inner, (float) keep, 1, part * keep, share >= 2);
    }

    private static double clamp(double v, double lo, double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static double ribbonPart(double radius, double hollow) {
        return filledAt(radius) - filledAt(radius * hollow);
    }

    /** The share of the rock within `radius` of a ribbon's middle. Interpolated on sqrt(-ln(1 - share)), nearly a line. */
    static double filledAt(double radius) {
        if (radius <= 0) return 0;
        int last = RADIUS.length - 1;
        if (radius >= RADIUS[last]) return FILLED[last];
        int k = 1;
        while (RADIUS[k] < radius) k++;
        double f = (radius - RADIUS[k - 1]) / (RADIUS[k] - RADIUS[k - 1]);
        double g = bend(FILLED[k - 1]) * (1 - f) + bend(FILLED[k]) * f;
        return 1 - Math.exp(-g * g);
    }

    /** The inverse of {@link #filledAt}. */
    static double radiusFor(double share) {
        int last = RADIUS.length - 1;
        if (share <= 0) return 0;
        if (share >= FILLED[last]) return RADIUS[last];
        int k = 1;
        while (FILLED[k] < share) k++;
        double f = (bend(share) - bend(FILLED[k - 1])) / (bend(FILLED[k]) - bend(FILLED[k - 1]));
        return RADIUS[k - 1] + f * (RADIUS[k] - RADIUS[k - 1]);
    }

    private static double bend(double share) {
        return Math.sqrt(-Math.log(1 - share));
    }

    /**
     * Where the ore of a `core` layout stops, so that it is `part` of the vein: a limit on the ridged noise
     * for ribbons, on the shifted toggle for a solid vein (ore above it).
     */
    static double coreLimit(Body b, double part) {
        if (b.solid()) return part <= 0 ? Double.POSITIVE_INFINITY
                : part >= 1 ? Double.NEGATIVE_INFINITY : b.shift + halfThreshold(part * half(VANILLA_THRESHOLD - b.shift));
        if (part <= 0) return Double.NEGATIVE_INFINITY;
        if (part >= 1) return Double.POSITIVE_INFINITY;
        double in = filledAt(b.inner + VANILLA_RADIUS), out = filledAt(b.outer + VANILLA_RADIUS);
        return radiusFor(in + part * (out - in)) - VANILLA_RADIUS;
    }

    /** The share of the rock where the toggle, signed, is at least `threshold`: a vein's zones. */
    static double half(double threshold) {
        return threshold >= 0 ? shareAt(threshold) / 2 : 1 - shareAt(-threshold) / 2;
    }

    private static double halfThreshold(double share) {
        return share <= 0.5 ? thresholdAt(2 * share) : -thresholdAt(2 - 2 * share);
    }

    /** The inverse of {@link #shareAt}, past the table's end too. */
    private static double thresholdAt(double share) {
        double lo = 0, hi = 2;
        for (int it = 0; it < 50; it++) {
            double mid = (lo + hi) / 2;
            if (shareAt(mid) > share) lo = mid; else hi = mid;
        }
        return (lo + hi) / 2;
    }

    /** The |toggle| shift that makes the veins cover {@code size} times vanilla's volume. */
    static double shiftFor(double size) {
        return shiftFor(size, false);
    }

    /**
     * @param logScale interpolate the share between table entries on a log scale. Linear is kept for the
     *                 shapes that had it, so their veins never move; the masses live in the table's tail,
     *                 where the share falls almost exponentially, and linear left them 5 to 19% short.
     */
    static double shiftFor(double size, boolean logScale) {
        if (size <= 0) return Double.NEGATIVE_INFINITY;
        double target = size * VANILLA_SHARE;
        if (target >= SHARE[0]) return MAX_SHIFT;
        for (int k = 1; k < SHARE.length; k++) {
            if (SHARE[k] <= target) {
                double f = logScale ? Math.log(SHARE[k - 1] / target) / Math.log(SHARE[k - 1] / SHARE[k])
                        : (SHARE[k - 1] - target) / (SHARE[k - 1] - SHARE[k]);
                return VANILLA_THRESHOLD - (THRESHOLD[k - 1] + f * (THRESHOLD[k] - THRESHOLD[k - 1]));
            }
        }
        return VANILLA_THRESHOLD - THRESHOLD[THRESHOLD.length - 1];
    }

    // Separate vein zones per 10 x 10 chunks in a 110-block band (copper's half of the toggle), by the scale
    // the toggle is read at (rows, x0.25 to x8) and its threshold (columns, 0 to 0.9). DevTools.countZones,
    // 4 areas, 23 to 271 zones a cell from 0.2 to 0.8 (about +-10%), as few as 8 outside: below 0.2 the zones merge
    // into one network. Scaling the toggle moves no value of it, so the volume stays frequency x size, but
    // it does not multiply the count by k^3: the band cuts the big zones.
    private static final double[][] ZONES = {
            {0.0031, 0.0077, 0.0122, 0.0154, 0.0154, 0.0136, 0.0093, 0.0057, 0.0027, 0.0009},
            {0.0080, 0.0248, 0.0454, 0.0614, 0.0656, 0.0591, 0.0446, 0.0267, 0.0141, 0.0057},
            {0.0244, 0.0702, 0.1617, 0.2823, 0.3311, 0.2884, 0.2472, 0.1556, 0.0778, 0.0290},
            {0.1343, 0.2319, 0.4822, 1.0986, 1.6052, 1.6541, 1.4771, 1.0132, 0.5554, 0.2136},
            {0.7813, 2.0508, 3.6133, 7.6172, 11.6211, 12.5000, 11.2305, 6.7383, 3.1250, 1.7578},
            {18.7500, 29.6875, 37.5000, 81.2500, 110.9375, 117.1875, 98.4375, 65.6250, 35.9375, 23.4375}};

    /**
     * Vein zones per 10 x 10 chunks in a 110-block band, at a threshold and a toggle scale: the table,
     * interpolated on log counts. Thresholds above 0.9 (the smallest masses) take the last column.
     * ponytail: measured on ribbons; the report scales it by sx^2 for column and layer. Against counted zones:
     * column -18%, mass -20%, layer -40% (only 40 zones: big ones, cut by the test area). Per-shape rows if it matters.
     */
    static double zones(double threshold, double scale) {
        double i = clamp(Math.log(scale) / Math.log(2) + 2, 0, 5), j = clamp(threshold / 0.1, 0, 9);
        int i0 = Math.min((int) i, 4), j0 = Math.min((int) j, 8);
        double fi = i - i0, fj = j - j0;
        double a = Math.log(ZONES[i0][j0]) * (1 - fj) + Math.log(ZONES[i0][j0 + 1]) * fj;
        double b = Math.log(ZONES[i0 + 1][j0]) * (1 - fj) + Math.log(ZONES[i0 + 1][j0 + 1]) * fj;
        return Math.exp(a * (1 - fi) + b * fi);
    }

    /**
     * The toggle scale for `frequency`: the volume becomes frequency x size (the threshold), and the scale
     * brings the zone count to frequency times what it is at frequency 1, so each vein keeps the size it had.
     * Exactly 1 at frequency 1: existing veins never move.
     *
     * @param one   the shift at frequency 1
     * @param total the shift at this frequency
     */
    private static double scaleFor(double one, double total, double size, double frequency) {
        if (frequency == 1 || size <= 0) return 1;
        double target = frequency * zones(VANILLA_THRESHOLD - one, 1);
        double threshold = VANILLA_THRESHOLD - total;
        double lo = -2, hi = 3; // log2 of the scale, the table's rows: the count grows with it in every column
        for (int it = 0; it < 40; it++) {
            double mid = (lo + hi) / 2;
            if (zones(threshold, Math.pow(2, mid)) < target) lo = mid; else hi = mid;
        }
        return Math.pow(2, (lo + hi) / 2);
    }

    /** The share of the vein heights |toggle| >= threshold covers: the inverse of shiftFor, on log shares. */
    static double shareAt(double threshold) {
        int last = THRESHOLD.length - 1;
        if (threshold <= THRESHOLD[0]) return SHARE[0];
        int k = 1;
        while (k < last && threshold > THRESHOLD[k]) k++;
        // Past the table (the smallest masses), its last step's slope carries on.
        double f = (threshold - THRESHOLD[k - 1]) / (THRESHOLD[k] - THRESHOLD[k - 1]);
        return Math.exp(Math.log(SHARE[k - 1]) * (1 - f) + Math.log(SHARE[k]) * f);
    }
}
