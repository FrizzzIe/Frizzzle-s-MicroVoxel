package dev.microvoxel.client.net;

import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import org.jetbrains.annotations.Nullable;

public interface TerrainPredictedState {
	default void microvoxel$retain(long mask) {
		microvoxel$retain(mask, null, null);
	}

	void microvoxel$retain(long mask, @Nullable TerrainFine fine, @Nullable TerrainHybrid hybrid);

	default void microvoxel$update(long mask) {
		microvoxel$update(mask, null, null);
	}

	void microvoxel$update(long mask, @Nullable TerrainFine fine, @Nullable TerrainHybrid hybrid);

	long microvoxel$geometry();

	@Nullable
	TerrainFine microvoxel$fine();

	@Nullable
	TerrainHybrid microvoxel$hybrid();
}
