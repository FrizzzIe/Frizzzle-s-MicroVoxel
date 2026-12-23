package dev.microvoxel.worldgen.cliff;

import it.unimi.dsi.fastutil.longs.LongSet;

/**
 * The blocks of a chunk that {@link CliffRelief} has on the face of a cliff, from when the chunk's terrain is
 * shaped until its surface is laid: rock that stands so steep is left bare. Not saved with the chunk, so a
 * chunk that is saved and read again between the two has soil on its cliffs.
 */
public interface CliffFaces {
	void microvoxel$cliffFace(int x, int y, int z);

	boolean microvoxel$isCliffFace(int x, int y, int z);

	default LongSet microvoxel$cliffFaces() {
		return null;
	}
}
