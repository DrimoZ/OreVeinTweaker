package dev.drimoz.oreveintweaker;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** Places the new veins in one chunk. Used by the one thread that builds it. */
public final class VeinPlacer {
    /** Vanilla lays bedrock in the first and last 5 layers, but only where the base block is still there. */
    private static final int BEDROCK_LAYERS = 5;
    /** NoiseChunk's surface estimate is low, as hills rise above it: the surface check starts this far below. */
    private static final int SURFACE_MARGIN = 8;

    /** Null in the dev checks, which look at the noises alone, without biomes or a surface. */
    @Nullable
    private final ChunkAccess chunk;
    private final VeinNoises noises;
    /** The random vanilla's veins use. Every new vein derives its own stream from it. */
    private final PositionalRandomFactory worldRandom;

    VeinPlacer(@Nullable ChunkAccess chunk, VeinNoises noises, PositionalRandomFactory worldRandom) {
        this.chunk = chunk;
        this.noises = noises;
        this.worldRandom = worldRandom;
    }

    private static VeinPlacer forChunk(ChunkAccess chunk, RandomState state) {
        return new VeinPlacer(chunk, VeinNoises.of(state), state.oreRandom());
    }

    /**
     * The veins of the noise stage, or null when the chunk's dimension has none.
     *
     * @param hasVanillaVeins whether vanilla generates its large veins in this dimension
     * @param heights         where the dimension's terrain starts and ends
     */
    @Nullable
    public static NoiseChunk.BlockStateFiller inNoiseStage(ChunkAccess chunk, @Nullable Identifier dimension,
                                                           boolean hasVanillaVeins, NoiseSettings heights, RandomState state) {
        List<ChunkVein> veins = veinsFor(chunk.getPos(), VeinRules.noiseStageVeins(), dimension, hasVanillaVeins);
        if (veins.isEmpty()) return null;

        VeinPlacer placer = forChunk(chunk, state);
        int minY = heights.minY() + BEDROCK_LAYERS;
        int maxY = heights.minY() + heights.height() - BEDROCK_LAYERS;
        // The Nether and the End give a constant here, not a surface. As such, it cut every vein block under air.
        DensityFunction surface = state.router().preliminarySurfaceLevel();
        boolean hasSurface = surface.minValue() < surface.maxValue();
        return context -> {
            int y = context.blockY();
            if (y < minY || y >= maxY) return null;
            NoiseChunk noiseChunk = hasSurface && context instanceof NoiseChunk n ? n : null;
            BlockState placed = placer.blockAt(veins, context.blockX(), y, context.blockZ(), null, noiseChunk);
            if (placed == null || placed == Vein.KEEP_ROCK) return null;
            if (DevTools.ENABLED) DevTools.recordNewVein(placed);
            return placed;
        };
    }

    /**
     * Places the veins that depend on the rock. Structures are already built: they are left alone, as the stone of
     * a stronghold is a wall and not rock.
     */
    public static void placeInRock(WorldGenLevel level, ChunkAccess chunk, ChunkGenerator generator, StructureManager structures) {
        List<NewVein> rockVeins = VeinRules.rockVeins();
        if (rockVeins.isEmpty()) return;
        boolean hasVanillaVeins = generator instanceof NoiseBasedChunkGenerator noiseGenerator
                && noiseGenerator.generatorSettings().value().oreVeinsEnabled();
        List<ChunkVein> veins = veinsFor(chunk.getPos(), rockVeins, level.getLevel().dimension().identifier(), hasVanillaVeins);
        if (veins.isEmpty()) return;

        VeinPlacer placer = forChunk(chunk, level.getLevel().getChunkSource().randomState());
        List<BoundingBox> pieces = structurePieces(chunk.getPos(), structures);
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            if (section.hasOnlyAir()) continue;
            int sectionMinY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            List<ChunkVein> sectionVeins = veins.stream()
                    .filter(v -> v.vein.minY < sectionMinY + 16 && v.vein.maxY >= sectionMinY)
                    .filter(v -> section.maybeHas(v.vein.rockRules::accepts))
                    .toList();
            if (!sectionVeins.isEmpty()) placer.fillSection(section, chunk.getPos(), sectionMinY, sectionVeins, pieces);
        }
    }

    private static List<ChunkVein> veinsFor(ChunkPos pos, List<NewVein> veins, @Nullable Identifier dimension,
                                            boolean hasVanillaVeins) {
        List<ChunkVein> here = new ArrayList<>();
        for (NewVein vein : veins) {
            if (vein.generatesIn(dimension, hasVanillaVeins)) here.add(new ChunkVein(vein, pos));
        }
        return here;
    }

    private static List<BoundingBox> structurePieces(ChunkPos pos, StructureManager structures) {
        return structures.startsForStructure(pos, structure -> true).stream()
                .flatMap(start -> start.getPieces().stream())
                .map(StructurePiece::getBoundingBox)
                .filter(box -> box.intersects(pos.getMinBlockX(), pos.getMinBlockZ(), pos.getMaxBlockX(), pos.getMaxBlockZ()))
                .toList();
    }

    private void fillSection(LevelChunkSection section, ChunkPos chunkPos, int minY, List<ChunkVein> veins, List<BoundingBox> structurePieces) {
        for (int dy = 0; dy < 16; dy++) {
            for (int dz = 0; dz < 16; dz++) {
                for (int dx = 0; dx < 16; dx++) {
                    BlockState rock = section.getBlockState(dx, dy, dz);
                    if (rock.isAir()) continue;
                    BlockState placed = blockAt(veins, chunkPos.getBlockX(dx), minY + dy, chunkPos.getBlockZ(dz), rock, null);
                    if (placed == null || placed == rock) continue;
                    BlockPos pos = chunkPos.getBlockAt(dx, minY + dy, dz);
                    if (structurePieces.stream().anyMatch(box -> box.isInside(pos))) continue;
                    // Straight into the section: ore for rock changes no heightmap, and light is computed later.
                    section.setBlockState(dx, dy, dz, placed, false);
                    if (DevTools.ENABLED) DevTools.recordNewVein(placed);
                }
            }
        }
    }

    /**
     * @param rock       the block to replace, null in the noise stage
     * @param noiseChunk gives the surface, null when it is not known that way
     * @return the block to place, {@link Vein#KEEP_ROCK} when the vein leaves the rock, or null outside every vein
     */
    @Nullable
    private BlockState blockAt(List<ChunkVein> veins, int x, int y, int z, @Nullable BlockState rock, @Nullable NoiseChunk noiseChunk) {
        for (ChunkVein chunkVein : veins) {
            if (chunkVein.isEmptyAt(noises, x, y, z)) continue;
            BlockState placed = blockOf(chunkVein.vein, x, y, z, rock, noiseChunk);
            if (placed != null) return placed;
        }
        return null;
    }

    /**
     * Vanilla's vein algorithm for one vein. The order of the random draws must not change, or every existing vein
     * does. The tests that read a noise, the biome or the surface come as late as possible: few blocks reach them.
     */
    @Nullable
    BlockState blockOf(NewVein newVein, int x, int y, int z, @Nullable BlockState rock, @Nullable NoiseChunk noiseChunk) {
        if (!newVein.reaches(y)) return null;
        if (rock != null && !newVein.rockRules.accepts(rock)) return null;

        double nx = newVein.noiseX(x), ny = newVein.noiseY(y), nz = newVein.noiseZ(z);
        double toggle = newVein.zoneToggle(noises, nx, ny, nz, y);
        if (Double.isNaN(toggle)) return null;

        RandomSource random = newVein.randomAt(worldRandom, x, y, z);
        float kept = newVein.body.keep();
        if (kept < 1 && random.nextFloat() > kept) return null;

        double ridged = 0;
        if (!newVein.body.solid()) {
            ridged = newVein.ridged(noises, nx, ny, nz);
            if (!newVein.isInRibbon(ridged)) return null;
        }
        if (newVein.anchor != null && !newVein.anchor.contains(noises, chunk, x, y, z)) return null;
        if (chunk != null) {
            if (!newVein.vein.bounds().allowsBiome(chunk, x, y, z)) return null;
            if (noiseChunk != null && isAtSurface(noiseChunk, x, y, z)) return null;
            if (rock != null && y >= chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z)) return null;
        }

        Vein vein = newVein.vein;
        Vein.Role role = vein.adjust(vanillaRole(random, toggle, nx, ny, nz), newVein.isInCore(toggle, ridged, y), random);
        return rock == null ? vein.block(role, random, y) : newVein.rockRules.block(vein, role, random, rock);
    }

    private Vein.Role vanillaRole(RandomSource random, double toggle, double nx, double ny, double nz) {
        double richness = Mth.clampedMap(toggle, 0.4, 0.6, 0.1, 0.3);
        if (random.nextFloat() >= richness || noises.gapAt(nx, ny, nz) <= -0.3) return Vein.Role.FILLER;
        return random.nextFloat() < 0.02F ? Vein.Role.RAW : Vein.Role.ORE;
    }

    /**
     * Whether a block of the noise stage would show at the surface: grass and sand are laid later and only cover
     * stone, so a vein block at the top of its column stuck out of the desert. The noise stage fills columns from
     * the top down, so the block above is final. It is read first, being much cheaper than the surface level.
     */
    private boolean isAtSurface(NoiseChunk noiseChunk, int x, int y, int z) {
        BlockState above = chunk.getBlockState(new BlockPos(x, y + 1, z));
        if (!above.isAir() && above.getFluidState().isEmpty()) return false;
        return y >= noiseChunk.preliminarySurfaceLevel(x, z) - SURFACE_MARGIN;
    }
}
