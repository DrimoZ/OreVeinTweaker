package dev.drimoz.oreveintweaker.mixin;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The level a chunk was made for: the ServerLevel while it generates, so its dimension is known. */
@Mixin(ChunkAccess.class)
public interface ChunkAccessAccessor {
    @Accessor("levelHeightAccessor")
    LevelHeightAccessor oreveintweaker$level();
}
