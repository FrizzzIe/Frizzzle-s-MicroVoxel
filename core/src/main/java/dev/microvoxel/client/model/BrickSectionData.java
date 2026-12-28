package dev.microvoxel.client.model;

import java.util.Arrays;
import dev.microvoxel.terrain.storage.TerrainFine;

/**
 * Pure-Java immutable GPU upload payload for all Tight-AABB Brick DDA proxies in one 16 x 16 x 16 chunk section.
 *
 * <p>Vertex format (8 bytes = 2 {@code uint32} per vertex, 32 bytes per quad):
 * <ul>
 *   <li>Word 0: {@code secX8 | (secY8 << 8) | (secZ8 << 16) | (sectionIndex << 24)}</li>
 *   <li>Word 1: {@code brickWordOffset | (hullFace << 24) | (flags << 27)}</li>
 * </ul>
 * Vertices are grouped by Sodium's 7 {@code ModelQuadFacing} ordinals ({@code 0..6}) so per-facing frustum/backface
 * section culling mirrors Sodium's native chunk renderer.
 *
 * <p>SSBO brick record format (flat {@code uint32[]} array indexed by {@code brickWordOffset}):
 * <ul>
 *   <li>Word 0: {@code bx | (by << 4) | (bz << 8) | (brickFlags << 12) | (materialId << 16)}</li>
 *   <li>Word 1: {@code aabbPacked (24b) | (reserved << 24)}</li>
 *   <li>Word 2: {@code tintAbgr}</li>
 *   <li>Words 3..5: 6 outer cardinal face lights ({@code dir3d = 0..5}), 16 bits each:
 *       {@code (blockLight4) | (skyLight4 << 4) | (ao8 << 8)}</li>
 *   <li>Word 6: interior self light {@code (inBlock4) | (inSky4 << 4) | (inAo8 << 8)}</li>
 *   <li>Words 7..8: {@code quarterMaskLo}, {@code quarterMaskHi} (also Level-1 skip mask for fine bricks)</li>
 *   <li>Words 9..24 (only when {@link #FLAG_FINE} is set): 8 layers x 2 {@code uint32} of {@link TerrainFine}</li>
 * </ul>
 */
public final class BrickSectionData {
	public static final int SLICES = 7;
	public static final int VERTEX_INTS = 2;
	public static final int VERTEX_BYTES = VERTEX_INTS * Integer.BYTES;
	public static final int QUARTER_BRICK_WORDS = 9;
	public static final int FINE_BRICK_WORDS = 25;

	public static final int FLAG_FINE = 1 << 0;
	public static final int FLAG_CUTOUT = 1 << 1;
	public static final int FLAG_USE_MIPS = 1 << 2;
	public static final int FLAG_SHADE = 1 << 3;

	/** Mapping from BrickGeometry face (0=-X, 1=+X, 2=-Y, 3=+Y, 4=-Z, 5=+Z) to Sodium ModelQuadFacing ordinal. */
	public static final int FACING_UNASSIGNED = 0;
	public static final int FACING_POS_X = 1;
	public static final int FACING_POS_Y = 2;
	public static final int FACING_POS_Z = 3;
	public static final int FACING_NEG_X = 4;
	public static final int FACING_NEG_Y = 5;
	public static final int FACING_NEG_Z = 6;
	private static final int[] FACE_TO_SODIUM_FACING = {
			FACING_NEG_X, FACING_POS_X, FACING_NEG_Y, FACING_POS_Y, FACING_NEG_Z, FACING_POS_Z
	};

	private final int[] vertexInts;
	private final int[] facingVertexCounts;
	private final int[] brickWords;
	private final long[] blockPresence;
	private final int totalVertices;
	private final int brickCount;
	private final int fineBrickCount;

	private BrickSectionData(int[] vertexInts, int[] facingVertexCounts, int[] brickWords, long[] blockPresence,
			int totalVertices, int brickCount, int fineBrickCount) {
		this.vertexInts = vertexInts;
		this.facingVertexCounts = facingVertexCounts;
		this.brickWords = brickWords;
		this.blockPresence = blockPresence;
		this.totalVertices = totalVertices;
		this.brickCount = brickCount;
		this.fineBrickCount = fineBrickCount;
	}

	public int[] vertexInts() { return vertexInts; }
	public int[] facingVertexCounts() { return facingVertexCounts; }
	public int[] brickWords() { return brickWords; }
	public int totalVertices() { return totalVertices; }
	public int brickCount() { return brickCount; }
	public int fineBrickCount() { return fineBrickCount; }
	public int quarterBrickCount() { return brickCount - fineBrickCount; }

	/** O(1) check whether block {@code (bx, by, bz)} in this section is rendered via Brick DDA. */
	public boolean hasBrickAt(int bx, int by, int bz) {
		if ((bx | by | bz) < 0 || bx >= 16 || by >= 16 || bz >= 16) return false;
		int idx = (bx & 15) | ((bz & 15) << 4) | ((by & 15) << 8);
		return (blockPresence[idx >>> 6] & (1L << idx)) != 0L;
	}

	/** Packs 4-bit block light, 4-bit sky light, and normalized AO [0..1] into 16 bits. */
	public static int packLight16(int blockLight4, int skyLight4, float ao) {
		int aoByte = dev.microvoxel.MathCompat.clamp(Math.round(ao * 255.0f), 0, 255);
		return (blockLight4 & 0xF) | ((skyLight4 & 0xF) << 4) | (aoByte << 8);
	}

	/** Reusable per-worker-thread builder with zero per-block heap allocations on warm runs. */
	public static final class Builder {
		private final int[][] sliceVerts = new int[SLICES][];
		private final int[] sliceCounts = new int[SLICES];
		private int[] brickWords = new int[1024];
		private int brickWordCount;
		private final long[] blockPresence = new long[64];
		private int brickCount;
		private int fineBrickCount;
		private int sectionIndex;
		private final int[] cornerScratch = new int[12];

		public Builder() {
			for (int s = 0; s < SLICES; s++) {
				sliceVerts[s] = new int[256];
			}
		}

		public void reset(int sectionIndex) {
			this.sectionIndex = sectionIndex & 0xFF;
			Arrays.fill(sliceCounts, 0);
			this.brickWordCount = 0;
			if (this.brickCount > 0) {
				Arrays.fill(blockPresence, 0L);
			}
			this.brickCount = 0;
			this.fineBrickCount = 0;
		}

		public boolean isEmpty() {
			return brickCount == 0;
		}

		public int brickCount() {
			return brickCount;
		}

		/**
		 * Appends a 1/4 quarter brick and emits its exposed Tight AABB hull quads.
		 *
		 * @param dirLights16 6 packed 16-bit outer lights indexed by Minecraft {@code Direction.get3DDataValue()}
		 * @param selfLight16 packed 16-bit interior light of this block
		 */
		public void addQuarterBrick(int bx, int by, int bz, long quarterMask, int bounds, int exposedHullFaces,
				int materialId, int flags, int tintAbgr, int[] dirLights16, int selfLight16) {
			if (exposedHullFaces == 0) return;
			int wordOffset = appendHeader(bx, by, bz, bounds, materialId, flags & ~FLAG_FINE, tintAbgr,
					dirLights16, selfLight16, quarterMask, QUARTER_BRICK_WORDS);
			emitHullQuads(bx, by, bz, bounds, exposedHullFaces, wordOffset, flags & ~FLAG_FINE);
			markPresent(bx, by, bz);
			brickCount++;
		}

		/**
		 * Appends an 8 x 8 x 8 fine brick and emits its exposed Tight AABB hull quads.
		 */
		public void addFineBrick(int bx, int by, int bz, long coarseQuarterMask, long[] fineLayers, int fineOffset,
				int bounds, int exposedHullFaces, int materialId, int flags, int tintAbgr,
				int[] dirLights16, int selfLight16) {
			if (exposedHullFaces == 0) return;
			int fineFlags = flags | FLAG_FINE;
			int wordOffset = appendHeader(bx, by, bz, bounds, materialId, fineFlags, tintAbgr,
					dirLights16, selfLight16, coarseQuarterMask, FINE_BRICK_WORDS);
			for (int y = 0; y < TerrainFine.SIZE; y++) {
				long layer = fineLayers[fineOffset + y];
				brickWords[brickWordCount++] = (int) layer;
				brickWords[brickWordCount++] = (int) (layer >>> 32);
			}
			emitHullQuads(bx, by, bz, bounds, exposedHullFaces, wordOffset, fineFlags);
			markPresent(bx, by, bz);
			brickCount++;
			fineBrickCount++;
		}

		private int appendHeader(int bx, int by, int bz, int bounds, int materialId, int flags, int tintAbgr,
				int[] dirLights16, int selfLight16, long quarterMask, int totalWords) {
			ensureBrickCapacity(brickWordCount + totalWords);
			int offset = brickWordCount;
			brickWords[brickWordCount++] = (bx & 0xF) | ((by & 0xF) << 4) | ((bz & 0xF) << 8)
					| ((flags & 0xF) << 12) | ((materialId & 0xFFFF) << 16);
			brickWords[brickWordCount++] = bounds & 0x00FF_FFFF;
			brickWords[brickWordCount++] = tintAbgr;
			brickWords[brickWordCount++] = (dirLights16[0] & 0xFFFF) | ((dirLights16[1] & 0xFFFF) << 16);
			brickWords[brickWordCount++] = (dirLights16[2] & 0xFFFF) | ((dirLights16[3] & 0xFFFF) << 16);
			brickWords[brickWordCount++] = (dirLights16[4] & 0xFFFF) | ((dirLights16[5] & 0xFFFF) << 16);
			brickWords[brickWordCount++] = selfLight16 & 0xFFFF;
			brickWords[brickWordCount++] = (int) quarterMask;
			brickWords[brickWordCount++] = (int) (quarterMask >>> 32);
			return offset;
		}

		private void emitHullQuads(int bx, int by, int bz, int bounds, int exposedHullFaces, int wordOffset, int flags) {
			int secBits = sectionIndex << 24;
			int flagBits = (flags & 0x1F) << 27;
			for (int face = 0; face < 6; face++) {
				if ((exposedHullFaces & (1 << face)) == 0) continue;
				BrickGeometry.hullFaceCorners(bx, by, bz, bounds, face, cornerScratch);
				int slice = FACE_TO_SODIUM_FACING[face];
				int vCount = sliceCounts[slice];
				int intNeed = (vCount + 4) * VERTEX_INTS;
				int[] dst = sliceVerts[slice];
				if (dst.length < intNeed) {
					int cap = dst.length;
					while (cap < intNeed) cap <<= 1;
					dst = sliceVerts[slice] = Arrays.copyOf(dst, cap);
				}
				int word1 = (wordOffset & 0x00FF_FFFF) | (face << 24) | flagBits;
				int write = vCount * VERTEX_INTS;
				for (int v = 0; v < 4; v++) {
					int c = v * 3;
					dst[write++] = (cornerScratch[c] & 0xFF)
							| ((cornerScratch[c + 1] & 0xFF) << 8)
							| ((cornerScratch[c + 2] & 0xFF) << 16)
							| secBits;
					dst[write++] = word1;
				}
				sliceCounts[slice] = vCount + 4;
			}
		}

		private void markPresent(int bx, int by, int bz) {
			int idx = (bx & 15) | ((bz & 15) << 4) | ((by & 15) << 8);
			blockPresence[idx >>> 6] |= 1L << idx;
		}

		private void ensureBrickCapacity(int minWords) {
			if (brickWords.length >= minWords) return;
			int cap = brickWords.length;
			while (cap < minWords) cap <<= 1;
			brickWords = Arrays.copyOf(brickWords, cap);
		}

		/** Freezes an immutable {@link BrickSectionData}, or returns {@code null} when empty. */
		public BrickSectionData build() {
			if (brickCount == 0) {
				return null;
			}
			int totalVerts = 0;
			int[] counts = new int[SLICES];
			for (int s = 0; s < SLICES; s++) {
				counts[s] = sliceCounts[s];
				totalVerts += counts[s];
			}
			if (totalVerts == 0) {
				return null;
			}
			int[] mergedVerts = new int[totalVerts * VERTEX_INTS];
			int outPos = 0;
			for (int s = 0; s < SLICES; s++) {
				int len = counts[s] * VERTEX_INTS;
				if (len > 0) {
					System.arraycopy(sliceVerts[s], 0, mergedVerts, outPos, len);
					outPos += len;
				}
			}
			return new BrickSectionData(
					mergedVerts,
					counts,
					Arrays.copyOf(brickWords, brickWordCount),
					blockPresence.clone(),
					totalVerts,
					brickCount,
					fineBrickCount);
		}
	}
}
