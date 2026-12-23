package dev.drimoz.oreveintweaker.mixin;

import dev.drimoz.oreveintweaker.VeinPlacer;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The new veins that depend on the rock (match_rock, rocks...). They go in at the start of UNDERGROUND_DECORATION,
 * once all the rock is there: the strata of other mods (LOCAL_MODIFICATIONS) and vanilla's pockets of granite,
 * andesite and tuff (UNDERGROUND_ORES). A feature would do it too, but it has to be registered, and the mod would
 * no longer be server-side only.
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorMixin {
    /** The decoration step of the chunk that each worldgen thread is on. */
    @Unique
    private static final ThreadLocal<Integer> oreveintweaker$step = ThreadLocal.withInitial(() -> 0);

    @Inject(method = "applyBiomeDecoration", at = @At("HEAD"))
    private void oreveintweaker$resetStep(WorldGenLevel level, ChunkAccess chunk, StructureManager structures, CallbackInfo ci) {
        oreveintweaker$step.set(0);
    }

    /** Vanilla makes this call exactly once per decoration step. */
    @Inject(method = "applyBiomeDecoration", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/StructureManager;shouldGenerateStructures()Z"))
    private void oreveintweaker$placeRockVeins(WorldGenLevel level, ChunkAccess chunk, StructureManager structures, CallbackInfo ci) {
        int step = oreveintweaker$step.get();
        oreveintweaker$step.set(step + 1);
        if (step == GenerationStep.Decoration.UNDERGROUND_DECORATION.ordinal()) {
            VeinPlacer.placeInRock(level, chunk, (ChunkGenerator) (Object) this, structures);
        }
    }
}
