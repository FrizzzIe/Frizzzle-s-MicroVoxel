package dev.microvoxel.client.compat;

import dev.microvoxel.mixin.compat.voxy.VoxyViewportAccessor;
import org.joml.Matrix4f;
import static org.lwjgl.opengl.GL45C.*;

/** The near pass is sampled before Voxy draws; bindings are local to its boundary pass. */
public final class VoxyNativeDepth {
	private static final Matrix4f nativeToLod = new Matrix4f();
	private static final float[] matrix = new float[16];
	private static int texture, width, height, previousTexture, previousSampler;
	private static boolean bound;
	private static int captures, bindings;

	private VoxyNativeDepth() {}

	public static void capture(Object viewport, int sourceDepth) {
		texture = 0;
		if (!VoxyBoundaryShaders.enabled() || !(viewport instanceof VoxyViewportAccessor access)) return;
		width = access.microvoxel$width();
		height = access.microvoxel$height();
		if (width <= 0 || height <= 0) return;
		// Iris may be drawing to a different framebuffer than Minecraft's main target.
		int framebuffer = glGetInteger(GL_DRAW_FRAMEBUFFER_BINDING);
		if (framebuffer != 0 && glGetFramebufferAttachmentParameteri(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT,
				GL_FRAMEBUFFER_ATTACHMENT_OBJECT_TYPE) == GL_TEXTURE) {
			sourceDepth = glGetFramebufferAttachmentParameteri(GL_DRAW_FRAMEBUFFER, GL_DEPTH_ATTACHMENT,
					GL_FRAMEBUFFER_ATTACHMENT_OBJECT_NAME);
		}
		if (sourceDepth == 0) return;
		nativeToLod.set(access.microvoxel$vanillaProjection()).invert();
		nativeToLod.mulLocal(access.microvoxel$projection());
		nativeToLod.get(matrix);
		texture = sourceDepth;
		captures++;
	}

	public static void bind() {
		if (!VoxyBoundaryShaders.enabled()) return;
		int program = glGetInteger(GL_CURRENT_PROGRAM);
		if (glGetUniformLocation(program, "microvoxelNativeDepthReady") != 25) return;
		glUniform1i(25, texture == 0 ? 0 : 1);
		if (texture == 0) return;
		glUniformMatrix4fv(20, false, matrix);
		glUniform2i(24, width, height);
		int active = glGetInteger(GL_ACTIVE_TEXTURE);
		glActiveTexture(GL_TEXTURE0);
		previousTexture = glGetInteger(GL_TEXTURE_BINDING_2D);
		glActiveTexture(active);
		previousSampler = glGetIntegeri(GL_SAMPLER_BINDING, 0);
		glBindTextureUnit(0, texture);
		glBindSampler(0, 0);
		bound = true;
		bindings++;
	}

	public static void restore() {
		if (!bound) return;
		glBindTextureUnit(0, previousTexture);
		glBindSampler(0, previousSampler);
		bound = false;
	}
}
