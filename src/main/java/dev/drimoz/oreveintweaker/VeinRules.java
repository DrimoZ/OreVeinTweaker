package dev.drimoz.oreveintweaker;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class VeinRules {
    private static final Logger LOG = LogUtils.getLogger();

    // Vanilla proportions, measured with /veins on fresh worlds: about 1 ore per 4 filler blocks and
    // 2 raw blocks per 100 ore. They turn "ore_amount = 2" into "twice the ore" rather than a guess.
    private static final double ORE_PER_FILLER = 0.25;
    private static final double RAW_PER_ORE = 0.02;

    // How much of the vein heights (Y -60..50) has |vein_toggle| >= threshold, measured with
    // DevTools.measureToggle over 200,000 samples. Vanilla's veins sit above 0.40, i.e. 20.2%.
    // Linear scaling of the toggle got this badly wrong: size 0.5 meant a 0.80 threshold, 30x less vein.
    // The four entries below 0.10 (sizes up to 4.5) come from another world seed: the share at 0.10
    // differs by 0.8% between seeds, which is the precision of this table.
    private static final double[] THRESHOLD = {0.0, 0.025, 0.05, 0.075, 0.10, 0.15, 0.20, 0.25, 0.30, 0.35, 0.40, 0.45, 0.50,
            0.55, 0.60, 0.65, 0.70, 0.75, 0.80, 0.85, 0.90};
    private static final double[] SHARE = {1.0, 0.93883, 0.87884, 0.81793, 0.75246, 0.63629, 0.52831, 0.42922, 0.34179, 0.26574, 0.20220,
            0.14950, 0.10698, 0.07434, 0.05049, 0.03259, 0.02050, 0.01203, 0.00683, 0.00383, 0.00205};
    private static final double VANILLA_THRESHOLD = 0.40;
    private static final double VANILLA_SHARE = 0.20220;
    public static final double MAX_SHIFT = VANILLA_THRESHOLD - THRESHOLD[0];

    private enum Role { ORE, RAW, FILLER }

    /**
     * @param shift added to |toggle|: positive grows the veins, negative shrinks them, -inf removes them
     * @param oreDeep the ore in deepslate, null for none (the vanilla veins, the config slots)
     */
    private record Vein(boolean enabled, double shift, double oreAmount, double rawAmount,
                        Palette ore, @Nullable Palette oreDeep, Palette raw, Palette filler, Bounds where) {
        BlockState block(Role role, RandomSource random, int y) {
            Palette palette = switch (role) {
                case ORE -> oreDeep != null && deep(random, y) ? oreDeep : ore;
                case RAW -> raw;
                case FILLER -> filler;
            };
            return palette.pick(random);
        }

        /**
         * Vanilla's own rule for deepslate (the overworld's surface rule): always below Y 0, never from Y 8,
         * more likely the lower it is in between. A vein crossing Y 0 had stone ore in the middle of deepslate.
         */
        private static boolean deep(RandomSource random, int y) {
            return y < 0 || y < 8 && random.nextDouble() < (8 - y) / 8.0;
        }
    }

    private record Entry(Vein vein, Role role) {}

    /** What NoiseChunkMixin adds to every NoiseChunk: the chunk it fills, for its dimension and biomes. */
    public interface InChunk {
        /** Null for the NoiseChunks of height queries, which vanilla builds without a chunk. */
        @Nullable ChunkAccess oreveintweaker$chunk();

        /** Null when the chunk's level is unknown (a height query, never a chunk that is kept). */
        @Nullable ResourceLocation oreveintweaker$dim();
    }

    /**
     * Where a vein may generate.
     *
     * @param allDims "*" was given
     * @param dims    null = where vanilla generates its large veins (the overworld)
     * @param only    biomes it is limited to, null = all
     * @param except  biomes it never enters, null = none; wins over {@code only}
     */
    record Bounds(boolean allDims, @Nullable Set<ResourceLocation> dims, @Nullable Biomes only, @Nullable Biomes except) {
        static final Bounds ANY = new Bounds(false, null, null, null);

        static Bounds of(@Nullable List<String> dims, @Nullable List<String> biomes, @Nullable List<String> exceptBiomes) {
            Set<ResourceLocation> ids = null;
            boolean all = false;
            if (dims != null && !dims.isEmpty()) {
                all = dims.contains("*");
                ids = new HashSet<>();
                for (String d : dims) if (!d.equals("*")) ids.add(ResourceLocation.tryParse(d));
            }
            Bounds b = new Bounds(all, ids, Biomes.of(biomes), Biomes.of(exceptBiomes));
            return b.equals(ANY) ? ANY : b;
        }

        /** A dimension id, "*" (dimensions only) or a #tag (biomes only), as the config and files take them. */
        static boolean valid(Object o, boolean dims) {
            if (!(o instanceof String s)) return false;
            s = s.trim();
            if (dims && s.equals("*")) return true;
            if (!dims && s.startsWith("#")) s = s.substring(1);
            return ResourceLocation.tryParse(s) != null;
        }

        boolean in(@Nullable ResourceLocation dim, boolean vanillaVeins) {
            if (allDims) return dim != null;
            if (dims == null) return vanillaVeins;
            return dim != null && dims.contains(dim);
        }

        boolean biomeLimited() {
            return only != null || except != null;
        }

        /** The biome is the chunk's own, on its 4-block grid: the one the game stores and F3 shows. */
        boolean biomeAllows(ChunkAccess chunk, int x, int y, int z) {
            Holder<Biome> b = chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
            return (only == null || only.has(b)) && (except == null || !except.has(b));
        }

        String describe() {
            String s = "";
            if (allDims) s += ", in every dimension";
            else if (dims != null) s += ", in " + String.join(" ", dims.stream().map(ResourceLocation::toString).sorted().toList());
            if (only != null) s += ", biomes " + String.join(" ", only.names());
            if (except != null) s += ", not in " + String.join(" ", except.names());
            return s;
        }
    }

    /** Biome ids and #tags. Tags let one line cover every mod's desert, through #forge:is_desert or #c:is_desert. */
    record Biomes(List<ResourceLocation> ids, List<TagKey<Biome>> tags) {
        @Nullable
        static Biomes of(@Nullable List<String> list) {
            if (list == null || list.isEmpty()) return null;
            List<ResourceLocation> ids = new ArrayList<>();
            List<TagKey<Biome>> tags = new ArrayList<>();
            for (String s : list) {
                s = s.trim();
                if (s.startsWith("#")) tags.add(TagKey.create(Registries.BIOME, ResourceLocation.tryParse(s.substring(1))));
                else ids.add(ResourceLocation.tryParse(s));
            }
            return new Biomes(List.copyOf(ids), List.copyOf(tags));
        }

        boolean has(Holder<Biome> b) {
            for (ResourceLocation id : ids) if (b.is(id)) return true;
            for (TagKey<Biome> t : tags) if (b.is(t)) return true;
            return false;
        }

        List<String> names() {
            List<String> out = new ArrayList<>(ids.stream().map(ResourceLocation::toString).toList());
            tags.forEach(t -> out.add("#" + t.location()));
            return out;
        }

        /** Biomes are datapack content, known only once a world is loaded: a typo never matches, silently. */
        List<String> unknown(Registry<Biome> registry) {
            List<String> out = new ArrayList<>();
            for (ResourceLocation id : ids) if (!registry.containsKey(id)) out.add(id.toString());
            for (TagKey<Biome> t : tags) if (registry.getTag(t).isEmpty()) out.add("#" + t.location());
            return out;
        }
    }

    /**
     * A vein of our own, run through vanilla's algorithm on vanilla's noises (see {@link VeinNoises}),
     * read at a shifted position: sideways so its ribbons do not follow copper's, and down by
     * {@code minY + 60}. That second shift dates from when the noises only existed over Y -60..50; it stays
     * so that a vein keeps its ribbons across the update.
     */
    private static final class Extra {
        /** The file or slot name, for the reports. */
        final String name;
        /** Seeds the vein's own random stream: a vein keeps its ribbons and rolls when others come and go. */
        final String key;
        final int slot;
        final Vein vein;
        final int minY, maxY;
        final Shape shape;
        /** The toggle's scale, 1 at frequency 1: above, more and smaller zones (see scaleFor). */
        final double zoneScale;
        /** The vein this one only generates near; set by rebuild before the snapshot is published. */
        @Nullable Master near;
        private volatile Seeded seeded;

        private record Seeded(PositionalRandomFactory base, PositionalRandomFactory forked) {}

        Extra(String name, String key, int slot, Vein vein, int minY, int maxY, Shape shape, double zoneScale) {
            this.name = name;
            this.key = key;
            this.slot = slot;
            this.vein = vein;
            this.minY = minY;
            this.maxY = maxY;
            this.shape = shape;
            this.zoneScale = zoneScale;
        }

        /** The toggle at a noise position: only the zones scale, the ribbons inside keep theirs. */
        double toggle(VeinNoises n, double ax, double ay, double az) {
            return n.toggle(ax * zoneScale, ay * zoneScale, az * zoneScale);
        }

        // Where the noises are read. The slot's offset is added after the stretch, so shapes never bring
        // two slots' ribbons together. Ribbon reads exactly the positions it always did.
        double nx(int x) { return x * shape.sx + dx(); }
        double ny(int y) { return (y - minY - 60) * shape.sy; }
        double nz(int z) { return z * shape.sx + dz(); }

        int dx() { return 10007 * (slot + 1); }
        int dz() { return 7001 * (slot + 1); }

        /** The vanilla factory is per world: derive once, and again only if a different world asks. */
        PositionalRandomFactory random(PositionalRandomFactory base) {
            Seeded s = seeded;
            if (s == null || s.base() != base) {
                s = new Seeded(base, base.fromHashOf("oreveintweaker:" + key).forkPositional());
                seeded = s;
            }
            return s.forked();
        }
    }

    /**
     * What `near` points at: a vein file (or slot), or vanilla's copper (sign 1) or iron (sign -1). The slave
     * only generates in its zone - where the master's toggle passes, before its ribbons and rolls - so the
     * two mix, and it is decided from the noises alone: it never depends on what a neighbour chunk placed.
     */
    private record Master(String name, @Nullable Extra file, @Nullable Vein vanilla, int sign) {
        int minY() { return file != null ? file.minY : sign > 0 ? 0 : -60; } // vanilla's VeinType heights
        int maxY() { return file != null ? file.maxY : sign > 0 ? 50 : -8; }

        Vein vein() { return file != null ? file.vein : vanilla; }

        boolean in(@Nullable ResourceLocation dim, boolean vanillaVeins) {
            return file != null ? file.vein.where().in(dim, vanillaVeins)
                    : vanillaVeins && vanilla.enabled() && vanilla.where().in(dim, true);
        }

        boolean zone(VeinNoises n, @Nullable ChunkAccess chunk, int x, int y, int z) {
            if (y < minY() || y > maxY()) return false;
            // Vanilla's copper and iron read the toggle unshifted; VeinNoises equals the router's there.
            double t = file != null ? file.toggle(n, file.nx(x), file.ny(y), file.nz(z)) : sign * n.toggle(x, y, z);
            if (t <= 0 || t + vein().shift() + edge(y, minY(), maxY()) < 0.4) return false;
            Bounds w = vein().where();
            return !w.biomeLimited() || chunk != null && w.biomeAllows(chunk, x, y, z);
        }
    }

    /** Vanilla's thinning over the 20 blocks at each end of a vein's heights. */
    private static double edge(int y, int minY, int maxY) {
        return Mth.clampedMap(Math.min(maxY - y, y - minY), 0, 20, -0.2, 0);
    }

    private record Rules(Map<Block, Entry> byVanillaBlock, Vein copper, Vein iron, List<Extra> extras) {}

    // Read from worldgen threads: the whole snapshot is swapped, never mutated in place. Null until
    // common setup, where the registries this resolves against are complete.
    private static volatile Rules rules;
    private static volatile List<String> report = List.of();
    private static final int MANY_VEINS = 16;
    /** How far below the noise chunk's surface estimate (which is low: hills rise above it) the check starts. */
    static final int SURFACE_MARGIN = 8;

    private VeinRules() {}

    /** Vanilla picks copper where the toggle is positive, iron elsewhere; each type has its own size. */
    public static double resizeToggle(double toggle) {
        Rules r = rules;
        if (r == null) return toggle;
        double shift = toggle > 0 ? r.copper().shift() : r.iron().shift();
        if (shift == 0) return toggle;
        double magnitude = Math.abs(toggle) + shift;
        return magnitude <= 0 ? 0 : Math.copySign(magnitude, toggle);
    }

    /** The |toggle| shift that makes the veins cover {@code size} times vanilla's volume. */
    static double shiftFor(double size) {
        return shiftFor(size, false);
    }

    /**
     * @param logScale interpolate the share between table entries on a log scale. Linear is kept for the
     *                 shapes that had it, so their veins never move; the masses live in the table's tail,
     *                 where the share falls almost exponentially, and linear left them 5 to 19% short.
     */
    static double shiftFor(double size, boolean logScale) {
        if (size <= 0) return Double.NEGATIVE_INFINITY;
        double target = size * VANILLA_SHARE;
        if (target >= SHARE[0]) return MAX_SHIFT;
        for (int k = 1; k < SHARE.length; k++) {
            if (SHARE[k] <= target) {
                double f = logScale ? Math.log(SHARE[k - 1] / target) / Math.log(SHARE[k - 1] / SHARE[k])
                        : (SHARE[k - 1] - target) / (SHARE[k - 1] - SHARE[k]);
                return VANILLA_THRESHOLD - (THRESHOLD[k - 1] + f * (THRESHOLD[k] - THRESHOLD[k - 1]));
            }
        }
        return VANILLA_THRESHOLD - THRESHOLD[THRESHOLD.length - 1];
    }

    // Separate vein zones per 10 x 10 chunks in a 110-block band (copper's half of the toggle), by the scale
    // the toggle is read at (rows, x0.25 to x8) and its threshold (columns, 0 to 0.9). DevTools.countZones,
    // 4 areas, 23 to 271 zones a cell from 0.2 to 0.8 (about +-10%), as few as 8 outside: below 0.2 the zones merge
    // into one network. Scaling the toggle moves no value of it, so the volume stays frequency x size, but
    // it does not multiply the count by k^3: the band cuts the big zones.
    private static final double[][] ZONES = {
            {0.0031, 0.0077, 0.0122, 0.0154, 0.0154, 0.0136, 0.0093, 0.0057, 0.0027, 0.0009},
            {0.0080, 0.0248, 0.0454, 0.0614, 0.0656, 0.0591, 0.0446, 0.0267, 0.0141, 0.0057},
            {0.0244, 0.0702, 0.1617, 0.2823, 0.3311, 0.2884, 0.2472, 0.1556, 0.0778, 0.0290},
            {0.1343, 0.2319, 0.4822, 1.0986, 1.6052, 1.6541, 1.4771, 1.0132, 0.5554, 0.2136},
            {0.7813, 2.0508, 3.6133, 7.6172, 11.6211, 12.5000, 11.2305, 6.7383, 3.1250, 1.7578},
            {18.7500, 29.6875, 37.5000, 81.2500, 110.9375, 117.1875, 98.4375, 65.6250, 35.9375, 23.4375}};

    /**
     * Vein zones per 10 x 10 chunks in a 110-block band, at a threshold and a toggle scale: the table,
     * interpolated on log counts. Thresholds above 0.9 (the smallest masses) take the last column.
     * ponytail: measured on ribbons; the report scales it by sx^2 for column and layer. Against counted zones:
     * column -18%, mass -20%, layer -40% (only 40 zones: big ones, cut by the test area). Per-shape rows if it matters.
     */
    static double zones(double threshold, double scale) {
        double i = Mth.clamp(Math.log(scale) / Math.log(2) + 2, 0, 5), j = Mth.clamp(threshold / 0.1, 0, 9);
        int i0 = Math.min((int) i, 4), j0 = Math.min((int) j, 8);
        double fi = i - i0, fj = j - j0;
        double a = Math.log(ZONES[i0][j0]) * (1 - fj) + Math.log(ZONES[i0][j0 + 1]) * fj;
        double b = Math.log(ZONES[i0 + 1][j0]) * (1 - fj) + Math.log(ZONES[i0 + 1][j0 + 1]) * fj;
        return Math.exp(a * (1 - fi) + b * fi);
    }

    /**
     * The toggle scale for `frequency`: the volume becomes frequency x size (the threshold), and the scale
     * brings the zone count to frequency times what it is at frequency 1, so each vein keeps the size it had.
     * Exactly 1 at frequency 1: existing veins never move.
     */
    static double scaleFor(Shape shape, double size, double frequency) {
        if (frequency == 1 || size <= 0) return 1;
        double target = frequency * zones(VANILLA_THRESHOLD - shape.shift(size), 1);
        double threshold = VANILLA_THRESHOLD - shape.shift(size * frequency);
        double lo = -2, hi = 3; // log2 of the scale, the table's rows: the count grows with it in every column
        for (int it = 0; it < 40; it++) {
            double mid = (lo + hi) / 2;
            if (zones(threshold, Math.pow(2, mid)) < target) lo = mid; else hi = mid;
        }
        return Math.pow(2, (lo + hi) / 2);
    }

    /** The share of the vein heights |toggle| >= threshold covers: the inverse of shiftFor, on log shares. */
    static double shareAt(double threshold) {
        int last = THRESHOLD.length - 1;
        if (threshold <= THRESHOLD[0]) return SHARE[0];
        int k = 1;
        while (k < last && threshold > THRESHOLD[k]) k++;
        // Past the table (the smallest masses), its last step's slope carries on.
        double f = (threshold - THRESHOLD[k - 1]) / (THRESHOLD[k] - THRESHOLD[k - 1]);
        return Math.exp(Math.log(SHARE[k - 1]) * (1 - f) + Math.log(SHARE[k]) * f);
    }

    /**
     * Vein blocks (ore, raw and filler) a 16 x 16 column of the vein's heights gets, as placed by the noise
     * stage: caves, lakes and the surface rule take theirs afterwards. Copper's half of the zone, thinned
     * near the ends like the algorithm does, times the share the ribbons fill (all of it for a mass).
     */
    static double blocksPerChunk(Extra e) {
        double sum = 0;
        for (int y = e.minY; y <= e.maxY; y++) sum += shareAt(VANILLA_THRESHOLD - e.vein.shift() - edge(y, e.minY, e.maxY)) / 2;
        return 256 * sum * (e.shape.fill ? 1 : MASS_FILL);
    }

    /** Ore and raw blocks among vein blocks: vanilla's measured 1 for 4 filler (0.2), which ore_amount scales. */
    static double oreShare(Vein v) {
        return Math.min(1, ORE_PER_FILLER / (1 + ORE_PER_FILLER) * v.oreAmount());
    }

    /** Two significant digits, written plainly: "120", "0.058", never "1.2e+02". */
    private static String sig(double d) {
        if (!Double.isFinite(d) || d <= 0) return "0";
        return new java.math.BigDecimal(d).round(new java.math.MathContext(2)).stripTrailingZeros().toPlainString();
    }

    /** @return the block to place, or null to leave the base stone/deepslate. */
    @Nullable
    public static BlockState apply(BlockState vanilla, RandomSource random, DensityFunction.FunctionContext ctx) {
        Rules r = rules;
        Entry entry = r == null ? null : r.byVanillaBlock().get(vanilla.getBlock());
        if (entry == null) return vanilla;
        Vein v = entry.vein();
        if (!v.enabled()) return null;
        // The context is the NoiseChunk itself (it calls its rule with `this`), which NoiseChunkMixin gave its chunk.
        // No chunk: a structure's height query (NoiseBasedChunkGenerator.iterateNoiseColumn builds its own
        // NoiseChunk), where only solid or not matters and a vein block is as solid as stone. It crashed here.
        if (v.where() != Bounds.ANY && ctx instanceof InChunk c && c.oreveintweaker$chunk() != null) {
            if (!v.where().in(c.oreveintweaker$dim(), true)) return null;
            if (v.where().biomeLimited() && !v.where().biomeAllows(c.oreveintweaker$chunk(), ctx.blockX(), ctx.blockY(), ctx.blockZ())) {
                return null;
            }
        }
        return place(v, entry.role(), random, 0); // copper and iron have no deepslate ore of ours: y unused
    }

    /**
     * Vanilla's four vein noises, read directly. The router's own versions are cut to Y -60..51 and are 0
     * outside the overworld (the Nether and End routers have none), which is what kept the new veins in
     * the overworld and under 110 blocks of height. Same noises, same seed, same scales as
     * NoiseRouterData: DevTools checks at every dev start that the values are identical.
     */
    record VeinNoises(NormalNoise toggle, NormalNoise veinA, NormalNoise veinB, NormalNoise gap) {
        // The router adds constant(-0.08F): a float, so this exact double.
        private static final double RIDGED_OFFSET = -0.08F;

        static VeinNoises of(RandomState state) {
            return new VeinNoises(state.getOrCreateNoise(Noises.ORE_VEININESS), state.getOrCreateNoise(Noises.ORE_VEIN_A),
                    state.getOrCreateNoise(Noises.ORE_VEIN_B), state.getOrCreateNoise(Noises.ORE_GAP));
        }

        double toggle(double x, double y, double z) {
            return toggle.getValue(x * 1.5, y * 1.5, z * 1.5);
        }

        double ridged(double x, double y, double z) {
            return RIDGED_OFFSET + Math.max(Math.abs(veinA.getValue(x * 4.0, y * 4.0, z * 4.0)),
                    Math.abs(veinB.getValue(x * 4.0, y * 4.0, z * 4.0)));
        }

        double gap(double x, double y, double z) {
            return gap.getValue(x, y, z);
        }
    }

    /**
     * The new veins for one chunk, or null when none of them goes in its dimension (then the chunk is
     * left exactly as vanilla makes it). Called once per chunk, when its NoiseChunk is made.
     *
     * @param vanillaVeins whether this dimension's noise settings generate vanilla's large veins
     */
    @Nullable
    public static NoiseChunk.BlockStateFiller extrasFor(ChunkAccess chunk, @Nullable ResourceLocation dim, boolean vanillaVeins,
                                                        RandomState state) {
        Rules r = rules;
        if (r == null) return null;
        List<Extra> here = r.extras().stream().filter(e -> e.vein.where().in(dim, vanillaVeins)
                && (e.near == null || e.near.in(dim, vanillaVeins))).toList();
        if (here.isEmpty()) return null;
        VeinNoises noises = VeinNoises.of(state);
        PositionalRandomFactory base = state.oreRandom();
        return ctx -> {
            BlockState placed = applyExtra(ctx, chunk, here, noises, base);
            if (placed != null && DevTools.ENABLED) DevTools.recordExtra(placed);
            return placed;
        };
    }

    /**
     * Vanilla's vein algorithm (OreVeinifier.create, unchanged since 1.18) for the extra veins, where
     * vanilla placed nothing. Copper's half of the toggle (> 0) only, so size 1 matches one vanilla type.
     *
     * @param base the world's ore random, the one vanilla's veins use: every extra vein derives its own stream
     * @return the block to place, or null when no extra vein is here
     */
    @Nullable
    private static BlockState applyExtra(DensityFunction.FunctionContext ctx, @Nullable ChunkAccess chunk, List<Extra> extras, VeinNoises n,
                                         PositionalRandomFactory base) {
        int x = ctx.blockX(), y = ctx.blockY(), z = ctx.blockZ();
        for (Extra e : extras) {
            if (y < e.minY || y > e.maxY) continue;
            double ax = e.nx(x), ay = e.ny(y), az = e.nz(z);
            double t = e.toggle(n, ax, ay, az);
            if (t <= 0) continue;
            t += e.vein.shift();
            if (t + edge(y, e.minY, e.maxY) < 0.4) continue;
            RandomSource random = e.random(base).at(x, y, z);
            // Mass fills the zone itself: no ribbons, and none of the 30% holes either, so its blobs are solid.
            if (!e.shape.fill && (random.nextFloat() > 0.7F || n.ridged(ax, ay, az) >= 0)) continue;
            // After the ribbons, which few points pass: one more noise read, on those only.
            if (e.near != null && !e.near.zone(n, chunk, x, y, z)) continue;
            // Last, being the dearest test: only blocks the vein would fill look their biome up. Out of its
            // biomes, the next vein still gets its chance here.
            if (e.vein.where().biomeLimited() && (chunk == null || !e.vein.where().biomeAllows(chunk, x, y, z))) continue;
            // Veins are placed before the ground (grass, sand, dirt) is laid, which only covers stone: a vein
            // block left as the top of its column stuck out of the desert. Near the surface, a block is not
            // placed when the one above is air or water. The noise chunk fills each column from the top down,
            // so that block is already final. Deeper, cave floors keep their veins.
            if (chunk != null && ctx instanceof NoiseChunk nc && y >= nc.preliminarySurfaceLevel(x, z) - SURFACE_MARGIN) {
                BlockState above = chunk.getBlockState(new BlockPos(x, y + 1, z));
                if (above.isAir() || !above.getFluidState().isEmpty()) continue;
            }
            double richness = Mth.clampedMap(t, 0.4, 0.6, 0.1, 0.3);
            Role role = random.nextFloat() < richness && n.gap(ax, ay, az) > -0.3
                    ? (random.nextFloat() < 0.02F ? Role.RAW : Role.ORE) : Role.FILLER;
            return place(e.vein, role, random, y);
        }
        return null;
    }

    static List<String> extraNames() {
        Rules r = rules;
        return r == null ? List.of() : r.extras().stream().map(e -> e.key).toList();
    }

    /** Dev check: whether enabled extra vein {@code i} passes its size threshold at a Y -60..50 sample. */
    static boolean extraToggleHit(int i, VeinNoises n, int x, int sampleY, int z) {
        Extra e = rules.extras().get(i);
        double t = e.toggle(n, e.nx(x), sampleY * e.shape.sy, e.nz(z));
        return t > 0 && t + e.vein.shift() >= 0.4;
    }

    /** Dev check: whether extra vein {@code i} fills its zone (mass) instead of drawing ribbons in it. */
    static boolean extraFills(int i) {
        return rules.extras().get(i).shape.fill;
    }

    /**
     * A vein's shape: the noises are read stretched (a factor below 1 makes the features bigger along that
     * axis). Stretching moves no value of a noise, only where it is, so `size` keeps its meaning.
     */
    enum Shape {
        RIBBON(1, 1, false),
        /** Pillars: 3x taller, 2x thinner. */
        COLUMN(2, 1 / 3.0, false),
        /** Sheets: 3x wider, 2x flatter. */
        LAYER(1 / 3.0, 2, false),
        /** The vein's zone filled, without ribbons: solid blobs, Geology-like deposits. */
        MASS(1, 1, true);

        final double sx, sy;
        final boolean fill;

        Shape(double sx, double sy, boolean fill) {
            this.sx = sx;
            this.sy = sy;
            this.fill = fill;
        }

        /**
         * The shift for {@code size} times vanilla's blocks. Ribbons fill only part of their zone, and a
         * mass fills all of it: sized like a ribbon vein, a mass had {@code 1 / MASS_FILL} times the blocks.
         */
        double shift(double size) {
            return fill ? shiftFor(size * MASS_FILL, true) : shiftFor(size);
        }
    }

    /**
     * The share of a vein zone that vanilla's veins fill: the 70% roll times the share where the ridged
     * noise is below 0, 0.0372, measured with DevTools.measureToggle over a million points (0.0384 inside
     * the zone itself, over 42,000: the two noises are independent). At size 1 a mass sits at |toggle|
     * 0.83 instead of 0.40; below size 0.4 it reaches the end of the measured table, and stays a little
     * bigger than asked.
     */
    static final double MASS_FILL = 0.7 * 0.0372;

    /** A vein zone's height in noise units, fitted on veins of 41 to 110 blocks counted by DevTools (see perTen). */
    static final double ZONE_HEIGHT = 300;

    /** Dev check: whether extra vein {@code i} places a block there, by the real algorithm, biomes aside. */
    static boolean extraPlaces(int i, VeinNoises n, PositionalRandomFactory base, int x, int y, int z) {
        return extraPlaced(i, n, base, x, y, z) != null;
    }

    /** Dev check: the block extra vein {@code i} places there by the real algorithm, biomes aside, or null. */
    @Nullable
    static BlockState extraPlaced(int i, VeinNoises n, PositionalRandomFactory base, int x, int y, int z) {
        return applyExtra(new DensityFunction.SinglePointContext(x, y, z), null, List.of(rules.extras().get(i)), n, base);
    }

    /** Dev check: whether a block extra vein {@code i} placed is its filler, to count its ore apart. */
    static boolean extraFiller(int i, BlockState placed) {
        return rules.extras().get(i).vein.filler().has(placed);
    }

    static double extraScale(int i) {
        return rules.extras().get(i).zoneScale;
    }

    static int[] extraHeights(int i) {
        Extra e = rules.extras().get(i);
        return new int[]{e.minY, e.maxY};
    }

    /** Re-rolls a vein block's role for ore_amount and raw_block_amount, then picks the configured block. */
    private static BlockState place(Vein v, Role role, RandomSource random, int y) {
        if (role == Role.FILLER) {
            if (v.oreAmount() > 1 && random.nextDouble() < (v.oreAmount() - 1) * ORE_PER_FILLER) role = Role.ORE;
        } else if (v.oreAmount() < 1 && random.nextDouble() >= v.oreAmount()) {
            role = Role.FILLER;
        }
        if (role == Role.RAW) {
            if (v.rawAmount() < 1 && random.nextDouble() >= v.rawAmount()) role = Role.ORE;
        } else if (role == Role.ORE && v.rawAmount() > 1
                && random.nextDouble() < (v.rawAmount() - 1) * RAW_PER_ORE) {
            role = Role.RAW;
        }
        return v.block(role, random, y);
    }

    // synchronized: setup and the config load call it at the same time on two threads at start.
    public static synchronized void rebuild() {
        List<String> lines = new ArrayList<>();
        Vein copper = vein(VeinConfig.COPPER, Blocks.COPPER_ORE, Blocks.RAW_COPPER_BLOCK, Blocks.GRANITE);
        Vein iron = vein(VeinConfig.IRON, Blocks.DEEPSLATE_IRON_ORE, Blocks.RAW_IRON_BLOCK, Blocks.TUFF);
        describe(lines, "copper", copper, VeinConfig.COPPER.size().get(), null);
        describe(lines, "iron", iron, VeinConfig.IRON.size().get(), null);
        Map<Block, Entry> byVanillaBlock = new HashMap<>();
        byVanillaBlock.put(Blocks.COPPER_ORE, new Entry(copper, Role.ORE));
        byVanillaBlock.put(Blocks.RAW_COPPER_BLOCK, new Entry(copper, Role.RAW));
        byVanillaBlock.put(Blocks.GRANITE, new Entry(copper, Role.FILLER));
        byVanillaBlock.put(Blocks.DEEPSLATE_IRON_ORE, new Entry(iron, Role.ORE));
        byVanillaBlock.put(Blocks.RAW_IRON_BLOCK, new Entry(iron, Role.RAW));
        byVanillaBlock.put(Blocks.TUFF, new Entry(iron, Role.FILLER));
        List<Extra> extras = new ArrayList<>();
        for (int i = 0; i < VeinConfig.EXTRA.length; i++) {
            VeinConfig.Extra cfg = VeinConfig.EXTRA[i];
            if (!cfg.vein().enabled().get()) continue;
            String name = "extra_" + (i + 1);
            Extra e = new Extra(name, name, i, vein(cfg.vein(), Blocks.STONE, Blocks.STONE, Blocks.STONE),
                    cfg.minY().get(), cfg.maxY().get(), Shape.RIBBON, 1);
            extras.add(e);
            // The slots stay for old configs; new options only go to vein files, so say where to move.
            describe(lines, name, e.vein, cfg.vein().size().get(), range(e)
                    + " (a config slot: a vein file takes the same keys, and more)");
        }
        // Veins from files. The slot (which ribbons, which rolls) comes from the seed - the file name unless
        // the file sets one - so adding or removing another file never moves a vein.
        VeinFiles.Result loaded = VeinFiles.load();
        Map<String, String> seeds = new HashMap<>();
        Map<VeinFiles.Spec, Extra> files = new LinkedHashMap<>();
        for (VeinFiles.Spec s : loaded.specs()) {
            if (!s.enabled()) continue;
            Palette ore = Palette.parse(s.ore(), Blocks.STONE);
            Extra e = new Extra(s.name(), "vein:" + s.seed(), VeinConfig.EXTRA.length + Math.floorMod(s.seed().hashCode(), 50_000),
                    new Vein(true, s.shape().shift(s.size() * s.frequency()), s.oreAmount(), s.rawAmount(), ore,
                            s.oreDeepslate() == null ? null : Palette.parse(s.oreDeepslate(), Blocks.STONE),
                            s.raw() == null ? ore : Palette.parse(s.raw(), Blocks.STONE),
                            Palette.parse(s.filler(), Blocks.STONE), Bounds.of(s.dimensions(), s.biomes(), s.exceptBiomes())),
                    s.minY(), s.maxY(), s.shape(), scaleFor(s.shape(), s.size(), s.frequency()));
            extras.add(e);
            files.put(s, e);
        }
        // `near` names any vein, so it is resolved once they all exist.
        Map<String, Extra> byName = new HashMap<>();
        extras.forEach(e -> byName.put(e.name, e));
        Set<String> slaves = new HashSet<>();
        files.keySet().forEach(s -> { if (s.near() != null) slaves.add(s.name()); });
        files.forEach((s, e) -> {
            String problem = s.near() == null ? null : near(e, s.near(), byName, slaves, copper, iron);
            // A count, which pack makers asked for to balance veins against each other. Column and layer squeeze
            // or spread the zones sideways by shape.sx: sx^2 as many per area. The band's height: a zone is about
            // ZONE_HEIGHT tall in noise units, so a band counts the zones it crosses, (height + zone) / (110 + zone)
            // of the measured band. Linear was half the count in bands of 40 to 50 blocks, which cut zones, not fewer.
            double h = (e.maxY - e.minY + 1) * e.zoneScale, h0 = 110 * e.zoneScale;
            double perTen = zones(VANILLA_THRESHOLD - e.vein.shift(), e.zoneScale) * e.shape.sx * e.shape.sx
                    * (h + ZONE_HEIGHT) / (h0 + ZONE_HEIGHT);
            double blocks = blocksPerChunk(e);
            describe(lines, s.name(), e.vein, s.size(), range(e)
                    + (s.frequency() == 1 ? "" : ", frequency " + num(s.frequency()))
                    + ", about " + sig(perTen) + " veins per 10x10 chunks, " + sig(blocks * oreShare(e.vein))
                    + " ore per chunk, " + sig(blocks * 100 / perTen) + " blocks per vein"
                    + (s.shape() == Shape.RIBBON ? "" : ", " + s.shape().name().toLowerCase(java.util.Locale.ROOT))
                    + (s.near() == null ? "" : ", near " + s.near())
                    + (s.seed().equals(s.name()) ? "" : ", seed " + s.seed()));
            // Left out rather than generated everywhere: a typo in `near` would have filled the world with it.
            if (problem != null) {
                lines.add("    " + problem + ", so it never generates");
                extras.remove(e);
            }
            s.notes().forEach(n -> lines.add("    " + n));
            String twin = seeds.putIfAbsent(s.seed(), s.name());
            if (twin != null) lines.add("    same seed as " + twin + ": the same ribbons, so " + twin + " hides it");
        });
        // Slaves first: the first vein to claim a block wins it, and a slave's ribbons lie in its master's zone.
        extras.sort(java.util.Comparator.comparing(e -> e.near == null));
        loaded.errors().forEach(err -> lines.add("  SKIPPED " + err));
        if (extras.size() > MANY_VEINS) {
            LOG.warn("[{}] {} extra veins are on: each one adds about 1-2% to chunk generation time (measured)",
                    OreVeinTweaker.MOD_ID, extras.size());
            lines.add("  " + extras.size() + " new veins: each one adds about 1-2% to chunk generation time");
        }
        lines.add(0, extras.size() + " new veins on, folder: " + VeinFiles.dir());
        rules = new Rules(byVanillaBlock, copper, iron, List.copyOf(extras));
        // In the log too, where a dedicated server's owner looks first. Only when it changed: the game
        // rebuilds twice at start (setup and config load), which printed every line twice.
        if (!lines.equals(report)) {
            for (String l : lines) {
                if (l.startsWith("    ") || l.startsWith("  SKIPPED")) LOG.warn("[{}] {}", OreVeinTweaker.MOD_ID, l);
                else LOG.info("[{}] {}", OreVeinTweaker.MOD_ID, l);
            }
        }
        report = List.copyOf(lines);
    }

    /** Sets the vein's master; returns why it cannot have one, or null. */
    @Nullable
    private static String near(Extra e, String target, Map<String, Extra> byName, Set<String> slaves, Vein copper, Vein iron) {
        Master m;
        if (target.equals(e.name)) return "near itself";
        if (target.equals("copper") || target.equals("iron")) {
            boolean cu = target.equals("copper");
            m = new Master(target, null, cu ? copper : iron, cu ? 1 : -1);
            if (!m.vanilla().enabled()) return "near " + target + ", which is off";
        } else {
            Extra f = byName.get(target);
            if (f == null) return "near " + target + ": no vein of that name is on";
            // One level: a chain is a puzzle to read, and a loop would have no answer.
            if (slaves.contains(target)) return "near " + target + ", which is itself near another vein (one level only)";
            m = new Master(target, f, null, 0);
        }
        if (m.maxY() < e.minY || m.minY() > e.maxY) {
            return "near " + target + ": no height in common (" + target + " is Y " + m.minY() + ".." + m.maxY() + ")";
        }
        e.near = m;
        return null;
    }

    private static String range(Extra e) {
        return "Y " + e.minY + ".." + e.maxY;
    }

    /**
     * One line per vein: what it is, then the blocks that were not found. A typo or a missing mod used to
     * show only in the log, so a vein of plain stone looked like a bug of the mod.
     */
    private static void describe(List<String> lines, String name, Vein v, double size, @Nullable String where) {
        StringBuilder line = new StringBuilder("  ").append(name).append(": ");
        if (!v.enabled()) {
            line.append("off");
        } else {
            if (where != null) line.append(where).append(", ");
            line.append("size ").append(num(size)).append(", ore x").append(num(v.oreAmount()))
                    .append(", raw x").append(num(v.rawAmount())).append(v.where().describe());
        }
        lines.add(line.toString());
        List<String> unknown = new ArrayList<>(), fallbacks = new ArrayList<>();
        for (Palette p : v.oreDeep() == null ? List.of(v.ore(), v.raw(), v.filler()) : List.of(v.ore(), v.oreDeep(), v.raw(), v.filler())) {
            for (String u : p.unknown()) if (!unknown.contains(u)) unknown.add(u);
            if (p.fallback() != null && !fallbacks.contains(p.fallback())) fallbacks.add(p.fallback());
        }
        if (!v.enabled() || unknown.isEmpty()) return;
        lines.add("    not in this game, left out: " + String.join(", ", unknown)
                + (fallbacks.isEmpty() ? "" : " (a list with nothing left uses " + String.join(", ", fallbacks) + ")"));
    }

    private static String num(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    /** What the last rebuild found, for /oreveintweaker reload. */
    static List<String> report() {
        return report;
    }

    /**
     * Dimension and biome names that this world does not have. They are only known once a world is loaded,
     * after the config is read, so this runs at server start and on reload: a typo used to just never match.
     */
    static List<String> checkWorld(MinecraftServer server) {
        Rules r = rules;
        if (r == null) return List.of();
        Registry<Biome> biomes = server.registryAccess().registryOrThrow(Registries.BIOME);
        Set<ResourceLocation> levels = new HashSet<>();
        server.levelKeys().forEach(k -> levels.add(k.location()));
        List<String> lines = new ArrayList<>();
        Map<String, Vein> veins = new LinkedHashMap<>();
        veins.put("copper", r.copper());
        veins.put("iron", r.iron());
        r.extras().forEach(e -> veins.put(e.name, e.vein));
        veins.forEach((name, v) -> {
            Bounds b = v.where();
            List<String> missing = new ArrayList<>();
            if (b.dims() != null) b.dims().stream().filter(d -> !levels.contains(d)).forEach(d -> missing.add("dimension " + d));
            for (Biomes list : Arrays.asList(b.only(), b.except())) {
                if (list != null) list.unknown(biomes).forEach(u -> missing.add("biome " + u));
            }
            if (!missing.isEmpty()) lines.add("  " + name + ": not in this world, never matches: " + String.join(", ", missing));
        });
        lines.forEach(l -> LOG.warn("[{}] {}", OreVeinTweaker.MOD_ID, l));
        return lines;
    }

    private static Vein vein(VeinConfig.Vein cfg, Block ore, Block raw, Block filler) {
        // A disabled vein is also sized to zero, so it is never even computed.
        boolean on = cfg.enabled().get();
        return new Vein(on, shiftFor(on ? cfg.size().get() : 0), cfg.oreAmount().get(), cfg.rawBlockAmount().get(),
                Palette.parse(cfg.ore().get(), ore), null, Palette.parse(cfg.rawBlock().get(), raw),
                Palette.parse(cfg.filler().get(), filler),
                Bounds.of(List.copyOf(cfg.dimensions().get()), List.copyOf(cfg.biomes().get()), List.copyOf(cfg.exceptBiomes().get())));
    }
}
