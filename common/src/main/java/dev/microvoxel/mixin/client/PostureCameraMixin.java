package dev.microvoxel.mixin.client;

import dev.microvoxel.entity.PlayerPosture;
import dev.microvoxel.entity.BodyRotation;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class PostureCameraMixin {
	@Shadow @Final private Quaternionf rotation;
	@Shadow @Final private Vector3f forwards;
	@Shadow @Final private Vector3f up;
	@Shadow @Final private Vector3f left;
	@Shadow private Vec3 position;
	@Shadow protected abstract void setPosition(Vec3 position);

	@Inject(method = "setup", at = @At("TAIL"))
	private void microvoxel$followBody(
//? if >=1.21.11 {
/*net.minecraft.world.level.Level level,
*///?} else {
BlockGetter level,
//?}

 Entity entity, boolean detached, boolean reverse, float partial, CallbackInfo ci) {
		if (entity instanceof Player player) {
			PlayerPosture posture = PlayerPosture.of(player);
			float roll = posture.roll(partial);
			// A swimmer who has just stood up is still levelling the horizon.
			if (!posture.active() && roll == 0) return;
			setPosition(posture.liftPosition(position, partial));
			if (posture.diving()) rotation.set(BodyRotation.camera(posture.rotation(partial), detached && reverse));
			else rotation.rotateZ((float) Math.toRadians(-roll));
			new Vector3f(0, 0, -1).rotate(rotation, forwards);
			new Vector3f(0, 1, 0).rotate(rotation, up);
			new Vector3f(-1, 0, 0).rotate(rotation, left);
		}
	}
}
