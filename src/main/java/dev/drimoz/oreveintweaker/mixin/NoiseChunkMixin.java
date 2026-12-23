package dev.drimoz.oreveintweaker.mixin;

import dev.drimoz.oreveintweaker.VeinRules;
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

// The new veins, in every dimension. They used to ride on OreVeinifier, which vanilla only builds where
// the noise settings enable large veins (the overworld), and whose noises stop outside Y -60..51. Here
// they wrap the chunk's whole block rule instead: wherever vanilla leaves the plain base block (stone,
// netherrack, end stone, a modded dimension's own), a new vein may take its place.
// The NoiseChunk also keeps its chunk, for the biomes: they are filled in before the noise step reads them.
@Mixin(NoiseChunk.class)
public abstract class NoiseChunkMixin implements VeinRules.InChunk {
    @Shadow @Final @Mutable
    private NoiseChunk.BlockStateFiller blockStateRule;
    @Unique
    private ChunkAccess oreveintweaker$chunk;
    @Unique
    private ResourceLocation oreveintweaker$dim;

    @Override
    public @Nullable ChunkAccess oreveintweaker$chunk() {
        return oreveintweaker$chunk;
    }

    @Override
    public @Nullable ResourceLocation oreveintweaker$dim() {
        return oreveintweaker$dim;
    }

    @Inject(method = "forChunk", at = @At("RETURN"))
    private static void oreveintweaker$newVeins(ChunkAccess chunk, RandomState state, DensityFunctions.BeardifierOrMarker beardifier,
                                                NoiseGeneratorSettings settings, Aquifer.FluidPicker fluids, Blender blender,
                                                CallbackInfoReturnable<NoiseChunk> cir) {
        // A chunk being generated holds its ServerLevel; anything else (a height query) has no dimension.
        ResourceLocation dim = ((ChunkAccessAccessor) chunk).oreveintweaker$level() instanceof Level level
                ? level.dimension().location() : null;
        NoiseChunkMixin self = (NoiseChunkMixin) (Object) cir.getReturnValue();
        self.oreveintweaker$chunk = chunk;
        self.oreveintweaker$dim = dim;
        NoiseChunk.BlockStateFiller extras = VeinRules.extrasFor(chunk, dim, settings.oreVeinsEnabled(),
                settings.noiseSettings().clampToHeightAccessor(chunk), state);
        if (extras == null) return; // no new vein in this dimension: the chunk is exactly vanilla's
        NoiseChunk.BlockStateFiller vanilla = self.blockStateRule;
        // Null from vanilla = the base block, no fluid, no air, no vanilla vein: the only place to put ours.
        self.blockStateRule = ctx -> {
            BlockState placed = vanilla.calculate(ctx);
            return placed != null ? placed : extras.calculate(ctx);
        };
    }
}
