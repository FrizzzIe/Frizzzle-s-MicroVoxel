package dev.microvoxel.net;

import net.minecraft.server.level.ServerLevel;

/** Geometry captured alongside vanilla update packet states, before the packet is reused for recipients. */
public interface TerrainPacketGeometry {
	boolean microvoxel$hasTerrain();
	TerrainUpdatePayload microvoxel$terrainUpdate(ServerLevel level);
}
