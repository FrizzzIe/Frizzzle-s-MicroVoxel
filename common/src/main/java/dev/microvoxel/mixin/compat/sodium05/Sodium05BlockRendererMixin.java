package dev.microvoxel.mixin.compat.sodium05;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.microvoxel.client.model.Sodium05BlockModel;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers;
import me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderContext;
import net.minecraft.client.resources.model.BakedModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

/**
 * Resolves Fabric 1.20.1 microvoxel sidecar and smooth-snow models directly in Sodium 0.5's BlockRenderer
 * when Indium is not installed. When Indium or Embeddium handles the block, this is a zero-cost no-op.
 */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer", remap = false)
public class Sodium05BlockRendererMixin {
	@WrapMethod(method = "renderModel")
	private void microvoxel$resolveModel(BlockRenderContext ctx, ChunkBuildBuffers buffers, Operation<Void> original) {
		BakedModel model = ctx.model();
		if (model instanceof Sodium05BlockModel resolver) {
			BakedModel resolved = resolver.microvoxel$resolve(ctx.world(), ctx.pos(), ctx.state());
			if (resolved == null) {
				return;
			}
			if (resolved != model) {
				Sodium05BlockRenderContextAccessor accessor = (Sodium05BlockRenderContextAccessor) ctx;
				accessor.microvoxel$setModel(resolved);
				try {
					original.call(ctx, buffers);
				} finally {
					accessor.microvoxel$setModel(model);
				}
				return;
			}
		}
		original.call(ctx, buffers);
	}
}
