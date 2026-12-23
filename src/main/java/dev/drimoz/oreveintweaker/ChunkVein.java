package dev.drimoz.oreveintweaker;

import net.minecraft.world.level.ChunkPos;

/**
 * A new vein in one chunk. Remembers which cubes of 4, then 2 blocks a side the vein cannot be in: nearly all of
 * a chunk is outside a vein's zones, and reading the noises for every block was most of a vein's cost.
 * Used by the one thread that builds the chunk.
 */
final class ChunkVein {
    private static final byte UNKNOWN = 0;
    private static final byte MAY_HOLD_VEIN = 1;
    private static final byte EMPTY = 2;

    final NewVein vein;
    private final int minX;
    private final int minZ;
    private final byte[] cubesOf4;
    private final byte[] cubesOf2;

    ChunkVein(NewVein vein, ChunkPos chunk) {
        this.vein = vein;
        minX = chunk.getMinBlockX();
        minZ = chunk.getMinBlockZ();
        int height = vein.maxY - vein.minY;
        cubesOf4 = new byte[4 * 4 * (height / 4 + 1)];
        cubesOf2 = new byte[8 * 8 * (height / 2 + 1)];
    }

    /** Whether the vein surely has no block there. False means it has to be looked at. */
    boolean isEmptyAt(VeinNoises noises, int x, int y, int z) {
        if (!vein.reaches(y)) return true;
        int dx = x - minX, dy = y - vein.minY, dz = z - minZ;
        // Another mod may ask for a block of a neighbouring chunk, which has no cube here.
        if (dx < 0 || dx > 15 || dz < 0 || dz > 15) return false;
        return isCubeEmpty(noises, cubesOf4, 2, dx, dy, dz) || isCubeEmpty(noises, cubesOf2, 1, dx, dy, dz);
    }

    /** @param sizeBits log2 of the cube's side */
    private boolean isCubeEmpty(VeinNoises noises, byte[] cubes, int sizeBits, int dx, int dy, int dz) {
        int cubeX = dx >> sizeBits, cubeY = dy >> sizeBits, cubeZ = dz >> sizeBits;
        int perChunkBits = 4 - sizeBits;
        int index = (cubeY << perChunkBits | cubeZ) << perChunkBits | cubeX;
        if (cubes[index] == UNKNOWN) {
            boolean empty = vein.isCubeEmpty(noises, minX + (cubeX << sizeBits), vein.minY + (cubeY << sizeBits),
                    minZ + (cubeZ << sizeBits), 1 << sizeBits);
            cubes[index] = empty ? EMPTY : MAY_HOLD_VEIN;
        }
        return cubes[index] == EMPTY;
    }
}
