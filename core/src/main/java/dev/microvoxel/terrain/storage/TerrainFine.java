package dev.microvoxel.terrain.storage;

import java.util.Arrays;

import dev.microvoxel.terrain.geometry.QuarterMask;

/**
 * The eighth cells of a block of terrain that is drawn finer than its quarter cells, as coral is. It is only how
 * the block looks: what it is in the world, to stand on and to see through, is still its mask, which has a
 * quarter cell wherever this has any of the eight eighth cells in it.
 *
 * <p>A layer is a row of eight by eight of them, one over the other from the bottom, bit {@code x + 8 * z}.
 */
public final class TerrainFine {
	public static final int SIZE = 8;
	/** Every even x in every even z row of an 8 x 8 layer: bits {@code 2*qx + 16*qz} in ascending {@code qx + 4*qz} order. */
	private static final long QUARTER_PACK = 0x0055_0055_0055_0055L;
	private static final long EVEN_X = 0x5555_5555_5555_5555L;
	private static final long EVEN_Z = 0x00FF_00FF_00FF_00FFL;
	private static final long NIBBLE_LOW = 0x1111_1111_1111_1111L;
	private static final long NIBBLE_HIGH = 0x8888_8888_8888_8888L;
	private final long[] layers;

	private TerrainFine(long[] layers) {
		this.layers = layers;
	}

	/**
	 * @param layers the eight layers, from the bottom; not kept
	 * @return them, or null where they are no finer than the quarter cells they are in
	 */
	public static TerrainFine of(long[] layers) {
		if (layers.length != SIZE) {
			throw new IllegalArgumentException("A block has eight layers of eighth cells, not " + layers.length);
		}
		return isCoarse(layers, 0) ? null : new TerrainFine(layers.clone());
	}

	/** Creates a fine block from eight consecutive layers in {@code data} starting at {@code offset}, or null if coarse. */
	public static TerrainFine of(long[] data, int offset) {
		if (isCoarse(data, offset)) {
			return null;
		}
		long[] copy = new long[SIZE];
		System.arraycopy(data, offset, copy, 0, SIZE);
		return new TerrainFine(copy);
	}

	/** Internal constructor taking ownership of an already-fresh, non-coarse eight-long array. */
	public static TerrainFine wrapVerified(long[] ownedLayers) {
		return new TerrainFine(ownedLayers);
	}

	/** Whether eight layers at {@code offset} form a monotonic 8 x 8 heightfield (no overhangs or vertical gaps). */
	public static boolean isHeightField(long[] layers, int offset) {
		long l0 = layers[offset], l1 = layers[offset + 1], l2 = layers[offset + 2], l3 = layers[offset + 3];
		long l4 = layers[offset + 4], l5 = layers[offset + 5], l6 = layers[offset + 6], l7 = layers[offset + 7];
		return ((l1 & ~l0) | (l2 & ~l1) | (l3 & ~l2) | (l4 & ~l3)
				| (l5 & ~l4) | (l6 & ~l5) | (l7 & ~l6)) == 0L;
	}

	/**
	 * Packs a monotonic 8 x 8 heightfield (8 longs) into 4 longs (64 columns x 4-bit heights 0..8, 32 bytes)
	 * using BMI2 {@code PDEP} ({@link Long#expand}).
	 */
	public static void packHeightField(long[] layers, int offset, long[] hfOut, int hfOffset) {
		for (int w = 0; w < 4; w++) {
			int shift = w << 4;
			long acc = 0L;
			for (int y = 0; y < SIZE; y++) {
				acc += dev.microvoxel.MathCompat.expand((layers[offset + y] >>> shift) & 0xFFFFL, NIBBLE_LOW);
			}
			hfOut[hfOffset + w] = acc;
		}
	}

	/**
	 * Unpacks 4 heightfield longs (64 columns x 4-bit heights 0..8) into 8 occupancy layers at {@code outOffset}
	 * using BMI2 {@code PEXT} ({@link Long#compress}).
	 */
	public static void unpackHeightField(long[] hfData, int hfOffset, long[] out, int outOffset) {
		long w0 = hfData[hfOffset], w1 = hfData[hfOffset + 1], w2 = hfData[hfOffset + 2], w3 = hfData[hfOffset + 3];
		for (int y = 0; y < SIZE; y++) {
			long bias = (7 - y) * NIBBLE_LOW;
			long p0 = dev.microvoxel.MathCompat.compress((w0 + bias) & NIBBLE_HIGH, NIBBLE_HIGH);
			long p1 = dev.microvoxel.MathCompat.compress((w1 + bias) & NIBBLE_HIGH, NIBBLE_HIGH);
			long p2 = dev.microvoxel.MathCompat.compress((w2 + bias) & NIBBLE_HIGH, NIBBLE_HIGH);
			long p3 = dev.microvoxel.MathCompat.compress((w3 + bias) & NIBBLE_HIGH, NIBBLE_HIGH);
			out[outOffset + y] = p0 | (p1 << 16) | (p2 << 32) | (p3 << 48);
		}
	}

	/** Whether eight layers at {@code offset} are uniform within every 2 x 2 x 2 eighth cell (no finer than 1/4). */
	public static boolean isCoarse(long[] layers, int offset) {
		for (int y = 0; y < SIZE; y += 2) {
			long l0 = layers[offset + y], l1 = layers[offset + y + 1];
			if (l0 != l1) {
				return false;
			}
			if (((l0 ^ (l0 >>> 1)) & EVEN_X) != 0L) {
				return false;
			}
			if (((l0 ^ (l0 >>> 8)) & EVEN_Z) != 0L) {
				return false;
			}
		}
		return true;
	}

	public static int index(int x, int z) {
		return x + SIZE * z;
	}

	public long layer(int y) {
		return layers[y];
	}

	/** Copies the eight layers into {@code out} starting at {@code offset} without allocating. */
	public void copyTo(long[] out, int offset) {
		System.arraycopy(layers, 0, out, offset, SIZE);
	}

	/** Whether an eighth cell is there. */
	public boolean has(int x, int y, int z) {
		return (layers[y] >>> index(x, z) & 1) != 0;
	}

	/** The quarter cells that these are in, which are what the block's mask is to be. */
	public long coarse() {
		return coarse(layers, 0);
	}

	/** The quarter cells wholly filled by all eight of their eighth cells, strictly inscribed inside this fine shape. */
	public long inscribedCoarse() {
		return inscribedCoarse(layers, 0);
	}

	/** The quarter cells that eight layers of eighth cells are in (outer union). */
	public static long coarse(long[] layers) {
		return coarse(layers, 0);
	}

	/** Outer-union 1/4 mask of eight layers in {@code layers} starting at {@code offset}, using BMI2 PEXT. */
	public static long coarse(long[] layers, int offset) {
		long mask = 0L;
		for (int qy = 0; qy < 4; qy++) {
			long b = layers[offset + (qy << 1)] | layers[offset + (qy << 1) + 1];
			b = (b | (b >>> 1)) & EVEN_X;
			b = (b | (b >>> 8)) & QUARTER_PACK;
			mask |= dev.microvoxel.MathCompat.compress(b, QUARTER_PACK) << (qy << 4);
		}
		return mask;
	}

	/** Strictly-inscribed 1/4 mask (all 8 eighths solid) of eight layers starting at {@code offset}, using BMI2 PEXT. */
	public static long inscribedCoarse(long[] layers, int offset) {
		long mask = 0L;
		for (int qy = 0; qy < 4; qy++) {
			long b = layers[offset + (qy << 1)] & layers[offset + (qy << 1) + 1];
			b = (b & (b >>> 1)) & EVEN_X;
			b = (b & (b >>> 8)) & QUARTER_PACK;
			mask |= dev.microvoxel.MathCompat.compress(b, QUARTER_PACK) << (qy << 4);
		}
		return mask;
	}

	/** Majority-vote 1/4 mask (>= 4 of 8 eighths solid) for visually faithful L0 -> L1 downsampling. */
	public static long majorityCoarse(long[] layers, int offset) {
		long mask = 0L;
		for (int qy = 0; qy < 4; qy++) {
			long a = layers[offset + (qy << 1)];
			long b = layers[offset + (qy << 1) + 1];
			// Sum 2x2x2 sub-blocks in 4-bit lanes placed at QUARTER_PACK positions (max sum = 8 fits in 4 bits).
			// First sum vertical pair (0..2) in 2-bit pairs? Better: sum x-pairs (0..2) in 2-bit lanes at EVEN_X.
			long ax = (a & EVEN_X) + ((a >>> 1) & EVEN_X);
			long bx = (b & EVEN_X) + ((b >>> 1) & EVEN_X);
			// Add z-pairs (0..4) in 3-bit safe lanes at QUARTER_PACK? Wait: adjacent even_x bits are only 2 bits apart!
			// Split into low-nibble (qx=0,2 -> bits 0,4,16,20,32,36,48,52) and high-nibble (qx=1,3 -> bits 2,6,...).
			long mLo = 0x0011_0011_0011_0011L; // wait: 2-bit lanes at 0,4,16,20,... are 0x0033_0033_0033_0033L!
			long cLo = ((ax & 0x0033_0033_0033_0033L) + ((ax >>> 8) & 0x0033_0033_0033_0033L))
					+ ((bx & 0x0033_0033_0033_0033L) + ((bx >>> 8) & 0x0033_0033_0033_0033L));
			// Each 4-bit lane at bit 0, 4, 16, 20, ... now holds exact count 0..8; >= 4 iff (count & 0xC) != 0 -> bit 2 or bit 3 set!
			long geLo = ((cLo >>> 2) | (cLo >>> 3)) & mLo;
			long cHi = (((ax >>> 2) & 0x0033_0033_0033_0033L) + ((ax >>> 10) & 0x0033_0033_0033_0033L))
					+ (((bx >>> 2) & 0x0033_0033_0033_0033L) + ((bx >>> 10) & 0x0033_0033_0033_0033L));
			long geHi = (((cHi >>> 2) | (cHi >>> 3)) & mLo) << 2;
			mask |= dev.microvoxel.MathCompat.compress(geLo | geHi, QUARTER_PACK) << (qy << 4);
		}
		return mask;
	}

	/** All eight eighth cells of each quarter cell of a mask. */
	public static long[] whole(long mask) {
		long[] layers = new long[SIZE];
		whole(mask, layers, 0);
		return layers;
	}

	/** Writes all eight eighth cells of each quarter cell of {@code mask} into {@code out} at {@code offset}. */
	public static void whole(long mask, long[] out, int offset) {
		for (int qy = 0; qy < 4; qy++) {
			long q16 = (mask >>> (qy << 4)) & 0xFFFFL;
			long e = dev.microvoxel.MathCompat.expand(q16, QUARTER_PACK);
			e |= e << 1;
			e |= e << 8;
			out[offset + (qy << 1)] = e;
			out[offset + (qy << 1) + 1] = e;
		}
	}

	/** Whether these can be how a block of that mask looks. */
	public boolean fits(long mask) {
		return coarse() == mask;
	}

	/**
	 * What is left of these in a block that now has that mask: none of a quarter cell that it has lost, and all of
	 * one that it has got. Null if that is no finer than the mask.
	 */
	public TerrainFine within(long mask) {
		long current = coarse();
		if (mask == current) {
			return this;
		}
		long[] kept = new long[SIZE];
		for (int qy = 0; qy < 4; qy++) {
			long keptE = dev.microvoxel.MathCompat.expand((mask >>> (qy << 4)) & 0xFFFFL, QUARTER_PACK);
			keptE |= keptE << 1;
			keptE |= keptE << 8;
			long hadE = dev.microvoxel.MathCompat.expand((current >>> (qy << 4)) & 0xFFFFL, QUARTER_PACK);
			hadE |= hadE << 1;
			hadE |= hadE << 8;
			int y0 = qy << 1;
			kept[y0] = keptE & (layers[y0] | ~hadE);
			kept[y0 + 1] = keptE & (layers[y0 + 1] | ~hadE);
		}
		return isCoarse(kept, 0) ? null : new TerrainFine(kept);
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof TerrainFine fine && Arrays.equals(layers, fine.layers);
	}

	@Override
	public int hashCode() {
		return Arrays.hashCode(layers);
	}

	@Override
	public String toString() {
		return "TerrainFine" + Arrays.toString(layers);
	}
}
