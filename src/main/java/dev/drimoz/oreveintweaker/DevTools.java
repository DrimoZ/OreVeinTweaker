package dev.drimoz.oreveintweaker;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.Tags;
import com.mojang.logging.LogUtils;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.fml.loading.FMLLoader;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Dev-only tools, never active in a release jar:
 * /veins [reset]   - what the vanilla vein generator wanted to place vs what this mod placed instead.
 */
public final class DevTools {
    public static final boolean ENABLED = !FMLLoader.getCurrent().isProduction();

    // Vanilla vein block -> stats. Written from worldgen threads.
    private static final Map<Block, Stat> STATS = new ConcurrentHashMap<>();
    // What actually went into the world, so ore_amount and friends can be checked against the counts.
    private static final Map<String, LongAdder> PLACED = new ConcurrentHashMap<>();

    private static final class Stat {
        final LongAdder count = new LongAdder();
        volatile String placed = "";
        volatile BlockPos lastPos = BlockPos.ZERO;
    }

    private DevTools() {}

    public static void record(BlockState vanilla, @Nullable BlockState placed, int x, int y, int z) {
        Stat stat = STATS.computeIfAbsent(vanilla.getBlock(), b -> new Stat());
        stat.count.increment();
        stat.placed = placed == null ? "REMOVED" : BuiltInRegistries.BLOCK.getKey(placed.getBlock()).toString();
        stat.lastPos = new BlockPos(x, y, z);
        PLACED.computeIfAbsent(stat.placed, k -> new LongAdder()).increment();
    }

    /** Extra veins have no vanilla block to compare with: they only count towards the totals. */
    public static void recordExtra(BlockState placed) {
        PLACED.computeIfAbsent("extra " + BuiltInRegistries.BLOCK.getKey(placed.getBlock()), k -> new LongAdder())
                .increment();
    }

    /**
     * Logs how often |vein_toggle| reaches each threshold over the vein heights. Vanilla's veins sit
     * above 0.4, so this table is what turns "size = 2" into "about twice the vein volume".
     */
    static void measureToggle(ServerStartedEvent event) {
        ServerLevel level = event.getServer().overworld();
        var state = level.getChunkSource().randomState();
        var router = state.router();
        DensityFunction toggle = router.veinToggle();
        VeinRules.VeinNoises noises = VeinRules.VeinNoises.of(state);
        // The new veins read the noises directly instead of through the router: where the router defines
        // them (Y -60..50), the two must agree to the last bit, or existing veins would move. 0 = identical.
        double toggleDiff = 0, ridgedDiff = 0, gapDiff = 0;
        RandomSource random = RandomSource.create(42);
        // Fine steps from 0 (sizes above 3 live below threshold 0.10), 0.05 steps above.
        double[] thresholds = new double[22];
        long[] above = new long[thresholds.length];
        for (int k = 0; k < thresholds.length; k++) thresholds[k] = k < 6 ? k * 0.025 : 0.15 + (k - 6) * 0.05;
        int samples = 200_000;
        // Vein volume per type, vanilla vs after this mod's resize: the ratio should read as `size`.
        long copperVanilla = 0, copperResized = 0, ironVanilla = 0, ironResized = 0;
        // Extra veins are sized on copper's half of the toggle: vs vanilla copper, they should read as `size`.
        var extras = VeinRules.extraNames();
        long[] extraHits = new long[extras.size()];
        // How much of a vein zone the ribbons take (ridged < 0): what VeinRules.MASS_FILL is made of.
        long zone = 0, zoneRibbon = 0;
        for (int i = 0; i < samples; i++) {
            int x = random.nextInt(40_000) - 20_000;
            int z = random.nextInt(40_000) - 20_000;
            int y = -60 + random.nextInt(111);
            for (int e = 0; e < extraHits.length; e++) if (VeinRules.extraToggleHit(e, noises, x, y, z)) extraHits[e]++;
            var at = new DensityFunction.SinglePointContext(x, y, z);
            double raw = toggle.compute(at);
            toggleDiff = Math.max(toggleDiff, Math.abs(raw - noises.toggle(x, y, z)));
            ridgedDiff = Math.max(ridgedDiff, Math.abs(router.veinRidged().compute(at) - noises.ridged(x, y, z)));
            gapDiff = Math.max(gapDiff, Math.abs(router.veinGap().compute(at) - noises.gap(x, y, z)));
            double t = Math.abs(raw);
            if (t >= 0.4) {
                zone++;
                if (noises.ridged(x, y, z) < 0) zoneRibbon++;
            }
            for (int k = 0; k < thresholds.length; k++) if (t >= thresholds[k]) above[k]++;
            boolean resized = Math.abs(VeinRules.resizeToggle(raw)) >= 0.4;
            if (raw > 0) {
                if (t >= 0.4) copperVanilla++;
                if (resized) copperResized++;
            } else {
                if (t >= 0.4) ironVanilla++;
                if (resized) ironResized++;
            }
        }
        LogUtils.getLogger().info(String.format(java.util.Locale.ROOT,
                "[%s] vein volume vs vanilla with the current config: copper x%.2f, iron x%.2f",
                OreVeinTweaker.MOD_ID, copperResized / (double) copperVanilla, ironResized / (double) ironVanilla));
        boolean same = toggleDiff == 0 && ridgedDiff == 0 && gapDiff == 0;
        String check = String.format(java.util.Locale.ROOT, "[%s] new vein noises vs vanilla's router over %d points:"
                + " %s (largest difference: toggle %s, ridged %s, gap %s)", OreVeinTweaker.MOD_ID, samples,
                same ? "identical" : "DIFFERENT", toggleDiff, ridgedDiff, gapDiff);
        if (same) LogUtils.getLogger().info(check); else LogUtils.getLogger().error(check);
        // The ridged noise is independent of the toggle: over the whole underground the share is the same,
        // and a million points pin it down far better than the zone's few tens of thousands.
        long ribbon = 0;
        int ribbonSamples = 1_000_000;
        for (int i = 0; i < ribbonSamples; i++) {
            if (noises.ridged(random.nextInt(40_000) - 20_000, -60 + random.nextInt(111), random.nextInt(40_000) - 20_000) < 0) ribbon++;
        }
        LogUtils.getLogger().info(String.format(java.util.Locale.ROOT,
                "[%s] ribbons (ridged < 0) fill %.5f of a vein zone (%d zone points), %.5f of the underground (%d points); MASS_FILL uses 0.7 x %.5f",
                OreVeinTweaker.MOD_ID, zoneRibbon / (double) zone, zone, ribbon / (double) ribbonSamples, ribbonSamples,
                VeinRules.MASS_FILL / 0.7));
        for (int e = 0; e < extraHits.length; e++) {
            // In blocks: a ribbon vein fills MASS_FILL of its zone, a mass all of it.
            double blocks = extraHits[e] / (double) copperVanilla / (VeinRules.extraFills(e) ? VeinRules.MASS_FILL : 1);
            LogUtils.getLogger().info(String.format(java.util.Locale.ROOT, "[%s] %s volume vs vanilla copper: x%.2f",
                    OreVeinTweaker.MOD_ID, extras.get(e), blocks));
        }
        // The blocks themselves, by the real algorithm at random points of each vein's height range: the
        // check that a shape or a mass places what its size says. A few large features fill a test area
        // unevenly, so counting blocks in generated chunks could not tell.
        if (System.getenv("OVT_SHAPETEST") != null) {
            var base = state.oreRandom();
            for (int e = 0; e < extras.size(); e++) {
                int[] h = VeinRules.extraHeights(e);
                long hits = 0;
                int n = 3_000_000;
                for (int i = 0; i < n; i++) {
                    if (VeinRules.extraPlaces(e, noises, base, random.nextInt(40_000) - 20_000,
                            h[0] + random.nextInt(h[1] - h[0] + 1), random.nextInt(40_000) - 20_000)) hits++;
                }
                LogUtils.getLogger().info(String.format(java.util.Locale.ROOT, "[%s] %s places %.5f of its height range (%d points)",
                        OreVeinTweaker.MOD_ID, extras.get(e), hits / (double) n, n));
            }
        }
        StringBuilder table = new StringBuilder("[" + OreVeinTweaker.MOD_ID + "] |vein_toggle| >= a, over "
                + samples + " samples, Y -60..50:");
        for (int k = 0; k < thresholds.length; k++) {
            table.append(String.format(java.util.Locale.ROOT, "%n  a=%.3f  %.5f", thresholds[k],
                    above[k] / (double) samples));
        }
        LogUtils.getLogger().info(table.toString());
    }

    /**
     * With OVT_DIMTEST=block,block,... in the environment: generates 8 x 8 fresh chunks in every dimension
     * and logs how many of each block they hold, and between which heights. The check that a vein file
     * generates in the dimensions it names, and only there, without a player.
     */
    static void dimensionCheck(ServerStartedEvent event) {
        String spec = System.getenv("OVT_DIMTEST");
        if (spec == null || spec.isBlank()) return;
        java.util.List<Block> blocks = java.util.Arrays.stream(spec.split(","))
                .map(s -> BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.tryParse(s.trim()))).toList();
        for (ServerLevel level : event.getServer().getAllLevels()) {
            // The End's land is the main island; elsewhere, far from spawn so the chunks are new.
            int c0 = level.dimension() == net.minecraft.world.level.Level.END ? -2 : 3000;
            long[] count = new long[blocks.size()], top = new long[blocks.size()];
            int[] lo = new int[blocks.size()], hi = new int[blocks.size()];
            java.util.Arrays.fill(lo, Integer.MAX_VALUE);
            java.util.Arrays.fill(hi, Integer.MIN_VALUE);
            // Per block, the biomes it was found in, read the way VeinRules reads them: the biome filters' check.
            java.util.List<java.util.Map<String, Long>> biomes = new java.util.ArrayList<>();
            blocks.forEach(b -> biomes.add(new java.util.TreeMap<>()));
            int side = System.getenv("OVT_DIMTEST_SIZE") == null ? 8 : Integer.parseInt(System.getenv("OVT_DIMTEST_SIZE"));
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int cx = c0; cx < c0 + side; cx++) {
                for (int cz = c0; cz < c0 + side; cz++) {
                    var chunk = level.getChunk(cx, cz);
                    for (int y = level.getMinY(); y <= level.getMaxY(); y++) {
                        for (int x = 0; x < 16; x++) {
                            for (int z = 0; z < 16; z++) {
                                int bx = (cx << 4) + x, bz = (cz << 4) + z;
                                Block b = chunk.getBlockState(pos.set(bx, y, bz)).getBlock();
                                int i = blocks.indexOf(b);
                                if (i < 0) continue;
                                count[i]++;
                                // The top solid block of its column, sea floor included: a vein the ground does not cover.
                                if (y >= chunk.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, bx, bz)) top[i]++;
                                lo[i] = Math.min(lo[i], y);
                                hi[i] = Math.max(hi[i], y);
                                String biome = chunk.getNoiseBiome(QuartPos.fromBlock(bx), QuartPos.fromBlock(y), QuartPos.fromBlock(bz))
                                        .unwrapKey().map(k -> k.identifier().getPath()).orElse("?");
                                biomes.get(i).merge(biome, 1L, Long::sum);
                            }
                        }
                    }
                }
            }
            StringBuilder line = new StringBuilder("[" + OreVeinTweaker.MOD_ID + "] dimtest " + level.dimension().identifier() + ":");
            for (int i = 0; i < blocks.size(); i++) {
                line.append("\n  ").append(BuiltInRegistries.BLOCK.getKey(blocks.get(i)).getPath()).append('=').append(count[i]);
                if (count[i] > 0) line.append(" (Y ").append(lo[i]).append("..").append(hi[i]).append(", ").append(top[i]).append(" at the surface) ").append(biomes.get(i));
            }
            LogUtils.getLogger().info(line.toString());
        }
    }

    static void register(RegisterCommandsEvent event) {
        // Generates a size x size square of chunks and times it: what extra veins cost is measured in
        // chunk generation time, so the same area is run with different configs on identical fresh worlds.
        event.getDispatcher().register(Commands.literal("benchgen")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("size", IntegerArgumentType.integer(1, 64))
                        .executes(ctx -> benchgen(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "size"), 1000, 1000))
                        .then(Commands.argument("cx", IntegerArgumentType.integer())
                                .then(Commands.argument("cz", IntegerArgumentType.integer())
                                        .executes(ctx -> benchgen(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "size"),
                                                IntegerArgumentType.getInteger(ctx, "cx"), IntegerArgumentType.getInteger(ctx, "cz")))))));

        event.getDispatcher().register(Commands.literal("veins")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(ctx -> veins(ctx.getSource()))
                .then(Commands.literal("reset").executes(ctx -> {
                    STATS.clear();
                    PLACED.clear();
                    ctx.getSource().sendSuccess(() -> Component.literal("Vein stats reset"), false);
                    return 1;
                })));
    }

    private static int benchgen(CommandSourceStack src, int size, int cx, int cz) {
        ServerLevel level = src.getLevel();
        int generated = 0;
        long start = System.nanoTime();
        for (int x = cx; x < cx + size; x++) {
            for (int z = cz; z < cz + size; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) generated++;
                level.getChunk(x, z, ChunkStatus.FULL, true);
            }
        }
        double ms = (System.nanoTime() - start) / 1e6;
        String msg = String.format(java.util.Locale.ROOT, "benchgen: %d chunks in %.0f ms = %.2f ms/chunk (%d were not loaded)",
                size * size, ms, ms / (size * size), generated);
        LogUtils.getLogger().info("[{}] {}", OreVeinTweaker.MOD_ID, msg);
        src.sendSuccess(() -> Component.literal(msg), false);
        return size * size;
    }

    private static int veins(CommandSourceStack src) {
        if (PLACED.isEmpty()) {
            src.sendSuccess(() -> Component.literal("No vein block generated since launch/reset. Explore new chunks."), false);
            return 0;
        }
        STATS.forEach((block, stat) -> {
            BlockPos p = stat.lastPos;
            String tp = "/tp @s " + p.getX() + " " + (p.getY() + 1) + " " + p.getZ();
            Component line = Component.literal(BuiltInRegistries.BLOCK.getKey(block) + " x" + stat.count.sum()
                            + " -> " + stat.placed + "  last at ")
                    .append(Component.literal("[" + p.toShortString() + "]")
                            .withStyle(Style.EMPTY.withUnderlined(true)
                                    .withClickEvent(new ClickEvent.SuggestCommand(tp))));
            src.sendSuccess(() -> line, false);
        });
        StringBuilder placed = new StringBuilder("Placed:");
        PLACED.forEach((id, n) -> placed.append(' ').append(id).append(" x").append(n.sum()));
        src.sendSuccess(() -> Component.literal(placed.toString()), false);
        return STATS.size();
    }

}
