package dev.drimoz.oreveintweaker;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The veins as the config and the vein files describe them, and what becomes of vanilla's copper and iron.
 * Worldgen threads read an immutable snapshot, which every rebuild replaces as a whole.
 */
public final class VeinRules {
    /** From this many new veins on, the report says what they cost. */
    private static final int MANY_VEINS = 16;
    /** The seeds of vein files are spread over this many positions in the noises. */
    private static final int FILE_SLOTS = 50_000;

    private record VanillaBlock(Vein vein, Vein.Role role) {}

    /**
     * @param byVanillaBlock what each block that vanilla's generator places stands for
     * @param newVeins       the first one to claim a block wins it
     */
    private record Rules(Map<Block, VanillaBlock> byVanillaBlock, Vein copper, Vein iron, List<NewVein> newVeins,
                         List<NewVein> noiseStageVeins, List<NewVein> rockVeins) {}

    /** Null until common setup, when the block registry is complete. */
    @Nullable
    private static volatile Rules rules;
    private static volatile VeinReport report = new VeinReport();

    private VeinRules() {}

    static List<NewVein> newVeins() {
        Rules current = rules;
        return current == null ? List.of() : current.newVeins();
    }

    static List<NewVein> noiseStageVeins() {
        Rules current = rules;
        return current == null ? List.of() : current.noiseStageVeins();
    }

    static List<NewVein> rockVeins() {
        Rules current = rules;
        return current == null ? List.of() : current.rockVeins();
    }

    static List<String> reportLines() {
        return report.texts();
    }

    // ---- Vanilla's copper and iron ----

    /** Vanilla places copper where the toggle is positive, iron elsewhere: each has its own size. */
    static double resizeToggle(double toggle) {
        Rules current = rules;
        if (current == null) return toggle;
        double shift = toggle > 0 ? current.copper().shift() : current.iron().shift();
        if (shift == 0) return toggle;
        double magnitude = Math.abs(toggle) + shift;
        return magnitude <= 0 ? 0 : Math.copySign(magnitude, toggle);
    }

    /** @return the block to place instead of vanilla's, or null for the plain stone or deepslate */
    @Nullable
    public static BlockState replaceVanilla(BlockState vanilla, RandomSource random, DensityFunction.FunctionContext context) {
        Rules current = rules;
        VanillaBlock block = current == null ? null : current.byVanillaBlock().get(vanilla.getBlock());
        if (block == null) return vanilla;
        Vein vein = block.vein();
        if (!vein.enabled() || !isAllowedAt(vein.bounds(), context)) return null;
        Vein.Role role = vein.adjust(block.role(), false, random);
        return vein.block(role, random, context.blockY());
    }

    private static boolean isAllowedAt(VeinBounds bounds, DensityFunction.FunctionContext context) {
        // A structure's height query has no chunk: only solid or not matters to it, and a vein is as solid as stone.
        if (!(context instanceof ChunkContext chunkContext) || chunkContext.oreveintweaker$chunk() == null) return true;
        return bounds.allowsDimension(chunkContext.oreveintweaker$dimension(), true)
                && bounds.allowsBiome(chunkContext.oreveintweaker$chunk(), context.blockX(), context.blockY(), context.blockZ());
    }

    // ---- Building the rules ----

    /** Reads the config and the vein files again. Synchronized: setup and the config load overlap at start. */
    static synchronized void rebuild() {
        VeinReport newReport = new VeinReport();
        Vein copper = fromConfig(VeinConfig.COPPER, Blocks.COPPER_ORE, Blocks.RAW_COPPER_BLOCK, Blocks.GRANITE);
        Vein iron = fromConfig(VeinConfig.IRON, Blocks.DEEPSLATE_IRON_ORE, Blocks.RAW_IRON_BLOCK, Blocks.TUFF);
        newReport.vein("copper", copper, VeinConfig.COPPER.size().get(), null);
        newReport.vein("iron", iron, VeinConfig.IRON.size().get(), null);

        List<NewVein> newVeins = new ArrayList<>(veinsFromSlots(newReport));
        newVeins.addAll(veinsFromFiles(newVeins, copper, iron, newReport));
        // A vein with an anchor lies in the anchor's zones: it goes first, to win the blocks they share.
        newVeins.sort(Comparator.comparing(vein -> vein.anchor == null));
        if (newVeins.size() > MANY_VEINS) {
            newReport.warn(newVeins.size() + " new veins: each one adds about 1% to chunk generation time per 50 blocks of height");
        }
        newReport.title(newVeins.size() + " new veins on, folder: " + VeinFiles.veinFolder());

        rules = new Rules(vanillaBlocks(copper, iron), copper, iron, List.copyOf(newVeins),
                newVeins.stream().filter(vein -> vein.rockRules == null).toList(),
                newVeins.stream().filter(vein -> vein.rockRules != null).toList());
        // The game rebuilds several times at start: the same report is logged once.
        if (!newReport.saysTheSameAs(report)) newReport.log();
        report = newReport;
    }

    private static Map<Block, VanillaBlock> vanillaBlocks(Vein copper, Vein iron) {
        return Map.of(
                Blocks.COPPER_ORE, new VanillaBlock(copper, Vein.Role.ORE),
                Blocks.RAW_COPPER_BLOCK, new VanillaBlock(copper, Vein.Role.RAW),
                Blocks.GRANITE, new VanillaBlock(copper, Vein.Role.FILLER),
                Blocks.DEEPSLATE_IRON_ORE, new VanillaBlock(iron, Vein.Role.ORE),
                Blocks.RAW_IRON_BLOCK, new VanillaBlock(iron, Vein.Role.RAW),
                Blocks.TUFF, new VanillaBlock(iron, Vein.Role.FILLER));
    }

    private static Vein fromConfig(VeinConfig.Vein config, Block ore, Block raw, Block filler) {
        boolean enabled = config.enabled().get();
        double shift = VeinMath.shiftFor(enabled ? config.size().get() : 0);
        VeinBounds bounds = VeinBounds.of(List.copyOf(config.dimensions().get()), List.copyOf(config.biomes().get()),
                List.copyOf(config.exceptBiomes().get()));
        return new Vein(enabled, shift, config.oreAmount().get(), config.rawBlockAmount().get(),
                Palette.parse(config.ore().get(), ore), null, Palette.parse(config.rawBlock().get(), raw),
                Palette.parse(config.filler().get(), filler), bounds, null);
    }

    /** The [extra_N] sections of the config, kept for old configs. */
    private static List<NewVein> veinsFromSlots(VeinReport report) {
        List<NewVein> veins = new ArrayList<>();
        for (int i = 0; i < VeinConfig.SLOTS.length; i++) {
            VeinConfig.Slot slot = VeinConfig.SLOTS[i];
            if (!slot.vein().enabled().get()) continue;
            String name = "extra_" + (i + 1);
            Vein vein = fromConfig(slot.vein(), Blocks.STONE, Blocks.STONE, Blocks.STONE);
            double size = slot.vein().size().get();
            int minY = slot.minY().get(), maxY = slot.maxY().get();
            report.vein(name, vein, size, heights(minY, maxY) + " (a config slot: a vein file takes the same keys, and more)");
            if (maxY < minY) {
                report.warnAboutVein("max_y is below min_y, so it never generates");
                continue;
            }
            veins.add(new NewVein(name, name, i, vein, minY, maxY, VeinShape.RIBBON, VeinMath.body(VeinShape.RIBBON, size, 1), null));
        }
        return veins;
    }

    /** @param slotVeins the veins a file can name in `near`, besides the files, copper and iron */
    private static List<NewVein> veinsFromFiles(List<NewVein> slotVeins, Vein copper, Vein iron, VeinReport report) {
        VeinFiles.Result files = VeinFiles.load();
        List<VeinSpec> specs = files.specs().stream().filter(VeinSpec::enabled).toList();
        // Finding the rocks goes through every block of the game, so only when a vein needs them.
        Rocks rocks = specs.stream().anyMatch(spec -> spec.rock() != null) ? new Rocks() : null;

        Map<VeinSpec, NewVein> veins = new LinkedHashMap<>();
        Map<VeinSpec, VeinReport> rockReports = new HashMap<>();
        for (VeinSpec spec : specs) {
            VeinReport rockReport = new VeinReport();
            rockReports.put(spec, rockReport);
            veins.put(spec, fromFile(spec, rocks, rockReport));
        }

        Map<String, NewVein> byName = new HashMap<>();
        slotVeins.forEach(vein -> byName.put(vein.name, vein));
        veins.values().forEach(vein -> byName.put(vein.name, vein));
        Set<String> anchored = new HashSet<>();
        specs.stream().filter(spec -> spec.near() != null).forEach(spec -> anchored.add(spec.name()));

        List<NewVein> kept = new ArrayList<>();
        Map<String, String> nameBySeed = new HashMap<>();
        veins.forEach((spec, vein) -> {
            report.vein(spec.name(), vein.vein, spec.size(), details(spec, vein));
            String anchorProblem = spec.near() == null ? null : findAnchor(vein, spec.near(), byName, anchored, copper, iron);
            if (anchorProblem == null) {
                kept.add(vein);
            } else {
                report.warnAboutVein(anchorProblem + ", so it never generates");
            }
            report.addAll(rockReports.get(spec));
            spec.notes().forEach(report::warnAboutVein);
            if (vein.body.full()) {
                report.warnAboutVein("frequency x size is more than all the rock there is: every block of its heights is vein, but its holes");
            }
            if (spec.filler() != null && vein.vein.oreShare() >= 1) {
                report.warnAboutVein("it is 100% ore, so its filler never shows: lower "
                        + (spec.mix() == null ? "ore_amount (5 = only ore)" : "ore_percent"));
            }
            String twin = nameBySeed.putIfAbsent(spec.seed(), spec.name());
            if (twin != null) report.warnAboutVein("same seed as " + twin + ": the same ribbons, so " + twin + " hides it");
        });
        files.errors().forEach(error -> report.warn("SKIPPED " + error));
        return kept;
    }

    private static NewVein fromFile(VeinSpec spec, @Nullable Rocks rocks, VeinReport rockReport) {
        VeinMath.Body body = VeinMath.body(spec.shape(), spec.size(), spec.frequency());
        Palette ore = Palette.parse(spec.ore(), Blocks.STONE);
        Vein vein = new Vein(true, body.shift(), spec.oreAmount(), spec.rawAmount(), ore,
                spec.deepslateOre() == null ? null : Palette.parse(spec.deepslateOre(), Blocks.STONE),
                spec.raw() == null ? ore : Palette.parse(spec.raw(), Blocks.STONE),
                spec.filler() == null ? null : Palette.parse(spec.filler(), Blocks.STONE),
                VeinBounds.of(spec.dimensions(), spec.biomes(), spec.exceptBiomes()), spec.mix());
        // The position in the noises comes from the seed alone: a vein never moves when other files come and go.
        int slot = VeinConfig.SLOTS.length + Math.floorMod(spec.seed().hashCode(), FILE_SLOTS);
        RockRules rockRules = spec.rock() == null ? null : rocks.rulesFor(spec.rock(), ore, rockReport);
        return new NewVein(spec.name(), "vein:" + spec.seed(), slot, vein, spec.minY(), spec.maxY(), spec.shape(), body, rockRules);
    }

    private static String details(VeinSpec spec, NewVein vein) {
        double count = vein.estimatedVeinsPer100Chunks();
        double blocks = vein.estimatedBlocksPerChunk();
        StringBuilder text = new StringBuilder(heights(spec.minY(), spec.maxY()));
        if (spec.frequency() != 1) text.append(", frequency ").append(VeinReport.number(spec.frequency()));
        text.append(", about ").append(VeinReport.rounded(count)).append(" veins per 10x10 chunks, ")
                .append(VeinReport.rounded(blocks * vein.vein.oreShare())).append(" ore per chunk, ")
                .append(VeinReport.rounded(blocks * 100 / count)).append(" blocks per vein");
        if (spec.shape() != VeinShape.RIBBON) text.append(", ").append(spec.shape().describe());
        if (spec.near() != null) text.append(", near ").append(spec.near());
        if (!spec.seed().equals(spec.name())) text.append(", seed ").append(spec.seed());
        return text.toString();
    }

    private static String heights(int minY, int maxY) {
        return "Y " + minY + ".." + maxY;
    }

    /** Resolves `near`. Returns why it cannot be, or null once the vein has its anchor. */
    @Nullable
    private static String findAnchor(NewVein vein, String target, Map<String, NewVein> byName, Set<String> anchored,
                                     Vein copper, Vein iron) {
        if (target.equals(vein.name)) return "near itself";
        NewVein.Anchor anchor;
        if (target.equals("copper") || target.equals("iron")) {
            Vein vanilla = target.equals("copper") ? copper : iron;
            if (!vanilla.enabled()) return "near " + target + ", which is off";
            anchor = target.equals("copper") ? NewVein.VanillaAnchor.copper(vanilla) : NewVein.VanillaAnchor.iron(vanilla);
        } else {
            NewVein found = byName.get(target);
            if (found == null) return "near " + target + ": no vein of that name is on";
            if (anchored.contains(target)) return "near " + target + ", which is itself near another vein (one level only)";
            anchor = new NewVein.NewVeinAnchor(found);
        }
        if (anchor.maxY() < vein.minY || anchor.minY() > vein.maxY) {
            return "near " + target + ": no height in common (" + target + " is " + heights(anchor.minY(), anchor.maxY()) + ")";
        }
        vein.anchor = anchor;
        return null;
    }

    /**
     * Logs and returns the dimensions and biomes that veins name and this world does not have. They come from
     * datapacks, so they are only known once a world is loaded.
     */
    static List<String> checkWorld(MinecraftServer server) {
        Rules current = rules;
        if (current == null) return List.of();
        Registry<Biome> biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
        Set<ResourceLocation> dimensions = new HashSet<>();
        server.levelKeys().forEach(level -> dimensions.add(level.location()));

        Map<String, Vein> veins = new LinkedHashMap<>();
        veins.put("copper", current.copper());
        veins.put("iron", current.iron());
        current.newVeins().forEach(vein -> veins.put(vein.name, vein.vein));

        VeinReport missingReport = new VeinReport();
        veins.forEach((name, vein) -> {
            List<String> missing = vein.bounds().missingFrom(dimensions, biomes);
            if (!missing.isEmpty()) {
                missingReport.warn(name + ": not in this world, never matches: " + String.join(", ", missing));
            }
        });
        missingReport.log();
        return missingReport.texts();
    }
}
