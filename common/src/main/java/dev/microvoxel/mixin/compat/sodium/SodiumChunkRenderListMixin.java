package dev.microvoxel.mixin.compat.sodium;

import dev.microvoxel.client.compat.SodiumShadowSplit;
import dev.microvoxel.config.MicrovoxelConfig;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.minecraft.core.SectionPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Sodium draws a region from the same commands until the camera changes sections within it; what of a section
 * near it is drawn into the shadow map, see {@link SodiumShadowSplit}, changes with every section it goes to.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList", remap = false)
public class SodiumChunkRenderListMixin {
	@Shadow @Final private RenderRegion region;
	@Unique private long microvoxel$camera = Long.MIN_VALUE;

	@Inject(method = "prepareForRender", at = @At("HEAD"))
	private void microvoxel$cameraMoved(SectionPos camera, @Coerce Object sorting, CallbackInfo ci) {
		long at = camera.asLong();
		if (at == microvoxel$camera) return;
		microvoxel$camera = at;
		if (SodiumShadowSplit.needsCameraInvalidation() && SodiumShadowSplit.nearCamera(region, camera.x(), camera.y(), camera.z())) {
			region.clearAllCachedBatches();
		}
	}
}
