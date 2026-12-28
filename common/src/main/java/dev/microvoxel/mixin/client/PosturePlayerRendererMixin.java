//? if >=1.21.9 {
/*package dev.microvoxel.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.microvoxel.entity.PlayerPosture;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
public abstract class PosturePlayerRendererMixin {

	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/Avatar;Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;F)V", at = @At("TAIL"))
	private void microvoxel$extract(net.minecraft.world.entity.Avatar avatar, net.minecraft.client.renderer.entity.state.PlayerRenderState state, float partial, CallbackInfo ci) {
		((dev.microvoxel.client.PostureRenderState) state).microvoxel$pose(avatar instanceof net.minecraft.world.entity.player.Player player ? dev.microvoxel.client.PostureRenderPose.extract(player, partial) : null);
	}

	@Inject(method = "setupRotations", at = @At("HEAD"), cancellable = true)
	private void microvoxel$orient(net.minecraft.client.renderer.entity.state.PlayerRenderState state, PoseStack poses, float bodyYaw, float scale, CallbackInfo ci) {
		var pose = ((dev.microvoxel.client.PostureRenderState) state).microvoxel$pose();
		if (pose != null) {
			poses.translate(0, pose.center(), 0);
			poses.mulPose(pose.rotation());
			poses.translate(0, -1, 0);
			ci.cancel();
		}
	}


}
*///?} else {
package dev.microvoxel.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.microvoxel.entity.PlayerPosture;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerRenderer.class)
public abstract class PosturePlayerRendererMixin {

	//? if >=1.21.2 {
	/*	@Inject(method = "extractRenderState", at = @At("TAIL"))
	private void microvoxel$extract(AbstractClientPlayer player, net.minecraft.client.renderer.entity.state.PlayerRenderState state, float partial, CallbackInfo ci) {
		((dev.microvoxel.client.PostureRenderState) state).microvoxel$pose(dev.microvoxel.client.PostureRenderPose.extract(player, partial));
	}

	@Inject(method = "setupRotations", at = @At("HEAD"), cancellable = true)
	private void microvoxel$orient(net.minecraft.client.renderer.entity.state.PlayerRenderState state, PoseStack poses, float bodyYaw, float scale, CallbackInfo ci) {
		var pose = ((dev.microvoxel.client.PostureRenderState) state).microvoxel$pose();
		if (pose != null) {
			poses.translate(0, pose.center(), 0);
			poses.mulPose(pose.rotation());
			poses.translate(0, -1, 0);
			ci.cancel();
		}
	}
	*///?} else if >=1.21 {
	@Inject(method = "setupRotations", at = @At("HEAD"), cancellable = true)
	private void microvoxel$orientBody(AbstractClientPlayer player, PoseStack poses, float age, float bodyYaw, float partial, float scale, CallbackInfo ci) {
		PlayerPosture posture = PlayerPosture.of(player);
		if (posture.active() || posture.transitioning()) {
			// Rotate around the torso, so a roll does not swing the whole model around the feet.
			poses.translate(0, posture.modelCenter(partial), 0);
			poses.mulPose(posture.modelRotation(partial));
			poses.translate(0, -1, 0);
			ci.cancel();
		}
	}
	//?} else {
	/*@Inject(method = "setupRotations", at = @At("HEAD"), cancellable = true)
	private void microvoxel$orientBody(AbstractClientPlayer player, PoseStack poses, float age, float bodyYaw, float partial, CallbackInfo ci) {
		PlayerPosture posture = PlayerPosture.of(player);
		if (posture.active() || posture.transitioning()) {
			// Rotate around the torso, so a roll does not swing the whole model around the feet.
			poses.translate(0, posture.modelCenter(partial), 0);
			poses.mulPose(posture.modelRotation(partial));
			poses.translate(0, -1, 0);
			ci.cancel();
		}
	}
	*///?}
}

//?}
