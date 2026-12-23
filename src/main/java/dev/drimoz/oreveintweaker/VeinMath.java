package dev.drimoz.oreveintweaker;

/**
 * Turns `size`, `frequency` and a shape into limits on vanilla's vein noises, from measured tables. The tables come
 * from {@link DevMeasures} and from vanilla's noises sampled apart. No Minecraft class, so that plain JUnit can test it.
 */
final class VeinMath {
    /** Vanilla's veins are where |toggle| reaches this. */
    static final double VANILLA_THRESHOLD = 0.40;

    /**
     * SHARE[i] of the rock at the vein heights (Y -60..50) has |toggle| >= THRESHOLD[i]. Measured over 200,000 points,
     * and within 0.8% from one world seed to another.
     */
    private static final double[] THRESHOLD = {0.0, 0.025, 0.05, 0.075, 0.10, 0.15, 0.20, 0.25, 0.30, 0.35, 0.40, 0.45, 0.50,
            0.55, 0.60, 0.65, 0.70, 0.75, 0.80, 0.85, 0.90};
    private static final double[] SHARE = {1.0, 0.93883, 0.87884, 0.81793, 0.75246, 0.63629, 0.52831, 0.42922, 0.34179, 0.26574, 0.20220,
            0.14950, 0.10698, 0.07434, 0.05049, 0.03259, 0.02050, 0.01203, 0.00683, 0.00383, 0.00205};
    private static final double VANILLA_SHARE = 0.20220;
    static final double MAX_SHIFT = VANILLA_THRESHOLD - THRESHOLD[0];

    /**
     * FILLED[i] of the rock is within RADIUS[i] of a ribbon's middle: where both ribbon noises are that close to 0.
     * Measured over 4.5 million points and 3 seeds.
     */
    private static final double[] RADIUS = {0, 0.02, 0.04, 0.06, 0.08, 0.10, 0.12, 0.14, 0.16, 0.18, 0.20, 0.24, 0.28, 0.32, 0.36,
            0.40, 0.45, 0.50, 0.55, 0.60, 0.70, 0.80, 0.90, 1.00, 1.10};
    private static final double[] FILLED = {0, 0.00235, 0.00943, 0.02116, 0.0372, 0.05772, 0.08209, 0.11012, 0.14140, 0.17564, 0.21231,
            0.29095, 0.37429, 0.45845, 0.54065, 0.61852, 0.70600, 0.78101, 0.84258, 0.89085, 0.95355, 0.98363, 0.99536, 0.99901, 0.99985};
    private static final double VANILLA_RADIUS = 0.08;
    /** The share of a zone inside vanilla's ribbons. */
    static final double VANILLA_FILL = 0.0372;
    /** The share of a zone that vanilla's veins take, the 30% of holes left out. */
    static final double VANILLA_FILL_WITH_HOLES = 0.7 * VANILLA_FILL;

    /** Up to this size only the zones grow, as in every version before 1.6.0: changing it moves existing veins. */
    private static final double MAX_ZONE = 4.5;
    /** Past it, the zones go back to this size, where veins are still apart, and the ribbons thicken instead. */
    private static final double THICK_RIBBON_ZONE = 2.5;

    /**
     * Separate zones in 10 x 10 chunks, over 110 blocks of height. Rows: the scale the toggle is read at, from 1/4 to
     * 8, doubling. Columns: the threshold, from 0 to 0.9. Counted to about 10% between 0.2 and 0.8, less precisely
     * outside. The count does not follow the cube of the scale, as big zones are cut by the band.
     */
    private static final double[][] ZONES = {
            {0.0031, 0.0077, 0.0122, 0.0154, 0.0154, 0.0136, 0.0093, 0.0057, 0.0027, 0.0009},
            {0.0080, 0.0248, 0.0454, 0.0614, 0.0656, 0.0591, 0.0446, 0.0267, 0.0141, 0.0057},
            {0.0244, 0.0702, 0.1617, 0.2823, 0.3311, 0.2884, 0.2472, 0.1556, 0.0778, 0.0290},
            {0.1343, 0.2319, 0.4822, 1.0986, 1.6052, 1.6541, 1.4771, 1.0132, 0.5554, 0.2136},
            {0.7813, 2.0508, 3.6133, 7.6172, 11.6211, 12.5000, 11.2305, 6.7383, 3.1250, 1.7578},
            {18.7500, 29.6875, 37.5000, 81.2500, 110.9375, 117.1875, 98.4375, 65.6250, 35.9375, 23.4375}};
    private static final double MIN_LOG_SCALE = -2;
    private static final double MAX_LOG_SCALE = 3;

    private VeinMath() {}

    /**
     * How a vein reads the noises.
     *
     * @param shift     added to the toggle: a block is in a zone from 0.4 on
     * @param outer     the ribbons' limit on the ridged noise, 0 as vanilla, infinite = the whole zone
     * @param inner     the limit of the hollow in the ribbons, -infinite when there is none
     * @param keep      the share of a ribbon's blocks that are not holes, 0.7 as vanilla
     * @param zoneScale the scale the toggle is read at
     * @param filled    the share of a zone's blocks that the vein takes
     * @param full      more blocks were asked for than there is rock
     */
    record Body(double shift, double outer, double inner, float keep, double zoneScale, double filled, boolean full) {
        boolean solid() {
            return outer == Double.POSITIVE_INFINITY;
        }

        /** Whether the vein outgrew copper's half of the toggle, the positive one, and goes on in iron's. */
        boolean bothHalves() {
            return shift > MAX_SHIFT;
        }

        private Body withZoneScale(double scale) {
            return new Body(shift, outer, inner, keep, scale, filled, full);
        }
    }

    /** The vein holds size x frequency times the blocks of vanilla's copper, in frequency times as many zones. */
    static Body body(VeinShape shape, double size, double frequency) {
        Body one = bodyOfVolume(shape, size);
        if (frequency == 1) return one;
        Body all = bodyOfVolume(shape, size * frequency);
        return size <= 0 ? all : all.withZoneScale(scaleFor(one.shift, all.shift, frequency));
    }

    private static Body bodyOfVolume(VeinShape shape, double volume) {
        double keep = 1 - shape.holes();
        double hollow = shape.hollow();
        boolean solid = shape.fill() >= 1;
        boolean vanilla = shape.fill() == VANILLA_FILL && hollow == 0 && shape.holes() == VeinShape.VANILLA_HOLES;

        double radius;
        if (solid) radius = Double.POSITIVE_INFINITY;
        else if (vanilla) radius = VANILLA_RADIUS;
        else radius = radiusFor(shape.fill());
        double ribbonShare = solid ? 1 : ribbonShare(radius, hollow);
        double zoneSize = vanilla ? volume : volume * VANILLA_FILL_WITH_HOLES / (ribbonShare * keep);
        if (zoneSize > MAX_ZONE && !solid) {
            radius = thickerRadius(radius, hollow, ribbonShare * zoneSize / THICK_RIBBON_ZONE);
            ribbonShare = radius == Double.POSITIVE_INFINITY ? 1 : ribbonShare(radius, hollow);
            zoneSize = volume * VANILLA_FILL_WITH_HOLES / (ribbonShare * keep);
        }

        double zoneShare = zoneSize * VANILLA_SHARE;
        // Over 1, copper's half of the toggle is full, and the rest comes from the other half. 2 is all the rock.
        double shift = zoneShare <= 1 ? shiftFor(zoneSize, !vanilla)
                : VANILLA_THRESHOLD + thresholdAt(Math.max(2 - zoneShare, 1e-4));
        // Vanilla's radius is already taken off the ridged noise: its own test is < 0, and has to stay exactly that.
        double outer = radius == VANILLA_RADIUS ? 0 : radius - VANILLA_RADIUS;
        double inner = hollow == 0 || radius == Double.POSITIVE_INFINITY ? Double.NEGATIVE_INFINITY : radius * hollow - VANILLA_RADIUS;
        return new Body(shift, outer, inner, (float) keep, 1, ribbonShare * keep, zoneShare >= 2);
    }

    /** The radius at which ribbons fill {@code wantedShare} of a zone. Infinite, or as thick as it helps, when none does. */
    private static double thickerRadius(double radius, double hollow, double wantedShare) {
        // The share of a hollow ribbon falls again once its hollow alone fills the zone: stop at the highest.
        double thickest = radius;
        for (double r = radius; r <= RADIUS[RADIUS.length - 1]; r += 0.01) {
            if (ribbonShare(r, hollow) > ribbonShare(thickest, hollow)) thickest = r;
        }
        if (wantedShare >= ribbonShare(thickest, hollow)) return hollow == 0 ? Double.POSITIVE_INFINITY : thickest;

        double low = radius, high = thickest;
        for (int i = 0; i < 40; i++) {
            double middle = (low + high) / 2;
            if (ribbonShare(middle, hollow) < wantedShare) low = middle;
            else high = middle;
        }
        return high;
    }

    private static double ribbonShare(double radius, double hollow) {
        return filledAt(radius) - filledAt(radius * hollow);
    }

    /** The share of the rock within {@code radius} of a ribbon's middle. */
    static double filledAt(double radius) {
        int last = RADIUS.length - 1;
        if (radius <= 0) return 0;
        if (radius >= RADIUS[last]) return FILLED[last];
        int k = 1;
        while (RADIUS[k] < radius) k++;
        double f = (radius - RADIUS[k - 1]) / (RADIUS[k] - RADIUS[k - 1]);
        double straight = straighten(FILLED[k - 1]) * (1 - f) + straighten(FILLED[k]) * f;
        return 1 - Math.exp(-straight * straight);
    }

    /** The inverse of {@link #filledAt}. */
    static double radiusFor(double share) {
        int last = RADIUS.length - 1;
        if (share <= 0) return 0;
        if (share >= FILLED[last]) return RADIUS[last];
        int k = 1;
        while (FILLED[k] < share) k++;
        double f = (straighten(share) - straighten(FILLED[k - 1])) / (straighten(FILLED[k]) - straighten(FILLED[k - 1]));
        return RADIUS[k - 1] + f * (RADIUS[k] - RADIUS[k - 1]);
    }

    /** On this scale the filled share is nearly a line, so it interpolates well. */
    private static double straighten(double share) {
        return Math.sqrt(-Math.log(1 - share));
    }

    /**
     * Where the ore of a core layout stops, so that it is {@code oreShare} of the vein: under a limit on the ridged
     * noise for ribbons, over a limit on the shifted toggle for a solid vein.
     */
    static double coreLimit(Body body, double oreShare) {
        if (body.solid()) {
            if (oreShare <= 0) return Double.POSITIVE_INFINITY;
            if (oreShare >= 1) return Double.NEGATIVE_INFINITY;
            return body.shift + halfThreshold(oreShare * half(VANILLA_THRESHOLD - body.shift));
        }
        if (oreShare <= 0) return Double.NEGATIVE_INFINITY;
        if (oreShare >= 1) return Double.POSITIVE_INFINITY;
        double inner = filledAt(body.inner + VANILLA_RADIUS);
        double outer = filledAt(body.outer + VANILLA_RADIUS);
        return radiusFor(inner + oreShare * (outer - inner)) - VANILLA_RADIUS;
    }

    /** The share of the rock where the toggle, sign included, is at least {@code threshold}. */
    static double half(double threshold) {
        return threshold >= 0 ? shareAt(threshold) / 2 : 1 - shareAt(-threshold) / 2;
    }

    /** The inverse of {@link #half}. */
    private static double halfThreshold(double share) {
        return share <= 0.5 ? thresholdAt(2 * share) : -thresholdAt(2 - 2 * share);
    }

    /** The share of the rock where |toggle| is at least {@code threshold}. Past the table, its last slope goes on. */
    static double shareAt(double threshold) {
        int last = THRESHOLD.length - 1;
        if (threshold <= THRESHOLD[0]) return SHARE[0];
        int k = 1;
        while (k < last && threshold > THRESHOLD[k]) k++;
        double f = (threshold - THRESHOLD[k - 1]) / (THRESHOLD[k] - THRESHOLD[k - 1]);
        return Math.exp(Math.log(SHARE[k - 1]) * (1 - f) + Math.log(SHARE[k]) * f);
    }

    /** The inverse of {@link #shareAt}. */
    private static double thresholdAt(double share) {
        double low = 0, high = 2;
        for (int i = 0; i < 50; i++) {
            double middle = (low + high) / 2;
            if (shareAt(middle) > share) low = middle;
            else high = middle;
        }
        return (low + high) / 2;
    }

    /** What to add to |toggle| for vanilla-shaped veins to hold {@code size} times vanilla's blocks. */
    static double shiftFor(double size) {
        return shiftFor(size, false);
    }

    /**
     * @param logScale interpolate the share on a log scale, which is right in the table's tail, where solid veins are.
     *                 Vanilla's shape keeps the linear one it always had, or its veins would move.
     */
    private static double shiftFor(double size, boolean logScale) {
        if (size <= 0) return Double.NEGATIVE_INFINITY;
        double target = size * VANILLA_SHARE;
        if (target >= SHARE[0]) return MAX_SHIFT;
        int k = 1;
        while (k < SHARE.length && SHARE[k] > target) k++;
        if (k == SHARE.length) return VANILLA_THRESHOLD - THRESHOLD[k - 1];
        double f = logScale ? Math.log(SHARE[k - 1] / target) / Math.log(SHARE[k - 1] / SHARE[k])
                : (SHARE[k - 1] - target) / (SHARE[k - 1] - SHARE[k]);
        return VANILLA_THRESHOLD - (THRESHOLD[k - 1] + f * (THRESHOLD[k] - THRESHOLD[k - 1]));
    }

    /**
     * Zones in 10 x 10 chunks over 110 blocks of height, from the {@link #ZONES} table. It was measured on ribbons:
     * the count comes out about 20% low for columns and masses, 40% for layers.
     */
    static double zones(double threshold, double scale) {
        double row = clamp(Math.log(scale) / Math.log(2) - MIN_LOG_SCALE, 0, ZONES.length - 1);
        double column = clamp(threshold / 0.1, 0, ZONES[0].length - 1);
        int r = Math.min((int) row, ZONES.length - 2);
        int c = Math.min((int) column, ZONES[0].length - 2);
        double rowPart = row - r, columnPart = column - c;
        double above = Math.log(ZONES[r][c]) * (1 - columnPart) + Math.log(ZONES[r][c + 1]) * columnPart;
        double below = Math.log(ZONES[r + 1][c]) * (1 - columnPart) + Math.log(ZONES[r + 1][c + 1]) * columnPart;
        return Math.exp(above * (1 - rowPart) + below * rowPart);
    }

    /**
     * The scale to read the toggle at for {@code frequency} times as many zones, each as big as before.
     *
     * @param shiftOfOne the shift at frequency 1
     * @param shiftOfAll the shift at this frequency, whose zones hold all the blocks
     */
    private static double scaleFor(double shiftOfOne, double shiftOfAll, double frequency) {
        double target = frequency * zones(VANILLA_THRESHOLD - shiftOfOne, 1);
        double threshold = VANILLA_THRESHOLD - shiftOfAll;
        // The count grows with the scale at every threshold.
        double low = MIN_LOG_SCALE, high = MAX_LOG_SCALE;
        for (int i = 0; i < 40; i++) {
            double middle = (low + high) / 2;
            if (zones(threshold, Math.pow(2, middle)) < target) low = middle;
            else high = middle;
        }
        return Math.pow(2, (low + high) / 2);
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
