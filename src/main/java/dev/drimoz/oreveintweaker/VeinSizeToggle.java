package dev.drimoz.oreveintweaker;

import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * Vanilla's vein toggle, shifted by the size of each vein type. A vein exists where |toggle| reaches 0.4, so the
 * shift changes how much of the underground is vein and keeps vanilla's shapes.
 */
public record VeinSizeToggle(DensityFunction vanilla) implements DensityFunction {
    @Override
    public double compute(FunctionContext context) {
        return VeinRules.resizeToggle(vanilla.compute(context));
    }

    @Override
    public void fillArray(double[] values, ContextProvider provider) {
        provider.fillAllDirectly(values, this);
    }

    @Override
    public DensityFunction mapAll(Visitor visitor) {
        return visitor.apply(new VeinSizeToggle(vanilla.mapAll(visitor)));
    }

    @Override
    public double minValue() {
        return vanilla.minValue() - VeinMath.MAX_SHIFT;
    }

    @Override
    public double maxValue() {
        return vanilla.maxValue() + VeinMath.MAX_SHIFT;
    }

    /** Never used: the function only lives inside a NoiseChunk and is not serialized. */
    @Override
    public KeyDispatchDataCodec<? extends DensityFunction> codec() {
        return vanilla.codec();
    }
}
