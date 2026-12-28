//? if <1.21 {
/*package dev.microvoxel.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.microvoxel.client.RockfallRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class RockfallLevelRendererMixin {
	@Inject(method = "renderLevel", at = @At("RETURN"))
	private void microvoxel$drawRockfall(PoseStack poseStack, float partialTick, long finishNanoTime, boolean outline,
			Camera camera, GameRenderer renderer, LightTexture light, Matrix4f projection, CallbackInfo ci) {
		RockfallRenderer.render(camera, poseStack.last().pose(), projection, partialTick);
	}
}
*///?} else {
package dev.microvoxel.mixin.client;

import dev.microvoxel.client.RockfallRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public class RockfallLevelRendererMixin {
//? if >=1.21.6 {
/*@Inject(method = "renderLevel", at = @At("RETURN"))
 private void microvoxel$drawRockfall(com.mojang.blaze3d.resource.GraphicsResourceAllocator allocator,
   DeltaTracker delta, boolean outline, Camera camera, Matrix4f view, Matrix4f projection,
   //? if >=1.21.9 {
   Matrix4f cullingProjection,
   //?}
   com.mojang.blaze3d.buffers.GpuBufferSlice fog, org.joml.Vector4f fogColor, boolean renderSky, CallbackInfo ci) {
  RockfallRenderer.render(camera, view, projection, delta.getGameTimeDeltaPartialTick(false));
 }

*///?} else {
	@Inject(method = "renderLevel", at = @At("RETURN"))
	private void microvoxel$drawRockfall(
			//? if >=1.21.2 {
			/*com.mojang.blaze3d.resource.GraphicsResourceAllocator allocator,
			*///?}
			DeltaTracker delta, boolean outline, Camera camera, GameRenderer renderer,
			//? if <1.21.4 {
			LightTexture light,
			//?}
			Matrix4f view, Matrix4f projection, CallbackInfo ci) {
		RockfallRenderer.render(camera, view, projection, delta.getGameTimeDeltaPartialTick(false));
	}
//?}

}
//?}
