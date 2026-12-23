package dev.drimoz.oreveintweaker;

import com.electronwill.nightconfig.core.Config;
import com.electronwill.nightconfig.core.file.FileConfig;
import com.electronwill.nightconfig.toml.TomlFormat;
import net.minecraftforge.fml.loading.FMLPaths;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

/**
 * The player's files: one vein each in config/oreveintweaker/veins/, one shape each in shapes/. A file that is wrong
 * is skipped and reported, never half-applied. Files starting with '_' are ignored.
 */
final class VeinFiles {
    static final String VEIN_EXAMPLE = "/oreveintweaker_examples/vein.toml";
    static final String SHAPE_EXAMPLE = "/oreveintweaker_examples/shape.toml";
    private static final String EXTENSION = ".toml";

    /** @param errors what was skipped, and why */
    record Result(List<VeinSpec> specs, List<String> errors) {}

    private VeinFiles() {}

    /** Everything of this mod's that is not the main config file. */
    static Path configFolder() {
        return FMLPaths.CONFIGDIR.get().resolve(OreVeinTweaker.MOD_ID);
    }

    static Path veinFolder() {
        return configFolder().resolve("veins");
    }

    static Result load() {
        List<VeinSpec> specs = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        Map<String, VeinShape> shapes = VeinShape.builtInByName();
        readFolder(configFolder().resolve("shapes"), SHAPE_EXAMPLE, "shapes/", errors, (name, config) -> {
            VeinFileParser.parseShape(name, config, shapes)
                    .forEach(note -> errors.add("option of shapes/" + name + ".toml: " + note));
        });
        readFolder(veinFolder(), VEIN_EXAMPLE, "", errors,
                (name, config) -> specs.add(VeinFileParser.parseVein(name, config, shapes)));
        return new Result(specs, errors);
    }

    private static void readFolder(Path folder, String example, String errorPrefix, List<String> errors,
                                   BiConsumer<String, Config> reader) {
        List<Path> files;
        try {
            Files.createDirectories(folder);
            writeExample(folder.resolve("_example.toml"), example);
            files = tomlFiles(folder);
        } catch (IOException e) {
            errors.add("cannot read " + folder + ": " + e.getMessage());
            return;
        }
        for (Path file : files) {
            String fileName = file.getFileName().toString();
            String name = fileName.substring(0, fileName.length() - EXTENSION.length());
            try (FileConfig config = FileConfig.of(file, TomlFormat.instance())) {
                config.load();
                reader.accept(name, config);
            } catch (Exception e) {
                errors.add(errorPrefix + fileName + ": " + e.getMessage());
            }
        }
    }

    private static List<Path> tomlFiles(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> {
                String name = file.getFileName().toString();
                return name.endsWith(EXTENSION) && !name.startsWith("_");
            }).sorted().toList();
        }
    }

    /** Rewritten when it differs, so that it always shows the options of the installed version. */
    private static void writeExample(Path file, String resource) {
        try {
            byte[] example = readExample(resource);
            if (!Files.exists(file) || !Arrays.equals(Files.readAllBytes(file), example)) Files.write(file, example);
        } catch (IOException e) {
            // The veins do not need it: a read-only config folder must not turn them off.
            OreVeinTweaker.LOG.warn("Cannot write {}: {}", file, e.toString());
        }
    }

    static byte[] readExample(String resource) throws IOException {
        try (InputStream in = VeinFiles.class.getResourceAsStream(resource)) {
            if (in == null) throw new IOException(resource + " is missing from the mod");
            return in.readAllBytes();
        }
    }
}
