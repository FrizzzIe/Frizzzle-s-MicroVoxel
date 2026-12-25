package dev.microvoxel.mixin.compat.sodium;

import dev.microvoxel.client.compat.BrickBuildOutput;
import dev.microvoxel.client.model.BrickSectionData;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;

/** Carries a section's compiled {@link BrickSectionData} from the worker thread to {@code RenderRegionManager}. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildOutput", remap = false)
public class SodiumChunkBuildOutputMixin implements BrickBuildOutput {
	@Unique private @Nullable BrickSectionData microvoxel$brickData;

	@Override
	public @Nullable BrickSectionData microvoxel$brickData() {
		return microvoxel$brickData;
	}

	@Override
	public void microvoxel$setBrickData(@Nullable BrickSectionData data) {
		this.microvoxel$brickData = data;
	}
}
