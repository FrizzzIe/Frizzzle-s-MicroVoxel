package dev.microvoxel.mixin.client;

import dev.microvoxel.entity.PlayerPosture;
import net.minecraft.client.player.LocalPlayer;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LocalPlayer.class)
public class PostureLocalPlayerMixin {
	@Inject(method = "getViewXRot", at = @At("HEAD"), cancellable = true)
	private void microvoxel$interpolateSlope(float partial, CallbackInfoReturnable<Float> cir) {
		PlayerPosture posture = PlayerPosture.of((LocalPlayer) (Object) this);
		if (posture.active()) cir.setReturnValue(posture.viewPitch(partial));
	}

	@Inject(method = "getViewYRot", at = @At("HEAD"), cancellable = true)
	private void microvoxel$swimViewYaw(float partial, CallbackInfoReturnable<Float> cir) {
		PlayerPosture posture = PlayerPosture.of((LocalPlayer) (Object) this);
		if (posture.diving()) cir.setReturnValue(posture.viewYaw(partial));
	}

	//? if >=1.21.4 {
	/*@Inject(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/ClientInput;tick()V", shift = At.Shift.AFTER))
	*///?} else if >=1.21.2 {
	/*	@Inject(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/ClientInput;tick(ZF)V", shift = At.Shift.AFTER))
	*///?} else {
	@Inject(method = "aiStep", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/Input;tick(ZF)V", shift = At.Shift.AFTER))
	//?}
	private void microvoxel$bodyRise(CallbackInfo ci) {
		LocalPlayer player = (LocalPlayer) (Object) this;
		PlayerPosture posture = PlayerPosture.of(player);
		if (posture.diving()) {
			//? if >=1.21.2 {
			/*			var keys = player.input.keyPresses;
			posture.rise((keys.jump() ? 1 : 0) - (keys.shift() ? 1 : 0));
			player.input.keyPresses = new net.minecraft.world.entity.player.Input(keys.forward(), keys.backward(), keys.left(), keys.right(), false, false, keys.sprint());
			*///?} else {
			posture.rise((player.input.jumping ? 1 : 0) - (player.input.shiftKeyDown ? 1 : 0));
			// Prevent vanilla fluid jumping and sinking from adding world-Y thrust a second time.
			player.input.jumping = false;
			player.input.shiftKeyDown = false;
			//?}
		} else posture.rise(0);
	}

	//? if >=1.21.5 {
/*@Inject(method = "applyInput", at = @At("HEAD"))
*///?} else {
@Inject(method = "serverAiStep", at = @At("HEAD"))
//?}

	private void microvoxel$noAutoJumpInWater(CallbackInfo ci) {
		LocalPlayer player = (LocalPlayer) (Object) this;
		//? if >=1.21.2 {
		/*		if (PlayerPosture.of(player).diving()) {
			var keys = player.input.keyPresses;
			player.input.keyPresses = new net.minecraft.world.entity.player.Input(keys.forward(), keys.backward(), keys.left(), keys.right(), false, keys.shift(), keys.sprint());
		}
		*///?} else {
		if (PlayerPosture.of(player).diving()) player.input.jumping = false;
		//?}
	}
}
