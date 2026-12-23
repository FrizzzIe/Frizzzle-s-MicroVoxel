package dev.microvoxel.client.net;

import net.minecraft.core.BlockPos;

public interface TerrainPrediction {
	void microvoxel$retainGeometry(BlockPos pos, long mask);
	void microvoxel$updateGeometry(BlockPos pos, long mask);
	Long microvoxel$knownGeometry(BlockPos pos);
}
