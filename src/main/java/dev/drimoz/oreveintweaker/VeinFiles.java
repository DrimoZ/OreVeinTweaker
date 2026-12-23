package dev.drimoz.oreveintweaker;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import com.electronwill.nightconfig.toml.TomlFormat;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * Veins of your own, one TOML file each in config/oreveintweaker/veins/: as many as you want, where the
 * config file itself only has three slots. The keys are the ones of an [extra_N] section.
 * Their shapes are files too, in config/oreveintweaker/shapes/.
 * A file that is wrong is skipped and reported, never half-applied; files starting with '_' are ignored.
 */
final class VeinFiles {
    /**
     * @param mix          the percentages, null when the file has none (oreAmount and rawAmount then)
     * @param oreDeepslate null when absent
     * @param filler       null when absent: the rock stays
     * @param dimensions   null when absent (where vanilla veins are); ids or "*"
     * @param near         null when absent; a vein's name, "copper" or "iron"
     * @param rock         null when no option asks for the rock: the vein is placed in the noise stage
     * @param notes        warnings for the reload report
     */
    record Spec(String name, String seed, boolean enabled, double size, double frequency, double oreAmount, double rawAmount,
                VeinRules.Mix mix, String ore, String oreDeepslate, String raw, String filler, int minY, int maxY, VeinShape shape,
                List<String> dimensions, List<String> biomes, List<String> exceptBiomes, String near, RockSpec rock, List<String> notes) {}

    /**
     * @param only  null = every rock
     * @param given "rock = ore" entries
     */
    record RockSpec(boolean match, List<String> only, List<String> except, List<String> given) {}

    // A key outside this list is reported, not fatal: an old file with a stray key keeps generating.
    private static final List<String> KEYS = List.of("enabled", "seed", "size", "frequency", "ore_amount", "raw_block_amount",
            "ore", "ore_deepslate", "raw_block", "filler", "min_y", "max_y", "shape", "dimensions", "biomes", "except_biomes", "near",
            "ore_percent", "raw_percent", "ore_layout", "match_rock", "ore_by_rock", "rocks", "except_rocks",
            "stretch", "thickness", "fill", "hollow", "holes", "fade");
    private static final List<String> SHAPE_KEYS = KEYS.subList(KEYS.indexOf("stretch"), KEYS.size());

    /** Far past any use (270 is all the rock); a bound only so that a typo is caught. */
    static final double MAX_SIZE = 100;

    record Result(List<Spec> specs, List<String> errors) {}

    private static final String EXAMPLE = """
            # Every option a vein file can hold. Copy this file, remove the leading '_' from the name, and edit
            # the copy: one file = one kind of vein. Only `ore`, `min_y` and `max_y` are required.
            # The options that start with "# " are off: remove it to use one.
            # Run /oreveintweaker reload (or restart) to apply. Only chunks generated afterwards change.
            # Files starting with '_' are ignored, so this one never does anything. It is rewritten at every
            # start, so it always lists the options of the installed version: edits to it are lost.

            # Set to false, this vein is ignored.
            enabled = true

            # ---- How big, how many ----

            # The size of each vein: 1.0 = vanilla copper's veins, 2 = each vein twice the blocks. Up to 100.
            size = 1.0
            # How many veins: 1.0 = as many as vanilla copper, 10 = ten times as many, 0.1 = one in ten.
            # The blocks are frequency x size times vanilla copper's. Past 4.5 the ribbons get fatter to hold
            # them; around 270, all the rock is vein. /oreveintweaker reload gives the counts.
            frequency = 1.0
            # Heights, any range.
            min_y = -60
            max_y = 40

            # ---- Blocks ----

            # Any block id from any mod. Several blocks make a palette: "block*weight, block*weight", the
            # weight being 1 when left out. "minecraft:copper_ore*3, minecraft:iron_ore" is 3 copper for 1 iron.
            ore = "minecraft:emerald_ore*3, minecraft:diamond_ore"
            # The ore in deepslate, as vanilla does - this list below Y 0, a mix from Y 0 to 8, `ore` above.
            # Left out, `ore` is used at every height.
            # ore_deepslate = "minecraft:deepslate_emerald_ore*3, minecraft:deepslate_diamond_ore"
            # Left out, the raw blocks are made of the `ore` block.
            # raw_block = "minecraft:raw_gold_block"
            # What the ore sits in. Left out, the rock that is there stays: another mod's rocks, too.
            filler = "minecraft:calcite"

            # What the vein is made of, in percent of its blocks. The filler is the rest: 75 here.
            # Vanilla's veins are about 20 ore and 0.4 raw.
            ore_percent = 24
            raw_percent = 1
            # Where the ore is: "vanilla" (richer in the middle of the vein), "even" (the same everywhere) or
            # "core" (all the ore in the heart of the ribbons, the filler around it).
            # ore_layout = "core"

            # ---- Shape ----

            # "ribbon" - vanilla's: thin ribbons winding through a zone
            # "column" - the ribbons stretched upright: pillars, 3x taller and 2x thinner
            # "layer"  - the ribbons stretched flat: wide sheets, 3x wider and 2x flatter
            # "mass"   - no ribbons: solid blobs that fill the zone, fewer and smaller for the same `size`
            # or the name of a file of yours in config/oreveintweaker/shapes/. `size` means the same for all.
            shape = "ribbon"
            # Any value of a shape can be changed for this vein alone: shapes/_example.toml explains them.
            # thickness = 2

            # ---- Rock ----

            # Uses the ore's own block for the rock it is in, when there is one: with ore = "kubejs:tin_ore",
            # "kubejs:marble_tin_ore" in marble. It is found by the names and tags of the blocks, any mod's;
            # /oreveintweaker reload shows what was found.
            # match_rock = true
            # The ones it did not find, or not the right one: "rock = ore".
            # ore_by_rock = ["minecraft:tuff = minecraft:deepslate_emerald_ore"]
            # Only these rocks hold the vein, by id or #tag, and never those.
            # rocks = ["minecraft:deepslate", "#minecraft:base_stone_overworld"]
            # except_rocks = ["minecraft:andesite"]

            # ---- Where ----

            # The dimensions the vein generates in, by id, or ["*"] for every one. Left out, the vein goes
            # where vanilla makes its large veins: the Overworld. A dimension needs a normal terrain generator
            # (not superflat or void); in the Nether the vein is in the netherrack, in the End in the end stone.
            # dimensions = ["minecraft:overworld", "minecraft:the_nether"]

            # The biomes the vein generates in, by id or #tag (a tag covers every mod's biomes of a kind:
            # "#forge:is_desert"). Underground, the biome is the one F3 shows there, often a cave biome
            # (dripstone_caves, lush_caves, deep_dark). Left out, every biome.
            # biomes = ["#minecraft:is_mountain", "minecraft:meadow"]
            # The biomes the vein never generates in, same format. Wins over `biomes`.
            # except_biomes = ["minecraft:deep_dark"]

            # The vein only generates inside the zones of another vein - the name of its file (without .toml),
            # or "copper" / "iron" for vanilla's - so the two mix, like anthracite in coal.
            # This vein keeps its own ribbons, shape, blocks and size: `near` only limits where it can be.
            # The other vein must not have a `near` of its own.
            # near = "coal"

            # The vein's own ribbons and rolls come from this text (the file name when left out), so renaming
            # the file changes nothing. Change it to try other ribbons; two veins with the same seed lie on
            # top of each other.
            # seed = "example"
            """;

    private static final String SHAPE_EXAMPLE = """
            # A shape of your own. Copy this file, remove the leading '_' from the name, and edit the copy: the
            # shape has the file's name, "tube" for tube.toml, to write in a vein file: shape = "tube".
            # /oreveintweaker reload applies it. Every option can be left out: vanilla's value is given each
            # time. A file named ribbon, column, layer or mass replaces that shape. Rewritten at every start.
            #
            # A vein is a zone, and ribbons winding through it. `size` in the vein file is the vein's blocks,
            # whatever the shape: fuller ribbons give a smaller zone, not more blocks.

            # How much bigger the vein is along each axis: [x, y, z], y is up. Vanilla: [1, 1, 1].
            # [0.5, 3, 0.5] is "column", [3, 0.5, 3] is "layer", [4, 4, 0.5] makes walls.
            stretch = [1, 4, 1]

            # How thick the ribbons are, 1 = vanilla's. Thicker ones are longer too, and fewer.
            thickness = 2

            # The part of the zone that the ribbons take: 0.037 = vanilla, 1 = all of it (no ribbons, as "mass").
            fill = 0.3

            # The part of a ribbon's width left empty in its middle: 0 = vanilla, 0.6 = a tube.
            hollow = 0.6

            # The part of the blocks left out at random: 0.3 = vanilla, 0 = solid.
            holes = 0

            # Over how many blocks the vein thins out at the top and bottom of its heights: 20 = vanilla, 0 = cut.
            fade = 5
            """;

    private VeinFiles() {}

    static Path dir() {
        return FMLPaths.CONFIGDIR.get().resolve(OreVeinTweaker.MOD_ID).resolve("veins");
    }

    static Result load() {
        List<Spec> specs = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Map<String, VeinShape> shapes = builtIn();
        read(dir().resolveSibling("shapes"), SHAPE_EXAMPLE, "shapes/", errors, (name, c) -> {
            List<String> notes = unknown(c, SHAPE_KEYS);
            // A file named after a built-in shape starts from it: column.toml can change its thickness alone.
            shapes.put(name, shape(c, shapes.getOrDefault(name, VeinShape.RIBBON), name));
            notes.forEach(n -> errors.add("option of shapes/" + name + ".toml: " + n));
        });
        read(dir(), EXAMPLE, "", errors, (name, c) -> specs.add(parse(name, c, shapes)));
        return new Result(specs, errors);
    }

    private static Map<String, VeinShape> builtIn() {
        Map<String, VeinShape> shapes = new LinkedHashMap<>();
        VeinShape.BUILT_IN.forEach(s -> shapes.put(s.name(), s));
        return shapes;
    }

    private static void read(Path dir, String exampleText, String prefix, List<String> errors, BiConsumer<String, Config> each) {
        try {
            Files.createDirectories(dir);
            // Rewritten, not only created: written once, it never showed the options added by an update.
            Path example = dir.resolve("_example.toml");
            if (!Files.exists(example) || !Files.readString(example).equals(exampleText)) Files.writeString(example, exampleText);
            List<Path> files;
            try (Stream<Path> s = Files.list(dir)) {
                files = s.filter(p -> p.getFileName().toString().endsWith(".toml")
                        && !p.getFileName().toString().startsWith("_")).sorted().toList();
            }
            for (Path p : files) {
                String name = p.getFileName().toString().replaceFirst("\\.toml$", "");
                try (FileConfig c = FileConfig.of(p, TomlFormat.instance())) {
                    c.load();
                    each.accept(name, c);
                } catch (Exception e) {
                    errors.add(prefix + name + ".toml: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            errors.add("cannot read " + dir + ": " + e.getMessage());
        }
    }

    /**
     * Dev check of the examples of the wiki, by the parser the game uses: what is wrong with this file, or null.
     * Shapes of the same page are added to {@code shapes}.
     */
    static String check(String name, String toml, boolean isShape, Map<String, VeinShape> shapes) {
        try {
            Config c = TomlFormat.instance().createParser().parse(toml);
            List<String> notes = isShape ? unknown(c, SHAPE_KEYS) : null;
            if (isShape) shapes.put(name, shape(c, shapes.getOrDefault(name, VeinShape.RIBBON), name));
            else notes = parse(name, c, shapes).notes();
            return notes.isEmpty() ? null : String.join("; ", notes);
        } catch (Exception e) {
            return e.getMessage();
        }
    }

    static Map<String, String> examples() {
        return Map.of("veins", EXAMPLE, "shapes", SHAPE_EXAMPLE);
    }

    static Map<String, VeinShape> shapesForCheck() {
        return builtIn();
    }

    private static List<String> unknown(Config c, List<String> known) {
        // Without this, a misspelt option was silently ignored and the vein generated without it.
        List<String> notes = new ArrayList<>();
        for (String key : c.valueMap().keySet()) {
            if (!known.contains(key)) notes.add("unknown option '" + key + "', ignored (see _example.toml)");
        }
        return notes;
    }

    private static Spec parse(String name, Config c, Map<String, VeinShape> shapes) {
        Object enabled = get(c, "enabled");
        if (enabled != null && !(enabled instanceof Boolean)) throw new IllegalArgumentException("enabled must be true or false");
        int minY = integer(c, "min_y"), maxY = integer(c, "max_y");
        if (maxY < minY) throw new IllegalArgumentException("max_y is below min_y");
        Object seed = get(c, "seed");
        if (seed != null && !(seed instanceof String)) throw new IllegalArgumentException("seed must be a text, like \"zinc\"");
        Object near = get(c, "near");
        if (near != null && !(near instanceof String)) {
            throw new IllegalArgumentException("near must be the name of another vein file, or \"copper\" or \"iron\"");
        }
        double size = num(c, "size", 1, 0, MAX_SIZE), frequency = num(c, "frequency", 1, 0.1, 100);
        List<String> notes = unknown(c, KEYS);
        double oreAmount = num(c, "ore_amount", 1, 0, VeinConfig.MAX_ORE_AMOUNT);
        double rawAmount = num(c, "raw_block_amount", 1, 0, VeinConfig.MAX_RAW_AMOUNT);
        VeinRules.Mix mix = mix(c, oreAmount, rawAmount, notes);
        VeinShape shape = shape(c, shapes);
        if (shape.fill() >= 1 && shape.hollow() > 0) notes.add("hollow needs ribbons: it does nothing with fill = 1");
        return new Spec(name, seed == null ? name : ((String) seed).trim(), enabled == null || (Boolean) enabled,
                size, frequency, oreAmount, rawAmount, mix,
                palette(c, "ore", true), palette(c, "ore_deepslate", false), palette(c, "raw_block", false),
                palette(c, "filler", false), minY, maxY, shape, ids(c, "dimensions"), ids(c, "biomes"), ids(c, "except_biomes"),
                near == null ? null : ((String) near).trim().replaceFirst("\\.toml$", ""), rock(c), notes);
    }

    /**
     * An option's value, null when absent - or written empty: `near = ""` or `biomes = []` once dropped the
     * whole vein with an error, when the player only meant "none".
     */
    private static Object get(Config c, String key) {
        Object v = c.get(key);
        if (v instanceof String s && s.isBlank() || v instanceof List<?> l && l.isEmpty()) return null;
        return v;
    }

    /** The percentages, or null when the file has none and ore_amount decides. */
    private static VeinRules.Mix mix(Config c, double oreAmount, double rawAmount, List<String> notes) {
        Object ore = get(c, "ore_percent"), raw = get(c, "raw_percent"), layout = get(c, "ore_layout");
        if (ore == null && raw == null && layout == null) return null;
        VeinRules.Layout l = VeinRules.Layout.VANILLA;
        if (layout != null) {
            l = Arrays.stream(VeinRules.Layout.values()).filter(v -> v.name().equalsIgnoreCase(String.valueOf(layout).trim())).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("ore_layout must be \"vanilla\", \"even\" or \"core\""));
        }
        // What ore_amount and raw_block_amount give, for the part the file does not say: 1 is 20% ore, 2 raw in 100 of it.
        double all = Math.min(1, 0.2 * oreAmount), rawOfAll = Math.min(1, 0.02 * rawAmount);
        double r = num(c, "raw_percent", ore != null ? 0 : all * rawOfAll * 100, 0, 100) / 100;
        double o = num(c, "ore_percent", Math.max(0, all - r) * 100, 0, 100) / 100;
        if (ore != null && get(c, "ore_amount") != null) notes.add("ore_percent and ore_amount: ore_percent is used");
        if (raw != null && get(c, "raw_block_amount") != null) notes.add("raw_percent and raw_block_amount: raw_percent is used");
        if (o + r > 1) {
            notes.add("ore_percent + raw_percent is over 100: brought down to it");
            double sum = o + r;
            o /= sum;
            r /= sum;
        }
        return new VeinRules.Mix(l, o, r);
    }

    /** The vein's shape by name, with the values the vein changes for itself. */
    private static VeinShape shape(Config c, Map<String, VeinShape> shapes) {
        Object v = get(c, "shape");
        String name = v == null ? "ribbon" : String.valueOf(v).trim();
        VeinShape s = shapes.get(name);
        if (s == null) s = shapes.get(name.toLowerCase(Locale.ROOT));
        if (s == null) {
            throw new IllegalArgumentException("no shape named \"" + name + "\", only " + String.join(", ", shapes.keySet())
                    + " (a file that is wrong in shapes/ is not one)");
        }
        return SHAPE_KEYS.stream().allMatch(k -> get(c, k) == null) ? s : shape(c, s, s.name());
    }

    private static VeinShape shape(Config c, VeinShape base, String name) {
        double[] stretch = {base.x(), base.y(), base.z()};
        Object v = get(c, "stretch");
        if (v != null) {
            if (!(v instanceof List<?> l) || l.size() != 3 || !l.stream().allMatch(o -> o instanceof Number n
                    && n.doubleValue() >= 0.05 && n.doubleValue() <= 20)) {
                throw new IllegalArgumentException("stretch must be three numbers from 0.05 to 20, [x, y, z]");
            }
            for (int i = 0; i < 3; i++) stretch[i] = ((Number) l.get(i)).doubleValue();
        }
        return new VeinShape(name, stretch[0], stretch[1], stretch[2], num(c, "thickness", base.thickness(), 0.1, 20),
                num(c, "fill", base.fill(), 0.001, 1), num(c, "hollow", base.hollow(), 0, 0.95), num(c, "holes", base.holes(), 0, 0.95),
                (int) num(c, "fade", base.fade(), 0, 500));
    }

    private static RockSpec rock(Config c) {
        Object match = get(c, "match_rock");
        if (match != null && !(match instanceof Boolean)) throw new IllegalArgumentException("match_rock must be true or false");
        List<String> only = rockIds(c, "rocks"), except = rockIds(c, "except_rocks"), given = strings(c, "ore_by_rock");
        for (String s : given == null ? List.<String>of() : given) {
            int eq = s.indexOf('=');
            if (eq < 0 || !rockId(s.substring(0, eq).trim()) || !Palette.valid(s.substring(eq + 1))) {
                throw new IllegalArgumentException("ore_by_rock: '" + s + "' is not \"rock = ore\", like \"minecraft:tuff = minecraft:coal_ore\"");
            }
        }
        if (!Boolean.TRUE.equals(match) && only == null && except == null && given == null) return null;
        return new RockSpec(Boolean.TRUE.equals(match), only, except == null ? List.of() : except, given == null ? List.of() : given);
    }

    private static List<String> rockIds(Config c, String key) {
        List<String> list = strings(c, key);
        for (String s : list == null ? List.<String>of() : list) {
            if (!rockId(s)) throw new IllegalArgumentException(key + ": '" + s + "' is not a block id or #tag like \"minecraft:tuff\"");
        }
        return list;
    }

    private static boolean rockId(String s) {
        return !s.isBlank() && ResourceLocation.tryParse(s.startsWith("#") ? s.substring(1) : s) != null;
    }

    private static List<String> strings(Config c, String key) {
        Object v = get(c, key);
        if (v == null) return null;
        return (v instanceof List<?> l ? l : List.of(v)).stream().map(o -> String.valueOf(o).trim()).toList();
    }

    /**
     * A list of ids (or one id) - "*" for every dimension, #tags for biomes - or null when absent. Names that
     * this world lacks are only known once it is loaded: VeinRules.checkWorld reports them.
     */
    private static List<String> ids(Config c, String key) {
        Object v = get(c, key);
        if (v == null) return null;
        boolean dims = key.equals("dimensions");
        List<?> raw = v instanceof List<?> l ? l : List.of(v);
        List<String> out = new ArrayList<>();
        for (Object o : raw) {
            String s = String.valueOf(o).trim();
            if (!VeinRules.Bounds.valid(s, dims)) {
                throw new IllegalArgumentException(key + ": '" + s + "' is not "
                        + (dims ? "a dimension id like \"minecraft:the_nether\"" : "a biome id or #tag like \"minecraft:desert\""));
            }
            // "the_nether" alone means minecraft's, like everywhere else in the game.
            String tag = s.startsWith("#") ? "#" : "";
            out.add(s.equals("*") ? s : tag + ResourceLocation.tryParse(s.substring(tag.length())));
        }
        return out;
    }

    private static double num(Config c, String key, double def, double min, double max) {
        Object v = get(c, key);
        if (v == null) return def;
        if (!(v instanceof Number n)) throw new IllegalArgumentException(key + " must be a number");
        if (n.doubleValue() < min || n.doubleValue() > max) {
            throw new IllegalArgumentException(key + " must be between " + min + " and " + max);
        }
        return n.doubleValue();
    }

    private static int integer(Config c, String key) {
        Object v = get(c, key);
        if (!(v instanceof Number n)) throw new IllegalArgumentException(key + " is required (a whole number)");
        if (n.intValue() < -2032 || n.intValue() > 2031) throw new IllegalArgumentException(key + " must be between -2032 and 2031");
        return n.intValue();
    }

    /** A string, or a list of strings, written as one palette; null when optional and absent. */
    private static String palette(Config c, String key, boolean required) {
        Object v = get(c, key);
        if (v == null) {
            if (required) throw new IllegalArgumentException(key + " is required");
            return null;
        }
        String s = v instanceof List<?> l ? String.join(",", l.stream().map(String::valueOf).toList()) : String.valueOf(v);
        if (!Palette.valid(s)) throw new IllegalArgumentException(key + " is not a valid block (or \"block*weight, block\" list): " + s);
        return s;
    }
}
