package dev.drimoz.oreveintweaker;

import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.event.TagsUpdatedEvent;
import net.minecraftforge.event.server.ServerStartedEvent;

import java.util.ArrayList;
import java.util.List;

/** /oreveintweaker reload - re-reads the vein files and the config, and lists every extra vein that is on. */
final class VeinCommand {
    private VeinCommand() {}

    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("oreveintweaker")
                .requires(src -> src.hasPermission(2))
                .then(Commands.literal("reload").executes(ctx -> {
                    VeinRules.rebuild();
                    List<String> lines = new ArrayList<>(VeinRules.report());
                    lines.addAll(VeinRules.checkWorld(ctx.getSource().getServer()));
                    lines.forEach(l -> ctx.getSource().sendSuccess(() -> Component.literal(l), false));
                    return lines.size();
                })));
    }

    /** Block tags come with a world's datapacks, before its first chunk, and again at /reload: the rock options need them. */
    static void onTags(TagsUpdatedEvent event) {
        if (event.getUpdateCause() == TagsUpdatedEvent.UpdateCause.SERVER_DATA_LOAD) VeinRules.rebuild();
    }

    /** At start too: a dedicated server's owner reads the log, and may never run reload. */
    static void onStarted(ServerStartedEvent event) {
        VeinRules.checkWorld(event.getServer());
    }
}
