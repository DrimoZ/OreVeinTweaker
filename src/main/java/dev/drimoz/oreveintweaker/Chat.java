package dev.drimoz.oreveintweaker;

import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

import java.util.Locale;

/** What the commands write in the chat. The game calls that change between versions are here (PORTING.md). */
final class Chat {
    private Chat() {}

    /**
     * A text in the language of whoever ran the command. It is looked up here on the server, as a vanilla client has
     * no lang file of this mod. The console gets English.
     */
    static String translate(CommandSourceStack source, String key, Object... args) {
        var player = source.getPlayer();
        return Lang.tr(player == null ? null : player.clientInformation().language(), key, args);
    }

    static void send(CommandSourceStack source, String text) {
        send(source, Component.literal(text));
    }

    static void send(CommandSourceStack source, Component line) {
        source.sendSuccess(() -> line, false);
    }

    static MutableComponent gray(String text) {
        return Component.literal(text).withStyle(ChatFormatting.GRAY);
    }

    static MutableComponent commandButton(String label, String command, String tooltip) {
        return button(label, new ClickEvent(ClickEvent.Action.RUN_COMMAND, command), tooltip);
    }

    static MutableComponent copyButton(String label, String copied, String tooltip) {
        return button(label, new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, copied), tooltip);
    }

    private static MutableComponent button(String label, ClickEvent click, String tooltip) {
        return Component.literal("[" + label + "]").withStyle(Style.EMPTY.withColor(ChatFormatting.AQUA).withUnderlined(true)
                .withClickEvent(click).withHoverEvent(tooltip(tooltip)));
    }

    static HoverEvent tooltip(String text) {
        return new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.literal(text));
    }

    /** "12,345", whatever the language of the server's system. */
    static String number(long value) {
        return String.format(Locale.ROOT, "%,d", value);
    }
}
