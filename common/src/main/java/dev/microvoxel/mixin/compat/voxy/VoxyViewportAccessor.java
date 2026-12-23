package dev.microvoxel.mixin.compat.voxy;

import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.gen.Accessor;

@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.rendering.Viewport", remap = false)
public interface VoxyViewportAccessor {
	@Accessor("vanillaProjection") Matrix4f microvoxel$vanillaProjection();
	@Accessor("projection") Matrix4f microvoxel$projection();
	@Accessor("width") int microvoxel$width();
	@Accessor("height") int microvoxel$height();
}
