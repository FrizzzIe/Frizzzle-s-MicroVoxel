package dev.microvoxel.mixin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import dev.microvoxel.entity.PlayerPosture;
//? if >=1.21.9 {
/*@Mixin(net.minecraft.world.entity.Avatar.class)
*///?} else {
@Mixin(Player.class)
//?}
public class AvatarPostureMixin {
 //? if >=1.21.9 {
 /*@Inject(method = "getDefaultDimensions", at = @At("HEAD"), cancellable = true)
 private void microvoxel$postureDimensions(Pose pose, CallbackInfoReturnable<EntityDimensions> cir) {
  if ((Object)this instanceof Player player && pose == Pose.SWIMMING) {
   PlayerPosture posture = PlayerPosture.of(player);
   if (posture != null && posture.active()) cir.setReturnValue(posture.dimensions());
  }
 }
 *///?}
}
