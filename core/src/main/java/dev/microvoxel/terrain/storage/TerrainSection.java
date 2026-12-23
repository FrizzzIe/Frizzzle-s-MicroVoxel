package dev.microvoxel.terrain.storage;

import dev.microvoxel.terrain.rock.RockBody;

/** Implemented by the actual LevelChunkSection, so geometry has the section's ownership and lifetime. */
public interface TerrainSection {
	TerrainSectionSnapshot microvoxel$snapshot();
	long microvoxel$mask(int index);
	void microvoxel$setMask(int index, long mask);
	/** The tilted stones that have cells in the section. Not to be changed. */
	RockBody[] microvoxel$bodies();
	void microvoxel$setBodies(RockBody[] bodies);
	/** The second material of a block, or null. */
	TerrainHybrid microvoxel$hybrid(int index);
	void microvoxel$setHybrid(int index, TerrainHybrid hybrid);
	/** How a block looks finer than its cells, or null. */
	TerrainFine microvoxel$fine(int index);
	void microvoxel$setFine(int index, TerrainFine fine);
	void microvoxel$replace(TerrainSectionSnapshot snapshot);
	void microvoxel$beginBatch();
	void microvoxel$endBatch();
	/** Single-thread-owned batch (e.g. ProtoChunk worldgen) bypassing per-block monitor locks. */
	default void microvoxel$beginExclusiveBatch() { microvoxel$beginBatch(); }
	default void microvoxel$endExclusiveBatch() { microvoxel$endBatch(); }
}
