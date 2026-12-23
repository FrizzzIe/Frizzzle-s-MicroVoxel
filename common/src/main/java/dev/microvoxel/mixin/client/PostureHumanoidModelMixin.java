package dev.microvoxel.mixin.client;

import dev.microvoxel.entity.PlayerPosture;
import dev.microvoxel.entity.BodyRotation;
import org.joml.Vector3f;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HumanoidModel.class)
public class PostureHumanoidModelMixin {
	@Shadow @Final public ModelPart head;
	//? if <1.21.2 {
	@Shadow @Final public ModelPart hat;
	//?}
	@Shadow @Final public ModelPart body;
	@Shadow @Final public ModelPart rightArm;
	@Shadow @Final public ModelPart leftArm;
	@Shadow @Final public ModelPart rightLeg;
	@Shadow @Final public ModelPart leftLeg;

	//? if >=1.21.2 {
	/*	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/HumanoidRenderState;)V", at = @At("TAIL"))
	private void microvoxel$crawlLimbs(net.minecraft.client.renderer.entity.state.HumanoidRenderState state, CallbackInfo ci) {
		if (state instanceof dev.microvoxel.client.PostureRenderState posture) {
			var pose = posture.microvoxel$pose();
			if (pose == null) return;
			var angles = pose.headAngles();
			head.xRot = angles.x; head.yRot = angles.y; head.zRot = angles.z;
			if (pose.crawling()) {
				float stroke = Mth.sin(state.walkAnimationPos * 0.8F) * Math.min(state.walkAnimationSpeed * 2, 1);
				body.xRot = 0;
				// Lying face down, the model's front is the ground: arms reach past the head, a little toward it.
				rightArm.xRot = -2.9F + stroke * 0.3F; leftArm.xRot = -2.9F - stroke * 0.3F;
				rightArm.yRot = -0.12F; leftArm.yRot = 0.12F;
				// With the arm raised overhead, a negative roll on the right arm spreads it outward.
				rightArm.zRot = -0.2F; leftArm.zRot = 0.2F;
				rightLeg.xRot = -stroke * 0.22F; leftLeg.xRot = stroke * 0.22F;
			}
		}
	}
	*///?} else {
	@Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("HEAD"))
	private void microvoxel$resetHeadRoll(LivingEntity entity, float swing, float amount, float age, float headYaw, float headPitch, CallbackInfo ci) {
		// Vanilla updates head pitch/yaw but leaves roll from the previously rendered player intact.
		if (entity instanceof Player) head.zRot = 0;
	}

	@Inject(method = "setupAnim(Lnet/minecraft/world/entity/LivingEntity;FFFFF)V", at = @At("TAIL"))
	private void microvoxel$crawlLimbs(LivingEntity entity, float swing, float amount, float age, float headYaw, float headPitch, CallbackInfo ci) {
		if (entity instanceof Player player && (PlayerPosture.of(player).active() || PlayerPosture.of(player).transitioning())) {
			PlayerPosture posture = PlayerPosture.of(player);
			float partial = Mth.clamp(age - player.tickCount, 0, 1);
			var view = posture.diving() ? posture.rotation(partial) : BodyRotation.fromAngles(player.getViewYRot(partial), player.getViewXRot(partial), 0);
			Vector3f angles = BodyRotation.headAngles(posture.modelRotation(partial), view);
			head.xRot = angles.x; head.yRot = angles.y; head.zRot = angles.z;
			hat.copyFrom(head);
			if (posture.crawling()) {
				float stroke = Mth.sin(swing * 0.8F) * Math.min(amount * 2, 1);
				body.xRot = 0;
				// Lying face down, the model's front is the ground: arms reach past the head, a little toward it.
				rightArm.xRot = -2.9F + stroke * 0.3F; leftArm.xRot = -2.9F - stroke * 0.3F;
				rightArm.yRot = -0.12F; leftArm.yRot = 0.12F;
				// With the arm raised overhead, a negative roll on the right arm spreads it outward.
				rightArm.zRot = -0.2F; leftArm.zRot = 0.2F;
				rightLeg.xRot = -stroke * 0.22F; leftLeg.xRot = stroke * 0.22F;
			}
		}
	}
	//?}
}
