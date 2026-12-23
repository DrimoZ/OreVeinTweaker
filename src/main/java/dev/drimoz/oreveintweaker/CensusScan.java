package dev.drimoz.oreveintweaker;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.neoforge.common.Tags;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * The ores, raw and storage blocks of the loaded chunks around a point. It counts what is in the world, whatever
 * placed it, and never loads a chunk. Sections are counted through their palette, so the cost is per kind of
 * block and not per block.
 *
 * <p>Blocks go by a short name: "coal_ore" for minecraft's, "create:zinc_ore" for the others.
 */
final class CensusScan {
    record BlockCount(String name, long count) {}

    record ChunkCounts(int x, int z, Map<String, Long> counts) {}

    private static final String NOT_COUNTED = "";
    private static final String DEEPSLATE_PREFIX = "deepslate_";

    final ServerLevel level;
    final ChunkPos center;
    final int radius;
    final long millis;
    final Map<String, Long> totals = new HashMap<>();
    /** The names that are ores. The others are raw blocks, storage blocks and the config's own. */
    final Set<String> ores = new HashSet<>();
    /** The ores first, each part from the most to the least common. */
    final List<BlockCount> rankedOres;
    final List<BlockCount> rankedOthers;
    final long oreTotal;
    /** Per ore, the name its tags give it: "coal" for #forge:ores/coal. */
    final Map<String, String> families = new HashMap<>();
    /** The blocks of the config's `census.blocks` that this game does not have. */
    final List<String> unknownIds = new ArrayList<>();
    /** Only in a detailed scan. */
    final Map<String, long[]> countsByY = new TreeMap<>();
    /** Only in a detailed scan. */
    final List<ChunkCounts> chunks = new ArrayList<>();

    private final Map<Integer, Map<String, Long>> countsBySection = new HashMap<>();
    private final Map<BlockState, String> names = new HashMap<>();
    private final Set<Block> configuredBlocks = new HashSet<>();
    private int loadedChunks;

    /** @param detailed also count per Y and per chunk, for the export: it reads block by block, which is slower */
    CensusScan(ServerLevel level, ChunkPos center, int radius, boolean detailed) {
        long start = System.nanoTime();
        this.level = level;
        this.center = center;
        this.radius = radius;
        for (String text : VeinConfig.CENSUS_BLOCKS.get()) {
            ResourceLocation id = ResourceLocation.tryParse(text);
            if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) configuredBlocks.add(BuiltInRegistries.BLOCK.get(id));
            else unknownIds.add(text);
        }

        for (int x = center.x - radius; x <= center.x + radius; x++) {
            for (int z = center.z - radius; z <= center.z + radius; z++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
                if (chunk != null) count(chunk, detailed);
            }
        }

        countsBySection.values().forEach(counts -> counts.forEach((name, n) -> totals.merge(name, n, Long::sum)));
        List<BlockCount> ranked = totals.entrySet().stream()
                .map(entry -> new BlockCount(entry.getKey(), entry.getValue()))
                .sorted((a, b) -> Long.compare(b.count(), a.count())).toList();
        rankedOres = ranked.stream().filter(block -> ores.contains(block.name())).toList();
        rankedOthers = ranked.stream().filter(block -> !ores.contains(block.name())).toList();
        oreTotal = rankedOres.stream().mapToLong(BlockCount::count).sum();
        millis = (System.nanoTime() - start) / 1_000_000;
    }

    private void count(LevelChunk chunk, boolean detailed) {
        loadedChunks++;
        Map<String, Long> chunkCounts = new TreeMap<>();
        LevelChunkSection[] sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            if (sections[i].hasOnlyAir()) continue;
            int sectionY = chunk.getSectionYFromSectionIndex(i);
            Map<String, Long> counts = new HashMap<>();
            sections[i].getStates().count((state, n) -> {
                String name = names.computeIfAbsent(state, this::nameOf);
                if (!name.equals(NOT_COUNTED)) counts.merge(name, (long) n, Long::sum);
            });
            if (counts.isEmpty()) continue;
            Map<String, Long> sectionCounts = countsBySection.computeIfAbsent(sectionY, y -> new HashMap<>());
            counts.forEach((name, n) -> sectionCounts.merge(name, n, Long::sum));
            if (detailed) {
                counts.forEach((name, n) -> chunkCounts.merge(name, n, Long::sum));
                countPerY(sections[i], sectionY * 16 - level.getMinBuildHeight());
            }
        }
        if (detailed) chunks.add(new ChunkCounts(chunk.getPos().x, chunk.getPos().z, chunkCounts));
    }

    private void countPerY(LevelChunkSection section, int firstIndex) {
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    String name = names.getOrDefault(section.getBlockState(x, y, z), NOT_COUNTED);
                    if (name.equals(NOT_COUNTED)) continue;
                    countsByY.computeIfAbsent(name, n -> new long[level.getHeight()])[firstIndex + y]++;
                }
            }
        }
    }

    /** The name a block is counted under. Also notes which names are ores, and their families. */
    private String nameOf(BlockState state) {
        boolean isOre = state.is(Tags.Blocks.ORES);
        if (!isOre && !state.is(Tags.Blocks.STORAGE_BLOCKS) && !configuredBlocks.contains(state.getBlock())) return NOT_COUNTED;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        String path = id.getPath();
        // The same ore at another depth.
        if (isOre && path.startsWith(DEEPSLATE_PREFIX)) path = path.substring(DEEPSLATE_PREFIX.length());
        String name = id.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE) ? path : id.getNamespace() + ":" + path;
        if (isOre) {
            ores.add(name);
            String family = OreMatch.family(state.getTags().map(tag -> tag.location().toString()).toList());
            if (family != null) families.putIfAbsent(name, family);
        }
        return name;
    }

    static String modOf(String name) {
        int colon = name.indexOf(':');
        return colon < 0 ? ResourceLocation.DEFAULT_NAMESPACE : name.substring(0, colon);
    }

    int loadedChunks() {
        return loadedChunks;
    }

    /** The side of the area, in chunks. */
    int side() {
        return radius * 2 + 1;
    }

    String dimension() {
        return level.dimension().location().toString();
    }

    List<BlockCount> ranked() {
        return Stream.concat(rankedOres.stream(), rankedOthers.stream()).toList();
    }

    Map<String, Long> countsInSection(int sectionY) {
        return countsBySection.getOrDefault(sectionY, Map.of());
    }
}
