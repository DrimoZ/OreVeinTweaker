package dev.drimoz.oreveintweaker;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Turns the rock options of the vein files into the blocks of this game. Needs the block tags, which come with a
 * world's datapacks: before that there is no rock, and nothing is reported.
 */
final class Rocks {
    /** What vanilla and the mod loaders call rock. A tag that does not exist is empty. */
    private static final List<String> ROCK_TAGS = List.of("minecraft:base_stone_overworld", "minecraft:base_stone_nether",
            "minecraft:stone_ore_replaceables", "minecraft:deepslate_ore_replaceables", "forge:stone", "forge:netherrack",
            "forge:end_stones", "c:stones", "c:netherracks", "c:end_stones");
    /** Words in the names of the built blocks that these tags hold as well. */
    private static final Set<String> BUILT_BLOCK_WORDS = Set.of("polished", "cobbled", "cobblestone", "infested", "brick", "bricks",
            "tile", "tiles", "smooth", "chiseled", "cut");

    /** A pack can have a hundred rocks, and the report goes to the chat. */
    private static final int SHOWN = 8;
    /** The complete lists already in the log, as the rules are built again at each reload. */
    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();

    private final Set<Block> rocks = new HashSet<>();
    /** Made for the first vein that needs it: it goes through the tags of every block. */
    @Nullable
    private RockMatch rockMatch;

    Rocks() {
        for (String tag : ROCK_TAGS) {
            for (Block block : blocksIn(tag)) {
                if (Arrays.stream(id(block).split("[:_/]")).noneMatch(BUILT_BLOCK_WORDS::contains)) rocks.add(block);
            }
        }
    }

    RockRules rulesFor(VeinSpec.RockOptions options, Palette ore, VeinReport report) {
        List<String> missing = new ArrayList<>();
        Set<Block> only = options.only() == null ? null : blocks(options.only(), missing);
        Set<Block> except = blocks(options.except(), missing);
        Map<Block, Palette> given = new HashMap<>();
        for (VeinSpec.RockOre entry : options.given()) {
            Palette palette = Palette.parse(entry.ore(), Blocks.STONE);
            missing.addAll(palette.unknown());
            // With no known block left, the vein's own ore is better than the fallback's stone.
            if (palette.fallback() == null) {
                blocks(List.of(entry.rock()), missing).forEach(rock -> given.put(rock, palette));
            }
        }

        Map<Block, Map<Block, Block>> matched = new HashMap<>();
        if (!rocks.isEmpty()) {
            if (options.match()) {
                for (Block block : ore.blocks()) findVariants(block, matched, given.keySet(), report);
            }
            if (!missing.isEmpty()) report.warnAboutVein("rocks not in this game, left out: " + String.join(", ", missing));
            if (only != null && only.isEmpty()) report.warnAboutVein("none of its rocks is in this game, so it never generates");
        }
        return new RockRules(rocks, only, except, given, matched);
    }

    /** Adds the ore's own block in each rock to {@code matched}, and reports what was found. */
    private void findVariants(Block ore, Map<Block, Map<Block, Block>> matched, Set<Block> given, VeinReport report) {
        Map<String, String> oreByRock = new LinkedHashMap<>();
        List<String> ambiguous = new ArrayList<>();
        // The longest rock name last, to win: "mineralogy_marble" is more precise than "marble".
        rockMatch().variants(id(ore)).entrySet().stream()
                .sorted(Comparator.comparing(found -> found.getKey().length()))
                .forEach(found -> {
                    RockMatch.Variant variant = found.getValue();
                    for (String rock : variant.rocks()) {
                        matched.computeIfAbsent(block(rock), k -> new HashMap<>()).put(ore, block(variant.ore()));
                    }
                    oreByRock.put(found.getKey(), variant.ore());
                    if (variant.ambiguous()) ambiguous.add(found.getKey() + " (" + variant.ore() + " taken)");
                });

        boolean hasDeepslateOre = hasVariant(matched, Blocks.DEEPSLATE, ore);
        Set<String> without = new TreeSet<>();
        for (Block rock : rocks) {
            // As in RockRules, the deepslate ore stands in for the missing one in tuff.
            boolean covered = given.contains(rock) || hasVariant(matched, rock, ore)
                    || hasDeepslateOre && rock.defaultBlockState().is(BlockTags.DEEPSLATE_ORE_REPLACEABLES);
            if (!covered) without.add(id(rock));
        }
        report(ore, oreByRock, without, ambiguous, report);
    }

    private static boolean hasVariant(Map<Block, Map<Block, Block>> matched, Block rock, Block ore) {
        return matched.getOrDefault(rock, Map.of()).containsKey(ore);
    }

    private static void report(Block ore, Map<String, String> oreByRock, Set<String> without, List<String> ambiguous, VeinReport report) {
        if (oreByRock.size() > SHOWN || without.size() > SHOWN) {
            String everything = id(ore) + ", every rock: " + oreByRock + "; the same block in " + without;
            if (LOGGED.add(everything)) OreVeinTweaker.LOG.info(everything);
        }
        List<String> pairs = oreByRock.entrySet().stream().map(e -> e.getKey() + " = " + e.getValue()).toList();
        report.info(id(ore) + " has its own block in " + pairs.size() + " rocks: " + firstOf(pairs)
                + "; the same block in: " + firstOf(without));
        if (!ambiguous.isEmpty()) report.warnAboutVein("several blocks fit, say which with ore_by_rock: " + firstOf(ambiguous));
    }

    private static String firstOf(Collection<String> names) {
        if (names.isEmpty()) return "none";
        String first = String.join(", ", names.stream().limit(SHOWN).toList());
        return names.size() > SHOWN ? first + " and " + (names.size() - SHOWN) + " more" : first;
    }

    private RockMatch rockMatch() {
        if (rockMatch == null) {
            Map<String, List<String>> tagsByBlock = new HashMap<>();
            for (Block block : BuiltInRegistries.BLOCK) {
                tagsByBlock.put(id(block), block.builtInRegistryHolder().tags().map(tag -> tag.location().toString()).toList());
            }
            rockMatch = new RockMatch(tagsByBlock.keySet(), tagsByBlock::get, rocks.stream().map(Rocks::id).toList());
        }
        return rockMatch;
    }

    private static Set<Block> blocks(List<String> idsAndTags, List<String> missing) {
        Set<Block> blocks = new HashSet<>();
        for (String name : idsAndTags) {
            Set<Block> found = name.startsWith("#") ? blocksIn(name.substring(1))
                    : BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(name)).map(Set::of).orElse(Set.of());
            if (found.isEmpty()) missing.add(name);
            blocks.addAll(found);
        }
        return blocks;
    }

    private static Set<Block> blocksIn(String tag) {
        Set<Block> blocks = new HashSet<>();
        for (Holder<Block> holder : BuiltInRegistries.BLOCK.getTagOrEmpty(TagKey.create(Registries.BLOCK, ResourceLocation.tryParse(tag)))) {
            blocks.add(holder.value());
        }
        return blocks;
    }

    private static Block block(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse(id));
    }

    private static String id(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).toString();
    }
}
