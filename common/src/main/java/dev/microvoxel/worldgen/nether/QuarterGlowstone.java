package dev.microvoxel.worldgen.nether;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.worldgen.FeatureWriter;
import dev.microvoxel.worldgen.feature.QuarterTrees;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/**
 * Has the nether's glowstone hang from its roofs as clusters of crystals finer than blocks, as
 * {@link CrystalShape} has them, where vanilla's hangs as a blob of blocks. A crystal goes up into the roof, which
 * closes about it where the roof is finer than blocks too. Any part of a block of crystal is had as a whole block
 * of glowstone.
 */
public final class QuarterGlowstone {
	/** How far over the block a cluster grows from the roof is looked for, about it. */
	private static final int ROOF = 4;

	private QuarterGlowstone() {
	}

	/** @return whether a cluster was grown, or null for glowstone that is vanilla's to grow */
	@Nullable
	public static Boolean place(FeaturePlaceContext<NoneFeatureConfiguration> context) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		WorldGenLevel level = context.level();
		TerrainCarrierBlock glowstone = OctantBlocks.carrierOf(Blocks.GLOWSTONE);
		if (!settings.enabled() || !settings.nether() || glowstone == null
				|| !(level instanceof ServerLevel) && !(level instanceof WorldGenRegion)) {
			return null;
		}
		BlockPos origin = context.origin();
		if (!level.isEmptyBlock(origin) || !roof(level.getBlockState(origin.above()))) {
			return false;
		}
		FeatureWriter writer = new FeatureWriter(level);
		try {
			BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
			var blocks = CrystalShape.cluster(context.random(), (x, z) -> {
				for (int y = 0; y <= ROOF; y++) {
					pos.setWithOffset(origin, x, y, z);
					if (!writer.within(pos)) return CrystalShape.NONE;
					BlockState state = level.getBlockState(pos);
					if (!state.isAir()) return state.getFluidState().isEmpty() ? y : CrystalShape.NONE;
				}
				return CrystalShape.NONE;
			});
			QuarterFungi.put(writer, origin, blocks, glowstone, true, pos);
		} finally {
			writer.close();
		}
		return true;
	}

	/** Whether glowstone hangs from a block, as vanilla's does. */
	private static boolean roof(BlockState state) {
		return state.is(Blocks.NETHERRACK) || state.is(Blocks.BASALT) || state.is(Blocks.BLACKSTONE)
				|| NetherTerrain.is(state, Blocks.NETHERRACK) || NetherTerrain.is(state, Blocks.BASALT) || NetherTerrain.is(state, Blocks.BLACKSTONE);
	}
}
