package dev.drimoz.oreveintweaker;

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
 * `match_rock`: which block is this ore in that rock ("minecraft:coal_ore" in marble is "kubejs:marble_coal_ore"),
 * from the names and tags of the blocks that exist. Two signs, checked on the tagged ores of 1180 mod jars: the
 * variant's name is the ore's with a rock's name put in it (right for 92% of them), and the tag
 * ores_in_ground/&lt;rock&gt;, which covers the rest. No Minecraft class: plain JUnit tests it.
 */
final class RockMatch {
    /**
     * @param rock      block ids that are the rock: every mod's marble
     * @param ore       the ore's block in it
     * @param ambiguous another block fits as well: worth a line in the report
     */
    record Variant(Set<String> rock, String ore, boolean ambiguous) {}

    private record Candidate(String ore, boolean named, boolean sameMod) {}

    // Mods shorten these in ore names, and the tags do not agree either: ores_in_ground/end and /end_stone.
    private static final Map<String, String> SHORT = Map.of("nether", "netherrack", "end", "end_stone", "endstone", "end_stone");
    private static final Set<String> NOT_A_NAME = Set.of("ore", "ores", "block");

    private final Collection<String> blocks;
    private final Function<String, Collection<String>> tags;
    /** Blocks by path, and by namespace_path: some packs write the rock's mod in the ore's name. */
    private final Map<String, Set<String>> byName = new HashMap<>();
    private final Set<String> rockNames = new HashSet<>(SHORT.keySet());

    /**
     * @param tags  a block's tag ids
     * @param rocks the blocks known to be rocks, to find the rock an ore's own name starts from
     */
    RockMatch(Collection<String> blocks, Function<String, Collection<String>> tags, Collection<String> rocks) {
        this.blocks = blocks;
        this.tags = tags;
        for (String id : blocks) {
            byName.computeIfAbsent(name(id), k -> new HashSet<>()).add(id);
            byName.computeIfAbsent(mod(id) + "_" + name(id), k -> new HashSet<>()).add(id);
        }
        rockNames.addAll(List.of("stone", "deepslate", "netherrack", "end_stone"));
        rocks.forEach(id -> rockNames.add(name(id)));
    }

    /** The ore's block in every rock it has one for, its own rock aside, by rock name. */
    Map<String, Variant> variants(String ore) {
        String base = name(ore), own = ground(ore), stripped = ownRock(base);
        if (stripped != null) {
            if (own == null) own = SHORT.getOrDefault(stripped, stripped);
            base = remove(base, stripped);
        }
        if (own == null) own = "stone";
        String family = OreMatch.family(tags.apply(ore)), mod = mod(ore);
        Map<String, List<Candidate>> found = new TreeMap<>();
        for (String id : blocks) {
            if (id.equals(ore)) continue;
            String put = inserted(name(id), base);
            if (put == null) continue;
            // Two families are two ores, whatever the names: another mod's ruby may be a different one.
            String f = OreMatch.family(tags.apply(id));
            if (family != null && f != null && !family.equals(f)) continue;
            String ground = ground(id), rock = null;
            boolean named = true;
            if (put.isEmpty()) {
                // The same name with no rock in it: its tag says which, else it is its mod's plain stone one.
                rock = ground != null ? ground : mod(id).equals(mod) ? "stone" : null;
            } else if (byName.containsKey(put)) {
                rock = put;
            } else if (ground != null && f != null && f.equals(family)) {
                // "other_tin_ore": no rock of that name, but the tag knows. Last choice, as "dense_" would pass too.
                rock = ground;
                named = false;
            }
            if (rock == null || rock.equals(own)) continue;
            found.computeIfAbsent(rock, k -> new ArrayList<>()).add(new Candidate(id, named, mod(id).equals(mod)));
        }
        Map<String, Variant> out = new TreeMap<>();
        Comparator<Candidate> better = Comparator.comparing((Candidate c) -> !c.named()).thenComparing(c -> !c.sameMod());
        found.forEach((rock, list) -> {
            Set<String> ids = byName.get(rock);
            if (ids == null) return;
            list.sort(better.thenComparing(Candidate::ore));
            boolean tie = list.size() > 1 && better.compare(list.get(0), list.get(1)) == 0;
            out.put(rock, new Variant(ids, list.get(0).ore(), tie));
        });
        return out;
    }

    /** The rock a tag says the ore is in: "netherrack" for #forge:ores_in_ground/netherrack, or null. */
    private String ground(String id) {
        return tags.apply(id).stream().map(t -> t.substring(t.indexOf(':') + 1))
                .filter(p -> p.startsWith("ores_in_ground/")).map(p -> p.substring(15)).map(p -> SHORT.getOrDefault(p, p))
                .sorted().findFirst().orElse(null);
    }

    /** The longest rock name in the ore's own ("deepslate" in deepslate_coal_ore), or null. */
    private String ownRock(String base) {
        String best = null;
        for (String r : rockNames) {
            if (!("_" + base + "_").contains("_" + r + "_") || best != null && r.length() <= best.length()) continue;
            // "rock_salt_ore" is the ore of rock salt, not some ore in it: a name must be left.
            if (!Arrays.stream(remove(base, r).split("_")).allMatch(w -> w.isEmpty() || NOT_A_NAME.contains(w))) best = r;
        }
        return best;
    }

    private static String remove(String name, String part) {
        String s = ("_" + name + "_").replaceFirst("_" + Pattern.quote(part) + "_", "_");
        return s.length() <= 2 ? "" : s.substring(1, s.length() - 1);
    }

    /**
     * What {@code name} has more than {@code base}, put in one place: "end_stone" in tin_end_ore for tin_ore, a
     * block's name when there is one. "" when they are equal, null when they do not differ that way.
     */
    private String inserted(String name, String base) {
        if (name.equals(base)) return "";
        int more = name.length() - base.length();
        if (more < 2 || base.isEmpty()) return null;
        String n = "_" + name + "_", b = "_" + base + "_", any = null;
        for (int i = 0; i < b.length(); i++) {
            if (b.charAt(i) != '_' || n.charAt(i) != '_' || !n.startsWith(b.substring(0, i)) || !n.endsWith(b.substring(i))) continue;
            String put = n.substring(i + 1, i + more);
            if (put.startsWith("in_")) put = put.substring(3);
            else if (put.endsWith("_in")) put = put.substring(0, put.length() - 3);
            put = SHORT.getOrDefault(put, put);
            if (byName.containsKey(put)) return put;
            any = put;
        }
        return any;
    }

    private static String mod(String id) {
        return id.substring(0, id.indexOf(':'));
    }

    private static String name(String id) {
        return id.substring(id.indexOf(':') + 1).replace('/', '_');
    }
}
