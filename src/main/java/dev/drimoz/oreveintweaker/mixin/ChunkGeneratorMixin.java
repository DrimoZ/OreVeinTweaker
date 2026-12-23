package dev.drimoz.oreveintweaker.mixin;

import dev.drimoz.oreveintweaker.VeinRules;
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

// The veins that depend on the rock (match_rock, rocks). Vanilla asks shouldGenerateStructures once per
// decoration step: at the start of UNDERGROUND_DECORATION, all the rock is there, the strata of other mods
// (LOCAL_MODIFICATIONS) and vanilla's pockets of granite, andesite and tuff (UNDERGROUND_ORES). Before those,
// a pocket went around the ores already placed and left stone ore in the middle of andesite. A registered
// feature would need a registry, so the mod on the client too.
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorMixin {
    // Chunks are decorated on several threads, each one chunk at a time.
    @Unique
    private static final ThreadLocal<int[]> oreveintweaker$step = ThreadLocal.withInitial(() -> new int[1]);

    @Inject(method = "applyBiomeDecoration", at = @At("HEAD"))
    private void oreveintweaker$start(WorldGenLevel level, ChunkAccess chunk, StructureManager structures, CallbackInfo ci) {
        oreveintweaker$step.get()[0] = 0;
    }

    @Inject(method = "applyBiomeDecoration", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/StructureManager;shouldGenerateStructures()Z"))
    private void oreveintweaker$veinsInRock(WorldGenLevel level, ChunkAccess chunk, StructureManager structures, CallbackInfo ci) {
        if (oreveintweaker$step.get()[0]++ == GenerationStep.Decoration.UNDERGROUND_DECORATION.ordinal()) {
            VeinRules.placeInRock(level, chunk, (ChunkGenerator) (Object) this, structures);
        }
    }
}
