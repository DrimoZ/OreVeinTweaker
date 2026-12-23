package dev.drimoz.oreveintweaker;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.jetbrains.annotations.Nullable;

/**
 * A vein added by a file or a config slot: vanilla's vein algorithm (OreVeinifier.create) on vanilla's noises, read
 * at a shifted position so that its ribbons do not follow copper's. Only copper's half of the toggle is used, so
 * size 1 is one vanilla type.
 */
final class NewVein {
    /** Vanilla's limit: a block whose toggle reaches it is in a zone. */
    private static final double ZONE_THRESHOLD = VeinMath.VANILLA_THRESHOLD;
    /** A zone's height in noise units, fitted on veins of 41 to 110 blocks counted by {@link DevMeasures}. */
    private static final double ZONE_HEIGHT = 300;
    /** The height of the band that VeinMath's zone counts were measured in. */
    private static final int MEASURED_BAND = 110;

    final String name;
    final Vein vein;
    final int minY;
    final int maxY;
    final VeinShape shape;
    final VeinMath.Body body;
    /** Null = placed in the noise stage. */
    @Nullable
    final RockRules rockRules;
    /** The vein this one stays inside (`near`). Set once, before the rules are published. */
    @Nullable
    Anchor anchor;

    private final String randomKey;
    private final double scaleX;
    private final double scaleY;
    private final double scaleZ;
    private final int offsetX;
    private final int offsetZ;
    private final double coreLimit;
    private volatile WorldRandom worldRandom;

    private record WorldRandom(PositionalRandomFactory world, PositionalRandomFactory vein) {}

    /**
     * @param randomKey names the vein's own random stream, so its blocks do not depend on the other veins
     * @param slot      sets how far sideways the noises are read
     */
    NewVein(String name, String randomKey, int slot, Vein vein, int minY, int maxY, VeinShape shape, VeinMath.Body body,
            @Nullable RockRules rockRules) {
        this.name = name;
        this.randomKey = randomKey;
        this.vein = vein;
        this.minY = minY;
        this.maxY = maxY;
        this.shape = shape;
        this.body = body;
        this.rockRules = rockRules;
        this.scaleX = 1 / shape.x();
        this.scaleY = 1 / shape.y();
        this.scaleZ = 1 / shape.z();
        this.offsetX = 10007 * (slot + 1);
        this.offsetZ = 7001 * (slot + 1);
        this.coreLimit = vein.mix() == null ? 0 : VeinMath.coreLimit(body, vein.mix().oreAndRaw());
    }

    boolean reaches(int y) {
        return y >= minY && y <= maxY;
    }

    boolean generatesIn(@Nullable ResourceLocation dimension, boolean hasVanillaVeins) {
        return vein.bounds().allowsDimension(dimension, hasVanillaVeins)
                && (anchor == null || anchor.generatesIn(dimension, hasVanillaVeins));
    }

    // Where the noises are read for a block. The offset is added after the scale, so that a shape never brings the
    // ribbons of two veins together. minY + 60 dates from noises that stopped at Y -60: changing it moves every vein.

    double noiseX(int x) {
        return x * scaleX + offsetX;
    }

    double noiseY(int y) {
        return (y - minY - 60) * scaleY;
    }

    double noiseZ(int z) {
        return z * scaleZ + offsetZ;
    }

    /** The toggle at a noise position. Only the zones follow the frequency's scale, not the ribbons. */
    private double toggle(VeinNoises noises, double nx, double ny, double nz) {
        double scale = body.zoneScale();
        return noises.toggleAt(nx * scale, ny * scale, nz * scale);
    }

    double ridged(VeinNoises noises, double nx, double ny, double nz) {
        double thickness = shape.thickness();
        return noises.ridgedAt(nx / thickness, ny / thickness, nz / thickness);
    }

    /** The shifted toggle at a noise position of height y, or NaN outside the vein's zones. */
    double zoneToggle(VeinNoises noises, double nx, double ny, double nz, int y) {
        double toggle = toggle(noises, nx, ny, nz);
        if (toggle <= 0 && !body.bothHalves()) return Double.NaN;
        toggle += body.shift();
        return toggle + edgeThinning(y) < ZONE_THRESHOLD ? Double.NaN : toggle;
    }

    /** Whether a noise position is in a zone, the thinning at the ends of the heights aside. */
    boolean isInUnthinnedZone(VeinNoises noises, double nx, double ny, double nz) {
        double toggle = toggle(noises, nx, ny, nz);
        return (toggle > 0 || body.bothHalves()) && toggle + body.shift() >= ZONE_THRESHOLD;
    }

    boolean isInZone(VeinNoises noises, int x, int y, int z) {
        return !Double.isNaN(zoneToggle(noises, noiseX(x), noiseY(y), noiseZ(z), y));
    }

    boolean isInRibbon(double ridged) {
        return ridged >= body.inner() && ridged < body.outer();
    }

    /** Whether a block is in the part of the vein that a core layout fills with ore. */
    boolean isInCore(double zoneToggle, double ridged, int y) {
        return body.solid() ? zoneToggle + edgeThinning(y) >= coreLimit : ridged < coreLimit;
    }

    /**
     * Whether no block of the cube starting there can be in the vein: the noises at its middle, plus the most they can
     * change up to a corner, stay out of the zones or of the ribbons. A strict bound: no block is ever lost.
     */
    boolean isCubeEmpty(VeinNoises noises, int x, int y, int z, int size) {
        double half = (size - 1) / 2.0;
        double nx = noiseX(x) + half * scaleX;
        double ny = noiseY(y) + half * scaleY;
        double nz = noiseZ(z) + half * scaleZ;
        double reach = half * Math.sqrt(scaleX * scaleX + scaleY * scaleY + scaleZ * scaleZ);
        double rounding = 1e-6;

        double highestToggle = toggle(noises, nx, ny, nz) + reach * body.zoneScale() * noises.toggleSlope() + rounding;
        if (highestToggle <= 0 && !body.bothHalves()) return true;
        if (highestToggle + body.shift() < ZONE_THRESHOLD) return true;

        // Ribbons are finer than zones: a big cube may always hold one, so the noise is not worth reading.
        if (size > 2 || body.solid()) return false;
        double lowestRidged = ridged(noises, nx, ny, nz) - reach / shape.thickness() * noises.ridgedSlope() - rounding;
        return lowestRidged >= body.outer();
    }

    private double edgeThinning(int y) {
        return edgeThinning(y, minY, maxY, shape.fade());
    }

    /** How much vanilla lowers the toggle near both ends of a vein's heights, over {@code fade} blocks. */
    private static double edgeThinning(int y, int minY, int maxY, int fade) {
        return fade == 0 ? 0 : Mth.clampedMap(Math.min(maxY - y, y - minY), 0, fade, -0.2, 0);
    }

    RandomSource randomAt(PositionalRandomFactory world, int x, int y, int z) {
        WorldRandom cached = worldRandom;
        if (cached == null || cached.world() != world) {
            cached = new WorldRandom(world, world.fromHashOf(OreVeinTweaker.MOD_ID + ":" + randomKey).forkPositional());
            worldRandom = cached;
        }
        return cached.vein().at(x, y, z);
    }

    // ---- Estimates for the reload report ----

    /** The vein's blocks in a chunk, before caves and the surface take theirs. */
    double estimatedBlocksPerChunk() {
        double shares = 0;
        for (int y = minY; y <= maxY; y++) {
            shares += VeinMath.half(ZONE_THRESHOLD - body.shift() - edgeThinning(y));
        }
        return 256 * shares * body.filled();
    }

    /**
     * The number of veins in 10 x 10 chunks. A stretched shape spreads its zones sideways, and a band counts every
     * zone it crosses, so the count is not proportional to the height.
     */
    double estimatedVeinsPer100Chunks() {
        double scale = body.zoneScale();
        double height = (maxY - minY + 1) * scale;
        double measuredHeight = MEASURED_BAND * scale;
        return VeinMath.zones(ZONE_THRESHOLD - body.shift(), scale) * scaleX * scaleZ
                * (height + ZONE_HEIGHT) / (measuredHeight + ZONE_HEIGHT);
    }

    /**
     * What `near` points at. A vein that has one only generates inside the anchor's zones. They are read from the
     * noises, never from placed blocks, so the result does not depend on the order chunks generate in.
     */
    sealed interface Anchor {
        int minY();

        int maxY();

        boolean generatesIn(@Nullable ResourceLocation dimension, boolean hasVanillaVeins);

        /** @param chunk gives the biomes; null = ignore them */
        boolean contains(VeinNoises noises, @Nullable ChunkAccess chunk, int x, int y, int z);
    }

    record NewVeinAnchor(NewVein target) implements Anchor {
        @Override
        public int minY() {
            return target.minY;
        }

        @Override
        public int maxY() {
            return target.maxY;
        }

        @Override
        public boolean generatesIn(@Nullable ResourceLocation dimension, boolean hasVanillaVeins) {
            return target.vein.bounds().allowsDimension(dimension, hasVanillaVeins);
        }

        @Override
        public boolean contains(VeinNoises noises, @Nullable ChunkAccess chunk, int x, int y, int z) {
            return target.reaches(y) && target.isInZone(noises, x, y, z)
                    && (chunk == null || target.vein.bounds().allowsBiome(chunk, x, y, z));
        }
    }

    /** @param toggleSign the half of the toggle it uses: 1 for copper, -1 for iron */
    record VanillaAnchor(Vein vein, int minY, int maxY, int toggleSign) implements Anchor {
        /** The heights are those of vanilla's OreVeinifier.VeinType. */
        static VanillaAnchor copper(Vein vein) {
            return new VanillaAnchor(vein, 0, 50, 1);
        }

        static VanillaAnchor iron(Vein vein) {
            return new VanillaAnchor(vein, -60, -8, -1);
        }

        @Override
        public boolean generatesIn(@Nullable ResourceLocation dimension, boolean hasVanillaVeins) {
            return hasVanillaVeins && vein.enabled() && vein.bounds().allowsDimension(dimension, true);
        }

        @Override
        public boolean contains(VeinNoises noises, @Nullable ChunkAccess chunk, int x, int y, int z) {
            if (y < minY || y > maxY) return false;
            double toggle = toggleSign * noises.toggleAt(x, y, z);
            if (toggle <= 0) return false;
            double thinning = edgeThinning(y, minY, maxY, VeinShape.RIBBON.fade());
            return toggle + vein.shift() + thinning >= ZONE_THRESHOLD
                    && (chunk == null || vein.bounds().allowsBiome(chunk, x, y, z));
        }
    }
}
