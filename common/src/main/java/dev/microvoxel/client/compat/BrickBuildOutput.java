package dev.microvoxel.client.compat;

import dev.microvoxel.client.model.BrickSectionData;
import org.jetbrains.annotations.Nullable;

/** Duck interface mixed into Sodium's {@code ChunkBuildOutput} to carry per-section Brick DDA payloads. */
public interface BrickBuildOutput {
	@Nullable BrickSectionData microvoxel$brickData();
	void microvoxel$setBrickData(@Nullable BrickSectionData data);
}
