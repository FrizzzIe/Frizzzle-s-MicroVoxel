package dev.microvoxel.terrain.storage;

/** Only the bottom section owns this chunk's generation source; sections survive ProtoChunk promotion. */
public interface SurfaceSourceSection {
	SurfaceSources.Snapshot microvoxel$surfaceSource();
	void microvoxel$surfaceSource(SurfaceSources.Snapshot source);
}
