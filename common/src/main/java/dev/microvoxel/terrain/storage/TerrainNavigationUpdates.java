package dev.microvoxel.terrain.storage;

import net.minecraft.core.BlockPos;

public interface TerrainNavigationUpdates {
	void microvoxel$invalidateTerrainPaths(BlockPos pos);
}
