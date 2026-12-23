package dev.drimoz.oreveintweaker;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * A weighted list of blocks, written as one string: {@code "minecraft:copper_ore*3, create:zinc_ore"}
 * (the weight after '*' is optional, 1 by default). A single block is the same string as before, and
 * draws nothing from the random: configs that do not use palettes generate exactly what they did.
 */
public final class Palette {
    private final BlockState[] states;
    private final double[] cumulative; // running weight total, last = total
    private final double total;
    private final List<String> unknown;
    private final String fallback;

    private Palette(List<BlockState> states, List<Double> weights, List<String> unknown, String fallback) {
        this.unknown = List.copyOf(unknown);
        this.fallback = fallback;
        this.states = states.toArray(new BlockState[0]);
        this.cumulative = new double[weights.size()];
        double sum = 0;
        for (int i = 0; i < cumulative.length; i++) cumulative[i] = sum += weights.get(i);
        this.total = sum;
    }

    /** The entries that named no block of this game (a typo, a mod not installed), for /oreveintweaker reload. */
    public List<String> unknown() {
        return unknown;
    }

    /** The block used instead when no entry was known, else null. */
    public String fallback() {
        return fallback;
    }

    /** Each block of the list once. */
    public java.util.Set<Block> blocks() {
        java.util.Set<Block> out = new java.util.LinkedHashSet<>();
        for (BlockState s : states) out.add(s.getBlock());
        return out;
    }

    public boolean has(BlockState state) {
        return java.util.Arrays.asList(states).contains(state);
    }

    public BlockState pick(RandomSource random) {
        if (states.length == 1) return states[0];
        double x = random.nextDouble() * total;
        for (int i = 0; i < cumulative.length; i++) if (x < cumulative[i]) return states[i];
        return states[states.length - 1];
    }

    /** Config validator: every entry is a block id with an optional positive weight. */
    public static boolean valid(Object o) {
        if (!(o instanceof String s) || s.isBlank()) return false;
        for (String entry : s.split(",")) {
            if (entry.isBlank() || parseEntry(entry.trim()) == null) return false;
        }
        return true;
    }

    /**
     * Unknown blocks are skipped and listed in {@link #unknown()}, which the reload report shows; if none is
     * left, {@code fallback} is the whole palette.
     */
    public static Palette parse(String spec, Block fallback) {
        List<BlockState> states = new ArrayList<>();
        List<Double> weights = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (String entry : spec.split(",")) {
            Entry e = parseEntry(entry.trim());
            var block = e == null ? java.util.Optional.<Block>empty() : BuiltInRegistries.BLOCK.getOptional(e.id());
            if (block.isPresent()) {
                states.add(block.get().defaultBlockState());
                weights.add(e.weight());
            } else {
                unknown.add(e == null ? entry.trim() : e.id().toString());
            }
        }
        if (states.isEmpty()) {
            return new Palette(List.of(fallback.defaultBlockState()), List.of(1.0), unknown,
                    BuiltInRegistries.BLOCK.getKey(fallback).toString());
        }
        return new Palette(states, weights, unknown, null);
    }

    private record Entry(ResourceLocation id, double weight) {}

    private static Entry parseEntry(String entry) {
        int star = entry.indexOf('*');
        double weight = 1;
        if (star >= 0) {
            try {
                weight = Double.parseDouble(entry.substring(star + 1).trim());
            } catch (NumberFormatException ex) {
                return null;
            }
            if (!(weight > 0)) return null;
        }
        ResourceLocation id = ResourceLocation.tryParse(star >= 0 ? entry.substring(0, star).trim() : entry);
        return id == null ? null : new Entry(id, weight);
    }
}
