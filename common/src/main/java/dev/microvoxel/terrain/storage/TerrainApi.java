package dev.microvoxel.terrain.storage;

import dev.microvoxel.api.MicrovoxelTerrain;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** What answers {@link dev.microvoxel.api.MicrovoxelApi#terrain}. */
public final class TerrainApi implements MicrovoxelTerrain {
	@Override
	public boolean isTerrain(BlockGetter level, BlockPos pos) {
		Block block = level.getBlockState(pos).getBlock();
		return block instanceof TerrainCarrierBlock;
	}

	@Override
	public long cells(BlockGetter level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (state.getBlock() instanceof TerrainCarrierBlock) return TerrainStorage.mask(level, pos);
		// Half-block terrain keeps its eight octants in its state.
		return 0;
	}

	@Override
	@Nullable
	public Block material(BlockGetter level, BlockPos pos) {
		Block block = level.getBlockState(pos).getBlock();
		if (block instanceof TerrainCarrierBlock carrier) return carrier.base();
		return null;
	}

	@Override
	public boolean isCarrier(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock;
	}

	@Override
	public boolean isSnowCovered(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock
				&& state.hasProperty(TerrainCarrierBlock.SNOW)
				&& state.getValue(TerrainCarrierBlock.SNOW);
	}
}
