package dev.microvoxel.worldgen.feature;

import dev.microvoxel.MinecraftAccess;
import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.worldgen.FeatureWriter;
import dev.microvoxel.worldgen.nether.NetherTerrain;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Grows the spikes of the ice spikes finer than blocks, as {@link IceSpikeShape} has them. They stand where
 * vanilla's do, on snow, and are as tall; a huge one is as often one, and as tall.
 *
 * <p>A block can be of one thing only, so where a spike goes into the snow, or the dirt or ice, at its foot, that
 * block is of ice all through, as the ground it was, with the spike's cells besides. That is only done where the
 * spike shows in it; where it would not, it is left as it was.
 */
public final class QuarterIceSpikes {
	/** How many cells of a spike have to show in a block of ground for it to be made of ice. */
	private static final int SHOWS = 4;

	private QuarterIceSpikes() {
	}

	/** @return whether a spike was grown, or null for one that is vanilla's to grow */
	@Nullable
	public static Boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		WorldGenLevel level = context.level();
		TerrainCarrierBlock ice = OctantBlocks.carrierOf(Blocks.PACKED_ICE);
		if (!settings.enabled() || ice == null || !(level instanceof ServerLevel) && !(level instanceof WorldGenRegion)) {
			return null;
		}
		BlockPos origin = context.origin();
		RandomSource random = context.random();
		while (level.isEmptyBlock(origin) && origin.getY() > MinecraftAccess.minY(level) + 2) {
			origin = origin.below();
		}
		BlockState ground = level.getBlockState(origin);
		if (!ground.is(Blocks.SNOW_BLOCK) && !NetherTerrain.is(ground, Blocks.SNOW_BLOCK)) {
			return false;
		}
		// As vanilla draws them: how far up its foot is, and how long and wide it is from there.
		int raised = random.nextInt(4), length = random.nextInt(4) + 7;
		int height = raised + length, width = length / 4 + random.nextInt(2);
		boolean huge = width > 1 && random.nextInt(60) == 0;
		if (huge) {
			height += 10 + random.nextInt(30);
		}
		if (origin.getY() + height + 2 >= MinecraftAccess.maxYExclusive(level)) {
			return false;
		}
		Long2LongOpenHashMap blocks = IceSpikeShape.spike(random, height, width, huge);
		FeatureWriter writer = new FeatureWriter(level);
		try {
			put(writer, origin, blocks, ice);
		} finally {
			writer.close();
		}
		return true;
	}

	private static void put(FeatureWriter writer, BlockPos origin, Long2LongMap blocks, TerrainCarrierBlock ice) {
		WorldGenLevel level = writer.level;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (Long2LongMap.Entry entry : blocks.long2LongEntrySet()) {
			long block = entry.getLongKey(), cells = entry.getLongValue();
			pos.setWithOffset(origin, TreeShape.blockX(block), TreeShape.blockY(block), TreeShape.blockZ(block));
			if (!writer.within(pos)) continue;
			BlockState old = level.getBlockState(pos), state;
			long mask;
			if (old.getBlock() == ice) {
				mask = writer.mask(pos) | cells;
				state = old;
			} else if (old.getBlock() instanceof TerrainCarrierBlock carrier) {
				if (!carrier.ground() || !takes(carrier.base()) || writer.fine(pos) != null) continue;
				long had = writer.mask(pos);
				if (Long.bitCount(cells & ~had) < SHOWS) continue;
				mask = had | cells;
				state = ice.holding(old);
			} else if (old.isAir() || old.canBeReplaced()) {
				mask = cells;
				state = ice.state(old.getFluidState().is(FluidTags.WATER) && old.getFluidState().isSource());
			} else {
				continue;
			}
			writer.set(pos, old, mask == QuarterMask.FULL ? Blocks.PACKED_ICE.defaultBlockState() : state, mask);
		}
	}

	/** Whether a spike takes the place of ground of something, as vanilla's do. */
	private static boolean takes(Block ground) {
		return ground == Blocks.SNOW_BLOCK || ground == Blocks.ICE || ground.defaultBlockState().is(BlockTags.DIRT);
	}
}
