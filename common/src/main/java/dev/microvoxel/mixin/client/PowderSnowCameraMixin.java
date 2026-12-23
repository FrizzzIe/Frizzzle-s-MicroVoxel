package dev.microvoxel.mixin.client;

import dev.microvoxel.terrain.block.TerrainPowderSnow;
import net.minecraft.client.Camera;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Camera.class)
public class PowderSnowCameraMixin {
	@Inject(method = "getFluidInCamera", at = @At("RETURN"), cancellable = true)
	private void microvoxel$powderVolume(CallbackInfoReturnable<FogType> cir) {
		Camera camera = (Camera) (Object) this;
		if (cir.getReturnValue() != FogType.NONE || camera.getEntity() == null) return;
		var point = camera.getPosition();
		if (TerrainPowderSnow.contains(camera.getEntity().level(), BlockPos.containing(point), point)) {
			cir.setReturnValue(FogType.POWDER_SNOW);
		}
	}
}
