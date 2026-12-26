package dev.microvoxel.api;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Microvoxel's terrain: blocks of which only some of the 4 x 4 x 4 cells are solid. Which cells those are is kept
 * with the chunk, not in the block state, so it is read through here.
 * <p>
 * The cells of a block are the 64 bits of a {@code long}, cell {@code (x, y, z)} with each coordinate from 0 to 3
 * being bit {@link #cell}{@code (x, y, z)}; a set bit is a solid cell.
 * <p>
 * Read on the thread that owns the level, as with its blocks.
 */
public interface MicrovoxelTerrain {
	/** Cells along each edge of a block. */
	int CELLS = 4;
	/** All the cells of a block. */
	long ALL = -1L;

	/** The bit of cell {@code (x, y, z)} of a block, each coordinate from 0 to 3. */
	static int cell(int x, int y, int z) {
		return x + (z << 2) + (y << 4);
	}

	/** Whether the block at {@code pos} is Microvoxel terrain, of which some cells may be open. */
	boolean isTerrain(BlockGetter level, BlockPos pos);

	/** The solid cells of the block at {@code pos}, or 0 if it is not Microvoxel terrain. */
	long cells(BlockGetter level, BlockPos pos);

	/**
	 * What the terrain at {@code pos} is made of, as the vanilla block it stands for, such as stone or dirt; null
	 * if it is not Microvoxel terrain.
	 */
	@Nullable
	Block material(BlockGetter level, BlockPos pos);

	/** Whether {@code state} is a Microvoxel terrain carrier block. */
	default boolean isCarrier(BlockState state) {
		return false;
	}

	/** Whether {@code state} is a snow-covered Microvoxel terrain carrier block. */
	default boolean isSnowCovered(BlockState state) {
		return false;
	}
}
