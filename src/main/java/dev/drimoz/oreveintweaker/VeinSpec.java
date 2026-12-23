package dev.drimoz.oreveintweaker;

import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * A vein file, read and checked. A null value means the option is absent.
 *
 * @param mix        the percentages, null when the file uses ore_amount and raw_block_amount
 * @param dimensions ids or "*"
 * @param near       a vein's name, "copper" or "iron"
 * @param rock       null when no option asks about the rock
 * @param notes      warnings for the reload report
 */
record VeinSpec(String name, String seed, boolean enabled, double size, double frequency,
                double oreAmount, double rawAmount, @Nullable Vein.Mix mix,
                String ore, @Nullable String deepslateOre, @Nullable String raw, @Nullable String filler,
                int minY, int maxY, VeinShape shape,
                @Nullable List<String> dimensions, @Nullable List<String> biomes, @Nullable List<String> exceptBiomes,
                @Nullable String near, @Nullable RockOptions rock, List<String> notes) {
    /**
     * @param match `match_rock`
     * @param only  null = every rock
     * @param given `ore_by_rock`: the ore palette by rock id or #tag, in the file's order
     */
    record RockOptions(boolean match, @Nullable List<String> only, List<String> except, List<RockOre> given) {}

    record RockOre(String rock, String ore) {}
}
