package dev.microvoxel.mixin.client;

import dev.microvoxel.client.PostureRenderPose;
import dev.microvoxel.client.PostureRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

//? if >=1.21.2 {
/*@Mixin(net.minecraft.client.renderer.entity.state.PlayerRenderState.class)
*///?} else {
@Mixin(net.minecraft.client.renderer.entity.player.PlayerRenderer.class)
//?}
public class PostureRenderStateMixin implements PostureRenderState {
	@Unique private PostureRenderPose microvoxel$pose;

	public PostureRenderPose microvoxel$pose() { return microvoxel$pose; }
	public void microvoxel$pose(PostureRenderPose pose) { microvoxel$pose = pose; }
}
