package dev.drimoz.oreveintweaker;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * Measures of the vein noises, for {@link DevTools}: the tables of {@link VeinMath} come from here, and the same counts
 * on the player's veins tell whether `size`, `frequency` and the shapes still do what the wiki says.
 */
final class DevMeasures {
    private static final int VANILLA_MIN_Y = -60;
    private static final int VANILLA_HEIGHTS = 111;
    private static final double ZONE_THRESHOLD = VeinMath.VANILLA_THRESHOLD;

    // Zones are counted in a few boxes far from each other, on a grid of points.
    private static final int BOXES = 4;
    private static final int BOX_DISTANCE = 50_000;
    private static final int GRID_STEP = 4;
    /** Blocks in 10 x 10 chunks, seen from above. */
    private static final double AREA = 160 * 160;

    private static final int PICTURE_WIDTH = 256;
    private static final int PICTURE_DEPTH = 32;
    private static final int PICTURE_SCALE = 3;

    private final VeinNoises noises;
    private final VeinPlacer placer;

    DevMeasures(VeinNoises noises, PositionalRandomFactory worldRandom) {
        this.noises = noises;
        this.placer = new VeinPlacer(null, noises, worldRandom);
    }

    private static void log(String format, Object... args) {
        OreVeinTweaker.LOG.info(String.format(Locale.ROOT, format, args));
    }

    // ---- Shares of the rock ----

    /** The tables that turn a size into a threshold, and the volume of each vein against vanilla's. */
    void logToggleShares() {
        int points = 200_000;
        RandomSource random = RandomSource.create(42);
        // Close together at the bottom, where the sizes above 3 are.
        double[] thresholds = new double[22];
        for (int i = 0; i < thresholds.length; i++) thresholds[i] = i < 6 ? i * 0.025 : 0.15 + (i - 6) * 0.05;
        long[] reached = new long[thresholds.length];
        long copper = 0, iron = 0, resizedCopper = 0, resizedIron = 0, ribbons = 0;
        List<NewVein> veins = VeinRules.newVeins();
        long[] inZone = new long[veins.size()];

        for (int i = 0; i < points; i++) {
            int x = DevChecks.randomCoordinate(random), z = DevChecks.randomCoordinate(random);
            int y = VANILLA_MIN_Y + random.nextInt(VANILLA_HEIGHTS);
            double toggle = noises.toggleAt(x, y, z);
            double strength = Math.abs(toggle);
            for (int t = 0; t < thresholds.length; t++) if (strength >= thresholds[t]) reached[t]++;
            boolean isVanillaZone = strength >= ZONE_THRESHOLD;
            boolean isResizedZone = Math.abs(VeinRules.resizeToggle(toggle)) >= ZONE_THRESHOLD;
            if (isVanillaZone && toggle > 0) copper++;
            if (isVanillaZone && toggle <= 0) iron++;
            if (isResizedZone && toggle > 0) resizedCopper++;
            if (isResizedZone && toggle <= 0) resizedIron++;
            if (isVanillaZone && noises.ridgedAt(x, y, z) < 0) ribbons++;
            for (int v = 0; v < inZone.length; v++) if (isInZone(veins.get(v), x, y, z)) inZone[v]++;
        }

        log("vein volume vs vanilla with the current config: copper x%.2f, iron x%.2f",
                resizedCopper / (double) copper, resizedIron / (double) iron);
        log("ribbons (ridged < 0) fill %.5f of a vein zone (%d zone points), %.5f of the underground; VANILLA_FILL is %.5f",
                ribbons / (double) (copper + iron), copper + iron, ribbonShare(random), VeinMath.VANILLA_FILL);
        for (int v = 0; v < inZone.length; v++) {
            double filled = veins.get(v).body.filled() / VeinMath.VANILLA_FILL_WITH_HOLES;
            log("%s volume vs vanilla copper: x%.2f", veins.get(v).name, inZone[v] / (double) copper * filled);
        }
        StringBuilder table = new StringBuilder("|vein_toggle| >= a, over " + points + " samples, Y -60..50:");
        for (int t = 0; t < thresholds.length; t++) {
            table.append(String.format(Locale.ROOT, "%n  a=%.3f  %.5f", thresholds[t], reached[t] / (double) points));
        }
        OreVeinTweaker.LOG.info(table.toString());
    }

    /** The noises of ribbons and zones are independent, so the whole underground gives the share more precisely. */
    private double ribbonShare(RandomSource random) {
        int points = 1_000_000;
        long ribbons = 0;
        for (int i = 0; i < points; i++) {
            int x = DevChecks.randomCoordinate(random), y = VANILLA_MIN_Y + random.nextInt(VANILLA_HEIGHTS);
            if (noises.ridgedAt(x, y, DevChecks.randomCoordinate(random)) < 0) ribbons++;
        }
        return ribbons / (double) points;
    }

    /** @param noiseY a height in the noise, before the shape's stretch: the result does not depend on the vein's own heights */
    private boolean isInZone(NewVein vein, int x, int noiseY, int z) {
        return vein.isInUnthinnedZone(noises, vein.noiseX(x), noiseY / vein.shape.y(), vein.noiseZ(z));
    }

    /**
     * OVT_SHAPETEST: the share of its heights that each vein fills, by the real algorithm. Counting the blocks of
     * generated chunks would not tell, as an area holds few veins.
     */
    void logShareOfHeights() {
        int points = 3_000_000;
        RandomSource random = RandomSource.create(42);
        for (NewVein vein : VeinRules.newVeins()) {
            log("%s places %.5f of its height range (%d points)", vein.name, sample(vein, random, points).placed() / (double) points, points);
        }
    }

    private record Sample(long placed, long ore) {}

    private Sample sample(NewVein vein, RandomSource random, int points) {
        long placed = 0, ore = 0;
        for (int i = 0; i < points; i++) {
            int x = DevChecks.randomCoordinate(random), y = DevChecks.randomHeight(random, vein), z = DevChecks.randomCoordinate(random);
            BlockState block = DevChecks.blockAt(placer, vein, x, y, z);
            if (block == null) continue;
            placed++;
            if (!DevChecks.isFiller(vein, block)) ore++;
        }
        return new Sample(placed, ore);
    }

    // ---- Zone counts ----

    private interface PointTest {
        /** @param x,y,z in steps of the grid */
        boolean isInside(int x, int y, int z);
    }

    /**
     * OVT_FREQTEST: the table of VeinMath.ZONES (how many zones 10 x 10 chunks hold, by the scale the toggle is read at
     * and by threshold), then the real counts of each vein, to compare with the estimates of the reload report.
     */
    void logZoneCounts() {
        StringBuilder text = new StringBuilder("vein zones per 10x10 chunks, 110-block band:");
        for (double scale : new double[]{0.25, 0.5, 1, 2, 4, 8}) {
            int side = (int) (Math.min(2048, 4096 / scale) / GRID_STEP);
            int height = (int) Math.ceil(110 * scale / GRID_STEP);
            text.append(String.format(Locale.ROOT, "%n  k=%.2f:", scale));
            float[][] toggles = new float[BOXES][];
            for (int box = 0; box < BOXES; box++) toggles[box] = togglesOfBox(box, side, height);
            for (int tenths = 0; tenths < 10; tenths++) {
                float threshold = tenths * 0.1f;
                int zones = 0;
                for (float[] box : toggles) zones += countGroups(side, height, (x, y, z) -> box[(x * side + z) * height + y] >= threshold);
                text.append(String.format(Locale.ROOT, " %.1f:%.4f(%d)", threshold, perArea(zones, side * GRID_STEP / scale), zones));
            }
        }
        for (NewVein vein : VeinRules.newVeins()) {
            // Zones read at a higher scale are smaller, and need a finer grid.
            int step = Math.max(1, (int) Math.round(GRID_STEP / vein.body.zoneScale()));
            int side = 512, height = (vein.maxY - vein.minY) / step + 1;
            int zones = 0;
            for (int box = 1; box <= BOXES; box++) {
                int start = box * BOX_DISTANCE;
                zones += countGroups(side, height, (x, y, z) ->
                        isInZone(vein, start + x * step, VANILLA_MIN_Y + y * step, start + z * step));
            }
            int points = 2_000_000;
            Sample blocks = sample(vein, RandomSource.create(7), points);
            double perChunk = 256.0 * (vein.maxY - vein.minY + 1) / points;
            text.append(String.format(Locale.ROOT, "%n  %s: %.3g veins per 10x10 chunks measured (%d zones), %.3g ore per chunk, %.3g blocks",
                    vein.name, perArea(zones, side * step), zones, blocks.ore() * perChunk, blocks.placed() * perChunk));
        }
        OreVeinTweaker.LOG.info(text.toString());
    }

    private float[] togglesOfBox(int box, int side, int height) {
        int start = (box + 1) * BOX_DISTANCE;
        float[] toggles = new float[side * side * height];
        for (int x = 0; x < side; x++) {
            for (int z = 0; z < side; z++) {
                for (int y = 0; y < height; y++) {
                    toggles[(x * side + z) * height + y] =
                            (float) noises.toggleAt(start + x * GRID_STEP, y * GRID_STEP, start + z * GRID_STEP);
                }
            }
        }
        return toggles;
    }

    private static double perArea(int zones, double boxSide) {
        return zones * AREA / (BOXES * boxSide * boxSide);
    }

    /** The separate groups of points inside, by flood fill. A group cut by a side of the box counts as one. */
    private static int countGroups(int side, int height, PointTest test) {
        boolean[] left = new boolean[side * side * height];
        for (int i = 0; i < left.length; i++) left[i] = test.isInside(i / height / side, i % height, i / height % side);
        int[] queue = new int[left.length];
        int groups = 0;
        for (int start = 0; start < left.length; start++) {
            if (!left[start]) continue;
            groups++;
            int read = 0, written = 0;
            queue[written++] = start;
            left[start] = false;
            while (read < written) {
                int point = queue[read++];
                int y = point % height, z = point / height % side, x = point / height / side;
                int[] neighbours = {
                        y > 0 ? point - 1 : -1, y < height - 1 ? point + 1 : -1,
                        z > 0 ? point - height : -1, z < side - 1 ? point + height : -1,
                        x > 0 ? point - height * side : -1, x < side - 1 ? point + height * side : -1};
                for (int neighbour : neighbours) {
                    if (neighbour < 0 || !left[neighbour]) continue;
                    left[neighbour] = false;
                    queue[written++] = neighbour;
                }
            }
        }
        return groups;
    }

    // ---- Pictures ----

    /** OVT_SHAPEPNG=(folder): a side view of each vein, for the wiki's page on shapes. */
    void drawShapes(String folder) {
        RandomSource random = RandomSource.create(42);
        for (NewVein vein : VeinRules.newVeins()) {
            Path file = Path.of(folder, vein.name + ".png");
            try {
                Files.createDirectories(file.getParent());
                ImageIO.write(sideView(vein, random), "png", file.toFile());
                OreVeinTweaker.LOG.info("shape picture: {}", file);
            } catch (IOException e) {
                OreVeinTweaker.LOG.error("shape picture failed", e);
            }
        }
    }

    private BufferedImage sideView(NewVein vein, RandomSource random) {
        int height = vein.maxY - vein.minY + 1;
        int[] corner = fullestOfRandomPlaces(vein, random);
        BufferedImage image = new BufferedImage(PICTURE_WIDTH * PICTURE_SCALE, height * PICTURE_SCALE, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(new Color(0x26282c));
        graphics.fillRect(0, 0, image.getWidth(), image.getHeight());
        for (int x = 0; x < PICTURE_WIDTH; x++) {
            for (int y = 0; y < height; y++) {
                int depth = firstBlock(vein, corner[0] + x, vein.minY + y, corner[1]);
                if (depth < 0) continue;
                float brightness = 1 - 0.65f * depth / PICTURE_DEPTH;
                graphics.setColor(new Color(Math.round(240 * brightness), Math.round(150 * brightness), Math.round(60 * brightness)));
                graphics.fillRect(x * PICTURE_SCALE, (height - 1 - y) * PICTURE_SCALE, PICTURE_SCALE, PICTURE_SCALE);
            }
        }
        graphics.dispose();
        return image;
    }

    /** How far behind {@code z} the first block of the vein is, or -1. */
    private int firstBlock(NewVein vein, int x, int y, int z) {
        for (int depth = 0; depth < PICTURE_DEPTH; depth++) {
            if (DevChecks.blockAt(placer, vein, x, y, z + depth) != null) return depth;
        }
        return -1;
    }

    /** One random place is often empty, as veins are large and rare. */
    private int[] fullestOfRandomPlaces(NewVein vein, RandomSource random) {
        int[] best = {0, 0};
        int most = -1;
        for (int i = 0; i < 24; i++) {
            int x = random.nextInt(20_000), z = random.nextInt(20_000);
            int blocks = 0;
            for (int point = 0; point < 4000; point++) {
                if (DevChecks.blockAt(placer, vein, x + random.nextInt(PICTURE_WIDTH), DevChecks.randomHeight(random, vein),
                        z + random.nextInt(PICTURE_DEPTH)) != null) blocks++;
            }
            if (blocks > most) {
                most = blocks;
                best = new int[]{x, z};
            }
        }
        return best;
    }
}
