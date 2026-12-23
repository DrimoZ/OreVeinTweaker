package dev.drimoz.oreveintweaker;

import com.mojang.logging.LogUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Turns a vein file's rock options into the blocks of this game. Block tags are only known once a world's
 * datapacks are read: VeinCommand rebuilds the rules then, and at each /reload.
 */
final class Rocks {
    // What each mod loader and vanilla call rock. A tag that does not exist holds nothing.
    private static final List<String> TAGS = List.of("minecraft:base_stone_overworld", "minecraft:base_stone_nether",
            "minecraft:stone_ore_replaceables", "minecraft:deepslate_ore_replaceables", "forge:stone", "forge:netherrack",
            "forge:end_stones", "c:stones", "c:netherracks", "c:end_stones");
    // The same tags hold what is built, not found.
    private static final List<String> BUILT = List.of("polished", "cobbled", "cobblestone", "infested", "brick", "bricks", "tile", "tiles",
            "smooth", "chiseled", "cut");

    private static final int SHOWN = 8;
    /** What the log already has: the rules are built again at each reload. */
    private static final Set<String> LOGGED = java.util.concurrent.ConcurrentHashMap.newKeySet();

    private final Set<Block> rocks = new HashSet<>();
    private RockMatch match;

    Rocks() {
        for (String t : TAGS) {
            for (Block b : tagged(t)) {
                if (java.util.Arrays.stream(id(b).split("[:_/]")).noneMatch(BUILT::contains)) rocks.add(b);
            }
        }
    }

    /** @param lines what the reload report says of it: four spaces first for a warning */
    VeinRules.Host host(VeinFiles.RockSpec spec, Palette ore, List<String> lines) {
        List<String> missing = new ArrayList<>();
        Set<Block> only = spec.only() == null ? null : blocks(spec.only(), missing), except = blocks(spec.except(), missing);
        Map<Block, Palette> given = new HashMap<>();
        for (String s : spec.given()) {
            int eq = s.indexOf('=');
            Palette p = Palette.parse(s.substring(eq + 1).trim(), Blocks.STONE);
            missing.addAll(p.unknown());
            // Nothing left of the list: the ore as usual, rather than stone.
            if (p.fallback() == null) blocks(List.of(s.substring(0, eq).trim()), missing).forEach(b -> given.put(b, p));
        }
        Map<Block, Map<Block, Block>> matched = new HashMap<>();
        // Before a world is loaded there are no tags, so no rocks: nothing to say yet.
        boolean ready = !rocks.isEmpty();
        if (spec.match() && ready) match(ore, matched, given.keySet(), lines);
        if (ready && !missing.isEmpty()) lines.add("    rocks not in this game, left out: " + String.join(", ", missing));
        if (ready && only != null && only.isEmpty()) lines.add("    none of its rocks is in this game, so it never generates");
        return new VeinRules.Host(only, except, given, matched, rocks);
    }

    private void match(Palette ores, Map<Block, Map<Block, Block>> matched, Set<Block> given, List<String> lines) {
        if (match == null) {
            Map<String, List<String>> tags = new HashMap<>();
            for (Block b : BuiltInRegistries.BLOCK) {
                tags.put(id(b), b.builtInRegistryHolder().tags().map(t -> t.location().toString()).toList());
            }
            match = new RockMatch(tags.keySet(), tags::get, rocks.stream().map(Rocks::id).toList());
        }
        for (Block ore : ores.blocks()) {
            Map<String, String> pairs = new LinkedHashMap<>();
            List<String> unsure = new ArrayList<>();
            // The longest rock name last, to win: "mineralogy_marble" is more precise than "marble".
            match.variants(id(ore)).entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().length())).forEach(e -> {
                Block variant = BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse(e.getValue().ore()));
                for (String rock : e.getValue().rock()) {
                    matched.computeIfAbsent(BuiltInRegistries.BLOCK.get(ResourceLocation.tryParse(rock)), k -> new HashMap<>()).put(ore, variant);
                }
                pairs.put(e.getKey(), e.getValue().ore());
                if (e.getValue().ambiguous()) unsure.add(e.getKey() + " (" + e.getValue().ore() + " taken)");
            });
            Set<String> without = new TreeSet<>();
            boolean deep = matched.getOrDefault(Blocks.DEEPSLATE, Map.of()).containsKey(ore);
            for (Block r : rocks) {
                // Tuff takes the deepslate ore (VeinRules.Host.block).
                boolean own = matched.getOrDefault(r, Map.of()).containsKey(ore)
                        || deep && r.defaultBlockState().is(BlockTags.DEEPSLATE_ORE_REPLACEABLES);
                if (!given.contains(r) && !own) without.add(id(r));
            }
            // The report is cut for the chat; which rocks still need an ore_by_rock is only useful whole.
            String all = id(ore) + ", every rock: " + pairs + "; the same block in " + without;
            if ((pairs.size() > SHOWN || without.size() > SHOWN) && LOGGED.add(all)) LogUtils.getLogger().info("[{}] {}", OreVeinTweaker.MOD_ID, all);
            lines.add("  " + id(ore) + " has its own block in " + pairs.size() + " rocks: " + some(pairs.entrySet().stream()
                    .map(p -> p.getKey() + " = " + p.getValue()).toList()) + "; the same block in: " + some(List.copyOf(without)));
            if (!unsure.isEmpty()) lines.add("    several blocks fit, say which with ore_by_rock: " + some(unsure));
        }
    }

    /** The first ones: a pack can have a hundred rocks, and this goes to the chat. */
    private static String some(List<String> list) {
        return list.isEmpty() ? "none" : String.join(", ", list.subList(0, Math.min(SHOWN, list.size())))
                + (list.size() > SHOWN ? " and " + (list.size() - SHOWN) + " more" : "");
    }

    private static Set<Block> blocks(List<String> ids, List<String> missing) {
        Set<Block> out = new HashSet<>();
        for (String s : ids) {
            Set<Block> found = s.startsWith("#") ? tagged(s.substring(1))
                    : BuiltInRegistries.BLOCK.getOptional(ResourceLocation.tryParse(s)).map(Set::of).orElse(Set.of());
            if (found.isEmpty()) missing.add(s);
            out.addAll(found);
        }
        return out;
    }

    private static Set<Block> tagged(String tag) {
        TagKey<Block> key = TagKey.create(Registries.BLOCK, ResourceLocation.tryParse(tag));
        Set<Block> out = new HashSet<>();
        for (Block b : BuiltInRegistries.BLOCK) if (b.builtInRegistryHolder().is(key)) out.add(b);
        return out;
    }

    private static String id(Block b) {
        return BuiltInRegistries.BLOCK.getKey(b).toString();
    }
}
