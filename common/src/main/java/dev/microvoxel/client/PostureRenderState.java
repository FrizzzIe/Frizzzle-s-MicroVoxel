package dev.microvoxel.client;

/** Posture data belonging to one extracted player frame. */
public interface PostureRenderState {
	PostureRenderPose microvoxel$pose();
	void microvoxel$pose(PostureRenderPose pose);
}
