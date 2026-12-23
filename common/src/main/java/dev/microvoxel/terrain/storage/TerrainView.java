package dev.microvoxel.terrain.storage;

import dev.microvoxel.terrain.rock.RockBody;
import net.minecraft.core.BlockPos;

/** Geometry captured with a block view. Render workers must implement this using immutable snapshots. */
public interface TerrainView {
	long microvoxel$mask(BlockPos pos);

	/** The tilted stones of the section a block is in, some of which may have cells in it. Not to be changed. */
	default RockBody[] microvoxel$bodies(BlockPos pos) {
		return RockBody.NONE;
	}

	/** The second material of a block, or null if it has none. */
	default TerrainHybrid microvoxel$hybrid(BlockPos pos) {
		return null;
	}

	/** How a block looks finer than its cells, or null if it does not. */
	default TerrainFine microvoxel$fine(BlockPos pos) {
		return null;
	}
}
