package dev.microvoxel.mixin.compat.sodium;

import dev.microvoxel.client.compat.BrickDdaRenderer;
import dev.microvoxel.client.compat.BrickDdaSupport;
import dev.microvoxel.client.compat.ShadowSplitStorage;
import dev.microvoxel.client.compat.SodiumShadowSplit;
import dev.microvoxel.config.DevFlags;
import net.caffeinemc.mods.sodium.client.SodiumClientMod;
import net.caffeinemc.mods.sodium.client.gl.device.CommandList;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.gl.device.RenderDevice;
import net.caffeinemc.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderListIterable;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.TerrainRenderPass;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Draws the solid and cutout passes of regions with quarter terrain kept apart ({@link SodiumShadowSplit}), and runs
 * the experimental OpenGL 4.3 Tight-AABB Brick DDA pass ({@link BrickDdaRenderer}) right after {@code CUTOUT}.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer", remap = false)
public class SodiumDefaultChunkRendererMixin {
	@Inject(method = "<init>", at = @At("TAIL"))
	private void microvoxel$probeBrickDda(RenderDevice device, ChunkVertexType vertexType, CallbackInfo ci) {
		if (DevFlags.BRICK_DDA) {
			BrickDdaSupport.probeOnRenderThread();
		}
	}

	@Inject(method = "fillCommandBuffer", at = @At("HEAD"), cancellable = true)
	private static void microvoxel$fillCommandBuffer(MultiDrawBatch batch, RenderRegion region, SectionRenderDataStorage storage,
			ChunkRenderList list, CameraTransform camera, TerrainRenderPass pass, boolean faceCulling, boolean indexed, CallbackInfo ci) {
		if (pass.isTranslucent() || indexed || !((ShadowSplitStorage) storage).microvoxel$any()) return;
		SodiumShadowSplit.fillCommandBuffer(batch, region, storage, list, camera, faceCulling);
		ci.cancel();
	}

	@Inject(method = "render", at = @At(value = "INVOKE",
			target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/ShaderChunkRenderer;end(Lnet/caffeinemc/mods/sodium/client/render/chunk/terrain/TerrainRenderPass;)V"))
	private void microvoxel$renderBricks(ChunkRenderMatrices matrices, CommandList commandList, ChunkRenderListIterable renderLists,
			TerrainRenderPass pass, CameraTransform camera, boolean useBlockFaceCulling, CallbackInfo ci) {
		if (pass == DefaultTerrainRenderPasses.CUTOUT) {
			boolean cull = SodiumClientMod.options().performance.useBlockFaceCulling;
			BrickDdaRenderer.render(matrices, renderLists, camera, cull);
		}
	}

	@Inject(method = "delete", at = @At("TAIL"))
	private void microvoxel$deleteBricks(CommandList commandList, CallbackInfo ci) {
		BrickDdaRenderer.delete();
	}
}
