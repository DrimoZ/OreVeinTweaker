package dev.drimoz.oreveintweaker;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.util.Util;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.ToIntFunction;

/** /oreveintweaker census - counts the ores of the loaded chunks around the player. {@link CensusView} shows them. */
final class CensusCommand {
    static final String COMMAND = "/oreveintweaker census ";
    private static final int DEFAULT_RADIUS = 8;
    private static final int MAX_RADIUS = 32;

    private interface RadiusAction {
        int run(CommandContext<CommandSourceStack> context, int radius);
    }

    private CensusCommand() {}

    static void register(RegisterCommandsEvent event) {
        LiteralArgumentBuilder<CommandSourceStack> census = Commands.literal("census")
                .executes(context -> show(context, DEFAULT_RADIUS, CensusView::summary))
                .then(Commands.literal("export").executes(context -> export(context, DEFAULT_RADIUS)))
                .then(Commands.literal("open")
                        .then(Commands.argument("file", StringArgumentType.word()).executes(CensusCommand::open)))
                .then(Commands.literal("save").then(withRadius(nameArgument(), CensusCommand::save)))
                .then(Commands.literal("diff").then(withRadius(nameArgument(), CensusCommand::diff)))
                .then(withRadius(Commands.literal("y"), (context, radius) -> show(context, radius, CensusView::heights)))
                .then(withRadius(Commands.literal("mod"), (context, radius) -> show(context, radius, CensusView::mods)))
                .then(Commands.literal("list")
                        .executes(context -> show(context, DEFAULT_RADIUS, view -> view.list(1)))
                        .then(withRadius(Commands.argument("page", IntegerArgumentType.integer(1)), CensusCommand::list)))
                // The radius before the name for the chat's buttons, as a name goes on to the end of the command.
                .then(Commands.literal("ore")
                        .then(radiusArgument().then(oreArgument().executes(context -> ore(context, radius(context)))))
                        .then(oreArgument().executes(context -> ore(context, DEFAULT_RADIUS))))
                .then(radiusArgument()
                        .executes(context -> show(context, radius(context), CensusView::summary))
                        .then(Commands.literal("export").executes(context -> export(context, radius(context)))));
        event.getDispatcher().register(Commands.literal(OreVeinTweaker.MOD_ID)
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(census));
    }

    private static ArgumentBuilder<CommandSourceStack, ?> withRadius(ArgumentBuilder<CommandSourceStack, ?> node, RadiusAction action) {
        return node.executes(context -> action.run(context, DEFAULT_RADIUS))
                .then(radiusArgument().executes(context -> action.run(context, radius(context))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> radiusArgument() {
        return Commands.argument("radius", IntegerArgumentType.integer(1, MAX_RADIUS));
    }

    private static int radius(CommandContext<CommandSourceStack> context) {
        return IntegerArgumentType.getInteger(context, "radius");
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> nameArgument() {
        return Commands.argument("name", StringArgumentType.word());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> oreArgument() {
        return Commands.argument("name", StringArgumentType.greedyString());
    }

    private static String name(CommandContext<CommandSourceStack> context) {
        return StringArgumentType.getString(context, "name");
    }

    // ---- Actions ----

    private static int show(CommandContext<CommandSourceStack> context, int radius, ToIntFunction<CensusView> view) {
        return show(context, radius, false, view);
    }

    private static int show(CommandContext<CommandSourceStack> context, int radius, boolean detailed, ToIntFunction<CensusView> view) {
        CommandSourceStack source = context.getSource();
        ChunkPos center = ChunkPos.containing(BlockPos.containing(source.getPosition()));
        CensusView census = new CensusView(source, new CensusScan(source.getLevel(), center, radius, detailed));
        return census.header() ? view.applyAsInt(census) : 0;
    }

    private static int export(CommandContext<CommandSourceStack> context, int radius) {
        return show(context, radius, true, CensusView::export);
    }

    private static int list(CommandContext<CommandSourceStack> context, int radius) {
        int page = IntegerArgumentType.getInteger(context, "page");
        return show(context, radius, view -> view.list(page));
    }

    private static int ore(CommandContext<CommandSourceStack> context, int radius) {
        return show(context, radius, view -> view.ore(name(context)));
    }

    private static int save(CommandContext<CommandSourceStack> context, int radius) {
        return isFileName(context) ? show(context, radius, view -> view.save(name(context))) : 0;
    }

    private static int diff(CommandContext<CommandSourceStack> context, int radius) {
        return isFileName(context) ? show(context, radius, view -> view.diff(name(context))) : 0;
    }

    private static boolean isFileName(CommandContext<CommandSourceStack> context) {
        if (name(context).matches("[A-Za-z0-9_-]{1,32}")) return true;
        Chat.send(context.getSource(), Chat.translate(context.getSource(), "bad_name"));
        return false;
    }

    /**
     * Opens an exported page in the browser. A client refuses to open a file for a server, but in single player the
     * server runs on the player's machine and can. A word argument has no slash: it cannot leave the folder.
     */
    private static int open(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String name = StringArgumentType.getString(context, "file");
        Path page = CensusExport.folder().resolve(name);
        if (!name.endsWith(".html") || !Files.isRegularFile(page)) {
            Chat.send(source, Chat.translate(source, "no_page"));
            return 0;
        }
        if (source.getServer().isDedicatedServer()) {
            Chat.send(source, Chat.translate(source, "not_local", page.toAbsolutePath()));
            return 0;
        }
        Util.getPlatform().openFile(page.toFile());
        return 1;
    }
}
