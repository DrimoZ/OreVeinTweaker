package dev.drimoz.oreveintweaker;

import com.electronwill.nightconfig.core.Config;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Stream;

/** Reads the options of a vein or shape file. Throws IllegalArgumentException, with a text for the player, on a wrong value. */
final class VeinFileParser {
    /** Far past any use, as 270 is all the rock there is: only there to catch typos. */
    private static final double MAX_SIZE = 100;
    private static final int LOWEST_Y = -2032;
    private static final int HIGHEST_Y = 2031;

    private static final List<String> SHAPE_OPTIONS = List.of("stretch", "thickness", "fill", "hollow", "holes", "fade");
    /** A vein can change any value of its shape, so it takes the shape options too. */
    private static final List<String> VEIN_OPTIONS = Stream.concat(Stream.of(
            "enabled", "seed", "size", "frequency", "min_y", "max_y",
            "ore", "ore_deepslate", "raw_block", "filler",
            "ore_amount", "raw_block_amount", "ore_percent", "raw_percent", "ore_layout",
            "shape", "near", "dimensions", "biomes", "except_biomes",
            "match_rock", "ore_by_rock", "rocks", "except_rocks"), SHAPE_OPTIONS.stream()).toList();

    private VeinFileParser() {}

    static VeinSpec parseVein(String name, Config config, Map<String, VeinShape> shapes) {
        boolean enabled = bool(config, "enabled", true);
        int minY = height(config, "min_y");
        int maxY = height(config, "max_y");
        if (maxY < minY) throw new IllegalArgumentException("max_y is below min_y");
        String seed = text(config, "seed", "seed must be a text, like \"zinc\"");
        String near = text(config, "near", "near must be the name of another vein file, or \"copper\" or \"iron\"");
        double size = number(config, "size", 1, 0, MAX_SIZE);
        double frequency = number(config, "frequency", 1, 0.1, 100);
        double oreAmount = number(config, "ore_amount", 1, 0, VeinConfig.MAX_ORE_AMOUNT);
        double rawAmount = number(config, "raw_block_amount", 1, 0, VeinConfig.MAX_RAW_AMOUNT);

        List<String> notes = unknownOptions(config, VEIN_OPTIONS);
        Vein.Mix mix = mix(config, oreAmount, rawAmount, notes);
        VeinShape shape = shapeOfVein(config, shapes);
        if (shape.fill() >= 1 && shape.hollow() > 0) notes.add("hollow needs ribbons: it does nothing with fill = 1");

        String ore = palette(config, "ore");
        if (ore == null) throw new IllegalArgumentException("ore is required");
        return new VeinSpec(name, seed == null ? name : seed, enabled, size, frequency, oreAmount, rawAmount, mix,
                ore, palette(config, "ore_deepslate"), palette(config, "raw_block"), palette(config, "filler"),
                minY, maxY, shape, dimensions(config), biomes(config, "biomes"), biomes(config, "except_biomes"),
                near == null ? null : near.replaceFirst("\\.toml$", ""), rockOptions(config), notes);
    }

    /**
     * Adds the shape to {@code shapes}. A file named after a built-in shape starts from it, so that column.toml can
     * change nothing but its thickness.
     *
     * @return warnings
     */
    static List<String> parseShape(String name, Config config, Map<String, VeinShape> shapes) {
        shapes.put(name, withOptions(shapes.getOrDefault(name, VeinShape.RIBBON), name, config));
        return unknownOptions(config, SHAPE_OPTIONS);
    }

    private static List<String> unknownOptions(Config config, List<String> known) {
        List<String> notes = new ArrayList<>();
        for (String option : config.valueMap().keySet()) {
            if (!known.contains(option)) notes.add("unknown option '" + option + "', ignored (see _example.toml)");
        }
        return notes;
    }

    // ---- What the vein is made of ----

    /** The percentages, or null when the file has none and ore_amount decides. */
    @Nullable
    private static Vein.Mix mix(Config config, double oreAmount, double rawAmount, List<String> notes) {
        boolean hasOre = get(config, "ore_percent") != null;
        boolean hasRaw = get(config, "raw_percent") != null;
        Object layoutName = get(config, "ore_layout");
        if (!hasOre && !hasRaw && layoutName == null) return null;

        // What the file does not say comes from ore_amount and raw_block_amount: 20% ore, 2 raw blocks in 100 of it.
        double defaultTotal = Math.min(1, 0.2 * oreAmount);
        double defaultRaw = hasOre ? 0 : defaultTotal * Math.min(1, 0.02 * rawAmount);
        double raw = number(config, "raw_percent", defaultRaw * 100, 0, 100) / 100;
        double ore = number(config, "ore_percent", Math.max(0, defaultTotal - raw) * 100, 0, 100) / 100;

        if (hasOre && get(config, "ore_amount") != null) notes.add("ore_percent and ore_amount: ore_percent is used");
        if (hasRaw && get(config, "raw_block_amount") != null) notes.add("raw_percent and raw_block_amount: raw_percent is used");
        double total = ore + raw;
        if (total > 1) {
            notes.add("ore_percent + raw_percent is over 100: brought down to it");
            ore /= total;
            raw /= total;
        }
        return new Vein.Mix(layoutName == null ? Vein.Layout.VANILLA : layout(layoutName.toString().trim()), ore, raw);
    }

    private static Vein.Layout layout(String name) {
        for (Vein.Layout layout : Vein.Layout.values()) {
            if (layout.name().equalsIgnoreCase(name)) return layout;
        }
        throw new IllegalArgumentException("ore_layout must be \"vanilla\", \"even\" or \"core\"");
    }

    /** A block list, given as one text or as a list of texts. */
    @Nullable
    private static String palette(Config config, String option) {
        List<String> entries = texts(config, option);
        if (entries == null) return null;
        String palette = String.join(",", entries);
        if (!Palette.isValid(palette)) {
            throw new IllegalArgumentException(option + " is not a valid block (or \"block*weight, block\" list): " + palette);
        }
        return palette;
    }

    // ---- Shape ----

    private static VeinShape shapeOfVein(Config config, Map<String, VeinShape> shapes) {
        Object option = get(config, "shape");
        String name = option == null ? VeinShape.RIBBON.name() : option.toString().trim();
        VeinShape shape = shapes.getOrDefault(name, shapes.get(name.toLowerCase(Locale.ROOT)));
        if (shape == null) {
            throw new IllegalArgumentException("no shape named \"" + name + "\", only " + String.join(", ", shapes.keySet())
                    + " (a file that is wrong in shapes/ is not one)");
        }
        boolean changesShape = SHAPE_OPTIONS.stream().anyMatch(o -> get(config, o) != null);
        return changesShape ? withOptions(shape, shape.name(), config) : shape;
    }

    private static VeinShape withOptions(VeinShape base, String name, Config config) {
        double[] stretch = stretch(config, base);
        return new VeinShape(name, stretch[0], stretch[1], stretch[2],
                number(config, "thickness", base.thickness(), 0.1, 20),
                number(config, "fill", base.fill(), 0.001, 1),
                number(config, "hollow", base.hollow(), 0, 0.95),
                number(config, "holes", base.holes(), 0, 0.95),
                (int) number(config, "fade", base.fade(), 0, 500));
    }

    private static double[] stretch(Config config, VeinShape base) {
        Object option = get(config, "stretch");
        if (option == null) return new double[]{base.x(), base.y(), base.z()};
        boolean valid = option instanceof List<?> list && list.size() == 3
                && list.stream().allMatch(v -> v instanceof Number n && n.doubleValue() >= 0.05 && n.doubleValue() <= 20);
        if (!valid) throw new IllegalArgumentException("stretch must be three numbers from 0.05 to 20, [x, y, z]");
        return ((List<?>) option).stream().mapToDouble(v -> ((Number) v).doubleValue()).toArray();
    }

    // ---- Where ----

    @Nullable
    private static List<String> dimensions(Config config) {
        List<String> names = checked(config, "dimensions", VeinBounds::validDimension, "a dimension id like \"minecraft:the_nether\"");
        return names == null ? null : names.stream().map(name -> name.equals("*") ? name : withNamespace(name)).toList();
    }

    @Nullable
    private static List<String> biomes(Config config, String option) {
        List<String> names = checked(config, option, VeinBounds::validBiome, "a biome id or #tag like \"minecraft:desert\"");
        return names == null ? null : names.stream()
                .map(name -> name.startsWith("#") ? "#" + withNamespace(name.substring(1)) : withNamespace(name)).toList();
    }

    /** "the_nether" is minecraft's, like everywhere else in the game. */
    private static String withNamespace(String id) {
        return String.valueOf(ResourceLocation.tryParse(id));
    }

    @Nullable
    private static VeinSpec.RockOptions rockOptions(Config config) {
        boolean match = bool(config, "match_rock", false);
        String expected = "a block id or #tag like \"minecraft:tuff\"";
        List<String> only = checked(config, "rocks", VeinFileParser::isRock, expected);
        List<String> except = checked(config, "except_rocks", VeinFileParser::isRock, expected);
        List<String> given = texts(config, "ore_by_rock");
        if (!match && only == null && except == null && given == null) return null;
        return new VeinSpec.RockOptions(match, only, except == null ? List.of() : except,
                given == null ? List.of() : given.stream().map(VeinFileParser::rockOre).toList());
    }

    private static VeinSpec.RockOre rockOre(String entry) {
        String[] sides = entry.split("=", 2);
        if (sides.length < 2 || !isRock(sides[0].trim()) || !Palette.isValid(sides[1])) {
            throw new IllegalArgumentException("ore_by_rock: '" + entry + "' is not \"rock = ore\", like \"minecraft:tuff = minecraft:coal_ore\"");
        }
        return new VeinSpec.RockOre(sides[0].trim(), sides[1].trim());
    }

    private static boolean isRock(String id) {
        return !id.isBlank() && ResourceLocation.tryParse(id.startsWith("#") ? id.substring(1) : id) != null;
    }

    // ---- Reading a value ----

    /** Null when the option is absent or empty: `near = ""` and `biomes = []` mean none. */
    @Nullable
    private static Object get(Config config, String option) {
        Object value = config.get(option);
        if (value instanceof String text && text.isBlank()) return null;
        if (value instanceof List<?> list && list.isEmpty()) return null;
        return value;
    }

    private static boolean bool(Config config, String option, boolean absent) {
        Object value = get(config, option);
        if (value == null) return absent;
        if (value instanceof Boolean bool) return bool;
        throw new IllegalArgumentException(option + " must be true or false");
    }

    @Nullable
    private static String text(Config config, String option, String error) {
        Object value = get(config, option);
        if (value == null) return null;
        if (value instanceof String text) return text.trim();
        throw new IllegalArgumentException(error);
    }

    private static double number(Config config, String option, double absent, double min, double max) {
        Object value = get(config, option);
        if (value == null) return absent;
        if (!(value instanceof Number number)) throw new IllegalArgumentException(option + " must be a number");
        double result = number.doubleValue();
        // Written so that NaN, a valid TOML number, is refused too.
        if (!(result >= min && result <= max)) {
            throw new IllegalArgumentException(option + " must be between " + min + " and " + max);
        }
        return result;
    }

    private static int height(Config config, String option) {
        if (!(get(config, option) instanceof Number number)) {
            throw new IllegalArgumentException(option + " is required (a whole number)");
        }
        int y = number.intValue();
        if (y < LOWEST_Y || y > HIGHEST_Y) {
            throw new IllegalArgumentException(option + " must be between " + LOWEST_Y + " and " + HIGHEST_Y);
        }
        return y;
    }

    /** A list, or a single value, as texts. */
    @Nullable
    private static List<String> texts(Config config, String option) {
        Object value = get(config, option);
        if (value == null) return null;
        List<?> values = value instanceof List<?> list ? list : List.of(value);
        return values.stream().map(v -> String.valueOf(v).trim()).toList();
    }

    @Nullable
    private static List<String> checked(Config config, String option, Predicate<String> isValid, String expected) {
        List<String> values = texts(config, option);
        if (values == null) return null;
        for (String value : values) {
            if (!isValid.test(value)) throw new IllegalArgumentException(option + ": '" + value + "' is not " + expected);
        }
        return values;
    }
}
