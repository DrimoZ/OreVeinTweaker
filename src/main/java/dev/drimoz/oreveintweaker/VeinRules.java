package dev.drimoz.oreveintweaker;

import com.mojang.logging.LogUtils;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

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
                        Palette ore, @Nullable Palette oreDeep, Palette raw, Palette filler) {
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

    /**
     * A vein of our own, run through vanilla's algorithm. It reads vanilla's noises at a shifted
     * position: sideways so its ribbons do not follow copper's, and down so its Y range lands on
     * -60..50, the only heights where those noises are defined.
     */
    private static final class Extra {
        /** Seeds the vein's own random stream: a vein keeps its ribbons and rolls when others come and go. */
        final String key;
        final int slot;
        final Vein vein;
        final int minY, maxY;
        private volatile Seeded seeded;

        private record Seeded(PositionalRandomFactory base, PositionalRandomFactory forked) {}

        Extra(String key, int slot, Vein vein, int minY, int maxY) {
            this.key = key;
            this.slot = slot;
            this.vein = vein;
            this.minY = minY;
            this.maxY = maxY;
        }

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

    private record Rules(Map<Block, Entry> byVanillaBlock, Vein copper, Vein iron, List<Extra> extras) {}

    // Read from worldgen threads: the whole snapshot is swapped, never mutated in place. Null until
    // common setup, where the registries this resolves against are complete.
    private static volatile Rules rules;
    private static volatile List<String> report = List.of();
    private static final int MANY_VEINS = 16;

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
        if (size <= 0) return Double.NEGATIVE_INFINITY;
        double target = size * VANILLA_SHARE;
        if (target >= SHARE[0]) return MAX_SHIFT;
        for (int k = 1; k < SHARE.length; k++) {
            if (SHARE[k] <= target) {
                double f = (SHARE[k - 1] - target) / (SHARE[k - 1] - SHARE[k]);
                return VANILLA_THRESHOLD - (THRESHOLD[k - 1] + f * (THRESHOLD[k] - THRESHOLD[k - 1]));
            }
        }
        return VANILLA_THRESHOLD - THRESHOLD[THRESHOLD.length - 1];
    }

    /** @return the block to place, or null to leave the base stone/deepslate. */
    @Nullable
    public static BlockState apply(BlockState vanilla, RandomSource random) {
        Rules r = rules;
        Entry entry = r == null ? null : r.byVanillaBlock().get(vanilla.getBlock());
        if (entry == null) return vanilla;
        if (!entry.vein().enabled()) return null;
        return place(entry.vein(), entry.role(), random, 0); // copper and iron have no deepslate ore of ours: y unused
    }

    /**
     * Vanilla's vein algorithm (OreVeinifier.create, unchanged since 1.18) for the extra veins, where
     * vanilla placed nothing. Copper's half of the toggle (> 0) only, so size 1 matches one vanilla type.
     *
     * @param base vanilla's positional random: every extra vein derives its own stream from it
     * @return the block to place, or null when no extra vein is here
     */
    @Nullable
    public static BlockState applyExtra(DensityFunction.FunctionContext ctx, DensityFunction toggle,
                                        DensityFunction ridged, DensityFunction gap, PositionalRandomFactory base) {
        Rules r = rules;
        if (r == null) return null;
        int x = ctx.blockX(), y = ctx.blockY(), z = ctx.blockZ();
        for (Extra e : r.extras()) {
            if (y < e.minY || y > e.maxY) continue;
            var at = new DensityFunction.SinglePointContext(x + e.dx(), y - e.minY - 60, z + e.dz());
            double t = toggle.compute(at);
            if (t <= 0) continue;
            t += e.vein.shift();
            int edge = Math.min(e.maxY - y, y - e.minY);
            if (t + Mth.clampedMap(edge, 0, 20, -0.2, 0) < 0.4) continue;
            RandomSource random = e.random(base).at(x, y, z);
            if (random.nextFloat() > 0.7F || ridged.compute(at) >= 0) continue;
            double richness = Mth.clampedMap(t, 0.4, 0.6, 0.1, 0.3);
            Role role = random.nextFloat() < richness && gap.compute(at) > -0.3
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
    static boolean extraToggleHit(int i, DensityFunction toggle, int x, int sampleY, int z) {
        Extra e = rules.extras().get(i);
        double t = toggle.compute(new DensityFunction.SinglePointContext(x + e.dx(), sampleY, z + e.dz()));
        return t > 0 && t + e.vein.shift() >= 0.4;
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
            int minY = cfg.minY().get(), maxY = cfg.maxY().get();
            if (maxY - minY > VeinConfig.MAX_EXTRA_HEIGHT) {
                LOG.warn("[{}] {}: max_y is more than {} above min_y, using {}", OreVeinTweaker.MOD_ID,
                        name, VeinConfig.MAX_EXTRA_HEIGHT, minY + VeinConfig.MAX_EXTRA_HEIGHT);
                maxY = minY + VeinConfig.MAX_EXTRA_HEIGHT;
            }
            Extra e = new Extra(name, i, vein(cfg.vein(), Blocks.STONE, Blocks.STONE, Blocks.STONE), minY, maxY);
            extras.add(e);
            // The slots stay for old configs; new options only go to vein files, so say where to move.
            describe(lines, name, e.vein, cfg.vein().size().get(), range(e)
                    + " (a config slot: a vein file takes the same keys, and more)");
        }
        // Veins from files. The slot (which ribbons, which rolls) comes from the seed - the file name unless
        // the file sets one - so adding or removing another file never moves a vein.
        VeinFiles.Result loaded = VeinFiles.load();
        Map<String, String> seeds = new HashMap<>();
        for (VeinFiles.Spec s : loaded.specs()) {
            if (!s.enabled()) continue;
            Palette ore = Palette.parse(s.ore(), Blocks.STONE);
            Extra e = new Extra("vein:" + s.seed(), VeinConfig.EXTRA.length + Math.floorMod(s.seed().hashCode(), 50_000),
                    new Vein(true, shiftFor(s.size()), s.oreAmount(), s.rawAmount(), ore,
                            s.oreDeepslate() == null ? null : Palette.parse(s.oreDeepslate(), Blocks.STONE),
                            s.raw() == null ? ore : Palette.parse(s.raw(), Blocks.STONE),
                            Palette.parse(s.filler(), Blocks.STONE)), s.minY(), s.maxY());
            extras.add(e);
            describe(lines, s.name(), e.vein, s.size(), range(e) + (s.seed().equals(s.name()) ? "" : ", seed " + s.seed()));
            s.notes().forEach(n -> lines.add("    " + n));
            String twin = seeds.putIfAbsent(s.seed(), s.name());
            if (twin != null) lines.add("    same seed as " + twin + ": the same ribbons, so " + twin + " hides it");
        }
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
                    .append(", raw x").append(num(v.rawAmount()));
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

    private static Vein vein(VeinConfig.Vein cfg, Block ore, Block raw, Block filler) {
        // A disabled vein is also sized to zero, so it is never even computed.
        boolean on = cfg.enabled().get();
        return new Vein(on, shiftFor(on ? cfg.size().get() : 0), cfg.oreAmount().get(), cfg.rawBlockAmount().get(),
                Palette.parse(cfg.ore().get(), ore), null, Palette.parse(cfg.rawBlock().get(), raw),
                Palette.parse(cfg.filler().get(), filler));
    }
}
