package dev.microvoxel.mixin.compat.sodium;

import dev.microvoxel.client.compat.ShadowSplitStorage;
import dev.microvoxel.client.compat.SodiumShadowSplit;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Draws the solid and cutout passes of regions with quarter terrain kept apart, see {@link SodiumShadowSplit}. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer", remap = false)
public class SodiumDefaultChunkRendererMixin {
	@Inject(method = "fillCommandBuffer", at = @At("HEAD"), cancellable = true)
	private static void microvoxel$fillCommandBuffer(MultiDrawBatch batch, RenderRegion region, SectionRenderDataStorage storage,
			ChunkRenderList list, CameraTransform camera, TerrainRenderPass pass, boolean faceCulling, boolean indexed, CallbackInfo ci) {
		if (pass.isTranslucent() || indexed || !((ShadowSplitStorage) storage).microvoxel$any()) return;
		SodiumShadowSplit.fillCommandBuffer(batch, region, storage, list, camera, faceCulling);
		ci.cancel();
	}
}
