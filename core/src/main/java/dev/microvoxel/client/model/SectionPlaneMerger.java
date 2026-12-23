package dev.microvoxel.client.model;

import java.util.Arrays;

/**
 * Zero-allocation section-level cross-block greedy plane merger for quarter (4 cells/block) and fine (8 cells/block)
 * microvoxel terrain faces.
 *
 * <p>Faces are bucketed by {@code (side, sectionPlane)} and merged across neighboring blocks up to one full block
 * ({@code maxSpan == cellsPerBlock}) so merged quads remain strictly inside a single Minecraft texture-atlas sprite
 * with exact texel density, zero stretching, and full Iris/shader compatibility.
 *
 * <p>Per-plane monotonicity is enforced: planes touched by only one block bypass the merge grid completely, and
 * multi-block planes run capped dual-orientation (U-first vs V-first) greedy merging, falling back to the original
 * single-block rectangles whenever merging does not strictly reduce rectangle count.
 */
public final class SectionPlaneMerger {
	/** Cross-merge flag bit: allow crossing block boundaries along plane U axis. */
	public static final int ALLOW_U = 1;
	/** Cross-merge flag bit: allow crossing block boundaries along plane V axis. */
	public static final int ALLOW_V = 2;
	/** Light-key flag: require exact light-key equality (used when smooth lighting is disabled). */
	private static final int LIGHT_EXACT_ONLY = 1 << 9;
	/** Light-key flag: coarse AO occlusion band (prevents merging open faces across occluded crevices). */
	private static final int LIGHT_AO_BAND = 1 << 8;

	@FunctionalInterface
	public interface RectConsumer {
		/**
		 * Receives one emitted rectangle on a section plane.
		 *
		 * @param side       {@code axis * 2 + (positive ? 1 : 0)} in {@code 0..5}
		 * @param planeCoord section-grid plane coordinate ({@code 0..64} for quarter, {@code 0..128} for fine)
		 * @param gu         section-grid U origin ({@code 0..gridSize-1})
		 * @param gv         section-grid V origin ({@code 0..gridSize-1})
		 * @param w          width along U ({@code 1..cellsPerBlock})
		 * @param h          height along V ({@code 1..cellsPerBlock})
		 * @param payload    caller-supplied non-zero material/tint/state token
		 */
		void accept(int side, int planeCoord, int gu, int gv, int w, int h, int payload);
	}

	private final int cellsPerBlock;
	private final int shiftBits;
	private final int cellMask;
	private final int gridSize;
	private final int gridShift;
	private final int planesPerSide;

	private final int[] planeHead;
	private final int[] planeCount;
	/** First block tag {@code (blkU << 4 | blkV)} seen on a plane, or {@code -1} when >= 2 distinct blocks share it. */
	private final int[] planeFirstBlock;
	private final int[] touchedPlanes;
	private int touchedPlaneCount;

	private int[] rectNext = new int[2048];
	private int[] rectGeom = new int[2048];
	private int[] rectPayload = new int[2048];
	private short[] rectLight = new short[2048];
	private int rectCount;

	/** Single reusable L1-resident scratch grid cleared sparsely per plane (always all-zero between planes). */
	private final int[] gridPayload;
	private final short[] gridLight;
	private final byte[] gridLocks;
	private final int[] workPayload;

	private int[] outUGeom = new int[512];
	private int[] outUPayload = new int[512];
	private int[] outVGeom = new int[512];
	private int[] outVPayload = new int[512];

	public SectionPlaneMerger(int cellsPerBlock) {
		if (cellsPerBlock != 2 && cellsPerBlock != 4 && cellsPerBlock != 8) {
			throw new IllegalArgumentException("Expected 2, 4, or 8 cells per block, got " + cellsPerBlock);
		}
		this.cellsPerBlock = cellsPerBlock;
		this.shiftBits = Integer.numberOfTrailingZeros(cellsPerBlock);
		this.cellMask = cellsPerBlock - 1;
		this.gridSize = 16 * cellsPerBlock;
		this.gridShift = Integer.numberOfTrailingZeros(gridSize);
		this.planesPerSide = gridSize + 1;
		int totalPlanes = 6 * planesPerSide;

		this.planeHead = new int[totalPlanes];
		this.planeCount = new int[totalPlanes];
		this.planeFirstBlock = new int[totalPlanes];
		this.touchedPlanes = new int[totalPlanes];
		Arrays.fill(planeHead, -1);
		Arrays.fill(planeFirstBlock, -2);

		int area = gridSize * gridSize;
		this.gridPayload = new int[area];
		this.gridLight = new short[area];
		this.gridLocks = new byte[area];
		this.workPayload = new int[area];
	}

	/** Packs sky light (0..15), block light (0..15), AO occlusion band, and exact-only flag into a 10-bit light key. */
	public static int packLightKey(int skyLight, int blockLight, boolean occludedAo, boolean exactOnly) {
		return (skyLight & 0xF)
				| ((blockLight & 0xF) << 4)
				| (occludedAo ? LIGHT_AO_BAND : 0)
				| (exactOnly ? LIGHT_EXACT_ONLY : 0);
	}

	public int cellsPerBlock() {
		return cellsPerBlock;
	}

	public boolean isEmpty() {
		return rectCount == 0;
	}

	/** Resets all touched plane heads in O(touchedPlanes) without touching untouched planes or the scratch grid. */
	public void reset() {
		for (int i = 0; i < touchedPlaneCount; i++) {
			int p = touchedPlanes[i];
			planeHead[p] = -1;
			planeCount[p] = 0;
			planeFirstBlock[p] = -2;
		}
		touchedPlaneCount = 0;
		rectCount = 0;
	}

	/**
	 * Queues one exposed rectangle from block {@code (blkAxis, blkU, blkV)} into its section plane bucket.
	 *
	 * @param side            {@code axis * 2 + (positive ? 1 : 0)}
	 * @param blkAxis         block coordinate along face normal axis ({@code 0..15})
	 * @param localPlane      block-local plane index ({@code 0..cellsPerBlock})
	 * @param blkU            block coordinate along plane U axis ({@code 0..15})
	 * @param blkV            block coordinate along plane V axis ({@code 0..15})
	 * @param u               block-local U origin ({@code 0..cellsPerBlock-1})
	 * @param v               block-local V origin ({@code 0..cellsPerBlock-1})
	 * @param w               width along U ({@code 1..cellsPerBlock})
	 * @param h               height along V ({@code 1..cellsPerBlock})
	 * @param payload         non-zero caller material/state/tint token
	 * @param lightKey        packed via {@link #packLightKey}
	 * @param crossMergeFlags bitmask of {@link #ALLOW_U} and {@link #ALLOW_V}
	 */
	public void add(int side, int blkAxis, int localPlane, int blkU, int blkV, int u, int v, int w, int h,
			int payload, int lightKey, int crossMergeFlags) {
		if (payload == 0) {
			throw new IllegalArgumentException("Payload must be non-zero");
		}
		int pIdx = side * planesPerSide + (blkAxis << shiftBits) + localPlane;
		int blockTag = (blkU << 4) | blkV;
		int head = planeHead[pIdx];
		if (head == -1) {
			touchedPlanes[touchedPlaneCount++] = pIdx;
			planeFirstBlock[pIdx] = blockTag;
		} else if (planeFirstBlock[pIdx] != blockTag) {
			planeFirstBlock[pIdx] = -1;
		}

		int idx = rectCount;
		if (idx == rectNext.length) {
			growRects();
		}
		int gu = (blkU << shiftBits) + u;
		int gv = (blkV << shiftBits) + v;
		int lockU = (crossMergeFlags & ALLOW_U) == 0 ? 1 : 0;
		int lockV = (crossMergeFlags & ALLOW_V) == 0 ? 1 : 0;
		rectNext[idx] = head;
		rectGeom[idx] = packGeom(gu, gv, w, h, lockU, lockV);
		rectPayload[idx] = payload;
		rectLight[idx] = (short) lightKey;
		planeHead[pIdx] = idx;
		planeCount[pIdx]++;
		rectCount = idx + 1;
	}

	/** Merges eligible multi-block planes, emits all rectangles to {@code consumer}, and resets internal state. */
	public void flush(RectConsumer consumer) {
		if (rectCount == 0) {
			return;
		}
		for (int ti = 0; ti < touchedPlaneCount; ti++) {
			int pIdx = touchedPlanes[ti];
			int side = pIdx / planesPerSide;
			int planeCoord = pIdx - side * planesPerSide;
			int head = planeHead[pIdx];
			int inputCount = planeCount[pIdx];

			if (planeFirstBlock[pIdx] != -1 || inputCount <= 1) {
				emitRaw(head, side, planeCoord, consumer);
			} else {
				mergeAndEmitPlane(head, inputCount, side, planeCoord, consumer);
			}
			planeHead[pIdx] = -1;
			planeCount[pIdx] = 0;
			planeFirstBlock[pIdx] = -2;
		}
		touchedPlaneCount = 0;
		rectCount = 0;
	}

	private void emitRaw(int head, int side, int planeCoord, RectConsumer consumer) {
		for (int r = head; r != -1; r = rectNext[r]) {
			int g = rectGeom[r];
			consumer.accept(side, planeCoord, g & 0x7F, (g >>> 7) & 0x7F, ((g >>> 14) & 7) + 1, ((g >>> 17) & 7) + 1, rectPayload[r]);
		}
	}

	private void mergeAndEmitPlane(int head, int inputCount, int side, int planeCoord, RectConsumer consumer) {
		int minU = gridSize, maxU = -1, minV = gridSize, maxV = -1;
		boolean anyCrossEligible = false;

		for (int r = head; r != -1; r = rectNext[r]) {
			int g = rectGeom[r];
			int gu = g & 0x7F;
			int gv = (g >>> 7) & 0x7F;
			int w = ((g >>> 14) & 7) + 1;
			int h = ((g >>> 17) & 7) + 1;
			byte locks = (byte) ((g >>> 20) & 3);
			if (locks != 3) {
				anyCrossEligible = true;
			}
			if (gu < minU) minU = gu;
			if (gu + w - 1 > maxU) maxU = gu + w - 1;
			if (gv < minV) minV = gv;
			if (gv + h - 1 > maxV) maxV = gv + h - 1;
		}

		if (!anyCrossEligible) {
			emitRaw(head, side, planeCoord, consumer);
			return;
		}

		// Stamp all input rects into the L1-resident scratch plane
		for (int r = head; r != -1; r = rectNext[r]) {
			int g = rectGeom[r];
			int gu = g & 0x7F;
			int gv = (g >>> 7) & 0x7F;
			int w = ((g >>> 14) & 7) + 1;
			int h = ((g >>> 17) & 7) + 1;
			byte locks = (byte) ((g >>> 20) & 3);
			int payload = rectPayload[r];
			short light = rectLight[r];
			for (int dv = 0; dv < h; dv++) {
				int row = ((gv + dv) << gridShift) + gu;
				for (int du = 0; du < w; du++) {
					int cell = row + du;
					gridPayload[cell] = payload;
					gridLight[cell] = light;
					gridLocks[cell] = locks;
				}
			}
		}

		ensureOutputCapacity(inputCount);
		int sliceOff = minV << gridShift;
		int sliceLen = (maxV - minV + 1) << gridShift;

		// Pass 1: U-first greedy, capped strictly below inputCount
		System.arraycopy(gridPayload, sliceOff, workPayload, sliceOff, sliceLen);
		int countU = greedyHorizontal(minU, maxU, minV, maxV, inputCount - 1);

		// Pass 2: V-first greedy, capped to beat (or tie on axis == 2) Pass 1 and stay strictly below inputCount
		int axis = side >> 1;
		int limitV;
		if (countU >= 0) {
			limitV = countU <= 1 ? 0 : (axis == 2 ? countU : countU - 1);
		} else {
			limitV = inputCount - 1;
		}
		int countV = -1;
		if (limitV > 0) {
			System.arraycopy(gridPayload, sliceOff, workPayload, sliceOff, sliceLen);
			countV = greedyVertical(minU, maxU, minV, maxV, limitV);
		}

		// Clear only stamped cells so gridPayload stays all-zero for the next plane
		for (int r = head; r != -1; r = rectNext[r]) {
			int g = rectGeom[r];
			int gu = g & 0x7F;
			int gv = (g >>> 7) & 0x7F;
			int w = ((g >>> 14) & 7) + 1;
			int h = ((g >>> 17) & 7) + 1;
			for (int dv = 0; dv < h; dv++) {
				int row = ((gv + dv) << gridShift) + gu;
				for (int du = 0; du < w; du++) {
					gridPayload[row + du] = 0;
				}
			}
		}

		if (countV >= 0) {
			for (int i = 0; i < countV; i++) {
				int g = outVGeom[i];
				consumer.accept(side, planeCoord, g & 0x7F, (g >>> 7) & 0x7F, ((g >>> 14) & 7) + 1, ((g >>> 17) & 7) + 1, outVPayload[i]);
			}
		} else if (countU >= 0) {
			for (int i = 0; i < countU; i++) {
				int g = outUGeom[i];
				consumer.accept(side, planeCoord, g & 0x7F, (g >>> 7) & 0x7F, ((g >>> 14) & 7) + 1, ((g >>> 17) & 7) + 1, outUPayload[i]);
			}
		} else {
			emitRaw(head, side, planeCoord, consumer);
		}
	}

	/**
	 * Horizontal-first greedy decomposition bounded by {@code maxCount}.
	 *
	 * @return number of output rectangles, or {@code -1} if exceeding {@code maxCount}
	 */
	private int greedyHorizontal(int minU, int maxU, int minV, int maxV, int maxCount) {
		int count = 0;
		for (int v = minV; v <= maxV; v++) {
			int row = v << gridShift;
			for (int u = minU; u <= maxU; u++) {
				int cell = row + u;
				int payload = workPayload[cell];
				if (payload == 0) {
					continue;
				}
				if (count >= maxCount) {
					return -1;
				}
				int seedLight = gridLight[cell];
				byte locks = gridLocks[cell];
				int maxW = (locks & 1) != 0 ? (cellsPerBlock - (u & cellMask)) : cellsPerBlock;
				int limW = Math.min(maxW, maxU + 1 - u);
				int w = 1;
				while (w < limW) {
					int next = cell + w;
					if (workPayload[next] != payload || !lightCompatible(seedLight, gridLight[next])) {
						break;
					}
					w++;
				}
				int maxH = (locks & 2) != 0 ? (cellsPerBlock - (v & cellMask)) : cellsPerBlock;
				int limH = Math.min(maxH, maxV + 1 - v);
				int h = 1;
				rows:
				while (h < limH) {
					int nextRow = ((v + h) << gridShift) + u;
					for (int du = 0; du < w; du++) {
						int c = nextRow + du;
						if (workPayload[c] != payload || !lightCompatible(seedLight, gridLight[c])) {
							break rows;
						}
					}
					h++;
				}
				for (int dv = 0; dv < h; dv++) {
					int clearRow = ((v + dv) << gridShift) + u;
					for (int du = 0; du < w; du++) {
						workPayload[clearRow + du] = 0;
					}
				}
				outUGeom[count] = packGeom(u, v, w, h, 0, 0);
				outUPayload[count] = payload;
				count++;
			}
		}
		return count;
	}

	/**
	 * Vertical-first greedy decomposition bounded by {@code maxCount}.
	 *
	 * @return number of output rectangles, or {@code -1} if exceeding {@code maxCount}
	 */
	private int greedyVertical(int minU, int maxU, int minV, int maxV, int maxCount) {
		int count = 0;
		for (int u = minU; u <= maxU; u++) {
			for (int v = minV; v <= maxV; v++) {
				int cell = (v << gridShift) + u;
				int payload = workPayload[cell];
				if (payload == 0) {
					continue;
				}
				if (count >= maxCount) {
					return -1;
				}
				int seedLight = gridLight[cell];
				byte locks = gridLocks[cell];
				int maxH = (locks & 2) != 0 ? (cellsPerBlock - (v & cellMask)) : cellsPerBlock;
				int limH = Math.min(maxH, maxV + 1 - v);
				int h = 1;
				while (h < limH) {
					int next = ((v + h) << gridShift) + u;
					if (workPayload[next] != payload || !lightCompatible(seedLight, gridLight[next])) {
						break;
					}
					h++;
				}
				int maxW = (locks & 1) != 0 ? (cellsPerBlock - (u & cellMask)) : cellsPerBlock;
				int limW = Math.min(maxW, maxU + 1 - u);
				int w = 1;
				cols:
				while (w < limW) {
					int colU = u + w;
					for (int dv = 0; dv < h; dv++) {
						int c = ((v + dv) << gridShift) + colU;
						if (workPayload[c] != payload || !lightCompatible(seedLight, gridLight[c])) {
							break cols;
						}
					}
					w++;
				}
				for (int dv = 0; dv < h; dv++) {
					int clearRow = ((v + dv) << gridShift) + u;
					for (int du = 0; du < w; du++) {
						workPayload[clearRow + du] = 0;
					}
				}
				outVGeom[count] = packGeom(u, v, w, h, 0, 0);
				outVPayload[count] = payload;
				count++;
			}
		}
		return count;
	}

	static boolean lightCompatible(int a, int b) {
		if (a == b) {
			return true;
		}
		if (((a | b) & LIGHT_EXACT_ONLY) != 0) {
			return false;
		}
		if ((a & LIGHT_AO_BAND) != (b & LIGHT_AO_BAND)) {
			return false;
		}
		int dSl = (a & 0xF) - (b & 0xF);
		if (dSl < -1 || dSl > 1) {
			return false;
		}
		int dBl = ((a >>> 4) & 0xF) - ((b >>> 4) & 0xF);
		return dBl >= -1 && dBl <= 1;
	}

	private static int packGeom(int gu, int gv, int w, int h, int lockU, int lockV) {
		return gu | (gv << 7) | ((w - 1) << 14) | ((h - 1) << 17) | (lockU << 20) | (lockV << 21);
	}

	private void growRects() {
		int nextCap = rectNext.length << 1;
		rectNext = Arrays.copyOf(rectNext, nextCap);
		rectGeom = Arrays.copyOf(rectGeom, nextCap);
		rectPayload = Arrays.copyOf(rectPayload, nextCap);
		rectLight = Arrays.copyOf(rectLight, nextCap);
	}

	private void ensureOutputCapacity(int minCap) {
		if (outUGeom.length >= minCap) {
			return;
		}
		int cap = outUGeom.length;
		while (cap < minCap) {
			cap <<= 1;
		}
		outUGeom = new int[cap];
		outUPayload = new int[cap];
		outVGeom = new int[cap];
		outVPayload = new int[cap];
	}

	/** Package-private test helper verifying sparse scratch cleanup left the grid completely zeroed. */
	boolean isGridClean() {
		for (int v : gridPayload) {
			if (v != 0) {
				return false;
			}
		}
		return true;
	}
}
