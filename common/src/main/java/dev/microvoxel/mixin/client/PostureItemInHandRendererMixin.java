package dev.microvoxel.mixin.client;

import dev.microvoxel.entity.PlayerPosture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(ItemInHandRenderer.class)
public class PostureItemInHandRendererMixin {
//? if >=1.21.5 {
/*	@ModifyArg(method = "renderHandsWithItems", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionfc;)V"), index = 0)
	private org.joml.Quaternionfc microvoxel$bodyRelativeHands(org.joml.Quaternionfc sway) {
*///?} else {
	@ModifyArg(method = "renderHandsWithItems", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionf;)V"), index = 0)
	private Quaternionf microvoxel$bodyRelativeHands(Quaternionf sway) {
//?}

		var player = Minecraft.getInstance().player;
		// Vanilla smooths projected world yaw/pitch for hand sway; those angles jump at a pole.
		return player != null && PlayerPosture.of(player).diving() ? new Quaternionf() : sway;
	}
}
