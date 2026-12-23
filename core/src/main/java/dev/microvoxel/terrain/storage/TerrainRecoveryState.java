package dev.microvoxel.terrain.storage;

/** Only chunks loaded with missing carrier geometry pay the recovery cost. */
public interface TerrainRecoveryState {
	boolean microvoxel$needsRecovery();
	void microvoxel$needsRecovery(boolean missing);
}
