package dev.microvoxel.net;

/** A dimension-owned staging inbox. Geometry is applied only with its matching vanilla chunk packet. */
public interface TerrainInbox {
	void microvoxel$stage(TerrainChunkPayload payload);
}
