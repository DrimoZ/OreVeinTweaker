package dev.drimoz.oreveintweaker;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A weighted list of blocks, written {@code "minecraft:copper_ore*3, create:zinc_ore"}. The weight is 1 when left
 * out. A single block draws nothing from the random.
 */
public final class Palette {
    private record Entry(ResourceLocation id, double weight) {}

    private final BlockState[] states;
    /** The sum of the weights up to each state. */
    private final double[] cumulativeWeights;
    private final List<String> unknown;
    @Nullable
    private final String fallback;

    private Palette(List<BlockState> states, List<Double> weights, List<String> unknown, @Nullable String fallback) {
        this.states = states.toArray(BlockState[]::new);
        this.cumulativeWeights = new double[weights.size()];
        double sum = 0;
        for (int i = 0; i < cumulativeWeights.length; i++) {
            sum += weights.get(i);
            cumulativeWeights[i] = sum;
        }
        this.unknown = List.copyOf(unknown);
        this.fallback = fallback;
    }

    /** Leaves out the blocks this game does not have. When none is left, {@code fallback} is the whole palette. */
    static Palette parse(String text, Block fallback) {
        List<BlockState> states = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (String part : text.split(",")) {
            Entry entry = parseEntry(part.trim());
            Optional<Block> block = entry == null ? Optional.empty() : BuiltInRegistries.BLOCK.getOptional(entry.id());
            if (block.isPresent()) {
                states.add(block.get().defaultBlockState());
                weights.add(entry.weight());
            } else {
                unknown.add(entry == null ? part.trim() : entry.id().toString());
            }
        }
        if (!states.isEmpty()) return new Palette(states, weights, unknown, null);
        return new Palette(List.of(fallback.defaultBlockState()), List.of(1.0), unknown, BuiltInRegistries.BLOCK.getKey(fallback).toString());
    }

    /** Whether every entry is a block id with an optional positive weight. The blocks may not exist. */
    static boolean isValid(Object value) {
        if (!(value instanceof String text) || text.isBlank()) return false;
        for (String part : text.split(",")) {
            if (part.isBlank() || parseEntry(part.trim()) == null) return false;
        }
        return true;
    }

    @Nullable
    private static Entry parseEntry(String text) {
        int star = text.indexOf('*');
        double weight = 1;
        if (star >= 0) {
            try {
                weight = Double.parseDouble(text.substring(star + 1).trim());
            } catch (NumberFormatException e) {
                return null;
            }
            // Refuses NaN too.
            if (!(weight > 0)) return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(star >= 0 ? text.substring(0, star).trim() : text);
        return id == null ? null : new Entry(id, weight);
    }

    BlockState pick(RandomSource random) {
        int last = states.length - 1;
        if (last == 0) return states[0];
        double drawn = random.nextDouble() * cumulativeWeights[last];
        for (int i = 0; i < last; i++) {
            if (drawn < cumulativeWeights[i]) return states[i];
        }
        return states[last];
    }

    Set<Block> blocks() {
        Set<Block> blocks = new LinkedHashSet<>();
        for (BlockState state : states) blocks.add(state.getBlock());
        return blocks;
    }

    /** The entries that name no block of this game: a typo, or a mod that is not installed. */
    List<String> unknown() {
        return unknown;
    }

    /** The block used when no entry was known, else null. */
    @Nullable
    String fallback() {
        return fallback;
    }
}
