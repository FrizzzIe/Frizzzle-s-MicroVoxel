package dev.microvoxel.client.compat;

/**
 * Pure Sodium-independent tier layout and MultiDrawIndirect (MDI) command planner for contiguous multi-tier
 * microvoxel VBOs:
 * <pre>
 *   [ REST (7 slices) | DETAIL (7 slices) | LEAVES (7 slices) | HALF_LOD (7 slices) | HALF_PROXY | LEAF_PROXY | FAR_PROXY ]
 * </pre>
 *
 * <p>Guarantees at most {@code 6 <= 7} commands per section across every draw mode and face-culling bitmask so
 * Sodium's off-heap {@code MultiDrawBatch(256 * 7 + 1)} buffer can never overflow.
 */
public final class TieredLodLayout {
	public static final int TIER_SLICES = 7;
	public static final int OFF_REST = 0;
	public static final int OFF_DETAIL = TIER_SLICES;
	public static final int OFF_LEAVES = TIER_SLICES * 2;
	public static final int OFF_HALF_LOD = TIER_SLICES * 3;
	public static final int OFF_HALF_PROXY = TIER_SLICES * 4;
	public static final int OFF_LEAF_PROXY = OFF_HALF_PROXY + 1;
	public static final int OFF_FAR_PROXY = OFF_HALF_PROXY + 2;
	public static final int LENGTH = TIER_SLICES * 4 + 3;

	public static final int SEEN = 0;
	public static final int NEAR_SHADOW = 1;
	public static final int MID_SHADOW = 2;
	public static final int FAR_SHADOW = 3;
	public static final int SEEN_HALF = 4;

	private TieredLodLayout() {}

	/**
	 * Plans coalesced vertex-range commands for one split section into {@code outStarts}/{@code outLens}.
	 *
	 * @return number of emitted commands (always {@code <= 6 <= 7})
	 */
	public static int planCommands(int[] split, int at, long baseVertex, long facingList, int mask,
			boolean faceCulling, int drawn, long[] outStarts, long[] outLens) {
		long restTotal = 0, detailTotal = 0, leavesTotal = 0, halfLodTotal = 0;
		for (int s = 0; s < TIER_SLICES; s++) {
			restTotal += split[at + OFF_REST + s];
			detailTotal += split[at + OFF_DETAIL + s];
			leavesTotal += split[at + OFF_LEAVES + s];
			halfLodTotal += split[at + OFF_HALF_LOD + s];
		}

		long restBase = baseVertex;
		long detailBase = restBase + restTotal;
		long leavesBase = detailBase + detailTotal;
		long halfLodBase = leavesBase + leavesTotal;
		long halfProxyBase = halfLodBase + halfLodTotal;
		long halfProxyCount = split[at + OFF_HALF_PROXY];
		long leafProxyBase = halfProxyBase + halfProxyCount;
		long leafProxyCount = split[at + OFF_LEAF_PROXY];
		long farProxyBase = leafProxyBase + leafProxyCount;
		long farProxyCount = split[at + OFF_FAR_PROXY];

		boolean useHalfLod = drawn == SEEN_HALF && halfLodTotal > 0;
		boolean drawDetail = !useHalfLod && (drawn == SEEN || drawn == SEEN_HALF || drawn == NEAR_SHADOW);
		boolean drawLeaves = !useHalfLod && (drawn == SEEN || drawn == SEEN_HALF);

		long start = 0, length = 0;
		int count = 0;
		if (!faceCulling) {
			if (useHalfLod) {
				if (restTotal > 0) {
					start = restBase;
					length = restTotal;
				}
				if (halfLodTotal > 0) {
					if (length > 0 && start + length == halfLodBase) {
						length += halfLodTotal;
					} else {
						if (length > 0) { outStarts[count] = start; outLens[count++] = length; }
						start = halfLodBase;
						length = halfLodTotal;
					}
				}
			} else {
				long mainCount = restTotal + (drawDetail ? detailTotal : 0L) + (drawLeaves ? leavesTotal : 0L);
				if (mainCount > 0) {
					start = restBase;
					length = mainCount;
				}
			}
		} else {
			int tierCount = useHalfLod ? 2 : 3;
			for (int tier = 0; tier < tierCount; tier++) {
				int tierOff;
				long tierBase;
				if (tier == 0) {
					if (restTotal == 0) continue;
					tierOff = at + OFF_REST;
					tierBase = restBase;
				} else if (useHalfLod) {
					if (halfLodTotal == 0) continue;
					tierOff = at + OFF_HALF_LOD;
					tierBase = halfLodBase;
				} else if (tier == 1) {
					if (!drawDetail || detailTotal == 0) continue;
					tierOff = at + OFF_DETAIL;
					tierBase = detailBase;
				} else {
					if (!drawLeaves || leavesTotal == 0) continue;
					tierOff = at + OFF_LEAVES;
					tierBase = leavesBase;
				}
				int runs = 0;
				long r0Start = 0, r0Len = 0, r1Start = 0, r1Len = 0;
				long spanStart = 0, spanEnd = 0;
				long v = tierBase;
				for (int s = 0; s < TIER_SLICES; s++) {
					long c = split[tierOff + s];
					if (c > 0 && ((mask >>> (int) (facingList >>> s * 8 & 0xFF)) & 1) != 0) {
						if (runs == 0) {
							r0Start = v; r0Len = c; spanStart = v; spanEnd = v + c; runs = 1;
						} else if (runs == 1) {
							if (r0Start + r0Len == v) { r0Len += c; }
							else { r1Start = v; r1Len = c; runs = 2; }
							spanEnd = v + c;
						} else if (runs == 2) {
							if (r1Start + r1Len == v) { r1Len += c; }
							else { runs = 3; }
							spanEnd = v + c;
						} else {
							spanEnd = v + c;
						}
					}
					v += c;
				}
				if (runs == 1) {
					if (length > 0 && start + length == r0Start) { length += r0Len; }
					else { if (length > 0) { outStarts[count] = start; outLens[count++] = length; } start = r0Start; length = r0Len; }
				} else if (runs == 2) {
					if (length > 0 && start + length == r0Start) { length += r0Len; }
					else { if (length > 0) { outStarts[count] = start; outLens[count++] = length; } start = r0Start; length = r0Len; }
					if (length > 0) { outStarts[count] = start; outLens[count++] = length; }
					start = r1Start; length = r1Len;
				} else if (runs >= 3) {
					long spanLen = spanEnd - spanStart;
					if (length > 0 && start + length == spanStart) { length += spanLen; }
					else { if (length > 0) { outStarts[count] = start; outLens[count++] = length; } start = spanStart; length = spanLen; }
				}
			}
		}

		if (drawn == NEAR_SHADOW) {
			if (leafProxyCount > 0) {
				if (length > 0 && start + length == leafProxyBase) { length += leafProxyCount; }
				else { if (length > 0) { outStarts[count] = start; outLens[count++] = length; } start = leafProxyBase; length = leafProxyCount; }
			}
		} else if (drawn == MID_SHADOW || (drawn == FAR_SHADOW && farProxyCount == 0)) {
			long proxyLen = halfProxyCount + leafProxyCount;
			if (proxyLen > 0) {
				if (length > 0 && start + length == halfProxyBase) { length += proxyLen; }
				else { if (length > 0) { outStarts[count] = start; outLens[count++] = length; } start = halfProxyBase; length = proxyLen; }
			}
		} else if (drawn == FAR_SHADOW) {
			long proxyLen = leafProxyCount + farProxyCount;
			if (proxyLen > 0) {
				if (length > 0 && start + length == leafProxyBase) { length += proxyLen; }
				else { if (length > 0) { outStarts[count] = start; outLens[count++] = length; } start = leafProxyBase; length = proxyLen; }
			}
		}
		if (length > 0) {
			outStarts[count] = start;
			outLens[count++] = length;
		}
		return count;
	}
}
