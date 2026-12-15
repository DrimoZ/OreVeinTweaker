package dev.drimoz.oreveintweaker;

import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.List;

/** /oreveintweaker reload - re-reads the vein files and the config, and lists every extra vein that is on. */
final class VeinCommand {
    private VeinCommand() {}

    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("oreveintweaker")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("reload").executes(ctx -> {
                    VeinRules.rebuild();
                    List<String> lines = new ArrayList<>(VeinRules.report());
                    lines.addAll(VeinRules.checkWorld(ctx.getSource().getServer()));
                    lines.forEach(l -> ctx.getSource().sendSuccess(() -> Component.literal(l), false));
                    return lines.size();
                })));
    }

    /** At start too: a dedicated server's owner reads the log, and may never run reload. */
    static void onStarted(ServerStartedEvent event) {
        VeinRules.checkWorld(event.getServer());
    }
}
