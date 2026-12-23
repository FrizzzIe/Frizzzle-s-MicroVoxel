package dev.microvoxel.mixin.compat.voxy;

import dev.microvoxel.client.compat.VoxyBoundaryShaders;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Optional Voxy integration; normal terrain, LOD models and shader-pack shading stay on their own paths. */
@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.gl.shader.ShaderLoader", remap = false)
public class VoxyShaderLoaderMixin {
	@Inject(method = "parse", at = @At("RETURN"), cancellable = true)
	private static void microvoxel$boundary(String id, CallbackInfoReturnable<String> cir) {
		cir.setReturnValue(VoxyBoundaryShaders.patch(id, cir.getReturnValue()));
	}
}
