package dev.microvoxel.client.compat;

import org.jetbrains.annotations.Nullable;

/** Duck interface mixed into Sodium's {@code RenderRegion} to hold its lazy {@link BrickRegionStorage}. */
public interface BrickRenderRegion {
	@Nullable BrickRegionStorage microvoxel$brickStorage();
	BrickRegionStorage microvoxel$getOrCreateBrickStorage();
}
