package dev.drimoz.oreveintweaker;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.toml.TomlFormat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Checks that need a running game, for {@link DevTools}: the log says what is wrong, as an error. */
final class DevChecks {
    private static final int ROUTER_POINTS = 200_000;
    private static final int FINGERPRINT_POINTS = 1_000_000;
    private static final int FINGERPRINT_CHUNKS = 150;
    /** Points are taken this far from the origin along X and Z. */
    private static final int RANGE = 20_000;

    private DevChecks() {}

    /** A block coordinate to look at, X or Z. */
    static int randomCoordinate(RandomSource random) {
        return random.nextInt(2 * RANGE) - RANGE;
    }

    static int randomHeight(RandomSource random, NewVein vein) {
        return vein.minY + random.nextInt(vein.maxY - vein.minY + 1);
    }

    /**
     * {@link VeinNoises} against vanilla's router, where the router has them. They must agree to the last bit, or the
     * new veins of existing worlds would move.
     */
    static void compareWithRouter(RandomState state) {
        VeinNoises noises = VeinNoises.of(state);
        var router = state.router();
        RandomSource random = RandomSource.create(42);
        double toggle = 0, ridged = 0, gap = 0;
        for (int i = 0; i < ROUTER_POINTS; i++) {
            int x = randomCoordinate(random), z = randomCoordinate(random), y = -60 + random.nextInt(111);
            var point = new DensityFunction.SinglePointContext(x, y, z);
            toggle = Math.max(toggle, Math.abs(router.veinToggle().compute(point) - noises.toggleAt(x, y, z)));
            ridged = Math.max(ridged, Math.abs(router.veinRidged().compute(point) - noises.ridgedAt(x, y, z)));
            gap = Math.max(gap, Math.abs(router.veinGap().compute(point) - noises.gapAt(x, y, z)));
        }
        if (toggle == 0 && ridged == 0 && gap == 0) {
            OreVeinTweaker.LOG.info("new vein noises vs vanilla's router over {} points: identical", ROUTER_POINTS);
        } else {
            OreVeinTweaker.LOG.error("new vein noises vs vanilla's router over {} points: DIFFERENT"
                    + " (largest difference: toggle {}, ridged {}, gap {})", ROUTER_POINTS, toggle, ridged, gap);
        }
    }

    // ---- Examples ----

    /**
     * Reads the example files with the game's own parser, as they are and with every option turned on. With
     * OVT_WIKI=(folder of the wiki), also every example of the wiki whose first line names its file.
     */
    static void readExamples() {
        List<String> problems = new ArrayList<>();
        int read = 0;
        for (String resource : List.of(VeinFiles.VEIN_EXAMPLE, VeinFiles.SHAPE_EXAMPLE)) {
            String text;
            try {
                text = new String(VeinFiles.readExample(resource), StandardCharsets.UTF_8);
            } catch (IOException e) {
                problems.add(e.getMessage());
                continue;
            }
            String everyOptionOn = text.replaceAll("(?m)^# ([a-z_]+ = )", "$1");
            for (String toml : List.of(text, everyOptionOn)) {
                read++;
                String problem = problemIn("example", toml, resource.equals(VeinFiles.SHAPE_EXAMPLE), VeinShape.builtInByName());
                if (problem != null) problems.add(resource + ": " + problem);
            }
        }
        String wiki = System.getenv("OVT_WIKI");
        if (wiki != null) read += readWiki(Path.of(wiki), problems);

        if (problems.isEmpty()) OreVeinTweaker.LOG.info("{} example files read, all right", read);
        else OreVeinTweaker.LOG.error("examples that do not work: {}", String.join(" | ", problems));
    }

    /** @return the number of examples found */
    private static int readWiki(Path folder, List<String> problems) {
        Pattern example = Pattern.compile("```toml\\r?\\n(# config/oreveintweaker/(veins|shapes)/([a-z0-9_]+)\\.toml.*?)```", Pattern.DOTALL);
        int read = 0;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path page : files.filter(file -> file.toString().endsWith(".md")).sorted().toList()) {
                String text = Files.readString(page);
                Map<String, VeinShape> shapes = VeinShape.builtInByName();
                // The shapes first, as a vein may be written above its shape on the page.
                for (String kind : List.of("shapes", "veins")) {
                    Matcher matcher = example.matcher(text);
                    while (matcher.find()) {
                        if (!matcher.group(2).equals(kind)) continue;
                        read++;
                        String name = matcher.group(3);
                        String problem = problemIn(name, matcher.group(1), kind.equals("shapes"), shapes);
                        if (problem != null) problems.add(page.getFileName() + ", " + name + ".toml: " + problem);
                    }
                }
            }
        } catch (IOException e) {
            problems.add("cannot read " + folder + ": " + e);
        }
        return read;
    }

    /** Null when all is well. Adds a shape to {@code shapes}. */
    @Nullable
    private static String problemIn(String name, String toml, boolean isShape, Map<String, VeinShape> shapes) {
        try {
            Config config = TomlFormat.instance().createParser().parse(toml);
            List<String> notes = isShape ? VeinFileParser.parseShape(name, config, shapes)
                    : VeinFileParser.parseVein(name, config, shapes).notes();
            return notes.isEmpty() ? null : String.join("; ", notes);
        } catch (RuntimeException e) {
            return e.getMessage();
        }
    }

    // ---- Fingerprints ----

    /**
     * OVT_HASH: a hash of the blocks each vein places at a million fixed points. Run on the same seed before and after
     * a change of the algorithm, an equal line is a vein that did not change. Also checks the cubes that are skipped.
     */
    static void logFingerprints(VeinNoises noises, PositionalRandomFactory worldRandom) {
        VeinPlacer placer = new VeinPlacer(null, noises, worldRandom);
        for (NewVein vein : VeinRules.newVeins()) {
            RandomSource random = RandomSource.create(99);
            long hash = 0, placed = 0, ore = 0;
            for (int i = 0; i < FINGERPRINT_POINTS; i++) {
                int x = randomCoordinate(random), y = randomHeight(random, vein), z = randomCoordinate(random);
                BlockState block = blockAt(placer, vein, x, y, z);
                hash = hash * 31 + (block == null ? 0 : BuiltInRegistries.BLOCK.getKey(block.getBlock()).hashCode());
                if (block == null) continue;
                placed++;
                if (!isFiller(vein, block)) ore++;
            }
            OreVeinTweaker.LOG.info("OVT_HASH {} {} placed={} ore={}", vein.name, Long.toHexString(hash), placed, ore);
            checkSkippedCubes(vein, noises, random);
        }
    }

    /** The block a vein places, without biomes or a surface. A vein that depends on the rock is tried in stone. */
    @Nullable
    static BlockState blockAt(VeinPlacer placer, NewVein vein, int x, int y, int z) {
        return placer.blockOf(vein, x, y, z, vein.rockRules == null ? null : Blocks.STONE.defaultBlockState(), null);
    }

    static boolean isFiller(NewVein vein, BlockState placed) {
        Palette filler = vein.vein.filler();
        if (filler == null) return placed == Vein.KEEP_ROCK || placed.is(Blocks.STONE);
        return filler.blocks().contains(placed.getBlock());
    }

    /** No block that {@link ChunkVein} skips may be one the vein would place. */
    private static void checkSkippedCubes(NewVein vein, VeinNoises noises, RandomSource random) {
        long total = 0, skipped = 0, lost = 0;
        for (int i = 0; i < FINGERPRINT_CHUNKS; i++) {
            ChunkPos chunk = new ChunkPos(random.nextInt(4000) - 2000, random.nextInt(4000) - 2000);
            ChunkVein chunkVein = new ChunkVein(vein, chunk);
            for (int y = vein.maxY; y >= vein.minY; y--) {
                for (int z = chunk.getMinBlockZ(); z <= chunk.getMaxBlockZ(); z++) {
                    for (int x = chunk.getMinBlockX(); x <= chunk.getMaxBlockX(); x++) {
                        total++;
                        if (!chunkVein.isEmptyAt(noises, x, y, z)) continue;
                        skipped++;
                        if (isInVein(vein, noises, x, y, z)) lost++;
                    }
                }
            }
        }
        if (lost > 0) OreVeinTweaker.LOG.error("OVT_SKIP {} LOST {} blocks", vein.name, lost);
        else OreVeinTweaker.LOG.info("OVT_SKIP {} {}% of the blocks skipped, no block lost", vein.name, 100 * skipped / total);
    }

    private static boolean isInVein(NewVein vein, VeinNoises noises, int x, int y, int z) {
        if (!vein.isInZone(noises, x, y, z)) return false;
        return vein.body.solid() || vein.ridged(noises, vein.noiseX(x), vein.noiseY(y), vein.noiseZ(z)) < vein.body.outer();
    }

    // ---- Dimensions ----

    private static final class BlockCount {
        private long total;
        private long atSurface;
        private int lowest = Integer.MAX_VALUE;
        private int highest = Integer.MIN_VALUE;
        private final Map<String, Long> byBiome = new TreeMap<>();

        private void add(ChunkAccess chunk, int x, int y, int z) {
            total++;
            if (y >= chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z)) atSurface++;
            lowest = Math.min(lowest, y);
            highest = Math.max(highest, y);
            String biome = chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z))
                    .unwrapKey().map(key -> key.location().getPath()).orElse("?");
            byBiome.merge(biome, 1L, Long::sum);
        }

        @Override
        public String toString() {
            if (total == 0) return "0";
            return total + " (Y " + lowest + ".." + highest + ", " + atSurface + " at the surface) " + byBiome;
        }
    }

    /**
     * OVT_DIMTEST=block,block,...: generates new chunks in every dimension and counts these blocks, to see that a vein
     * generates where it should and only there. OVT_DIMTEST_SIZE is the side of the area in chunks, 8 by default.
     */
    static void countInEveryDimension(MinecraftServer server, String blockIds) {
        String size = System.getenv("OVT_DIMTEST_SIZE");
        int side = size == null ? 8 : Integer.parseInt(size);
        for (ServerLevel level : server.getAllLevels()) {
            Map<Block, BlockCount> counts = new LinkedHashMap<>();
            Arrays.stream(blockIds.split(",")).map(id -> BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id.trim())))
                    .forEach(block -> counts.put(block, new BlockCount()));
            // Far from the spawn's chunks, but the End has nothing there: its main island.
            int first = level.dimension() == Level.END ? -2 : 3000;
            for (int x = first; x < first + side; x++) {
                for (int z = first; z < first + side; z++) count(level.getChunk(x, z), counts);
            }
            StringBuilder text = new StringBuilder("dimtest " + level.dimension().location() + ":");
            counts.forEach((block, count) ->
                    text.append("\n  ").append(BuiltInRegistries.BLOCK.getKey(block).getPath()).append('=').append(count));
            OreVeinTweaker.LOG.info(text.toString());
        }
    }

    private static void count(ChunkAccess chunk, Map<Block, BlockCount> counts) {
        for (BlockPos pos : BlockPos.betweenClosed(
                chunk.getPos().getBlockAt(0, chunk.getMinBuildHeight(), 0),
                chunk.getPos().getBlockAt(15, chunk.getMaxBuildHeight() - 1, 15))) {
            BlockCount count = counts.get(chunk.getBlockState(pos).getBlock());
            if (count != null) count.add(chunk, pos.getX(), pos.getY(), pos.getZ());
        }
    }
}
