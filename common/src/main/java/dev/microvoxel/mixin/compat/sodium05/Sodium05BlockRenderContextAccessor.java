package dev.microvoxel.mixin.compat.sodium05;

import net.minecraft.client.resources.model.BakedModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Allows temporarily swapping the resolved BakedModel in Sodium 0.5's BlockRenderContext when Indium is absent. */
@Pseudo
@Mixin(targets = "me.jellysquid.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderContext", remap = false)
public interface Sodium05BlockRenderContextAccessor {
	@Accessor("model")
	void microvoxel$setModel(BakedModel model);
}
