package dev.drimoz.oreveintweaker;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Where a vein may generate.
 *
 * @param everyDimension "*" was given
 * @param dimensions     null = where vanilla generates its large veins (the Overworld)
 * @param only           the biomes it is limited to, null = all
 * @param except         the biomes it never enters, null = none; wins over {@code only}
 */
record VeinBounds(boolean everyDimension, @Nullable Set<ResourceLocation> dimensions,
                  @Nullable Biomes only, @Nullable Biomes except) {
    private static final String EVERY = "*";

    static VeinBounds of(@Nullable List<String> dimensions, @Nullable List<String> biomes, @Nullable List<String> exceptBiomes) {
        boolean every = false;
        Set<ResourceLocation> ids = null;
        if (dimensions != null && !dimensions.isEmpty()) {
            every = dimensions.contains(EVERY);
            ids = new HashSet<>();
            for (String dimension : dimensions) {
                if (!dimension.equals(EVERY)) ids.add(ResourceLocation.tryParse(dimension));
            }
        }
        return new VeinBounds(every, ids, Biomes.of(biomes), Biomes.of(exceptBiomes));
    }

    /** A dimension id, or "*". */
    static boolean validDimension(Object value) {
        return value instanceof String s && (s.trim().equals(EVERY) || ResourceLocation.tryParse(s.trim()) != null);
    }

    /** A biome id, or a #tag. */
    static boolean validBiome(Object value) {
        if (!(value instanceof String s)) return false;
        String id = s.trim();
        return ResourceLocation.tryParse(id.startsWith("#") ? id.substring(1) : id) != null;
    }

    boolean allowsDimension(@Nullable ResourceLocation dimension, boolean hasVanillaVeins) {
        if (everyDimension) return dimension != null;
        if (dimensions == null) return hasVanillaVeins;
        return dimension != null && dimensions.contains(dimension);
    }

    /** Reads the biome the game stores and F3 shows, on its 4-block grid. */
    boolean allowsBiome(ChunkAccess chunk, int x, int y, int z) {
        if (only == null && except == null) return true;
        Holder<Biome> biome = chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
        return (only == null || only.contains(biome)) && (except == null || !except.contains(biome));
    }

    String describe() {
        StringBuilder text = new StringBuilder();
        if (everyDimension) {
            text.append(", in every dimension");
        } else if (dimensions != null) {
            text.append(", in ").append(dimensions.stream().map(ResourceLocation::toString).sorted().collect(Collectors.joining(" ")));
        }
        if (only != null) text.append(", biomes ").append(String.join(" ", only.names()));
        if (except != null) text.append(", not in ").append(String.join(" ", except.names()));
        return text.toString();
    }

    /** The dimensions and biomes that this world does not have, so that never match. */
    List<String> missingFrom(Set<ResourceLocation> worldDimensions, Registry<Biome> worldBiomes) {
        List<String> missing = new ArrayList<>();
        if (dimensions != null) {
            dimensions.stream().filter(d -> !worldDimensions.contains(d)).forEach(d -> missing.add("dimension " + d));
        }
        if (only != null) only.missingFrom(worldBiomes).forEach(b -> missing.add("biome " + b));
        if (except != null) except.missingFrom(worldBiomes).forEach(b -> missing.add("biome " + b));
        return missing;
    }

    record Biomes(List<ResourceLocation> ids, List<TagKey<Biome>> tags) {
        @Nullable
        static Biomes of(@Nullable List<String> names) {
            if (names == null || names.isEmpty()) return null;
            List<ResourceLocation> ids = new ArrayList<>();
            List<TagKey<Biome>> tags = new ArrayList<>();
            for (String name : names) {
                String id = name.trim();
                if (id.startsWith("#")) {
                    tags.add(TagKey.create(Registries.BIOME, ResourceLocation.tryParse(id.substring(1))));
                } else {
                    ids.add(ResourceLocation.tryParse(id));
                }
            }
            return new Biomes(List.copyOf(ids), List.copyOf(tags));
        }

        boolean contains(Holder<Biome> biome) {
            for (ResourceLocation id : ids) if (biome.is(id)) return true;
            for (TagKey<Biome> tag : tags) if (biome.is(tag)) return true;
            return false;
        }

        List<String> names() {
            List<String> names = new ArrayList<>();
            ids.forEach(id -> names.add(id.toString()));
            tags.forEach(tag -> names.add("#" + tag.location()));
            return names;
        }

        List<String> missingFrom(Registry<Biome> registry) {
            List<String> missing = new ArrayList<>();
            for (ResourceLocation id : ids) if (!registry.containsKey(id)) missing.add(id.toString());
            for (TagKey<Biome> tag : tags) if (registry.getTag(tag).isEmpty()) missing.add("#" + tag.location());
            return missing;
        }
    }
}
