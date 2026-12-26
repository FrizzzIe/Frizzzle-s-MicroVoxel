package dev.microvoxel.client.net;

import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;

public interface TerrainPrediction {
	default void microvoxel$retainGeometry(BlockPos pos, long mask) {
		microvoxel$retainGeometry(pos, mask, null, null);
	}

	void microvoxel$retainGeometry(BlockPos pos, long mask, @Nullable TerrainFine fine, @Nullable TerrainHybrid hybrid);

	default void microvoxel$updateGeometry(BlockPos pos, long mask) {
		microvoxel$updateGeometry(pos, mask, null, null);
	}

	void microvoxel$updateGeometry(BlockPos pos, long mask, @Nullable TerrainFine fine, @Nullable TerrainHybrid hybrid);

	@Nullable
	Long microvoxel$knownGeometry(BlockPos pos);

	@Nullable
	TerrainFine microvoxel$knownFine(BlockPos pos);

	@Nullable
	TerrainHybrid microvoxel$knownHybrid(BlockPos pos);
}
