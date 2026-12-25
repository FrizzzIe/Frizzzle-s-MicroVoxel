package dev.microvoxel.client.compat;

import java.util.concurrent.atomic.AtomicLong;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.DevFlags;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;

/**
 * Runtime capability gate and telemetry counters for the experimental OpenGL 4.3 Tight-AABB Brick DDA pass
 * ({@code -Dmicrovoxel.brickDda=true}).
 *
 * <p>Automatically disables itself when Iris shaders are active or when the OpenGL context lacks OpenGL 4.3 SSBO
 * and conservative depth ({@code layout(depth_greater)}) support.
 */
public final class BrickDdaSupport {
	/** -1 = unprobed, 0 = unsupported, 1 = supported. */
	private static volatile int glState = -1;

	private static final AtomicLong BRICKS_EMITTED = new AtomicLong();
	private static final AtomicLong FINE_BRICKS_EMITTED = new AtomicLong();
	private static final AtomicLong SAVED_QUADS = new AtomicLong();

	private BrickDdaSupport() {}

	/**
	 * Whether meshing workers and the renderer should route eligible high-face-count / 1/8 fine blocks to the
	 * Brick DDA layer right now.
	 */
	public static boolean active() {
		if (!DevFlags.BRICK_DDA || !DevFlags.DIRECT_MESHER) {
			return false;
		}
		if (IrisShadows.shaderPackInUse()) {
			return false;
		}
		int state = glState;
		if (state == 0) {
			return false;
		}
		// Allow worker threads to start routing once render thread confirms GL 4.3 (or before first probe if flag set).
		return state == 1 || probeOnRenderThread();
	}

	/** Must be called on the OpenGL render thread before compiling shaders or uploading SSBOs. */
	public static boolean probeOnRenderThread() {
		int state = glState;
		if (state != -1) {
			return state == 1;
		}
		try {
			GLCapabilities caps = GL.getCapabilities();
			boolean ok = caps != null && caps.OpenGL43;
			glState = ok ? 1 : 0;
			if (ok) {
				Microvoxel.LOGGER.info("Microvoxel Brick DDA enabled (OpenGL 4.3 SSBO + depth_greater, minFaces={})",
						DevFlags.BRICK_DDA_MIN_FACES);
			} else {
				Microvoxel.LOGGER.warn("Microvoxel Brick DDA requested (-Dmicrovoxel.brickDda=true) but OpenGL 4.3 is unavailable; falling back to direct meshing");
			}
			return ok;
		} catch (Throwable error) {
			// Worker thread without a current GL context: do not cache failure permanently.
			return false;
		}
	}

	/** Permanently disables Brick DDA for the current session after an unexpected OpenGL error. */
	public static void disableOnError(String reason) {
		if (glState != 0) {
			glState = 0;
			Microvoxel.LOGGER.error("Disabling Microvoxel Brick DDA; falling back to direct meshing ({})", reason);
		}
	}

	public static void recordBrickEmitted(boolean isFine, int replacedQuads, int hullQuads) {
		BRICKS_EMITTED.incrementAndGet();
		if (isFine) {
			FINE_BRICKS_EMITTED.incrementAndGet();
		}
		if (replacedQuads > hullQuads) {
			SAVED_QUADS.addAndGet(replacedQuads - hullQuads);
		}
	}

	public static long bricksEmitted() { return BRICKS_EMITTED.get(); }
	public static long fineBricksEmitted() { return FINE_BRICKS_EMITTED.get(); }
	public static long savedQuads() { return SAVED_QUADS.get(); }
}
