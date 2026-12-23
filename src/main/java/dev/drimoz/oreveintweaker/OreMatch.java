package dev.drimoz.oreveintweaker;

import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Finds and groups ores by name and by tag. No Minecraft class, so that plain JUnit can test it. */
final class OreMatch {
    private static final String ORE_TAG = "ores/";

    /** What several ores add up to. */
    record Group(int ores, long blocks) {}

    private OreMatch() {}

    /** The names that are the text, with or without their namespace, or else all those that contain it. */
    static List<String> match(Set<String> names, String query) {
        String text = query.trim().toLowerCase(Locale.ROOT);
        List<String> exact = names.stream()
                .filter(name -> name.equalsIgnoreCase(text) || name.substring(name.indexOf(':') + 1).equalsIgnoreCase(text))
                .sorted().toList();
        if (!exact.isEmpty()) return exact;
        return names.stream().filter(name -> name.toLowerCase(Locale.ROOT).contains(text)).sorted().toList();
    }

    /**
     * What a block's tags say the ore is: "coal" for #c:ores/coal or #forge:ores/coal. With several such tags, the
     * alphabetically first one, so that a block never changes family.
     */
    @Nullable
    static String family(Collection<String> tagIds) {
        return tagIds.stream()
                .map(tag -> tag.substring(tag.indexOf(':') + 1))
                .filter(path -> path.startsWith(ORE_TAG))
                .map(path -> path.substring(ORE_TAG.length()))
                .filter(ore -> !ore.isEmpty() && !ore.contains("/"))
                .sorted().findFirst().orElse(null);
    }

    /** Adds up the names that are ores. The raw and storage blocks have no part in the share of ores. */
    static Group group(Collection<String> names, Set<String> ores, Map<String, Long> counts) {
        List<String> members = names.stream().filter(ores::contains).toList();
        return new Group(members.size(), members.stream().mapToLong(name -> counts.getOrDefault(name, 0L)).sum());
    }
}
