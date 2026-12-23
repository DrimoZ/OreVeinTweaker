package dev.drimoz.oreveintweaker;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.jetbrains.annotations.Nullable;

/** Added to every NoiseChunk by NoiseChunkMixin: which chunk it fills, for the dimension and the biomes. */
public interface ChunkContext {
    /** Null for a structure's height query, which vanilla runs on a NoiseChunk without a chunk. */
    @Nullable
    ChunkAccess oreveintweaker$chunk();

    @Nullable
    ResourceLocation oreveintweaker$dimension();
}
