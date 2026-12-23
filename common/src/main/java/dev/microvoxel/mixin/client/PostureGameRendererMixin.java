package dev.microvoxel.mixin.client;

import dev.microvoxel.entity.PlayerPosture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class PostureGameRendererMixin {
	@Inject(method = "bobView", at = @At("HEAD"), cancellable = true)
	private void microvoxel$steadyCrawl(CallbackInfo ci) {
		if (Minecraft.getInstance().getCameraEntity() instanceof Player player && PlayerPosture.of(player).active()) ci.cancel();
	}
}
