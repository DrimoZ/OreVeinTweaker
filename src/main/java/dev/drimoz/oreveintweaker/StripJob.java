package dev.drimoz.oreveintweaker;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.UUID;
import java.util.function.Predicate;

/** One run of strip: a square of chunks, cleared a few at a time so that the server keeps running. */
final class StripJob {
    private static final long TICK_BUDGET_NANOS = 25_000_000;
    private static final int BAR_LENGTH = 20;
    private static final BlockState AIR = Blocks.AIR.defaultBlockState();

    final CommandSourceStack source;
    final int chunkCount;
    private final ServerLevel level;
    private final ChunkPos firstChunk;
    private final int side;
    private final int minY;
    private final int maxY;
    private final Predicate<BlockState> isRemoved;
    private final long startNanos = System.nanoTime();
    private int chunksDone;
    private long blocksRemoved;

    /** @param maxY included, and both heights inside the dimension */
    StripJob(CommandSourceStack source, int radius, int minY, int maxY, Predicate<BlockState> isRemoved) {
        this.source = source;
        this.level = source.getLevel();
        ChunkPos center = ChunkPos.containing(BlockPos.containing(source.getPosition()));
        this.firstChunk = new ChunkPos(center.x() - radius, center.z() - radius);
        this.side = 2 * radius + 1;
        this.chunkCount = side * side;
        this.minY = minY;
        this.maxY = maxY;
        this.isRemoved = state -> !state.isAir() && isRemoved.test(state);
    }

    /**
     * Works for one tick's share of time, and for one chunk at least. A chunk nobody visited is generated first, which
     * cannot be cut short.
     */
    void tick() {
        long deadline = System.nanoTime() + TICK_BUDGET_NANOS;
        do {
            clear(level.getChunk(firstChunk.x() + chunksDone / side, firstChunk.z() + chunksDone % side));
            chunksDone++;
        } while (!isDone() && System.nanoTime() < deadline);
        if (!isDone()) showProgress();
    }

    boolean isDone() {
        return chunksDone >= chunkCount;
    }

    private void clear(LevelChunk chunk) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = chunk.getSectionIndex(minY); i <= chunk.getSectionIndex(maxY); i++) {
            LevelChunkSection section = chunk.getSection(i);
            // Asks the palette first: most sections have nothing to remove.
            if (section.hasOnlyAir() || !section.maybeHas(isRemoved)) continue;
            int sectionMinY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            for (int y = Math.max(minY, sectionMinY); y <= Math.min(maxY, sectionMinY + 15); y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        if (!isRemoved.test(section.getBlockState(x, y - sectionMinY, z))) continue;
                        pos.set(chunk.getPos().getBlockX(x), y, chunk.getPos().getBlockZ(z));
                        level.setBlock(pos, AIR, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                        blocksRemoved++;
                    }
                }
            }
        }
    }

    private void showProgress() {
        if (!(source.getEntity() instanceof ServerPlayer starter)) return;
        // Looked up again: a player who died or came back since is another object.
        UUID id = starter.getUUID();
        ServerPlayer player = source.getServer().getPlayerList().getPlayer(id);
        if (player != null) player.sendSystemMessage(Component.literal(progress()), true);
    }

    private String progress() {
        int filled = chunksDone * BAR_LENGTH / chunkCount;
        long nanosPerChunk = (System.nanoTime() - startNanos) / chunksDone;
        long secondsLeft = nanosPerChunk * (chunkCount - chunksDone) / 1_000_000_000;
        return "Strip " + "█".repeat(filled) + "░".repeat(BAR_LENGTH - filled) + " " + chunksDone * 100 / chunkCount + "%  "
                + Chat.number(blocksRemoved) + " blocks  ~" + (secondsLeft < 90 ? secondsLeft + " s" : secondsLeft / 60 + " min");
    }

    void report() {
        String text = (isDone() ? "Stripped " : "Cancelled after " + chunksDone + " of " + chunkCount + " chunks: ")
                + Chat.number(blocksRemoved) + " blocks (" + heights() + ")";
        OreVeinTweaker.LOG.info("{} {} ({} chunks)", source.getTextName(), text, chunksDone);
        source.sendSuccess(() -> Component.literal(text), true);
    }

    String heights() {
        return "Y " + minY + " to " + maxY;
    }
}
