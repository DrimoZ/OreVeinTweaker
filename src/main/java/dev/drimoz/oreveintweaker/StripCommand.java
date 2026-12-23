package dev.drimoz.oreveintweaker;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.Tags;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * /oreveintweaker strip - removes everything but the ores around the player, to look at the veins. The [strip] section
 * of the config says what stays, and `keep` and `remove` edit its two lists. There is no undo and buildings go too:
 * it is a tool for test worlds.
 */
final class StripCommand {
    private static final String COMMAND = "/oreveintweaker strip ";
    private static final int MAX_RADIUS = 16;
    private static final int LOWEST_Y = -2032;
    private static final int HIGHEST_Y = 2031;
    private static final int MAX_NAMES = 4;

    /** The area as asked for. The heights may be outside the dimension. */
    private record Area(int radius, int minY, int maxY) {
        static Area fromConfig(CommandContext<CommandSourceStack> context) {
            return new Area(VeinConfig.STRIP_RADIUS.get(), VeinConfig.STRIP_MIN_Y.get(), VeinConfig.STRIP_MAX_Y.get());
        }

        static Area withRadius(CommandContext<CommandSourceStack> context) {
            return new Area(IntegerArgumentType.getInteger(context, "radius"), VeinConfig.STRIP_MIN_Y.get(), VeinConfig.STRIP_MAX_Y.get());
        }

        static Area withRadiusAndHeights(CommandContext<CommandSourceStack> context) {
            return new Area(IntegerArgumentType.getInteger(context, "radius"), IntegerArgumentType.getInteger(context, "min_y"),
                    IntegerArgumentType.getInteger(context, "max_y"));
        }

        Area cutTo(ServerLevel level) {
            return new Area(radius, Math.max(minY, level.getMinBuildHeight()), Math.min(maxY, level.getMaxBuildHeight() - 1));
        }
    }

    private interface AreaReader {
        Area read(CommandContext<CommandSourceStack> context);
    }

    /** One at a time. Used on the server thread only. */
    @Nullable
    private static StripJob job;

    private StripCommand() {}

    // ---- The command ----

    static void register(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> strip = Commands.literal("strip")
                .executes(context -> stripByConfig(context, Area::fromConfig))
                .then(Commands.literal("cancel").executes(StripCommand::cancel))
                .then(Commands.literal("list").executes(StripCommand::showSettings))
                .then(listCommands(StripList.KEEP))
                .then(listCommands(StripList.REMOVE))
                // The blocks come last, as their text goes on to the end of the command.
                .then(Commands.literal("only")
                        .then(radiusArgument()
                                .then(heightArgument("min_y").then(heightArgument("max_y").then(onlyBlocks(Area::withRadiusAndHeights))))
                                .then(onlyBlocks(Area::withRadius)))
                        .then(onlyBlocks(Area::fromConfig)))
                .then(radiusArgument()
                        .executes(context -> stripByConfig(context, Area::withRadius))
                        .then(heightArgument("min_y").then(heightArgument("max_y")
                                .executes(context -> stripByConfig(context, Area::withRadiusAndHeights)))));
        event.getDispatcher().register(Commands.literal(OreVeinTweaker.MOD_ID)
                .requires(source -> source.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(strip));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> radiusArgument() {
        return Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> heightArgument(String name) {
        return Commands.argument(name, IntegerArgumentType.integer(LOWEST_Y, HIGHEST_Y));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> blocksArgument() {
        return Commands.argument("blocks", StringArgumentType.greedyString()).suggests(BlockSet::suggest);
    }

    private static String blocks(CommandContext<CommandSourceStack> context) {
        return StringArgumentType.getString(context, "blocks");
    }

    private static ArgumentBuilder<CommandSourceStack, ?> onlyBlocks(AreaReader area) {
        return blocksArgument().executes(context -> {
            BlockSet chosen = BlockSet.of(BlockSet.select(context.getSource(), blocks(context)));
            return start(context.getSource(), area.read(context), chosen::contains, "Removing the chosen blocks");
        });
    }

    private static ArgumentBuilder<CommandSourceStack, ?> listCommands(StripList list) {
        return Commands.literal(list.name)
                .then(Commands.literal("add")
                        .executes(context -> add(context.getSource(), list, "target"))
                        .then(blocksArgument().executes(context -> add(context.getSource(), list, blocks(context)))))
                .then(Commands.literal("del")
                        .executes(context -> delete(context.getSource(), list, "target"))
                        .then(blocksArgument().executes(context -> delete(context.getSource(), list, blocks(context)))))
                .then(Commands.literal("list").executes(context -> show(context.getSource(), list)))
                .then(Commands.literal("clear").executes(context -> clear(context.getSource(), list)));
    }

    private static CommandSyntaxException error(String message) {
        return new SimpleCommandExceptionType(Component.literal(message)).create();
    }

    // ---- The run ----

    private static int stripByConfig(CommandContext<CommandSourceStack> context, AreaReader area) throws CommandSyntaxException {
        BlockSet keep = BlockSet.of(StripList.KEEP.entries());
        BlockSet remove = BlockSet.of(StripList.REMOVE.entries());
        boolean keepOres = VeinConfig.STRIP_KEEP_ORES.get();
        boolean keepStorage = VeinConfig.STRIP_KEEP_STORAGE.get();
        boolean keepBedrock = VeinConfig.STRIP_KEEP_BEDROCK.get();
        Predicate<BlockState> isKept = state -> keep.contains(state)
                || keepOres && state.is(Tags.Blocks.ORES)
                || keepStorage && state.is(Tags.Blocks.STORAGE_BLOCKS)
                || keepBedrock && state.is(Blocks.BEDROCK);
        int chunks = start(context.getSource(), area.read(context), state -> remove.contains(state) || !isKept.test(state), "Stripping");

        List<String> unknown = new ArrayList<>(keep.unknown());
        unknown.addAll(remove.unknown());
        if (!unknown.isEmpty()) Chat.send(context.getSource(), Chat.gray("Ignored, not in this game: " + names(unknown)));
        return chunks;
    }

    private static int start(CommandSourceStack source, Area wanted, Predicate<BlockState> isRemoved, String action) throws CommandSyntaxException {
        if (job != null) throw error("A strip is already running: " + COMMAND + "cancel stops it");
        Area area = wanted.cutTo(source.getLevel());
        if (area.minY() > area.maxY()) {
            throw error("Nothing to clear between Y " + area.minY() + " and " + area.maxY() + " in this dimension");
        }
        job = new StripJob(source, area.radius(), area.minY(), area.maxY(), isRemoved);
        Chat.send(source, action + " over " + job.chunkCount + " chunks, " + job.heights()
                + ". Progress is in the action bar; " + COMMAND + "cancel stops it.");
        return job.chunkCount;
    }

    private static int cancel(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        if (job == null) throw error("No strip is running");
        finish();
        return 1;
    }

    private static void finish() {
        StripJob finished = job;
        job = null;
        finished.report();
    }

    static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        StripList.KEEP.tick();
        StripList.REMOVE.tick();
        if (job == null) return;
        job.tick();
        if (job.isDone()) finish();
    }

    /** In single player, the next world runs in the same game: it must not go on with this one's run. */
    static void onServerStopping(ServerStoppingEvent event) {
        job = null;
        StripList.KEEP.stopGuarding();
        StripList.REMOVE.stopGuarding();
    }

    // ---- The two lists ----

    private static int add(CommandSourceStack source, StripList list, String blocks) throws CommandSyntaxException {
        List<String> entries = list.entries();
        List<String> added = new ArrayList<>(), present = new ArrayList<>();
        for (String entry : BlockSet.select(source, blocks)) (entries.contains(entry) ? present : added).add(entry);
        entries.addAll(added);
        if (!added.isEmpty()) list.save(entries);

        MutableComponent line = editResult("Added to " + list.name, added, present, "already there");
        if (list == StripList.KEEP) {
            List<String> overruled = new ArrayList<>(added);
            overruled.retainAll(StripList.REMOVE.entries());
            if (!overruled.isEmpty()) line.append(Chat.gray(" - also in the remove list, which wins: " + names(overruled)));
        }
        Chat.send(source, line);
        return added.size();
    }

    private static int delete(CommandSourceStack source, StripList list, String blocks) throws CommandSyntaxException {
        List<String> entries = list.entries();
        List<String> deleted = new ArrayList<>(), absent = new ArrayList<>();
        for (String entry : BlockSet.select(source, blocks)) (entries.remove(entry) ? deleted : absent).add(entry);
        if (!deleted.isEmpty()) list.save(entries);
        Chat.send(source, editResult("Removed from " + list.name, deleted, absent, "not in the list"));
        return deleted.size();
    }

    private static MutableComponent editResult(String action, List<String> changed, List<String> unchanged, String whyUnchanged) {
        MutableComponent line = Component.literal(action + ": ")
                .append(Component.literal(changed.isEmpty() ? "nothing" : names(changed)).withStyle(ChatFormatting.WHITE));
        if (!unchanged.isEmpty()) line.append(Chat.gray(" (" + names(unchanged) + " " + whyUnchanged + ")"));
        return line;
    }

    private static int clear(CommandSourceStack source, StripList list) {
        int count = list.entries().size();
        list.save(List.of());
        Chat.send(source, "Emptied the " + list.name + " list (" + count + " entries)");
        return count;
    }

    private static int show(CommandSourceStack source, StripList list) {
        List<String> entries = list.entries();
        String title = Character.toUpperCase(list.name.charAt(0)) + list.name.substring(1) + " (" + entries.size() + ") ";
        Chat.send(source, Component.literal(title).withStyle(ChatFormatting.WHITE)
                .append(Chat.commandButton("+ target", COMMAND + list.name + " add target", "Add the block you look at")).append(" ")
                .append(Chat.commandButton("+ hotbar", COMMAND + list.name + " add hotbar", "Add your hotbar's blocks")));
        for (String entry : entries) {
            Chat.send(source, Chat.gray("  " + entry + " ")
                    .append(Chat.commandButton("x", COMMAND + list.name + " del " + entry, "Take it off the " + list.name + " list")));
        }
        return entries.size();
    }

    private static int showSettings(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        show(source, StripList.KEEP);
        show(source, StripList.REMOVE);
        List<String> alsoKept = new ArrayList<>();
        if (VeinConfig.STRIP_KEEP_ORES.get()) alsoKept.add("ores");
        if (VeinConfig.STRIP_KEEP_STORAGE.get()) alsoKept.add("storage blocks");
        if (VeinConfig.STRIP_KEEP_BEDROCK.get()) alsoKept.add("bedrock");
        if (alsoKept.isEmpty()) alsoKept.add("nothing else");
        Area area = Area.fromConfig(context).cutTo(source.getLevel());
        Chat.send(source, Chat.gray("Also kept: " + String.join(", ", alsoKept) + ". Y " + area.minY() + " to " + area.maxY()
                + " here, radius " + area.radius() + "."));
        return 1;
    }

    private static String names(List<String> entries) {
        if (entries.size() <= MAX_NAMES) return String.join(", ", entries);
        return String.join(", ", entries.subList(0, MAX_NAMES)) + " +" + (entries.size() - MAX_NAMES) + " more";
    }
}
