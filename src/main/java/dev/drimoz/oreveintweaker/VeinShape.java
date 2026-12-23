package dev.drimoz.oreveintweaker;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A vein's shape. It only changes where the noises are read, never their values, so `size` means the same for all.
 *
 * @param x         how much wider than vanilla's the vein is along X (Y and Z alike)
 * @param thickness how much thicker the ribbons are, which makes them fewer
 * @param fill      the share of a zone inside the ribbons, 1 = all of it (no ribbons)
 * @param hollow    the share of a ribbon's width left out in its middle
 * @param holes     the share of a ribbon's blocks left out at random
 * @param fade      over how many blocks the vein thins out at each end of its heights
 */
record VeinShape(String name, double x, double y, double z, double thickness, double fill, double hollow, double holes, int fade) {
    static final double VANILLA_HOLES = 0.3;
    private static final int VANILLA_FADE = 20;

    static final VeinShape RIBBON = stretchedRibbon("ribbon", 1, 1, 1);
    static final VeinShape COLUMN = stretchedRibbon("column", 0.5, 3, 0.5);
    static final VeinShape LAYER = stretchedRibbon("layer", 3, 0.5, 3);
    static final VeinShape MASS = new VeinShape("mass", 1, 1, 1, 1, 1, 0, 0, VANILLA_FADE);
    private static final List<VeinShape> BUILT_IN = List.of(RIBBON, COLUMN, LAYER, MASS);

    private static VeinShape stretchedRibbon(String name, double x, double y, double z) {
        return new VeinShape(name, x, y, z, 1, VeinMath.VANILLA_FILL, 0, VANILLA_HOLES, VANILLA_FADE);
    }

    /** A new map, in the order the player reads them, to which the player's shapes can be added. */
    static Map<String, VeinShape> builtInByName() {
        Map<String, VeinShape> shapes = new LinkedHashMap<>();
        BUILT_IN.forEach(shape -> shapes.put(shape.name, shape));
        return shapes;
    }

    /** For the reload report: a built-in shape by its name, any other with its values. */
    String describe() {
        if (BUILT_IN.contains(this)) return name;
        return String.format(Locale.ROOT, "%s (stretch %s %s %s, thickness %s, fill %s, hollow %s, holes %s, fade %d)", name,
                VeinReport.number(x), VeinReport.number(y), VeinReport.number(z), VeinReport.number(thickness),
                VeinReport.number(fill), VeinReport.number(hollow), VeinReport.number(holes), fade);
    }
}
