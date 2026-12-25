package dev.microvoxel.client.compat;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.IdentityHashMap;
import dev.microvoxel.client.model.DirectQuad;
import dev.microvoxel.client.model.SidecarModelSet;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryUtil;

/**
 * Global per-resource-reload SSBO material face palette for Brick DDA ({@code binding = 1}).
 *
 * <p>Each eligible {@link SidecarModelSet} occupies 6 consecutive {@code MaterialFace} entries (indexed by Minecraft
 * {@code Direction.get3DDataValue()}). Each face entry is 16 floats (64 bytes, std430-aligned):
 * <ul>
 *   <li>{@code vec4 uBasis}: {@code (du_dx, du_dy, du_dz, u_offset)}</li>
 *   <li>{@code vec4 vBasis}: {@code (dv_dx, dv_dy, dv_dz, v_offset)}</li>
 *   <li>{@code vec4 uvClamp}: {@code (uMin, vMin, uMax, vMax)} inset by half a texel to prevent atlas bleeding</li>
 *   <li>{@code uvec4 meta}: {@code (tintEnabled, shadeEnabled, 0, 0)}</li>
 * </ul>
 */
public final class BrickMaterialPalette {
	private static final int FLOATS_PER_FACE = 16;
	private static final int FACES_PER_MATERIAL = 6;
	private static final int FLOATS_PER_MATERIAL = FLOATS_PER_FACE * FACES_PER_MATERIAL;
	private static final int MAX_MATERIALS = 4096;

	private static final IdentityHashMap<SidecarModelSet, Integer> IDS = new IdentityHashMap<>();
	private static float[] cpuData = new float[FLOATS_PER_MATERIAL * 32];
	private static int count;
	private static int revision;

	private static int ssboId;
	private static int uploadedRevision = -1;

	private BrickMaterialPalette() {}

	/**
	 * Checks whether {@code models} can be represented cleanly by a single-layer Brick DDA material entry
	 * (excludes multi-layer side overlays such as {@code grass_block} and {@code surfaceTexture} blocks).
	 */
	public static boolean isEligible(SidecarModelSet models) {
		if (!models.directEligible() || models.surfaceTexture()) {
			return false;
		}
		DirectQuad[][] faces = models.directFaces();
		for (int dir3d = 0; dir3d < 6; dir3d++) {
			DirectQuad[] qs = faces[dir3d];
			if (qs.length != 1) {
				return false;
			}
			DirectQuad dq = qs[0];
			if (dq.lightEmission > 0 || dq.tintIndex > 0 || !dq.origFirstFull || !dq.origSecondFull
					|| dq.hasTightAlpha || dq.hasInteriorHoles) {
				return false;
			}
		}
		return true;
	}

	/**
	 * Registers {@code models} (if absent) and returns its 0-based material ID, or {@code -1} if ineligible or full.
	 * Safe to call concurrently from Sodium meshing worker threads.
	 */
	public static int getOrRegister(SidecarModelSet models) {
		if (!isEligible(models)) {
			return -1;
		}
		synchronized (IDS) {
			Integer existing = IDS.get(models);
			if (existing != null) {
				return existing;
			}
			if (count >= MAX_MATERIALS) {
				return -1;
			}
			int id = count++;
			int base = id * FLOATS_PER_MATERIAL;
			if (base + FLOATS_PER_MATERIAL > cpuData.length) {
				cpuData = Arrays.copyOf(cpuData, cpuData.length << 1);
			}
			packMaterial(models.directFaces(), cpuData, base);
			IDS.put(models, id);
			revision++;
			return id;
		}
	}

	private static void packMaterial(DirectQuad[][] faces, float[] dst, int base) {
		for (int dir3d = 0; dir3d < 6; dir3d++) {
			DirectQuad dq = faces[dir3d][0];
			int off = base + dir3d * FLOATS_PER_FACE;

			float uSlopeF = dq.duFirst * dq.invFirstEdge;
			float uSlopeS = dq.duSecond * dq.invSecondEdge;
			float uConst = dq.uOrigin - dq.firstOrigin * uSlopeF - dq.secondOrigin * uSlopeS;

			float vSlopeF = dq.dvFirst * dq.invFirstEdge;
			float vSlopeS = dq.dvSecond * dq.invSecondEdge;
			float vConst = dq.vOrigin - dq.firstOrigin * vSlopeF - dq.secondOrigin * vSlopeS;

			// vec4 uBasis
			dst[off] = 0.0f;
			dst[off + 1] = 0.0f;
			dst[off + 2] = 0.0f;
			dst[off + dq.firstAxis] += uSlopeF;
			dst[off + dq.secondAxis] += uSlopeS;
			dst[off + 3] = uConst;

			// vec4 vBasis
			dst[off + 4] = 0.0f;
			dst[off + 5] = 0.0f;
			dst[off + 6] = 0.0f;
			dst[off + 4 + dq.firstAxis] += vSlopeF;
			dst[off + 4 + dq.secondAxis] += vSlopeS;
			dst[off + 7] = vConst;

			// vec4 uvClamp: inset sprite UV range by half a texel to prevent filtering bleed across atlas edges
			float u0 = dq.uOrigin;
			float u1 = dq.uOrigin + dq.duFirst;
			float u2 = dq.uOrigin + dq.duSecond;
			float u3 = dq.uOrigin + dq.duFirst + dq.duSecond;
			float v0 = dq.vOrigin;
			float v1 = dq.vOrigin + dq.dvFirst;
			float v2 = dq.vOrigin + dq.dvSecond;
			float v3 = dq.vOrigin + dq.dvFirst + dq.dvSecond;

			float uMin = Math.min(Math.min(u0, u1), Math.min(u2, u3));
			float uMax = Math.max(Math.max(u0, u1), Math.max(u2, u3));
			float vMin = Math.min(Math.min(v0, v1), Math.min(v2, v3));
			float vMax = Math.max(Math.max(v0, v1), Math.max(v2, v3));

			TextureAtlasSprite sprite = dq.sprite;
			int spriteW = sprite != null ? Math.max(1, sprite.contents().width()) : 16;
			int spriteH = sprite != null ? Math.max(1, sprite.contents().height()) : 16;
			float uPad = (uMax - uMin) * (0.25f / spriteW);
			float vPad = (vMax - vMin) * (0.25f / spriteH);

			dst[off + 8] = uMin + uPad;
			dst[off + 9] = vMin + vPad;
			dst[off + 10] = uMax - uPad;
			dst[off + 11] = vMax - vPad;

			// uvec4 meta (reinterpreted as uint in std430)
			dst[off + 12] = Float.intBitsToFloat(dq.tintIndex == 0 ? 1 : 0);
			dst[off + 13] = Float.intBitsToFloat(dq.shade ? 1 : 0);
			dst[off + 14] = 0.0f;
			dst[off + 15] = 0.0f;
		}
	}

	/** Uploads dirty palette entries and returns the GL SSBO handle (0 if empty). Must run on render thread. */
	public static int ensureUploaded() {
		float[] snapshot;
		int snapFloats;
		int snapRev;
		synchronized (IDS) {
			if (count == 0) {
				return 0;
			}
			snapRev = revision;
			if (ssboId != 0 && uploadedRevision == snapRev) {
				return ssboId;
			}
			snapFloats = count * FLOATS_PER_MATERIAL;
			snapshot = Arrays.copyOf(cpuData, snapFloats);
		}
		if (ssboId == 0) {
			ssboId = GL15.glGenBuffers();
		}
		int prevSsbo = GL11.glGetInteger(GL43.GL_SHADER_STORAGE_BUFFER_BINDING);
		ByteBuffer buf = MemoryUtil.memAlloc(snapFloats * Float.BYTES);
		try {
			buf.asFloatBuffer().put(snapshot, 0, snapFloats);
			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, ssboId);
			GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, buf, GL15.GL_STATIC_DRAW);
		} finally {
			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, prevSsbo);
			MemoryUtil.memFree(buf);
		}
		uploadedRevision = snapRev;
		return ssboId;
	}

	/** Releases the GL SSBO and clears cached entries (called on renderer destroy / resource reload). */
	public static void destroy() {
		if (ssboId != 0) {
			GL15.glDeleteBuffers(ssboId);
			ssboId = 0;
		}
		uploadedRevision = -1;
		synchronized (IDS) {
			IDS.clear();
			count = 0;
			revision++;
		}
	}
}
