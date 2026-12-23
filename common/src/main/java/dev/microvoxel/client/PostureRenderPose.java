package dev.microvoxel.client;

import dev.microvoxel.entity.BodyRotation;
import dev.microvoxel.entity.PlayerPosture;
import net.minecraft.world.entity.player.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Detached, interpolated posture for renderers that no longer receive the live entity. */
public record PostureRenderPose(Quaternionf rotation, float center, Vector3f headAngles, boolean crawling) {
	public static PostureRenderPose extract(Player player, float partial) {
		PlayerPosture posture = PlayerPosture.of(player);
		if (!posture.active() && !posture.transitioning()) return null;
		Quaternionf rotation = new Quaternionf(posture.modelRotation(partial));
		var view = posture.diving() ? posture.rotation(partial)
				: BodyRotation.fromAngles(player.getViewYRot(partial), player.getViewXRot(partial), 0);
		return new PostureRenderPose(rotation, (float) posture.modelCenter(partial), BodyRotation.headAngles(rotation, view), posture.crawling());
	}
}
