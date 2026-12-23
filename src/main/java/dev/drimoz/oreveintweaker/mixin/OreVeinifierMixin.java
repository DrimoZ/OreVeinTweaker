package dev.drimoz.oreveintweaker.mixin;

import dev.drimoz.oreveintweaker.DevTools;
import dev.drimoz.oreveintweaker.VeinRules;
import dev.drimoz.oreveintweaker.VeinSizeToggle;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.OreVeinifier;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Copper and iron. Wraps vanilla's algorithm: the toggle going in sets the size, the blocks coming out are replaced. */
@Mixin(OreVeinifier.class)
public abstract class OreVeinifierMixin {
    @ModifyVariable(method = "create", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static DensityFunction oreveintweaker$resizeVeins(DensityFunction toggle) {
        return new VeinSizeToggle(toggle);
    }

    @Inject(method = "create", at = @At("RETURN"), cancellable = true)
    private static void oreveintweaker$replaceBlocks(DensityFunction toggle, DensityFunction ridged, DensityFunction gap,
                                                     PositionalRandomFactory random,
                                                     CallbackInfoReturnable<NoiseChunk.BlockStateFiller> cir) {
        NoiseChunk.BlockStateFiller vanilla = cir.getReturnValue();
        // A random of our own: vanilla's, at the same position, already decided between ore and filler.
        PositionalRandomFactory ownRandom = random.fromHashOf("oreveintweaker:veins").forkPositional();
        cir.setReturnValue(context -> {
            BlockState state = vanilla.calculate(context);
            if (state == null) return null;
            int x = context.blockX(), y = context.blockY(), z = context.blockZ();
            BlockState placed = VeinRules.replaceVanilla(state, ownRandom.at(x, y, z), context);
            if (DevTools.ENABLED) DevTools.recordVanillaVein(state, placed, x, y, z);
            return placed;
        });
    }
}
