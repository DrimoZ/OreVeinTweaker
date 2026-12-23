package dev.drimoz.oreveintweaker;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseSettings;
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
    private static final double VANILLA_ORE = ORE_PER_FILLER / (1 + ORE_PER_FILLER);

    enum Role { ORE, RAW, FILLER }

    /**
     * @param shift added to |toggle|: positive grows the veins, negative shrinks them, -inf removes them
     * @param oreDeep the ore in deepslate, null for none (the vanilla veins, the config slots)
     * @param filler  null = the rock already there (vein files only)
     * @param mix     null = ore_amount and raw_block_amount, vanilla's proportions multiplied
     */
    record Vein(boolean enabled, double shift, double oreAmount, double rawAmount,
                        Palette ore, @Nullable Palette oreDeep, Palette raw, @Nullable Palette filler, Bounds where, @Nullable Mix mix) {
        BlockState block(Role role, RandomSource random, int y) {
            if (role == Role.FILLER && filler == null) return LEAVE;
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

    /** Stands for "this block is the vein's, and stays the rock it is": a vein without a filler. Never placed. */
    static final BlockState LEAVE = Blocks.STRUCTURE_VOID.defaultBlockState();

    /** Where a vein's ore lies: as vanilla (richer towards the middle of a zone), evenly, or all at the ribbons' core. */
    enum Layout { VANILLA, EVEN, CORE }

    /** `ore_percent` and `raw_percent`, as shares of the vein's blocks: the filler is the rest. */
    record Mix(Layout layout, double ore, double raw) {
        double both() {
            return ore + raw;
        }
    }

    /**
     * The rocks a vein goes in, and its ore in each (`match_rock`, `ore_by_rock`, `rocks`). A vein that has one is
     * placed after the rocks of other mods instead of in the noise stage, where there is only plain stone.
     *
     * @param only    null = every rock
     * @param given   `ore_by_rock`
     * @param matched `match_rock`: by rock, the ore's block to use instead
     */
    record Host(@Nullable Set<Block> only, Set<Block> except, Map<Block, Palette> given, Map<Block, Map<Block, Block>> matched,
                        Set<Block> rocks) {
        boolean takes(Block b) {
            if (except.contains(b)) return false;
            return only != null ? only.contains(b) : rocks.contains(b) || given.containsKey(b) || matched.containsKey(b);
        }

        BlockState block(Vein v, Role role, RandomSource random, BlockState rock) {
            if (role == Role.FILLER) return v.filler() == null ? rock : v.filler().pick(random);
            // Without a raw_block, a raw block is one more ore: in its rock like the others.
            if (role == Role.RAW && v.raw() != v.ore()) return v.raw().pick(random);
            Palette here = given.get(rock.getBlock());
            if (here == null && v.oreDeep() != null && rock.is(Blocks.DEEPSLATE)) here = v.oreDeep();
            if (here != null) return here.pick(random);
            BlockState ore = v.ore().pick(random);
            Block variant = matched.getOrDefault(rock.getBlock(), Map.of()).get(ore.getBlock());
            // Tuff, which rarely has ores of its own: vanilla puts its deepslate ones there.
            if (variant == null && rock.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)) {
                if (v.oreDeep() != null) return v.oreDeep().pick(random);
                variant = matched.getOrDefault(Blocks.DEEPSLATE, Map.of()).get(ore.getBlock());
            }
            return variant == null ? ore : variant.defaultBlockState();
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
        final VeinShape shape;
        final VeinMath.Body body;
        final double sx, sy, sz;
        /** Where the ore stops in a `core` layout (VeinMath.coreLimit). */
        final double core;
        /** Null for a vein of the noise stage. */
        @Nullable final Host host;
        /** The vein this one only generates near; set by rebuild before the snapshot is published. */
        @Nullable Master near;
        private volatile Seeded seeded;

        private record Seeded(PositionalRandomFactory base, PositionalRandomFactory forked) {}

        Extra(String name, String key, int slot, Vein vein, int minY, int maxY, VeinShape shape, VeinMath.Body body, @Nullable Host host) {
            this.name = name;
            this.key = key;
            this.slot = slot;
            this.vein = vein;
            this.minY = minY;
            this.maxY = maxY;
            this.shape = shape;
            this.body = body;
            this.host = host;
            this.sx = 1 / shape.x();
            this.sy = 1 / shape.y();
            this.sz = 1 / shape.z();
            this.core = vein.mix() == null ? 0 : VeinMath.coreLimit(body, vein.mix().both());
        }

        /** The toggle at a noise position: only the zones scale, the ribbons inside keep theirs. */
        double toggle(VeinNoises n, double ax, double ay, double az) {
            double k = body.zoneScale();
            return n.toggle(ax * k, ay * k, az * k);
        }

        /** The shifted toggle there, or NaN outside the vein's zones. */
        double inZone(VeinNoises n, double ax, double ay, double az, int y) {
            double t = toggle(n, ax, ay, az);
            if (t <= 0 && !body.bothHalves()) return Double.NaN;
            t += body.shift();
            return t + edge(y, minY, maxY, shape.fade()) < 0.4 ? Double.NaN : t;
        }

        /**
         * Whether no block of the cube from there, `size` blocks a side, can be the vein's: each noise at its middle,
         * plus the most it can change up to a corner block, is still out of the zones, or of the ribbons. A bound,
         * not an estimate: no block is lost.
         */
        boolean emptyCube(VeinNoises n, int x, int y, int z, int size) {
            double half = (size - 1) / 2.0, k = body.zoneScale();
            double ax = nx(x) + half * sx, ay = ny(y) + half * sy, az = nz(z) + half * sz;
            double reach = half * Math.sqrt(sx * sx + sy * sy + sz * sz);
            double most = toggle(n, ax, ay, az) + reach * k * n.toggleSlope() + 1e-6;
            if (most <= 0 && !body.bothHalves() || most + body.shift() < 0.4) return true;
            // The ribbons are finer than the zones: a big cube always may have one, and reading them is wasted.
            return size <= 2 && !body.solid()
                    && ridged(n, ax, ay, az) - reach / shape.thickness() * n.ridgedSlope() - 1e-6 >= body.outer();
        }

        /** The ridged noise: read closer together, the ribbons are thicker and further apart, and fill as much. */
        double ridged(VeinNoises n, double ax, double ay, double az) {
            double k = shape.thickness();
            return n.ridged(ax / k, ay / k, az / k);
        }

        // Where the noises are read. The slot's offset is added after the stretch, so shapes never bring
        // two slots' ribbons together. Ribbon reads exactly the positions it always did.
        double nx(int x) { return x * sx + dx(); }
        double ny(int y) { return (y - minY - 60) * sy; }
        double nz(int z) { return z * sz + dz(); }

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
            if (file != null) {
                if (Double.isNaN(file.inZone(n, file.nx(x), file.ny(y), file.nz(z), y))) return false;
            } else {
                // Vanilla's copper and iron read the toggle unshifted; VeinNoises equals the router's there.
                double t = sign * n.toggle(x, y, z);
                if (t <= 0 || t + vanilla.shift() + edge(y, minY(), maxY(), VeinShape.RIBBON.fade()) < 0.4) return false;
            }
            Bounds w = vein().where();
            return !w.biomeLimited() || chunk != null && w.biomeAllows(chunk, x, y, z);
        }
    }

    /** Vanilla's thinning over the 20 blocks at each end of a vein's heights; `fade` sets how many. */
    private static double edge(int y, int minY, int maxY, int fade) {
        return fade == 0 ? 0 : Mth.clampedMap(Math.min(maxY - y, y - minY), 0, fade, -0.2, 0);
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

    /**
     * Vein blocks (ore, raw and filler) a 16 x 16 column of the vein's heights gets, as placed by the noise
     * stage: caves, lakes and the surface rule take theirs afterwards. Copper's half of the zone, thinned
     * near the ends like the algorithm does, times the share the ribbons fill (all of it for a mass).
     */
    static double blocksPerChunk(Extra e) {
        double sum = 0;
        for (int y = e.minY; y <= e.maxY; y++) {
            sum += VeinMath.half(VeinMath.VANILLA_THRESHOLD - e.body.shift() - edge(y, e.minY, e.maxY, e.shape.fade()));
        }
        return 256 * sum * e.body.filled();
    }

    /** Ore and raw blocks among vein blocks: vanilla's measured 1 for 4 filler (0.2), which ore_amount scales. */
    static double oreShare(Vein v) {
        return v.mix() != null ? v.mix().both() : Math.min(1, ORE_PER_FILLER / (1 + ORE_PER_FILLER) * v.oreAmount());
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
        return v.block(role(v, entry.role(), false, random), random, 0); // copper and iron have no deepslate ore of ours: y unused
    }

    /**
     * Vanilla's four vein noises, read directly. The router's own versions are cut to Y -60..51 and are 0
     * outside the overworld (the Nether and End routers have none), which is what kept the new veins in
     * the overworld and under 110 blocks of height. Same noises, same seed, same scales as
     * NoiseRouterData: DevTools checks at every dev start that the values are identical.
     */
    record VeinNoises(NormalNoise toggle, NormalNoise veinA, NormalNoise veinB, NormalNoise gap,
                      double toggleSlope, double ridgedSlope) {
        // The router adds constant(-0.08F): a float, so this exact double.
        private static final double RIDGED_OFFSET = -0.08F;

        static VeinNoises of(RandomState state) {
            NormalNoise toggle = state.getOrCreateNoise(Noises.ORE_VEININESS);
            NormalNoise a = state.getOrCreateNoise(Noises.ORE_VEIN_A), b = state.getOrCreateNoise(Noises.ORE_VEIN_B);
            return new VeinNoises(toggle, a, b, state.getOrCreateNoise(Noises.ORE_GAP), slope(toggle) * 1.5,
                    Math.max(slope(a), slope(b)) * 4);
        }

        /**
         * The most a noise can change per unit of position, from its own parameters: a datapack may replace it.
         * 3.75 is the steepest a layer of Perlin noise can be with vanilla's 12 gradients (at the middle of a cell,
         * the worst gradients at its corners); maxValue counts 2 per layer and per noise, so a quarter of it is the
         * layers' weights; the second noise is read 1.018 times as close.
         */
        private static double slope(NormalNoise noise) {
            var p = noise.parameters();
            if (p.amplitudes().doubleStream().anyMatch(a -> a < 0)) return Double.POSITIVE_INFINITY;
            double finest = Math.pow(2, p.firstOctave() + p.amplitudes().size() - 1);
            return 3.75 * noise.maxValue() / 4 * (1 + 1.0181268882175227) * finest;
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
     * A vein in one chunk, with the cubes of 4 then 2 blocks a side it cannot be in, each looked at once. Reading the
     * noises for every block was most of a vein's cost, and nearly all of a chunk is outside its zones.
     */
    static final class Here {
        final Extra e;
        private final int x0, z0;
        /** 0 = not looked at yet, 1 = to look into, 2 = empty. Null = no chunk. One thread builds a chunk. */
        @Nullable private final byte[] fours, twos;

        Here(Extra e, @Nullable ChunkPos chunk) {
            this.e = e;
            x0 = chunk == null ? 0 : chunk.getMinBlockX();
            z0 = chunk == null ? 0 : chunk.getMinBlockZ();
            fours = chunk == null ? null : new byte[16 * ((e.maxY - e.minY) / 4 + 1)];
            twos = chunk == null ? null : new byte[64 * ((e.maxY - e.minY) / 2 + 1)];
        }

        /** Only for a y in the vein's heights. */
        boolean empty(VeinNoises n, int x, int y, int z) {
            int dx = x - x0, dy = y - e.minY, dz = z - z0;
            if (fours == null || (dx & ~15) != 0 || (dz & ~15) != 0) return false;
            return empty(n, fours, 2, dx, dy, dz) || empty(n, twos, 1, dx, dy, dz);
        }

        private boolean empty(VeinNoises n, byte[] cubes, int bits, int dx, int dy, int dz) {
            int cx = dx >> bits, cy = dy >> bits, cz = dz >> bits, side = 4 - bits, i = (cy << side | cz) << side | cx;
            if (cubes[i] == 0) {
                cubes[i] = (byte) (e.emptyCube(n, x0 + (cx << bits), e.minY + (cy << bits), z0 + (cz << bits), 1 << bits) ? 2 : 1);
            }
            return cubes[i] == 2;
        }
    }

    /**
     * The new veins for one chunk, or null when none of them goes in its dimension (then the chunk is
     * left exactly as vanilla makes it). Called once per chunk, when its NoiseChunk is made.
     *
     * @param vanillaVeins whether this dimension's noise settings generate vanilla's large veins
     * @param heights      where this dimension's terrain starts and ends
     */
    @Nullable
    public static NoiseChunk.BlockStateFiller extrasFor(ChunkAccess chunk, @Nullable ResourceLocation dim, boolean vanillaVeins,
                                                        NoiseSettings heights, RandomState state) {
        Rules r = rules;
        if (r == null) return null;
        List<Extra> here = r.extras().stream().filter(e -> e.host == null && e.vein.where().in(dim, vanillaVeins)
                && (e.near == null || e.near.in(dim, vanillaVeins))).toList();
        if (here.isEmpty()) return null;
        List<Here> veins = here.stream().map(e -> new Here(e, chunk.getPos())).toList();
        VeinNoises noises = VeinNoises.of(state);
        PositionalRandomFactory base = state.oreRandom();
        // Bedrock is laid later, in the first and last 5 layers, and only on the plain base block: a vein there left
        // holes through the floor and the roof of the Nether.
        int floor = heights.minY() + 5, roof = heights.minY() + heights.height() - 5;
        return ctx -> {
            if (ctx.blockY() < floor || ctx.blockY() >= roof) return null;
            BlockState placed = applyExtra(ctx, chunk, veins, noises, base, null);
            if (placed == LEAVE) return null;
            if (placed != null && DevTools.ENABLED) DevTools.recordExtra(placed);
            return placed;
        };
    }

    /**
     * The veins that depend on the rock, once it is all there: called for each chunk after the UNDERGROUND_ORES
     * features (ChunkGeneratorMixin). The same algorithm as in the noise stage: it only reads the noises at a
     * position, so it does not matter when it runs. Structures are built by then: their volume is left alone, as
     * the stone and deepslate of an ancient city or a stronghold are walls, not rock.
     */
    public static void placeInRock(WorldGenLevel level, ChunkAccess chunk, ChunkGenerator generator, StructureManager structures) {
        Rules r = rules;
        if (r == null || r.extras().stream().allMatch(e -> e.host == null)) return;
        ResourceLocation dim = level.getLevel().dimension().location();
        boolean vanillaVeins = generator instanceof NoiseBasedChunkGenerator g && g.generatorSettings().value().oreVeinsEnabled();
        List<Extra> here = r.extras().stream().filter(e -> e.host != null && e.vein.where().in(dim, vanillaVeins)
                && (e.near == null || e.near.in(dim, vanillaVeins))).toList();
        if (here.isEmpty()) return;
        List<Here> veins = here.stream().map(e -> new Here(e, chunk.getPos())).toList();
        RandomState state = level.getLevel().getChunkSource().randomState();
        VeinNoises noises = VeinNoises.of(state);
        PositionalRandomFactory base = state.oreRandom();
        LevelChunkSection[] sections = chunk.getSections();
        int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
        List<BoundingBox> built = structures.startsForStructure(chunk.getPos(), s -> true).stream().flatMap(s -> s.getPieces().stream())
                .map(StructurePiece::getBoundingBox).filter(b -> b.intersects(x0, z0, x0 + 15, z0 + 15)).toList();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection section = sections[i];
            int y0 = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(i));
            List<Here> inSection = veins.stream().filter(h -> h.e.minY < y0 + 16 && h.e.maxY >= y0
                    && !section.hasOnlyAir() && section.maybeHas(b -> h.e.host.takes(b.getBlock()))).toList();
            if (inSection.isEmpty()) continue;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState rock = section.getBlockState(x, y, z);
                if (rock.isAir()) continue;
                BlockState placed = applyExtra(new DensityFunction.SinglePointContext(x0 + x, y0 + y, z0 + z), chunk, inSection, noises, base, rock);
                if (placed == null || placed == rock) continue;
                BlockPos pos = new BlockPos(x0 + x, y0 + y, z0 + z);
                if (built.stream().anyMatch(b -> b.isInside(pos))) continue;
                // The section and not the chunk: rock for ore is as solid, so no heightmap changes, and the light
                // stage, which comes later, looks for the blocks that glow by itself.
                section.setBlockState(x, y, z, placed, false);
                if (DevTools.ENABLED) DevTools.recordExtra(placed);
            }
        }
    }

    /**
     * Vanilla's vein algorithm (OreVeinifier.create, unchanged since 1.18) for the extra veins, where
     * vanilla placed nothing. Copper's half of the toggle (> 0) only, so size 1 matches one vanilla type.
     *
     * @param base the world's ore random, the one vanilla's veins use: every extra vein derives its own stream
     * @param rock the block to replace, for the veins that look at it; null in the noise stage, where all is stone
     * @return the block to place, LEAVE for a vein's block that stays the rock, or null when no extra vein is here
     */
    @Nullable
    private static BlockState applyExtra(DensityFunction.FunctionContext ctx, @Nullable ChunkAccess chunk, List<Here> veins, VeinNoises n,
                                         PositionalRandomFactory base, @Nullable BlockState rock) {
        int x = ctx.blockX(), y = ctx.blockY(), z = ctx.blockZ();
        for (Here here : veins) {
            Extra e = here.e;
            if (y < e.minY || y > e.maxY || here.empty(n, x, y, z) || rock != null && !e.host.takes(rock.getBlock())) continue;
            double ax = e.nx(x), ay = e.ny(y), az = e.nz(z);
            double t = e.inZone(n, ax, ay, az, y);
            if (Double.isNaN(t)) continue;
            RandomSource random = e.random(base).at(x, y, z);
            // The holes, 30% as vanilla. A mass has none: its blobs are solid.
            if (e.body.keep() < 1 && random.nextFloat() > e.body.keep()) continue;
            double ridged = 0;
            if (!e.body.solid()) {
                ridged = e.ridged(n, ax, ay, az);
                if (ridged >= e.body.outer() || ridged < e.body.inner()) continue;
            }
            // After the ribbons, which few points pass: one more noise read, on those only.
            if (e.near != null && !e.near.zone(n, chunk, x, y, z)) continue;
            // Last, being the dearest test: only blocks the vein would fill look their biome up. Out of its
            // biomes, the next vein still gets its chance here.
            if (e.vein.where().biomeLimited() && (chunk == null || !e.vein.where().biomeAllows(chunk, x, y, z))) continue;
            // Veins are placed before the ground (grass, sand, dirt) is laid, which only covers stone: a vein
            // block left as the top of its column stuck out of the desert. Near the surface, a block is not
            // placed when the one above is air or water. The noise chunk fills each column from the top down,
            // so that block is already final. Deeper, cave floors keep their veins.
            // The block above first: the surface level works the terrain's density out down each column, and asked
            // for every block it was most of a vein's cost.
            if (chunk != null && ctx instanceof NoiseChunk nc) {
                BlockState above = chunk.getBlockState(new BlockPos(x, y + 1, z));
                if ((above.isAir() || !above.getFluidState().isEmpty()) && y >= nc.preliminarySurfaceLevel(x, z) - SURFACE_MARGIN) continue;
            }
            // The same for a vein placed in the rock, when the ground is known: bare stone tops a mountain.
            if (chunk != null && rock != null && y >= chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z)) continue;
            double richness = Mth.clampedMap(t, 0.4, 0.6, 0.1, 0.3);
            Role role = random.nextFloat() < richness && n.gap(ax, ay, az) > -0.3
                    ? (random.nextFloat() < 0.02F ? Role.RAW : Role.ORE) : Role.FILLER;
            role = role(e.vein, role, e.body.solid() ? t + edge(y, e.minY, e.maxY, e.shape.fade()) >= e.core : ridged < e.core, random);
            return rock == null ? e.vein.block(role, random, y) : e.host.block(e.vein, role, random, rock);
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
        double t = e.toggle(n, e.nx(x), sampleY * e.sy, e.nz(z));
        return (t > 0 || e.body.bothHalves()) && t + e.body.shift() >= 0.4;
    }

    /** Dev check: the share of its zone extra vein {@code i} takes. */
    static double extraFilled(int i) {
        return rules.extras().get(i).body.filled();
    }

    /** A vein zone's height in noise units, fitted on veins of 41 to 110 blocks counted by DevTools (see perTen). */
    static final double ZONE_HEIGHT = 300;

    /** Dev check: whether extra vein {@code i} places a block there, by the real algorithm, biomes aside. */
    static boolean extraPlaces(int i, VeinNoises n, PositionalRandomFactory base, int x, int y, int z) {
        return extraPlaced(i, n, base, x, y, z) != null;
    }

    /** Dev check: the block extra vein {@code i} places there by the real algorithm, biomes aside, or null. */
    @Nullable
    static BlockState extraPlaced(int i, VeinNoises n, PositionalRandomFactory base, int x, int y, int z) {
        Extra e = rules.extras().get(i);
        return applyExtra(new DensityFunction.SinglePointContext(x, y, z), null, List.of(new Here(e, null)), n, base,
                e.host == null ? null : STONE);
    }

    /**
     * Dev check: of every block of a chunk of extra vein {@code i}, how many were skipped unread (Here), and how many
     * of those are in its ribbons after all, which must be none.
     */
    static int[] extraSkipped(int i, VeinNoises n, ChunkPos chunk) {
        Extra e = rules.extras().get(i);
        Here here = new Here(e, chunk);
        int skipped = 0, lost = 0, all = 0;
        for (int y = e.maxY; y >= e.minY; y--) for (int z = chunk.getMinBlockZ(); z <= chunk.getMaxBlockZ(); z++) {
            for (int x = chunk.getMinBlockX(); x <= chunk.getMaxBlockX(); x++) {
                all++;
                if (!here.empty(n, x, y, z)) continue;
                skipped++;
                double ax = e.nx(x), ay = e.ny(y), az = e.nz(z);
                if (!Double.isNaN(e.inZone(n, ax, ay, az, y)) && (e.body.solid() || e.ridged(n, ax, ay, az) < e.body.outer())) lost++;
            }
        }
        return new int[]{all, skipped, lost};
    }

    private static final BlockState STONE = Blocks.STONE.defaultBlockState();

    /** Dev check: whether a block extra vein {@code i} placed is its filler, to count its ore apart. */
    static boolean extraFiller(int i, BlockState placed) {
        Palette filler = rules.extras().get(i).vein.filler();
        return filler == null ? placed == LEAVE || placed == STONE : filler.has(placed);
    }

    static double extraScale(int i) {
        return rules.extras().get(i).body.zoneScale();
    }

    static int[] extraHeights(int i) {
        Extra e = rules.extras().get(i);
        return new int[]{e.minY, e.maxY};
    }

    /**
     * Re-rolls a vein block's role for ore_amount and raw_block_amount, or for the percentages.
     *
     * @param core whether the block is in the part a `core` layout gives to the ore
     */
    private static Role role(Vein v, Role role, boolean core, RandomSource random) {
        Mix mix = v.mix();
        if (mix != null) {
            boolean ore = switch (mix.layout()) {
                // Vanilla's own 20%, thinned or topped up to the share asked for: richer in the middle still.
                case VANILLA -> role != Role.FILLER ? mix.both() >= VANILLA_ORE || random.nextDouble() < mix.both() / VANILLA_ORE
                        : mix.both() > VANILLA_ORE && random.nextDouble() < (mix.both() - VANILLA_ORE) / (1 - VANILLA_ORE);
                case EVEN -> random.nextDouble() < mix.both();
                case CORE -> core;
            };
            return !ore ? Role.FILLER : random.nextDouble() * mix.both() < mix.raw() ? Role.RAW : Role.ORE;
        }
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
        return role;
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
                    cfg.minY().get(), cfg.maxY().get(), VeinShape.RIBBON,
                    VeinMath.body(VeinShape.RIBBON, cfg.vein().size().get(), 1), null);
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
        Rocks rocks = new Rocks();
        Map<VeinFiles.Spec, List<String>> hostLines = new HashMap<>();
        for (VeinFiles.Spec s : loaded.specs()) {
            if (!s.enabled()) continue;
            Palette ore = Palette.parse(s.ore(), Blocks.STONE);
            VeinMath.Body body = VeinMath.body(s.shape(), s.size(), s.frequency());
            List<String> hostLine = new ArrayList<>();
            hostLines.put(s, hostLine);
            Extra e = new Extra(s.name(), "vein:" + s.seed(), VeinConfig.EXTRA.length + Math.floorMod(s.seed().hashCode(), 50_000),
                    new Vein(true, body.shift(), s.oreAmount(), s.rawAmount(), ore,
                            s.oreDeepslate() == null ? null : Palette.parse(s.oreDeepslate(), Blocks.STONE),
                            s.raw() == null ? ore : Palette.parse(s.raw(), Blocks.STONE),
                            s.filler() == null ? null : Palette.parse(s.filler(), Blocks.STONE),
                            Bounds.of(s.dimensions(), s.biomes(), s.exceptBiomes()), s.mix()),
                    s.minY(), s.maxY(), s.shape(), body, s.rock() == null ? null : rocks.host(s.rock(), ore, hostLine));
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
            // or spread the zones sideways by its stretch: 1 / (x * z) as many per area. The band's height: a zone is about
            // ZONE_HEIGHT tall in noise units, so a band counts the zones it crosses, (height + zone) / (110 + zone)
            // of the measured band. Linear was half the count in bands of 40 to 50 blocks, which cut zones, not fewer.
            double k = e.body.zoneScale(), h = (e.maxY - e.minY + 1) * k, h0 = 110 * k;
            double perTen = VeinMath.zones(VeinMath.VANILLA_THRESHOLD - e.body.shift(), k) * e.sx * e.sz
                    * (h + ZONE_HEIGHT) / (h0 + ZONE_HEIGHT);
            double blocks = blocksPerChunk(e);
            describe(lines, s.name(), e.vein, s.size(), range(e)
                    + (s.frequency() == 1 ? "" : ", frequency " + num(s.frequency()))
                    + ", about " + sig(perTen) + " veins per 10x10 chunks, " + sig(blocks * oreShare(e.vein))
                    + " ore per chunk, " + sig(blocks * 100 / perTen) + " blocks per vein"
                    + (s.shape() == VeinShape.RIBBON ? "" : ", " + s.shape().describe())
                    + (s.near() == null ? "" : ", near " + s.near())
                    + (s.seed().equals(s.name()) ? "" : ", seed " + s.seed()));
            // Left out rather than generated everywhere: a typo in `near` would have filled the world with it.
            if (problem != null) {
                lines.add("    " + problem + ", so it never generates");
                extras.remove(e);
            }
            lines.addAll(hostLines.get(s));
            s.notes().forEach(n -> lines.add("    " + n));
            if (e.body.full()) {
                lines.add("    frequency x size is more than all the rock there is: every block of its heights is vein, but its holes");
            }
            if (s.filler() != null && oreShare(e.vein) >= 1) {
                lines.add("    it is 100% ore, so its filler never shows: lower " + (s.mix() == null ? "ore_amount (5 = only ore)" : "ore_percent"));
            }
            String twin = seeds.putIfAbsent(s.seed(), s.name());
            if (twin != null) lines.add("    same seed as " + twin + ": the same ribbons, so " + twin + " hides it");
        });
        // Slaves first: the first vein to claim a block wins it, and a slave's ribbons lie in its master's zone.
        extras.sort(java.util.Comparator.comparing(e -> e.near == null));
        loaded.errors().forEach(err -> lines.add("  SKIPPED " + err));
        if (extras.size() > MANY_VEINS) {
            LOG.warn("[{}] {} extra veins are on: each one adds about 1% to chunk generation time per 50 blocks of height (measured)",
                    OreVeinTweaker.MOD_ID, extras.size());
            lines.add("  " + extras.size() + " new veins: each one adds about 1% to chunk generation time per 50 blocks of height");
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
            line.append("size ").append(num(size)).append(v.mix() == null
                    ? ", ore x" + num(v.oreAmount()) + ", raw x" + num(v.rawAmount())
                    : ", " + percent(v.mix().ore()) + " ore, " + percent(v.mix().raw()) + " raw, " + percent(1 - v.mix().both()) + (v.filler() == null ? " rock left" : " filler")
                    + (v.mix().layout() == Layout.VANILLA ? "" : ", " + v.mix().layout().name().toLowerCase(java.util.Locale.ROOT) + " layout"))
                    .append(v.where().describe());
        }
        lines.add(line.toString());
        List<String> unknown = new ArrayList<>(), fallbacks = new ArrayList<>();
        for (Palette p : Arrays.asList(v.ore(), v.oreDeep(), v.raw(), v.filler())) {
            if (p == null) continue;
            for (String u : p.unknown()) if (!unknown.contains(u)) unknown.add(u);
            if (p.fallback() != null && !fallbacks.contains(p.fallback())) fallbacks.add(p.fallback());
        }
        if (!v.enabled() || unknown.isEmpty()) return;
        lines.add("    not in this game, left out: " + String.join(", ", unknown)
                + (fallbacks.isEmpty() ? "" : " (a list with nothing left uses " + String.join(", ", fallbacks) + ")"));
    }

    private static String percent(double share) {
        return num(Math.round(share * 1000) / 10.0) + "%";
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
        return new Vein(on, VeinMath.shiftFor(on ? cfg.size().get() : 0), cfg.oreAmount().get(), cfg.rawBlockAmount().get(),
                Palette.parse(cfg.ore().get(), ore), null, Palette.parse(cfg.rawBlock().get(), raw),
                Palette.parse(cfg.filler().get(), filler),
                Bounds.of(List.copyOf(cfg.dimensions().get()), List.copyOf(cfg.biomes().get()), List.copyOf(cfg.exceptBiomes().get())), null);
    }
}
