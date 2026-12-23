package dev.microvoxel.mixin;

import dev.microvoxel.entity.PlayerPosture;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Entity.class)
public class EntityPostureMixin {
	@Inject(method = "turn", at = @At("HEAD"), cancellable = true)
	private void microvoxel$turnWithBody(double yaw, double pitch, CallbackInfo ci) {
		if ((Object) this instanceof Player player && player.isLocalPlayer()) {
			PlayerPosture posture = PlayerPosture.of(player);
			if (posture != null && posture.diving()) {
				posture.turn((float) (yaw * 0.15), (float) (pitch * 0.15));
				ci.cancel();
			}
		}
	}

	@Inject(method = "makeBoundingBox", at = @At("HEAD"), cancellable = true)
	private void microvoxel$orientedTorso(CallbackInfoReturnable<AABB> cir) {
		if ((Object) this instanceof Player player) {
			PlayerPosture posture = PlayerPosture.of(player);
			if (posture != null && posture.active()) cir.setReturnValue(posture.box());
		}
	}

	@Inject(method = "getEyePosition(F)Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
	private void microvoxel$smoothPickingOrigin(float partial, CallbackInfoReturnable<Vec3> cir) {
		if ((Object) this instanceof Player player) {
			PlayerPosture posture = PlayerPosture.of(player);
			if (posture != null && posture.crawling()) cir.setReturnValue(posture.liftPosition(cir.getReturnValue(), partial));
		}
	}

	@Inject(method = "getEyePosition()Lnet/minecraft/world/phys/Vec3;", at = @At("RETURN"), cancellable = true)
	private void microvoxel$smoothEyeOrigin(CallbackInfoReturnable<Vec3> cir) {
		if ((Object) this instanceof Player player) {
			PlayerPosture posture = PlayerPosture.of(player);
			if (posture != null && posture.crawling()) cir.setReturnValue(posture.liftPosition(cir.getReturnValue(), 1));
		}
	}
}
