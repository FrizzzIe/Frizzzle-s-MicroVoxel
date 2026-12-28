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
	// Axis lock bits in the packed rectangle geometry.
	private static final int LOCK_U = 1 << 20, LOCK_V = 1 << 21;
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

	/** Only occupied bits make an entry in gridRect valid. Both passes share the read-only rectangle IDs. */
	private final int[] gridRect;
	private final long[] rows;
	private final long[] columns;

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
		this.gridRect = new int[area];
		this.rows = new long[area >>> 6];
		this.columns = new long[area >>> 6];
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
	 * Queues one non-overlapping, block-local rectangle from block {@code (blkAxis, blkU, blkV)} into its section plane bucket.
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
		// Non-overlapping input rectangles with identical local origins cannot shrink: their
		// origins are at least a full block apart on one axis, so no output can cover two.
		int originMask = cellMask | (cellMask << 7);
		int differing = 0;
		int unlocked = 0;
		for (int r = head; r != -1; r = rectNext[r]) {
			int g = rectGeom[r];
			differing |= g ^ rectGeom[head];
			unlocked |= ~g;
			if ((differing & originMask) != 0 && (unlocked & (LOCK_U | LOCK_V)) != 0) break;
		}
		if ((differing & originMask) == 0 || (unlocked & (LOCK_U | LOCK_V)) == 0) {
			emitRaw(head, side, planeCoord, consumer);
			return;
		}

		// Each input is block-local, so a row or column never straddles a 64-bit word.
		for (int r = head; r != -1; r = rectNext[r]) {
			int g = rectGeom[r];
			int gu = g & 0x7F;
			int gv = (g >>> 7) & 0x7F;
			int w = ((g >>> 14) & 7) + 1;
			int h = ((g >>> 17) & 7) + 1;
			int row = (gv << gridShift) + gu;
			for (int dv = 0; dv < h; dv++, row += gridSize) {
				rows[row >>> 6] |= ((1L << w) - 1) << row;
				for (int du = 0; du < w; du++) {
					gridRect[row + du] = r;
				}
			}
			int col = (gu << gridShift) + gv;
			for (int du = 0; du < w; du++, col += gridSize) {
				columns[col >>> 6] |= ((1L << h) - 1) << col;
			}
		}

		ensureOutputCapacity(inputCount);
		int countU = greedy(rows, false, inputCount - 1, outUGeom, outUPayload);

		// Pass 2: V-first greedy, capped to beat (or tie on axis == 2) Pass 1 and stay strictly below inputCount
		int axis = side >> 1;
		int limitV;
		if (countU >= 0) {
			limitV = countU <= 1 ? 0 : (axis == 2 ? countU : countU - 1);
		} else {
			limitV = inputCount - 1;
		}
		int countV = limitV > 0 ? greedy(columns, true, limitV, outVGeom, outVPayload) : -1;
		// A completed pass consumes every bit, a capped or skipped one may leave cells behind.
		if (countU < 0) Arrays.fill(rows, 0L);
		if (countV < 0) Arrays.fill(columns, 0L);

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

	/** Scan only occupied seeds, in the original row-major or column-major order. */
	private int greedy(long[] bits, boolean vertical, int maxCount, int[] geom, int[] payloads) {
		int count = 0;
		int dx = vertical ? gridSize : 1;
		int dy = vertical ? 1 : gridSize;
		int lockX = vertical ? LOCK_V : LOCK_U;
		int lockY = vertical ? LOCK_U : LOCK_V;
		for (int word = 0; word < bits.length; word++) {
			while (bits[word] != 0) {
				if (count == maxCount) return -1;
				int start = (word << 6) + Long.numberOfTrailingZeros(bits[word]);
				int x = start & (gridSize - 1);
				int y = start >>> gridShift;
				int cell = vertical ? (x << gridShift) + y : start;
				int seed = gridRect[cell];
				int payload = rectPayload[seed];
				int light = rectLight[seed];
				int g = rectGeom[seed];
				int maxW = (g & lockX) != 0 ? cellsPerBlock - (x & cellMask) : Math.min(cellsPerBlock, gridSize - x);
				int maxH = (g & lockY) != 0 ? cellsPerBlock - (y & cellMask) : Math.min(cellsPerBlock, gridSize - y);
				int w = 1;
				while (w < maxW && matches(bits, start + w, cell + w * dx, payload, light)) w++;
				int h = 1;
				rowsLoop:
				while (h < maxH) {
					int next = start + (h << gridShift);
					int base = cell + h * dy;
					for (int i = 0; i < w; i++) {
						if (!matches(bits, next + i, base + i * dx, payload, light)) break rowsLoop;
					}
					h++;
				}
				for (int j = 0; j < h; j++) {
					int row = start + (j << gridShift);
					long mask = (1L << w) - 1;
					bits[row >>> 6] &= ~(mask << row);
					// Merged fine rectangles may cross the 63/64 seam.
					int offset = row & 63;
					if (offset + w > 64) bits[(row >>> 6) + 1] &= ~(mask >>> (64 - offset));
				}
				geom[count] = vertical ? packGeom(y, x, h, w, 0, 0) : packGeom(x, y, w, h, 0, 0);
				payloads[count++] = payload;
			}
		}
		return count;
	}

	private boolean matches(long[] bits, int bit, int cell, int payload, int light) {
		if ((bits[bit >>> 6] & (1L << bit)) == 0) return false;
		int r = gridRect[cell];
		return rectPayload[r] == payload && lightCompatible(light, rectLight[r]);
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

	/** Unset occupancy makes stale grid IDs unreachable, even after an early exit. */
	boolean isGridClean() {
		for (int i = 0; i < rows.length; i++) {
			if ((rows[i] | columns[i]) != 0L) return false;
		}
		return true;
	}
}
