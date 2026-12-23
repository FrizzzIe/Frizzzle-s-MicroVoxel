package dev.microvoxel.client.net;

public interface TerrainPredictedState {
	void microvoxel$retain(long mask);
	void microvoxel$update(long mask);
	long microvoxel$geometry();
}
