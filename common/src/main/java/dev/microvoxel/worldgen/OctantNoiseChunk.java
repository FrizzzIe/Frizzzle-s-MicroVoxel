package dev.microvoxel.worldgen;

import net.minecraft.world.level.chunk.ChunkAccess;
import org.jetbrains.annotations.Nullable;

/** Implemented by {@link net.minecraft.world.level.levelgen.NoiseChunk} to carry its octant sampler. */
public interface OctantNoiseChunk {
	/** @return null if this chunk's terrain is not refined to octants */
	@Nullable
	OctantFill microvoxel$fill();

	/** Selects the noise interpolators for {@code (cellY, cellZ)} without refilling single-entry cell caches. */
	void microvoxel$selectInterpolators(int cellY, int cellZ);

	/** Associates the target chunk being filled so {@code doFill} hooks avoid {@code @Local} wrapper allocations. */
	void microvoxel$setChunk(@Nullable ChunkAccess chunk);

	@Nullable
	ChunkAccess microvoxel$chunk();

	/**
	 * Returns {@code true} if every block in cell {@code (cellY, cellZ)} is provably default solid rock
	 * ({@code finalDensity > 0} everywhere and ore veinifier inactive), allowing base-column samplers to skip
	 * per-block interpolation, aquifer, and veinifier evaluation.
	 */
	boolean microvoxel$isSolidRockCell(int cellY, int cellZ);
}
