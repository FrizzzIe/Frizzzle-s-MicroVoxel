package dev.microvoxel.mixin.compat.sodium;

import dev.microvoxel.client.compat.BrickRegionStorage;
import dev.microvoxel.client.compat.BrickRenderRegion;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Attaches lazy per-region Brick DDA GPU storage to Sodium's {@code RenderRegion} and deletes it on unload. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion", remap = false)
public class SodiumRenderRegionMixin implements BrickRenderRegion {
	@Unique private @Nullable BrickRegionStorage microvoxel$brickStorage;

	@Override
	public @Nullable BrickRegionStorage microvoxel$brickStorage() {
		return microvoxel$brickStorage;
	}

	@Override
	public BrickRegionStorage microvoxel$getOrCreateBrickStorage() {
		if (microvoxel$brickStorage == null) {
			microvoxel$brickStorage = new BrickRegionStorage();
		}
		return microvoxel$brickStorage;
	}

	@Inject(method = "removeSection", at = @At("TAIL"))
	private void microvoxel$removeBrickSection(RenderSection section, CallbackInfo ci) {
		if (microvoxel$brickStorage != null) {
			microvoxel$brickStorage.setSection(section.getSectionIndex(), null);
		}
	}

	@Inject(method = "delete", at = @At("TAIL"))
	private void microvoxel$deleteBrickStorage(CommandList commandList, CallbackInfo ci) {
		if (microvoxel$brickStorage != null) {
			microvoxel$brickStorage.delete();
			microvoxel$brickStorage = null;
		}
	}
}
