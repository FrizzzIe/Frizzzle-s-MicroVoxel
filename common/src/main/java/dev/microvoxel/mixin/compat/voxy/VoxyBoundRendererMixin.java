package dev.microvoxel.mixin.compat.voxy;

import dev.microvoxel.client.compat.VoxyNativeDepth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets = "me.cortex.voxy.client.core.rendering.bounding.BoundRenderer", remap = false)
public class VoxyBoundRendererMixin {
	@Inject(method = "renderInner", at = @At(value = "INVOKE",
			target = "Lme/cortex/voxy/client/core/gl/shader/Shader;bind()V", shift = At.Shift.AFTER))
	private void microvoxel$bindNearDepth(CallbackInfo ci) {
		VoxyNativeDepth.bind();
	}

	@Inject(method = "renderInner", at = @At("RETURN"))
	private void microvoxel$restoreNearDepth(CallbackInfo ci) {
		VoxyNativeDepth.restore();
	}
}
