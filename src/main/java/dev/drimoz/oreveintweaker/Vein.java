package dev.drimoz.oreveintweaker;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * What a kind of large vein is made of, and where it may generate.
 *
 * @param shift        added to |toggle|: positive grows the veins, negative shrinks them, -infinity removes them
 * @param deepslateOre the ore used in deepslate, null = the same ore everywhere
 * @param filler       null = the rock that is already there
 * @param mix          null = vanilla's proportions, multiplied by oreAmount and rawAmount
 */
record Vein(boolean enabled, double shift, double oreAmount, double rawAmount,
            Palette ore, @Nullable Palette deepslateOre, Palette raw, @Nullable Palette filler,
            VeinBounds bounds, @Nullable Mix mix) {
    /** Returned for a filler block of a vein without filler: the rock stays. Never placed. */
    static final BlockState KEEP_ROCK = Blocks.STRUCTURE_VOID.defaultBlockState();

    // Vanilla's proportions, measured on fresh worlds: 1 ore per 4 filler, 2 raw blocks per 100 ore.
    private static final double ORE_PER_FILLER = 0.25;
    private static final double RAW_PER_ORE = 0.02;
    static final double VANILLA_ORE_SHARE = ORE_PER_FILLER / (1 + ORE_PER_FILLER);

    enum Role { ORE, RAW, FILLER }

    /** Where the ore lies: richer in the middle of a zone as vanilla's, evenly, or all in the ribbons' core. */
    enum Layout { VANILLA, EVEN, CORE }

    /** {@code ore_percent} and {@code raw_percent}, as shares of the vein's blocks. The rest is filler. */
    record Mix(Layout layout, double ore, double raw) {
        double oreAndRaw() {
            return ore + raw;
        }
    }

    /** The share of the vein's blocks that are ore or raw blocks. */
    double oreShare() {
        return mix != null ? mix.oreAndRaw() : Math.min(1, VANILLA_ORE_SHARE * oreAmount);
    }

    BlockState block(Role role, RandomSource random, int y) {
        return switch (role) {
            case ORE -> (deepslateOre != null && isDeepslate(random, y) ? deepslateOre : ore).pick(random);
            case RAW -> raw.pick(random);
            case FILLER -> filler == null ? KEEP_ROCK : filler.pick(random);
        };
    }

    /** Vanilla's surface rule for deepslate: always below Y 0, never from Y 8, more likely the lower in between. */
    private static boolean isDeepslate(RandomSource random, int y) {
        return y < 0 || y < 8 && random.nextDouble() < (8 - y) / 8.0;
    }

    /**
     * Turns the role vanilla's algorithm gave a block into the one this vein's settings ask for.
     *
     * @param inCore whether the block is in the part that a core layout fills with ore
     */
    Role adjust(Role vanillaRole, boolean inCore, RandomSource random) {
        return mix != null ? roleFromMix(mix, vanillaRole, inCore, random) : roleFromAmounts(vanillaRole, random);
    }

    private static Role roleFromMix(Mix mix, Role vanillaRole, boolean inCore, RandomSource random) {
        double share = mix.oreAndRaw();
        boolean isOre = switch (mix.layout()) {
            case VANILLA -> {
                // Vanilla's own 20% of ore, thinned out or topped up to the share asked for.
                if (vanillaRole != Role.FILLER) {
                    yield share >= VANILLA_ORE_SHARE || random.nextDouble() < share / VANILLA_ORE_SHARE;
                }
                yield share > VANILLA_ORE_SHARE
                        && random.nextDouble() < (share - VANILLA_ORE_SHARE) / (1 - VANILLA_ORE_SHARE);
            }
            case EVEN -> random.nextDouble() < share;
            case CORE -> inCore;
        };
        if (!isOre) return Role.FILLER;
        return random.nextDouble() * share < mix.raw() ? Role.RAW : Role.ORE;
    }

    private Role roleFromAmounts(Role role, RandomSource random) {
        if (role == Role.FILLER) {
            if (oreAmount > 1 && random.nextDouble() < (oreAmount - 1) * ORE_PER_FILLER) role = Role.ORE;
        } else if (oreAmount < 1 && random.nextDouble() >= oreAmount) {
            role = Role.FILLER;
        }

        if (role == Role.RAW) {
            if (rawAmount < 1 && random.nextDouble() >= rawAmount) role = Role.ORE;
        } else if (role == Role.ORE && rawAmount > 1 && random.nextDouble() < (rawAmount - 1) * RAW_PER_ORE) {
            role = Role.RAW;
        }
        return role;
    }
}
