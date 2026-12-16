package dev.drimoz.oreveintweaker;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.bus.api.IEventBus;

/**
 * Two keys, unbound by default (Options > Controls), that add the block in sight to strip's remove or keep
 * list. They only type the command the player could type: no packet, so the mod stays server-side, the
 * server still checks the permission, and the block is picked there, as for `strip remove add` by hand.
 * Loaded on a client only: OreVeinTweaker never touches this class on a dedicated server.
 */
final class KeyBinds {
    // Shown as the "key.category.oreveintweaker.keys" text of the lang files.
    private static final KeyMapping.Category CATEGORY = new KeyMapping.Category(Identifier.fromNamespaceAndPath(OreVeinTweaker.MOD_ID, "keys"));
    private static final KeyMapping REMOVE = key("strip_remove");
    private static final KeyMapping KEEP = key("strip_keep");

    private KeyBinds() {}

    private static KeyMapping key(String name) {
        return new KeyMapping("key." + OreVeinTweaker.MOD_ID + "." + name, InputConstants.UNKNOWN.getValue(), CATEGORY);
    }

    static void register(IEventBus modBus) {
        modBus.addListener((RegisterKeyMappingsEvent e) -> {
            e.registerCategory(CATEGORY);
            e.register(REMOVE);
            e.register(KEEP);
        });
        NeoForge.EVENT_BUS.addListener(KeyBinds::onTick);
    }

    private static void onTick(ClientTickEvent.Post event) {
        while (REMOVE.consumeClick()) send("remove");
        while (KEEP.consumeClick()) send("keep");
    }

    private static void send(String list) {
        var player = Minecraft.getInstance().player;
        if (player == null) return;
        // The server only sends the commands a player may run: none means no mod there, or not an operator.
        // Typed anyway, it gave vanilla's "Unknown command", which reads like a bug of the key.
        var root = player.connection.getCommands().getRoot().getChild(OreVeinTweaker.MOD_ID);
        if (root == null || root.getChild("strip") == null) {
            player.sendOverlayMessage(Component.translatable("key." + OreVeinTweaker.MOD_ID + ".unavailable"));
            return;
        }
        player.connection.sendCommand(OreVeinTweaker.MOD_ID + " strip " + list + " add");
    }
}
