package dev.drimoz.oreveintweaker;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * `match_rock`: finds an ore's own block in each rock ("kubejs:marble_coal_ore" for coal in marble) from the names and
 * tags of the blocks. The variant's name is the ore's with a rock's name put in it, which is right for 92% of the
 * tagged ores of 1180 mods, and the tag ores_in_ground/&lt;rock&gt; covers the others. No Minecraft class, so that
 * plain JUnit can test it.
 */
final class RockMatch {
    /**
     * @param rocks     the blocks that are this rock: every mod's marble
     * @param ore       the ore's block in it
     * @param ambiguous another block fits as well
     */
    record Variant(Set<String> rocks, String ore, boolean ambiguous) {}

    /** @param named the block's name says the rock, not only its tag */
    private record Candidate(String ore, boolean named, boolean sameMod) {
        /** The better first. Equal when only the alphabet can tell them apart. */
        static final Comparator<Candidate> ORDER = Comparator.comparing((Candidate c) -> !c.named).thenComparing(c -> !c.sameMod);
    }

    private static final String GROUND_TAG = "ores_in_ground/";
    /** What mods shorten in the names of ores, and in the tags. */
    private static final Map<String, String> FULL_NAMES = Map.of("nether", "netherrack", "end", "end_stone", "endstone", "end_stone");
    private static final Set<String> GENERIC_WORDS = Set.of("ore", "ores", "block");

    private final Collection<String> blocks;
    private final Function<String, Collection<String>> tagsOf;
    /** The blocks by name, and by mod_name, as some packs write the rock's mod in the ore's name. */
    private final Map<String, Set<String>> blocksByName = new HashMap<>();
    private final Set<String> rockNames = new HashSet<>(FULL_NAMES.keySet());

    /**
     * @param blocks every block id
     * @param tagsOf a block's tag ids
     * @param rocks  the ids of the blocks known to be rocks
     */
    RockMatch(Collection<String> blocks, Function<String, Collection<String>> tagsOf, Collection<String> rocks) {
        this.blocks = blocks;
        this.tagsOf = tagsOf;
        for (String id : blocks) {
            blocksByName.computeIfAbsent(name(id), k -> new HashSet<>()).add(id);
            blocksByName.computeIfAbsent(mod(id) + "_" + name(id), k -> new HashSet<>()).add(id);
        }
        rockNames.addAll(List.of("stone", "deepslate", "netherrack", "end_stone"));
        rocks.forEach(id -> rockNames.add(name(id)));
    }

    /** By rock name, the ore's block in every rock that has one. The rock the ore itself is in is left out. */
    Map<String, Variant> variants(String ore) {
        String baseName = name(ore);
        String ownRock = rockFromTags(ore);
        String rockInName = rockInName(baseName);
        if (rockInName != null) {
            if (ownRock == null) ownRock = FULL_NAMES.getOrDefault(rockInName, rockInName);
            baseName = without(baseName, rockInName);
        }
        if (ownRock == null) ownRock = "stone";

        Map<String, List<Candidate>> candidates = new TreeMap<>();
        String family = OreMatch.family(tagsOf.apply(ore));
        for (String block : blocks) {
            if (!block.equals(ore)) addCandidate(candidates, block, baseName, ownRock, family, mod(ore));
        }

        Map<String, Variant> variants = new TreeMap<>();
        candidates.forEach((rock, found) -> {
            Set<String> rocks = blocksByName.get(rock);
            if (rocks == null) return;
            found.sort(Candidate.ORDER.thenComparing(Candidate::ore));
            boolean ambiguous = found.size() > 1 && Candidate.ORDER.compare(found.get(0), found.get(1)) == 0;
            variants.put(rock, new Variant(rocks, found.get(0).ore(), ambiguous));
        });
        return variants;
    }

    /** Adds the block under its rock, if it is the ore {@code baseName} in another rock. */
    private void addCandidate(Map<String, List<Candidate>> candidates, String block, String baseName, String ownRock,
                              @Nullable String family, String oreMod) {
        String added = addedWords(name(block), baseName);
        if (added == null) return;
        // Two families are two ores, whatever the names: another mod's ruby may be another gem.
        String blockFamily = OreMatch.family(tagsOf.apply(block));
        if (family != null && blockFamily != null && !family.equals(blockFamily)) return;

        String taggedRock = rockFromTags(block);
        boolean sameMod = mod(block).equals(oreMod);
        boolean named = true;
        String rock = null;
        if (added.isEmpty()) {
            // The same name, without a rock. Untagged, it is the plain stone one of its own mod.
            if (taggedRock != null) rock = taggedRock;
            else if (sameMod) rock = "stone";
        } else if (blocksByName.containsKey(added)) {
            rock = added;
        } else if (taggedRock != null && blockFamily != null && blockFamily.equals(family)) {
            // "other_tin_ore" names no rock, but its tags do. "dense_tin_ore" passes here too, so it comes last.
            rock = taggedRock;
            named = false;
        }
        if (rock == null || rock.equals(ownRock)) return;
        candidates.computeIfAbsent(rock, k -> new ArrayList<>()).add(new Candidate(block, named, sameMod));
    }

    /** "netherrack" for a block tagged #forge:ores_in_ground/netherrack. */
    @Nullable
    private String rockFromTags(String block) {
        return tagsOf.apply(block).stream()
                .map(tag -> tag.substring(tag.indexOf(':') + 1))
                .filter(path -> path.startsWith(GROUND_TAG))
                .map(path -> path.substring(GROUND_TAG.length()))
                .map(rock -> FULL_NAMES.getOrDefault(rock, rock))
                .sorted().findFirst().orElse(null);
    }

    /** The longest rock name in an ore's name: "deepslate" in deepslate_coal_ore. */
    @Nullable
    private String rockInName(String oreName) {
        String longest = null;
        for (String rock : rockNames) {
            if (longest != null && rock.length() <= longest.length()) continue;
            if (!("_" + oreName + "_").contains("_" + rock + "_")) continue;
            // "rock_salt_ore" is the ore of rock salt, not an ore in it: something else has to be left.
            boolean namesAnOre = Arrays.stream(without(oreName, rock).split("_"))
                    .anyMatch(word -> !word.isEmpty() && !GENERIC_WORDS.contains(word));
            if (namesAnOre) longest = rock;
        }
        return longest;
    }

    private static String without(String name, String words) {
        String rest = ("_" + name + "_").replaceFirst("_" + Pattern.quote(words) + "_", "_");
        return rest.length() <= 2 ? "" : rest.substring(1, rest.length() - 1);
    }

    /**
     * The words that {@code name} has more than {@code baseName}, if they are all in one place: "end_stone" for
     * tin_end_ore and tin_ore. "" when the names are equal, null when they differ in another way.
     */
    @Nullable
    private String addedWords(String name, String baseName) {
        if (name.equals(baseName)) return "";
        int addedLength = name.length() - baseName.length();
        if (addedLength < 2 || baseName.isEmpty()) return null;

        // With "_" at both ends, words can be added at the start, between two words and at the end alike.
        String full = "_" + name + "_";
        String base = "_" + baseName + "_";
        String added = null;
        for (int i = 0; i < base.length(); i++) {
            boolean betweenWords = base.charAt(i) == '_' && full.charAt(i) == '_';
            if (!betweenWords || !full.startsWith(base.substring(0, i)) || !full.endsWith(base.substring(i))) continue;
            added = full.substring(i + 1, i + addedLength);
            if (added.startsWith("in_")) added = added.substring("in_".length());
            else if (added.endsWith("_in")) added = added.substring(0, added.length() - "_in".length());
            added = FULL_NAMES.getOrDefault(added, added);
            // A repeated word can fit in two places: the one that gives a block's name is right.
            if (blocksByName.containsKey(added)) return added;
        }
        return added;
    }

    private static String mod(String id) {
        return id.substring(0, id.indexOf(':'));
    }

    private static String name(String id) {
        return id.substring(id.indexOf(':') + 1).replace('/', '_');
    }
}
