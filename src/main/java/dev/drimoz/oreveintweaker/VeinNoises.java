package dev.drimoz.oreveintweaker;

import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

/**
 * Vanilla's four vein noises, read directly. The noise router's versions stop outside Y -60..51 and are 0
 * outside the Overworld. The scales are NoiseRouterData's: {@link DevChecks} compares the values with the
 * router's at every dev start.
 *
 * @param toggleSlope the most the toggle can change per block
 * @param ridgedSlope the most the ridged noise can change per block
 */
record VeinNoises(NormalNoise toggle, NormalNoise veinA, NormalNoise veinB, NormalNoise gap,
                  double toggleSlope, double ridgedSlope) {
    private static final double TOGGLE_SCALE = 1.5;
    private static final double RIDGED_SCALE = 4;
    /** Vanilla adds the float -0.08F: the double must be that float's exact value. */
    private static final double RIDGED_OFFSET = -0.08F;

    /** The steepest one layer of Perlin noise can be with vanilla's 12 gradients. */
    private static final double PERLIN_SLOPE = 3.75;
    /** NormalNoise reads its second noise at this scale. */
    private static final double SECOND_NOISE_SCALE = 1.0181268882175227;

    static VeinNoises of(RandomState state) {
        NormalNoise toggle = state.getOrCreateNoise(Noises.ORE_VEININESS);
        NormalNoise veinA = state.getOrCreateNoise(Noises.ORE_VEIN_A);
        NormalNoise veinB = state.getOrCreateNoise(Noises.ORE_VEIN_B);
        return new VeinNoises(toggle, veinA, veinB, state.getOrCreateNoise(Noises.ORE_GAP),
                slope(toggle) * TOGGLE_SCALE, Math.max(slope(veinA), slope(veinB)) * RIDGED_SCALE);
    }

    /**
     * The most a noise can change per unit of position. Computed from its parameters, as a datapack may replace
     * them. maxValue counts 2 per layer for each of the two noises, so a quarter of it is the layers' weights.
     */
    private static double slope(NormalNoise noise) {
        var parameters = noise.parameters();
        if (parameters.amplitudes().doubleStream().anyMatch(a -> a < 0)) return Double.POSITIVE_INFINITY;
        double finestLayer = Math.pow(2, parameters.firstOctave() + parameters.amplitudes().size() - 1);
        return PERLIN_SLOPE * noise.maxValue() / 4 * (1 + SECOND_NOISE_SCALE) * finestLayer;
    }

    double toggleAt(double x, double y, double z) {
        return toggle.getValue(x * TOGGLE_SCALE, y * TOGGLE_SCALE, z * TOGGLE_SCALE);
    }

    double ridgedAt(double x, double y, double z) {
        double a = veinA.getValue(x * RIDGED_SCALE, y * RIDGED_SCALE, z * RIDGED_SCALE);
        double b = veinB.getValue(x * RIDGED_SCALE, y * RIDGED_SCALE, z * RIDGED_SCALE);
        return RIDGED_OFFSET + Math.max(Math.abs(a), Math.abs(b));
    }

    double gapAt(double x, double y, double z) {
        return gap.getValue(x, y, z);
    }
}
