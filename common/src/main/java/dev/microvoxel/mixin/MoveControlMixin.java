package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.microvoxel.entity.TerrainNavigation;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.MoveControl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MoveControl.class)
public abstract class MoveControlMixin {
	@Shadow @Final protected Mob mob;
	@Shadow protected double wantedX;
	@Shadow protected double wantedY;
	@Shadow protected double wantedZ;
	@Unique private boolean microvoxel$lipJump;

	//? if <1.21 {
	/*@ModifyExpressionValue(method = "tick", at = {
			@At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;maxUpStep()F"),
			@At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;getStepHeight()F", remap = false)
	})
	*///?} else {
	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Mob;maxUpStep()F"))
	//?}
	private float microvoxel$checkCarrierLip(float maxUpStep) {
		microvoxel$lipJump = mob.horizontalCollision && TerrainNavigation.shouldJumpOverLip(mob, wantedX, wantedY, wantedZ);
		return microvoxel$lipJump ? Float.NEGATIVE_INFINITY : maxUpStep;
	}

	@ModifyExpressionValue(method = "tick", at = @At(value = "INVOKE", target = "Ljava/lang/Math;max(FF)F"))
	private float microvoxel$allowLipJumpDistance(float widthThreshold) {
		return microvoxel$lipJump ? Float.POSITIVE_INFINITY : widthThreshold;
	}

	@Inject(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/control/JumpControl;jump()V"), cancellable = true)
	private void microvoxel$stepInsteadOfJump(CallbackInfo ci) {
		if (microvoxel$lipJump) {
			microvoxel$lipJump = false;
			return;
		}
		if (!TerrainNavigation.shouldJump(mob, wantedX, wantedY, wantedZ)) {
			ci.cancel();
		}
	}
}
