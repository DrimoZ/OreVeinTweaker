package dev.drimoz.oreveintweaker;

import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Set;

/**
 * The rocks a vein goes in and its ore in each of them (`match_rock`, `ore_by_rock`, `rocks`, `except_rocks`).
 * A vein that has some is placed once every rock is there, instead of in the noise stage, where all is stone.
 *
 * @param rocks   every block known to be a rock
 * @param only    null = every rock
 * @param given   `ore_by_rock`: the ore to use in a rock
 * @param matched `match_rock`: by rock, the block to use instead of each ore
 */
record RockRules(Set<Block> rocks, @Nullable Set<Block> only, Set<Block> except,
                 Map<Block, Palette> given, Map<Block, Map<Block, Block>> matched) {
    boolean accepts(BlockState state) {
        Block block = state.getBlock();
        if (except.contains(block)) return false;
        if (only != null) return only.contains(block);
        return rocks.contains(block) || given.containsKey(block) || matched.containsKey(block);
    }

    BlockState block(Vein vein, Vein.Role role, RandomSource random, BlockState rock) {
        if (role == Vein.Role.FILLER) return vein.filler() == null ? rock : vein.filler().pick(random);
        // Without a raw_block option, the raw blocks are ore, so they follow the rock too.
        if (role == Vein.Role.RAW && vein.raw() != vein.ore()) return vein.raw().pick(random);
        return ore(vein, random, rock);
    }

    private BlockState ore(Vein vein, RandomSource random, BlockState rock) {
        Palette givenOre = given.get(rock.getBlock());
        if (givenOre != null) return givenOre.pick(random);
        if (vein.deepslateOre() != null && rock.is(Blocks.DEEPSLATE)) return vein.deepslateOre().pick(random);

        BlockState ore = vein.ore().pick(random);
        Block variant = variant(rock.getBlock(), ore);
        if (variant == null && rock.is(BlockTags.DEEPSLATE_ORE_REPLACEABLES)) {
            // Tuff rarely has ores of its own: vanilla puts the deepslate ones in it.
            if (vein.deepslateOre() != null) return vein.deepslateOre().pick(random);
            variant = variant(Blocks.DEEPSLATE, ore);
        }
        return variant == null ? ore : variant.defaultBlockState();
    }

    @Nullable
    private Block variant(Block rock, BlockState ore) {
        return matched.getOrDefault(rock, Map.of()).get(ore.getBlock());
    }
}
