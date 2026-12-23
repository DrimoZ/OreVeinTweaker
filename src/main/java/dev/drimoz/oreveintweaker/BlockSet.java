package dev.drimoz.oreveintweaker;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Blocks named by strip's lists: "minecraft:tuff", "#forge:ores/gold".
 *
 * @param unknown the entries this game does not have, such as those of a mod that was removed
 */
record BlockSet(Set<Block> blocks, Set<TagKey<Block>> tags, List<String> unknown) {
    private static final double REACH = 20;
    private static final int HOTBAR_SLOTS = 9;
    private static final List<String> SELECTOR_WORDS = List.of("target", "hand", "hotbar", "inventory");

    static BlockSet of(Collection<String> entries) {
        Set<Block> blocks = new HashSet<>();
        Set<TagKey<Block>> tags = new HashSet<>();
        List<String> unknown = new ArrayList<>();
        for (String entry : entries) {
            boolean isTag = entry.startsWith("#");
            Identifier id = Identifier.tryParse(isTag ? entry.substring(1) : entry);
            if (id != null && isTag && BuiltInRegistries.BLOCK.get(TagKey.create(Registries.BLOCK, id)).isPresent()) {
                tags.add(TagKey.create(Registries.BLOCK, id));
            } else if (id != null && !isTag && BuiltInRegistries.BLOCK.containsKey(id)) {
                blocks.add(BuiltInRegistries.BLOCK.getValue(id));
            } else {
                unknown.add(entry);
            }
        }
        return new BlockSet(blocks, tags, unknown);
    }

    boolean contains(BlockState state) {
        if (blocks.contains(state.getBlock())) return true;
        for (TagKey<Block> tag : tags) {
            if (state.is(tag)) return true;
        }
        return false;
    }

    // ---- What a player can type to name blocks ----

    /**
     * The list entries meant by {@code target} (the block looked at), {@code hand}, {@code hotbar}, {@code inventory},
     * a block id or a #tag.
     */
    static List<String> select(CommandSourceStack source, String text) throws CommandSyntaxException {
        String word = text.trim();
        return switch (word.toLowerCase(Locale.ROOT)) {
            case "target" -> List.of(blockInSight(source.getPlayerOrException()));
            case "hand" -> {
                ServerPlayer player = source.getPlayerOrException();
                yield blocksOf(Stream.of(player.getMainHandItem(), player.getOffhandItem()), "hands");
            }
            case "hotbar" -> blocksIn(source.getPlayerOrException(), HOTBAR_SLOTS, "hotbar");
            case "inventory" -> blocksIn(source.getPlayerOrException(), Integer.MAX_VALUE, "inventory");
            default -> List.of(checkedEntry(word));
        };
    }

    static CompletableFuture<Suggestions> suggest(CommandContext<CommandSourceStack> context, SuggestionsBuilder builder) {
        Stream<String> ids = BuiltInRegistries.BLOCK.keySet().stream().map(Identifier::toString);
        Stream<String> tags = BuiltInRegistries.BLOCK.listTagIds().map(tag -> "#" + tag.location());
        return SharedSuggestionProvider.suggest(Stream.of(SELECTOR_WORDS.stream(), ids, tags).flatMap(s -> s), builder);
    }

    private static String blockInSight(ServerPlayer player) throws CommandSyntaxException {
        if (!(player.pick(REACH, 0, false) instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            throw error("No block in sight (within " + (int) REACH + " blocks)");
        }
        return idOf(player.level().getBlockState(hit.getBlockPos()).getBlock());
    }

    private static List<String> blocksIn(ServerPlayer player, int slots, String place) throws CommandSyntaxException {
        Inventory inventory = player.getInventory();
        Stream<ItemStack> items = IntStream.range(0, Math.min(slots, Inventory.INVENTORY_SIZE)).mapToObj(inventory::getItem);
        return blocksOf(Stream.concat(items, Stream.of(player.getOffhandItem())), place);
    }

    private static List<String> blocksOf(Stream<ItemStack> items, String place) throws CommandSyntaxException {
        List<String> ids = items
                .filter(stack -> stack.getItem() instanceof BlockItem item && !item.getBlock().defaultBlockState().isAir())
                .map(stack -> idOf(((BlockItem) stack.getItem()).getBlock()))
                .distinct().toList();
        if (ids.isEmpty()) throw error("No block in your " + place);
        return ids;
    }

    private static String idOf(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }

    /** The namespace may be left out when a single block has that name. */
    private static String checkedEntry(String text) throws CommandSyntaxException {
        if (text.startsWith("#")) {
            if (!of(List.of(text)).unknown().isEmpty()) throw error("Unknown block tag " + text);
            return text;
        }
        Identifier id = Identifier.tryParse(text);
        if (id != null && BuiltInRegistries.BLOCK.containsKey(id)) return id.toString();
        if (!text.contains(":")) {
            List<String> sameName = BuiltInRegistries.BLOCK.keySet().stream()
                    .filter(key -> key.getPath().equals(text)).map(Identifier::toString).sorted().toList();
            if (sameName.size() == 1) return sameName.get(0);
            if (sameName.size() > 1) throw error(text + " is in several mods: " + String.join(", ", sameName));
        }
        throw error("Unknown block " + text);
    }

    private static CommandSyntaxException error(String message) {
        return new SimpleCommandExceptionType(Component.literal(message)).create();
    }
}
