package dev.drimoz.oreveintweaker;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.server.ServerStartedEvent;
import net.minecraftforge.fml.loading.FMLLoader;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.LongAdder;

/**
 * Tools for the mod's developers, off in a released jar: /veins, /benchgen, and what the OVT_... environment
 * variables start at world load ({@link DevChecks}, {@link DevMeasures}). CLAUDE.md lists them.
 */
public final class DevTools {
    public static final boolean ENABLED = !FMLLoader.isProduction();
    private static final int BENCH_CHUNK = 1000;

    /** What became of one kind of vanilla vein block. Written by the worldgen threads. */
    private static final class VanillaBlockStats {
        private final LongAdder count = new LongAdder();
        private volatile String lastPlaced = "";
        private volatile BlockPos lastPos = BlockPos.ZERO;
    }

    private static final Map<Block, VanillaBlockStats> VANILLA_BLOCKS = new ConcurrentHashMap<>();
    /** What went into the world, vanilla's veins and new ones apart. */
    private static final Map<String, LongAdder> PLACED = new ConcurrentHashMap<>();

    private DevTools() {}

    static void register() {
        MinecraftForge.EVENT_BUS.addListener(DevTools::registerCommands);
        MinecraftForge.EVENT_BUS.addListener(DevTools::onServerStarted);
    }

    private static void onServerStarted(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        String dimensionBlocks = System.getenv("OVT_DIMTEST");
        if (dimensionBlocks != null && !dimensionBlocks.isBlank()) DevChecks.countInEveryDimension(server, dimensionBlocks);

        ServerLevel overworld = server.overworld();
        var state = overworld.getChunkSource().randomState();
        DevChecks.compareWithRouter(state);
        DevMeasures measures = new DevMeasures(VeinNoises.of(state), state.oreRandom());
        measures.logToggleShares();
        if (System.getenv("OVT_SHAPETEST") != null) measures.logShareOfHeights();
        DevChecks.readExamples();

        String benchSize = System.getenv("OVT_BENCH");
        String pictureFolder = System.getenv("OVT_SHAPEPNG");
        if (benchSize != null) {
            generateChunks(server.createCommandSourceStack(), Integer.parseInt(benchSize), BENCH_CHUNK, BENCH_CHUNK);
            server.halt(false);
        } else if (System.getenv("OVT_HASH") != null) {
            DevChecks.logFingerprints(VeinNoises.of(state), state.oreRandom());
            server.halt(false);
        } else if (System.getenv("OVT_FREQTEST") != null) {
            measures.logZoneCounts();
            server.halt(false);
        } else if (pictureFolder != null) {
            measures.drawShapes(pictureFolder);
        }
    }

    // ---- Counting what is placed ----

    public static void recordVanillaVein(BlockState vanilla, @Nullable BlockState placed, int x, int y, int z) {
        VanillaBlockStats stats = VANILLA_BLOCKS.computeIfAbsent(vanilla.getBlock(), block -> new VanillaBlockStats());
        stats.count.increment();
        stats.lastPlaced = placed == null ? "REMOVED" : id(placed.getBlock());
        stats.lastPos = new BlockPos(x, y, z);
        PLACED.computeIfAbsent(stats.lastPlaced, name -> new LongAdder()).increment();
    }

    static void recordNewVein(BlockState placed) {
        PLACED.computeIfAbsent("extra " + id(placed.getBlock()), name -> new LongAdder()).increment();
    }

    static String id(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }

    // ---- Commands ----

    private static void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("benchgen")
                .requires(source -> source.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.argument("size", IntegerArgumentType.integer(1, 64))
                        .executes(context -> generateChunks(context.getSource(), integer(context, "size"), BENCH_CHUNK, BENCH_CHUNK))
                        .then(Commands.argument("cx", IntegerArgumentType.integer())
                                .then(Commands.argument("cz", IntegerArgumentType.integer())
                                        .executes(context -> generateChunks(context.getSource(), integer(context, "size"),
                                                integer(context, "cx"), integer(context, "cz")))))));
        event.getDispatcher().register(Commands.literal("veins")
                .requires(source -> source.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(context -> showPlaced(context.getSource()))
                .then(Commands.literal("reset").executes(context -> {
                    VANILLA_BLOCKS.clear();
                    PLACED.clear();
                    Chat.send(context.getSource(), "Vein stats reset");
                    return 1;
                })));
    }

    private static int integer(CommandContext<CommandSourceStack> context, String name) {
        return IntegerArgumentType.getInteger(context, name);
    }

    /** Times the generation of a square of chunks: run on two fresh worlds, it gives the cost of a config. */
    private static int generateChunks(CommandSourceStack source, int side, int firstX, int firstZ) {
        ServerLevel level = source.getLevel();
        int notLoaded = 0;
        long start = System.nanoTime();
        for (int x = firstX; x < firstX + side; x++) {
            for (int z = firstZ; z < firstZ + side; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) notLoaded++;
                level.getChunk(x, z, ChunkStatus.FULL, true);
            }
        }
        double millis = (System.nanoTime() - start) / 1e6;
        int chunks = side * side;
        String result = String.format(Locale.ROOT, "benchgen: %d chunks in %.0f ms = %.2f ms/chunk (%d were not loaded)",
                chunks, millis, millis / chunks, notLoaded);
        OreVeinTweaker.LOG.info(result);
        Chat.send(source, result);
        return chunks;
    }

    private static int showPlaced(CommandSourceStack source) {
        if (PLACED.isEmpty()) {
            Chat.send(source, "No vein block generated since launch/reset. Explore new chunks.");
            return 0;
        }
        VANILLA_BLOCKS.forEach((block, stats) -> {
            BlockPos pos = stats.lastPos;
            String teleport = "/tp @s " + pos.getX() + " " + (pos.getY() + 1) + " " + pos.getZ();
            Chat.send(source, Component.literal(id(block) + " x" + stats.count.sum() + " -> " + stats.lastPlaced + "  last at ")
                    .append(Component.literal("[" + pos.toShortString() + "]").withStyle(Style.EMPTY.withUnderlined(true)
                            .withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, teleport)))));
        });
        StringBuilder placed = new StringBuilder("Placed:");
        PLACED.forEach((name, count) -> placed.append(' ').append(name).append(" x").append(count.sum()));
        Chat.send(source, placed.toString());
        return VANILLA_BLOCKS.size();
    }
}
