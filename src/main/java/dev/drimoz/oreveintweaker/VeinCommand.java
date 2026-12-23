package dev.drimoz.oreveintweaker;

import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.ArrayList;
import java.util.List;

/** /oreveintweaker reload - reads the vein files again, and shows what it made of them and of the config. */
final class VeinCommand {
    private VeinCommand() {}

    static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal(OreVeinTweaker.MOD_ID)
                .requires(source -> source.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("reload").executes(VeinCommand::reload)));
    }

    private static int reload(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        VeinRules.rebuild();
        List<String> lines = new ArrayList<>(VeinRules.reportLines());
        lines.addAll(VeinRules.checkWorld(source.getServer()));
        lines.forEach(line -> source.sendSuccess(() -> Component.literal(line), false));
        return lines.size();
    }
}
