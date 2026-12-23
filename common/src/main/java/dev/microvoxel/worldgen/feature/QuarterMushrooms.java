package dev.microvoxel.worldgen.feature;

import dev.microvoxel.MinecraftAccess;
import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.worldgen.FeatureWriter;
import dev.microvoxel.worldgen.nether.QuarterFungi;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.HugeMushroomFeatureConfiguration;

/**
 * Grows the overworld's huge mushrooms finer than blocks, as {@link FungusShape} has them, wherever one is grown:
 * in mushroom fields and dark forests as they are generated, and from a mushroom that is bonemealed. They are as
 * tall as vanilla's are, and each part of them leaves what a block of it would.
 */
public final class QuarterMushrooms {
	private QuarterMushrooms() {
	}

	/** @return whether a mushroom was grown, or null for one that is vanilla's to grow */
	@Nullable
	public static Boolean place(FeaturePlaceContext<HugeMushroomFeatureConfiguration> context, boolean red) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		WorldGenLevel level = context.level();
		if (!settings.enabled() || !settings.trees() || !(level instanceof ServerLevel) && !(level instanceof WorldGenRegion)) {
			return null;
		}
		TerrainCarrierBlock stem = OctantBlocks.carrierOf(Blocks.MUSHROOM_STEM), cap = OctantBlocks.carrierOf(red ? Blocks.RED_MUSHROOM_BLOCK : Blocks.BROWN_MUSHROOM_BLOCK);
		HugeMushroomFeatureConfiguration config = context.config();
		// Only the mushrooms that are vanilla's own, and not those that another has made of other blocks.
		RandomSource look = RandomSource.create(0);
		if (stem == null || cap == null || !config.stemProvider.getState(look, context.origin()).is(Blocks.MUSHROOM_STEM)
				|| !config.capProvider.getState(look, context.origin()).is(cap.base())) {
			return null;
		}
		BlockPos origin = context.origin();
		RandomSource random = context.random();
		int height = random.nextInt(3) + 4;
		if (random.nextInt(12) == 0) {
			height *= 2;
		}
		if (origin.getY() <= MinecraftAccess.minY(level) + 1 || origin.getY() + height + 2 >= MinecraftAccess.maxYExclusive(level) || !grows(level.getBlockState(origin.below()))) {
			return false;
		}
		BlockPos.MutableBlockPos pos = origin.mutable();
		for (int y = 1; y <= height; y++) {
			BlockState state = level.getBlockState(pos.move(0, 1, 0));
			if (!state.isAir() && !state.is(BlockTags.LEAVES)) return false;
		}
		FungusShape shape = red ? FungusShape.red(random, height) : FungusShape.brown(random, height);
		level.setBlock(origin, Blocks.AIR.defaultBlockState(), 4);
		FeatureWriter writer = new FeatureWriter(level);
		try {
			QuarterFungi.put(writer, origin, shape.stem, stem, true, pos);
			QuarterFungi.put(writer, origin, shape.cap, cap, false, pos);
		} finally {
			writer.close();
		}
		return true;
	}

	/** Whether a huge mushroom grows on ground, as vanilla's do: on dirt, or on what any mushroom grows on. */
	private static boolean grows(BlockState ground) {
		BlockState base = ground.getBlock() instanceof TerrainCarrierBlock carrier && carrier.ground() ? carrier.base().defaultBlockState() : ground;
		return base.is(BlockTags.DIRT) || base.is(BlockTags.MUSHROOM_GROW_BLOCK);
	}
}
