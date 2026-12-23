package dev.microvoxel.mixin.compat.voxy;

import dev.microvoxel.client.compat.VoxyNativeDepth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.VoxyRenderSystem", remap = false)
public class VoxyRenderSystemMixin {
	@Inject(method = "renderOpaque", at = @At("HEAD"))
	private void microvoxel$captureNearDepth(@Coerce Object viewport, int depth, int colour, CallbackInfo ci) {
		VoxyNativeDepth.capture(viewport, depth);
	}
}
