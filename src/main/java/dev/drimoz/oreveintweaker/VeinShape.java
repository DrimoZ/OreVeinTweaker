package dev.drimoz.oreveintweaker;

import java.util.Locale;

/**
 * A vein's shape: the noises are read stretched, which moves no value of a noise, only where it is, so `size`
 * keeps its meaning. The built-in ones are here; config/oreveintweaker/shapes/ holds the player's.
 *
 * @param x         how much wider than vanilla's along X (Y, Z alike): the zones and their ribbons
 * @param thickness how much thicker the ribbons are; fewer of them, for the same blocks
 * @param fill      the share of a zone inside the ribbons, 1 = all of it (no ribbons)
 * @param hollow    the share of a ribbon's width left out at its middle
 * @param holes     the share of a ribbon's blocks left out at random
 * @param fade      the blocks over which the vein thins out at each end of its heights
 */
record VeinShape(String name, double x, double y, double z, double thickness, double fill, double hollow, double holes, int fade) {
    static final double VANILLA_HOLES = 0.3;

    /** Vanilla's: thin ribbons winding through a zone. */
    static final VeinShape RIBBON = new VeinShape("ribbon", 1, 1, 1, 1, VeinMath.VANILLA_FILL, 0, VANILLA_HOLES, 20);
    static final java.util.List<VeinShape> BUILT_IN = java.util.List.of(RIBBON,
            // Pillars: 3x taller, 2x thinner.
            new VeinShape("column", 0.5, 3, 0.5, 1, VeinMath.VANILLA_FILL, 0, VANILLA_HOLES, 20),
            // Sheets: 3x wider, 2x flatter.
            new VeinShape("layer", 3, 0.5, 3, 1, VeinMath.VANILLA_FILL, 0, VANILLA_HOLES, 20),
            // The vein's zone filled, without ribbons: solid blobs, Geology-like deposits.
            new VeinShape("mass", 1, 1, 1, 1, 1, 0, 0, 20));

    /** What the reload report says of it: the name, and every value that is not vanilla's when it is a player's. */
    String describe() {
        for (VeinShape s : BUILT_IN) if (s.equals(this)) return name;
        return String.format(Locale.ROOT, "%s (stretch %s %s %s, thickness %s, fill %s, hollow %s, holes %s, fade %d)", name,
                num(x), num(y), num(z), num(thickness), num(fill), num(hollow), num(holes), fade);
    }

    private static String num(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }
}
