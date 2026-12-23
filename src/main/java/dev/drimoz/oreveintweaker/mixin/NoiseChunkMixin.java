package dev.drimoz.oreveintweaker.mixin;

import dev.drimoz.oreveintweaker.ChunkContext;
import dev.drimoz.oreveintweaker.VeinPlacer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The new veins. Vanilla only builds OreVeinifier where the noise settings enable large veins (the Overworld), so
 * these wrap the chunk's whole block rule instead, in any dimension.
 */
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkMixin implements ChunkContext {
    @Shadow @Final @Mutable
    private NoiseChunk.BlockStateFiller blockStateRule;
    @Unique
    private ChunkAccess oreveintweaker$chunk;
    @Unique
    private ResourceLocation oreveintweaker$dimension;

    @Override
    public @Nullable ChunkAccess oreveintweaker$chunk() {
        return oreveintweaker$chunk;
    }

    @Override
    public @Nullable ResourceLocation oreveintweaker$dimension() {
        return oreveintweaker$dimension;
    }

    @Inject(method = "forChunk", at = @At("RETURN"))
    private static void oreveintweaker$addNewVeins(ChunkAccess chunk, RandomState state, DensityFunctions.BeardifierOrMarker beardifier,
                                                   NoiseGeneratorSettings settings, Aquifer.FluidPicker fluids, Blender blender,
                                                   CallbackInfoReturnable<NoiseChunk> cir) {
        // While a chunk generates, its height accessor is its ServerLevel.
        ResourceLocation dimension = ((ChunkAccessAccessor) chunk).oreveintweaker$level() instanceof Level level
                ? level.dimension().location() : null;
        NoiseChunkMixin noiseChunk = (NoiseChunkMixin) (Object) cir.getReturnValue();
        noiseChunk.oreveintweaker$chunk = chunk;
        noiseChunk.oreveintweaker$dimension = dimension;

        NoiseChunk.BlockStateFiller newVeins = VeinPlacer.inNoiseStage(chunk, dimension, settings.oreVeinsEnabled(),
                settings.noiseSettings().clampToHeightAccessor(chunk), state);
        if (newVeins == null) return;
        NoiseChunk.BlockStateFiller vanilla = noiseChunk.blockStateRule;
        // Vanilla returns null for the plain base block: no fluid, no air and no vanilla vein.
        noiseChunk.blockStateRule = context -> {
            BlockState placed = vanilla.calculate(context);
            return placed != null ? placed : newVeins.calculate(context);
        };
    }
}
