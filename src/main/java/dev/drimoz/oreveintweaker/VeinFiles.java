package dev.drimoz.oreveintweaker;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import com.electronwill.nightconfig.toml.TomlFormat;
import com.mojang.logging.LogUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Veins of your own, one TOML file each in config/oreveintweaker/veins/: as many as you want, where the
 * config file itself only has three slots. The keys are the ones of an [extra_N] section.
 * A file that is wrong is skipped and reported, never half-applied; files starting with '_' are ignored.
 */
final class VeinFiles {
    /**
     * @param oreDeepslate null when absent
     * @param dimensions   null when absent (where vanilla veins are); ids or "*"
     * @param near         null when absent; a vein's name, "copper" or "iron"
     * @param notes        warnings for the reload report
     */
    record Spec(String name, String seed, boolean enabled, double size, double frequency, double oreAmount, double rawAmount,
                String ore, String oreDeepslate, String raw, String filler, int minY, int maxY, VeinRules.Shape shape,
                List<String> dimensions, List<String> biomes, List<String> exceptBiomes, String near, List<String> notes) {}

    // A key outside this list is reported, not fatal: an old file with a stray key keeps generating.
    private static final List<String> KEYS = List.of("enabled", "seed", "size", "frequency", "ore_amount", "raw_block_amount",
            "ore", "ore_deepslate", "raw_block", "filler", "min_y", "max_y", "shape", "dimensions", "biomes", "except_biomes", "near");

    record Result(List<Spec> specs, List<String> errors) {}

    private static final String EXAMPLE = """
            # Every option a vein file can hold. Copy this file, remove the leading '_' from the name, and edit
            # the copy: one file = one kind of vein. Only `ore`, `filler`, `min_y` and `max_y` are required.
            # Run /oreveintweaker reload (or restart) to apply. Only chunks generated afterwards change.
            # Files starting with '_' are ignored, so this one never does anything. It is rewritten at every
            # start, so it always lists the options of the installed version: edits to it are lost.

            # false = this vein is ignored.
            enabled = true

            # The size of each vein: 1.0 = vanilla copper's veins, 2 = each vein twice the blocks.
            size = 1.0
            # How many veins: 1.0 = as many as vanilla copper, 10 = ten times as many, 0.1 = one in ten.
            # The blocks are frequency x size times vanilla copper's, at most 4.5 (nearly all the underground
            # is vein by then): many veins have to be small ones. /oreveintweaker reload gives the count.
            frequency = 1.0
            # 1.0 = vanilla (about 1 ore for 4 filler blocks). 0 = filler only, 5 = only ore.
            ore_amount = 1.0
            # 1.0 = vanilla (about 2 raw blocks per 100 ore). 0 = none, up to 50 (nearly all raw).
            raw_block_amount = 1.0

            # Blocks. Any block id from any mod. Several blocks make a palette: "block*weight, block*weight",
            # the weight being 1 when left out. "minecraft:copper_ore*3, minecraft:iron_ore" is 3 copper for 1 iron.
            ore = "minecraft:emerald_ore*3, minecraft:diamond_ore"
            # Optional: the ore in deepslate, as vanilla does - this list below Y 0, a mix from Y 0 to 8, `ore` above.
            # Left out, `ore` is used at every height.
            ore_deepslate = "minecraft:deepslate_emerald_ore*3, minecraft:deepslate_diamond_ore"
            # Optional: left out, the raw blocks are made of the `ore` block.
            raw_block = "minecraft:raw_gold_block"
            filler = "minecraft:calcite"

            # Optional: the vein's own ribbons and rolls come from this text (the file name when left out),
            # so renaming the file changes nothing. Change it to try other ribbons; two veins with the same
            # seed lie on top of each other.
            seed = "example"

            # Heights, any range. The vein thins out over the 20 blocks at each end, like vanilla ones.
            min_y = -60
            max_y = 40

            # Optional: the vein's shape, "ribbon" when left out. `size` means the same for every shape.
            #   "ribbon" - vanilla's: thin ribbons winding through a zone
            #   "column" - the ribbons stretched upright: pillars, 3x taller and 2x thinner
            #   "layer"  - the ribbons stretched flat: wide sheets, 3x wider and 2x flatter
            #   "mass"   - no ribbons: solid blobs that fill the zone, fewer and smaller for the same `size`
            shape = "ribbon"

            # Optional: the dimensions the vein generates in, by id, or ["*"] for every one. Left out, the vein
            # goes where vanilla makes its large veins: the Overworld. A dimension needs a normal terrain
            # generator (not superflat or void); in the Nether the vein is in the netherrack, in the End in
            # the end stone.
            dimensions = ["minecraft:overworld", "minecraft:the_nether"]

            # Optional: the biomes the vein generates in, by id or #tag (a tag covers every mod's biomes of a
            # kind: "#forge:is_desert"). Underground, the biome is the one F3 shows there, often a cave biome
            # (dripstone_caves, lush_caves, deep_dark). Left out, every biome.
            biomes = ["#minecraft:is_mountain", "minecraft:meadow"]
            # Optional: the biomes the vein never generates in, same format. Wins over `biomes`.
            except_biomes = ["minecraft:deep_dark"]

            # Optional: the vein only generates inside the zones of another vein - the name of its file
            # (without .toml), or "copper" / "iron" for vanilla's - so the two mix, like anthracite in coal.
            # This vein keeps its own ribbons, shape, blocks and size: `near` only limits where it can be.
            # The other vein must not have a `near` of its own. Left out, the vein goes anywhere.
            near = "coal"
            """;

    private VeinFiles() {}

    static Path dir() {
        return FMLPaths.CONFIGDIR.get().resolve(OreVeinTweaker.MOD_ID).resolve("veins");
    }

    static Result load() {
        List<Spec> specs = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Path dir = dir();
        try {
            Files.createDirectories(dir);
            // Rewritten, not only created: written once, it never showed the options added by an update.
            Path example = dir.resolve("_example.toml");
            if (!Files.exists(example) || !Files.readString(example).equals(EXAMPLE)) Files.writeString(example, EXAMPLE);
            List<Path> files;
            try (Stream<Path> s = Files.list(dir)) {
                files = s.filter(p -> p.getFileName().toString().endsWith(".toml")
                        && !p.getFileName().toString().startsWith("_")).sorted().toList();
            }
            for (Path p : files) {
                String name = p.getFileName().toString().replaceFirst("\\.toml$", "");
                try (FileConfig c = FileConfig.of(p, TomlFormat.instance())) {
                    c.load();
                    specs.add(parse(name, c));
                } catch (Exception e) {
                    errors.add(name + ".toml: " + e.getMessage());
                }
            }
        } catch (IOException e) {
            errors.add("cannot read " + dir + ": " + e.getMessage());
        }
        errors.forEach(e -> LogUtils.getLogger().warn("[{}] vein file skipped, {}", OreVeinTweaker.MOD_ID, e));
        return new Result(specs, errors);
    }

    private static Spec parse(String name, Config c) {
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
        double size = num(c, "size", 1, 0, VeinConfig.MAX_SIZE), frequency = num(c, "frequency", 1, 0.1, 100);
        // The volume is their product: past it, the zones cover the whole band and only grow into one another.
        if (size * frequency > VeinConfig.MAX_SIZE) {
            throw new IllegalArgumentException("frequency x size must be at most " + VeinConfig.MAX_SIZE
                    + ": with many veins, make each one smaller");
        }
        // Without this, a misspelt option was silently ignored and the vein generated without it.
        List<String> notes = new ArrayList<>();
        for (String key : c.valueMap().keySet()) {
            if (!KEYS.contains(key)) notes.add("unknown option '" + key + "', ignored (see _example.toml)");
        }
        return new Spec(name, seed == null ? name : ((String) seed).trim(), enabled == null || (Boolean) enabled,
                size, frequency, num(c, "ore_amount", 1, 0, VeinConfig.MAX_ORE_AMOUNT),
                num(c, "raw_block_amount", 1, 0, VeinConfig.MAX_RAW_AMOUNT),
                palette(c, "ore", true), palette(c, "ore_deepslate", false), palette(c, "raw_block", false),
                palette(c, "filler", true), minY, maxY, shape(c), ids(c, "dimensions"), ids(c, "biomes"), ids(c, "except_biomes"),
                near == null ? null : ((String) near).trim().replaceFirst("\\.toml$", ""), notes);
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

    private static VeinRules.Shape shape(Config c) {
        Object v = get(c, "shape");
        if (v == null) return VeinRules.Shape.RIBBON;
        for (VeinRules.Shape s : VeinRules.Shape.values()) {
            if (s.name().equalsIgnoreCase(String.valueOf(v).trim())) return s;
        }
        throw new IllegalArgumentException("shape must be \"ribbon\", \"column\", \"layer\" or \"mass\"");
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
