package dev.microvoxel.client.compat;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import dev.microvoxel.client.model.BrickSectionData;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL43;
import org.lwjgl.system.MemoryUtil;

/**
 * Per-{@code RenderRegion} GPU storage for Tight-AABB Brick DDA proxies.
 *
 * <p>Packs all active sections in an 8 x 4 x 8 region into a single contiguous VBO (8 bytes/vertex) and a single
 * contiguous SSBO (uint32 words), relocating each section's 24-bit {@code brickWordOffset} cleanly on upload so the
 * entire region renders in one {@code glMultiDrawElementsBaseVertex} call.
 */
public final class BrickRegionStorage {
	private static final int SECTIONS = 256;
	private static final int SLICES = BrickSectionData.SLICES;
	private static final int MAX_SSBO_OFFSET = (1 << 24) - 1;

	private static int globalActiveRegions;

	private final @Nullable BrickSectionData[] sections = new BrickSectionData[SECTIONS];
	private final int[] sectionSliceStart = new int[SECTIONS * SLICES];
	private final int[] sectionSliceCount = new int[SECTIONS * SLICES];
	private final int[] sectionSliceMask = new int[SECTIONS];
	private final int[] sectionTotalStart = new int[SECTIONS];
	private final int[] sectionTotalCount = new int[SECTIONS];

	private int activeSectionCount;
	private boolean countedGlobally;
	private boolean dirty;
	private int maxSingleSectionQuads;
	private int totalQuads;

	private int vaoId;
	private int vboId;
	private int ssboId;
	private int boundEboId;

	public static int globalActiveRegions() {
		return globalActiveRegions;
	}

	public boolean isEmpty() {
		return activeSectionCount == 0;
	}

	public int vaoId() { return vaoId; }
	public int ssboId() { return ssboId; }
	public int maxSingleSectionQuads() { return maxSingleSectionQuads; }
	public int totalQuads() { return totalQuads; }

	public int sliceMask(int section) { return sectionSliceMask[section]; }
	public int sliceStart(int section, int slice) { return sectionSliceStart[section * SLICES + slice]; }
	public int sliceCount(int section, int slice) { return sectionSliceCount[section * SLICES + slice]; }
	public int sectionStart(int section) { return sectionTotalStart[section]; }
	public int sectionCount(int section) { return sectionTotalCount[section]; }

	/** O(1) check whether block {@code (bx, by, bz)} in {@code section} is a brick proxy. */
	public boolean hasBrickAt(int section, int bx, int by, int bz) {
		BrickSectionData data = sections[section];
		return data != null && data.hasBrickAt(bx, by, bz);
	}

	/** Installs or clears Brick DDA data for section slot {@code sectionIndex} (render thread). */
	public void setSection(int sectionIndex, @Nullable BrickSectionData data) {
		BrickSectionData prev = sections[sectionIndex];
		if (prev == data) {
			return;
		}
		sections[sectionIndex] = data;
		if (prev == null && data != null) {
			activeSectionCount++;
			if (!countedGlobally) {
				countedGlobally = true;
				globalActiveRegions++;
			}
		} else if (prev != null && data == null) {
			activeSectionCount--;
			if (activeSectionCount == 0 && countedGlobally) {
				countedGlobally = false;
				globalActiveRegions = Math.max(0, globalActiveRegions - 1);
			}
		}
		dirty = true;
	}

	/**
	 * Repacks and uploads all active sections in this region when dirty, ensuring the VAO is bound to {@code sharedEboId}.
	 *
	 * @return {@code true} if ready to draw
	 */
	public boolean ensureUploaded(int sharedEboId) {
		if (activeSectionCount == 0) {
			return false;
		}
		if (!dirty && vaoId != 0 && boundEboId == sharedEboId) {
			return vboId != 0 && ssboId != 0 && totalQuads > 0;
		}
		int prevVao = GL11.glGetInteger(GL30.GL_VERTEX_ARRAY_BINDING);
		int prevArrayBuffer = GL11.glGetInteger(GL15.GL_ARRAY_BUFFER_BINDING);
		int prevSsbo = GL11.glGetInteger(GL43.GL_SHADER_STORAGE_BUFFER_BINDING);
		try {
			if (dirty) {
				uploadBuffers();
				dirty = false;
			}
			if (vboId == 0 || ssboId == 0 || totalQuads == 0) {
				return false;
			}
			if (vaoId == 0) {
				vaoId = GL30.glGenVertexArrays();
				boundEboId = 0;
			}
			if (boundEboId != sharedEboId && sharedEboId != 0) {
				GL30.glBindVertexArray(vaoId);
				GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vboId);
				GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, sharedEboId);
				GL30.glEnableVertexAttribArray(0);
				GL30.glVertexAttribIPointer(0, 1, GL11.GL_UNSIGNED_INT, BrickSectionData.VERTEX_BYTES, 0L);
				GL30.glEnableVertexAttribArray(1);
				GL30.glVertexAttribIPointer(1, 1, GL11.GL_UNSIGNED_INT, BrickSectionData.VERTEX_BYTES, Integer.BYTES);
				boundEboId = sharedEboId;
			}
			return boundEboId == sharedEboId;
		} finally {
			// Restore VAO before ARRAY_BUFFER so we never disturb prevVao's own ELEMENT_ARRAY_BUFFER attachment,
			// while keeping Sodium's GlStateTracker buffer bindings completely intact.
			GL30.glBindVertexArray(prevVao);
			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, prevArrayBuffer);
			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, prevSsbo);
		}
	}

	private void uploadBuffers() {
		int totalVerts = 0;
		int totalWords = 0;
		maxSingleSectionQuads = 0;
		totalQuads = 0;
		for (int s = 0; s < SECTIONS; s++) {
			BrickSectionData data = sections[s];
			if (data == null) continue;
			int words = data.brickWords().length;
			if (totalWords + words > MAX_SSBO_OFFSET) {
				break;
			}
			totalVerts += data.totalVertices();
			totalWords += words;
			int quads = data.totalVertices() >>> 2;
			if (quads > maxSingleSectionQuads) {
				maxSingleSectionQuads = quads;
			}
		}
		Arrays.fill(sectionSliceMask, 0);
		Arrays.fill(sectionTotalCount, 0);
		if (totalVerts == 0 || totalWords == 0) {
			return;
		}

		boolean newVbo = (vboId == 0);
		if (newVbo) vboId = GL15.glGenBuffers();
		if (ssboId == 0) ssboId = GL15.glGenBuffers();

		ByteBuffer vertBytes = MemoryUtil.memAlloc(totalVerts * BrickSectionData.VERTEX_BYTES);
		ByteBuffer ssboBytes = MemoryUtil.memAlloc(totalWords * Integer.BYTES);
		try {
			IntBuffer vBuf = vertBytes.asIntBuffer();
			IntBuffer sBuf = ssboBytes.asIntBuffer();
			int vertCursor = 0;
			int wordCursor = 0;

			for (int s = 0; s < SECTIONS; s++) {
				BrickSectionData data = sections[s];
				if (data == null) continue;
				int[] words = data.brickWords();
				if (wordCursor + words.length > MAX_SSBO_OFFSET) {
					break;
				}
				int[] verts = data.vertexInts();
				int secVerts = data.totalVertices();
				int wordBase = wordCursor;

				// Copy vertices while relocating each vertex's 24-bit brickWordOffset by wordBase
				for (int i = 0; i < verts.length; i += 2) {
					vBuf.put(verts[i]);
					int w1 = verts[i + 1];
					int relocatedOffset = (w1 & 0x00FF_FFFF) + wordBase;
					vBuf.put((w1 & 0xFF00_0000) | (relocatedOffset & 0x00FF_FFFF));
				}
				sBuf.put(words);

				int sliceBase = s * SLICES;
				int[] counts = data.facingVertexCounts();
				int sliceVert = vertCursor;
				int mask = 0;
				for (int slice = 0; slice < SLICES; slice++) {
					int c = counts[slice];
					sectionSliceStart[sliceBase + slice] = sliceVert;
					sectionSliceCount[sliceBase + slice] = c;
					if (c > 0) {
						mask |= 1 << slice;
					}
					sliceVert += c;
				}
				sectionSliceMask[s] = mask;
				sectionTotalStart[s] = vertCursor;
				sectionTotalCount[s] = secVerts;

				vertCursor += secVerts;
				wordCursor += words.length;
			}

			totalQuads = vertCursor >>> 2;

			GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vboId);
			GL15.glBufferData(GL15.GL_ARRAY_BUFFER, vertBytes, GL15.GL_STATIC_DRAW);
			if (newVbo) {
				boundEboId = 0;
			}

			GL15.glBindBuffer(GL43.GL_SHADER_STORAGE_BUFFER, ssboId);
			GL15.glBufferData(GL43.GL_SHADER_STORAGE_BUFFER, ssboBytes, GL15.GL_STATIC_DRAW);
		} finally {
			MemoryUtil.memFree(vertBytes);
			MemoryUtil.memFree(ssboBytes);
		}
	}

	/** Frees all GL buffers owned by this region storage (called from {@code RenderRegion.delete}). */
	public void delete() {
		if (countedGlobally) {
			countedGlobally = false;
			globalActiveRegions = Math.max(0, globalActiveRegions - 1);
		}
		activeSectionCount = 0;
		Arrays.fill(sections, null);
		if (vaoId != 0) {
			GL30.glDeleteVertexArrays(vaoId);
			vaoId = 0;
		}
		if (vboId != 0) {
			GL15.glDeleteBuffers(vboId);
			vboId = 0;
		}
		if (ssboId != 0) {
			GL15.glDeleteBuffers(ssboId);
			ssboId = 0;
		}
		boundEboId = 0;
		totalQuads = 0;
		maxSingleSectionQuads = 0;
		dirty = false;
	}
}
