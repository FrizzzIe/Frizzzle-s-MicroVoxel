package dev.microvoxel.terrain.geometry;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import dev.microvoxel.terrain.storage.TerrainFine;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.shapes.ArrayVoxelShape;
import net.minecraft.world.phys.shapes.BitSetDiscreteVoxelShape;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Material-independent shapes with a hard cache budget, shared by collision, selection and occlusion. */
public final class QuarterVoxelShapes {
	private static final BoundedLongCache<VoxelShape> SHAPES = new BoundedLongCache<>(4096);
	// Snowy surfaces are what a skier's survey, meshing and worldgen all ask for; a mountainside has thousands.
	private static final BoundedLongCache<VoxelShape> SNOWY = new BoundedLongCache<>(4096);
	private static final BoundedLongCache<VoxelShape> FLOORED = new BoundedLongCache<>(4096);
	private static final BoundedLongCache<VoxelShape> FACES = new BoundedLongCache<>(1024);
	private static final BoundedLongCache<VoxelShape> SNOWY_FACES = new BoundedLongCache<>(1024);
	private static final BoundedLongCache<VoxelShape> FINE_FACES = new BoundedLongCache<>(4096);
	private static final LoadingCache<TerrainFine, VoxelShape> FINE = CacheBuilder.newBuilder().maximumSize(4096).concurrencyLevel(8)
			.build(CacheLoader.from(QuarterVoxelShapes::build));

	private QuarterVoxelShapes() {
	}

	public static VoxelShape of(long mask) {
		if (mask == 0) {
			return Shapes.empty();
		}
		if (mask == QuarterMask.FULL) {
			return Shapes.block();
		}
		return SHAPES.get(mask, QuarterVoxelShapes::build);
	}

	private static VoxelShape build(long mask) {
		BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(4, 4, 4);
		for (long remaining = mask; remaining != 0; remaining &= remaining - 1) {
			int bit = Long.numberOfTrailingZeros(remaining);
			cells.fill(bit & 3, bit >> 4, bit >> 2 & 3);
		}
		VoxelShape shape = new QuarterShape(cells);
		return shape.optimize();
	}

	/** Of a block that looks finer than its cells, its eighth cells, which it is as solid as. */
	public static VoxelShape of(TerrainFine fine) {
		return FINE.getUnchecked(fine);
	}

	private static VoxelShape build(TerrainFine fine) {
		return new BitboardVoxelShape(fine);
	}

	/** Build the occupied grid once; unioning boxes repeatedly also repeatedly optimizes their prefix. */
	private static final class QuarterShape extends ArrayVoxelShape {
		private static final double[] POINTS = {0, 0.25, 0.5, 0.75, 1};

		private QuarterShape(BitSetDiscreteVoxelShape cells) {
			// The protected Minecraft constructor copies the coordinates for each axis.
			super(cells, POINTS, POINTS, POINTS);
		}
	}

	private static final class FineShape extends ArrayVoxelShape {
		private static final double[] POINTS = {0, 0.125, 0.25, 0.375, 0.5, 0.625, 0.75, 0.875, 1};

		private FineShape(BitSetDiscreteVoxelShape cells) {
			super(cells, POINTS, POINTS, POINTS);
		}
	}

	/** Quarter columns in eighths of height, up to the snow on a column that reaches the top of the block. */
	private static final class SnowShape extends ArrayVoxelShape {
		private static final double[] QUARTERS = {0, 0.25, 0.5, 0.75, 1};
		private static final double[] EIGHTHS = {0, 0.125, 0.25, 0.375, 0.5, 0.625, 0.75, 0.875, 1, 1.125};

		private SnowShape(BitSetDiscreteVoxelShape cells) {
			super(cells, QUARTERS, EIGHTHS, QUARTERS);
		}
	}

	/** Snow also covers supported floor gaps and columns reaching the top of the block. */
	public static VoxelShape withSnow(long mask) {
		return SNOWY.get(mask, key -> snowy(key, 0));
	}

	public static VoxelShape withSnow(long mask, int belowTop) {
		int cells = QuarterSnow.floor(mask, belowTop);
		if (cells == 0) return withSnow(mask);
		return FLOORED.get(mask, cells, QuarterVoxelShapes::snowy);
	}

	/**
	 * An eighth of snow on each column's top and on the floor cells, filled into one grid: unioning a box per column
	 * optimized every prefix again, and a mountainside misses the caches often enough for that to dominate.
	 */
	private static VoxelShape snowy(long mask, int floor) {
		BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(4, 9, 4);
		for (long remaining = mask; remaining != 0; remaining &= remaining - 1) {
			int bit = Long.numberOfTrailingZeros(remaining), y = bit >> 4;
			cells.fill(bit & 3, 2 * y, bit >> 2 & 3);
			cells.fill(bit & 3, 2 * y + 1, bit >> 2 & 3);
		}
		for (int cell = 0; cell < 16; cell++) {
			int x = cell & 3, z = cell >> 2, height = QuarterMask.height(mask, x, z);
			if (height > 0) cells.fill(x, 2 * height, z);
			if ((floor & 1 << cell) != 0) cells.fill(x, 0, z);
		}
		return new SnowShape(cells).optimize();
	}

	/**
	 * Public 2D face occlusion shape carrying its axis and canonical 64-bit 8 x 8 coverage mask ({@code u + 8 * v} in
	 * ascending world-axis order, matching {@link FineMask}) for O(1) occlusion checks across quarter, snowy and fine shapes.
	 */
	public static final class FaceShape extends ArrayVoxelShape {
		private static final double[] UNIT = {0, 1};
		private static final double[] QUARTERS = {0, 0.25, 0.5, 0.75, 1};
		private static final double[] EIGHTHS = {0, 0.125, 0.25, 0.375, 0.5, 0.625, 0.75, 0.875, 1};

		public final int axis;
		public final long mask64;

		private FaceShape(BitSetDiscreteVoxelShape cells, double[] xs, double[] ys, double[] zs, int axis, long mask64) {
			super(cells, xs, ys, zs);
			this.axis = axis;
			this.mask64 = mask64;
		}
	}

	/** 2D face occlusion shape keyed by axis and 16-bit {@link QuarterMask#boundary} mask. */
	public static VoxelShape face(Direction direction, int face16) {
		if (face16 == 0) {
			return Shapes.empty();
		}
		if (face16 == 0xFFFF) {
			return Shapes.block();
		}
		int axis = direction.getAxis().ordinal();
		return FACES.get(((long) axis << 16) | (face16 & 0xFFFFL), QuarterVoxelShapes::buildFace);
	}

	/** 2D face occlusion shape keyed by axis and 64-bit {@link FineMask#boundary} mask (O(1) for SkyLightEngine). */
	public static VoxelShape fineFace(Direction direction, long mask64) {
		if (mask64 == 0L) {
			return Shapes.empty();
		}
		if (mask64 == -1L) {
			return Shapes.block();
		}
		int axis = direction.getAxis().ordinal();
		return FINE_FACES.get(mask64, axis, QuarterVoxelShapes::buildFineFace);
	}

	/** Expands a snowy horizontal face (4 horizontal quarter columns x 8 vertical eighths) into canonical 8 x 8 {@code u + 8 * v}. */
	static long snowyHorizontalToMask64(int axis, int packed) {
		if (axis == 0) {
			// u = y (0..7), v = z (0..7): each quarter column h = qz occupies z = 2*h and 2*h + 1.
			long b0 = packed & 0xFFL;
			long b1 = (packed >>> 8) & 0xFFL;
			long b2 = (packed >>> 16) & 0xFFL;
			long b3 = (packed >>> 24) & 0xFFL;
			return (b0 | (b0 << 8))
					| ((b1 | (b1 << 8)) << 16)
					| ((b2 | (b2 << 8)) << 32)
					| ((b3 | (b3 << 8)) << 48);
		}
		// axis == 2: u = x (0..7), v = y (0..7): each quarter column h = qx occupies x = 2*h and 2*h + 1 across y = 0..7.
		long mask64 = 0L;
		for (int qx = 0; qx < 4; qx++) {
			long col = Long.expand((packed >>> (qx << 3)) & 0xFFL, 0x0101_0101_0101_0101L);
			mask64 |= (col | (col << 1)) << (qx << 1);
		}
		return mask64;
	}

	private static VoxelShape buildFace(long key) {
		int axis = (int) (key >>> 16);
		int face16 = (int) (key & 0xFFFFL);
		long mask64 = FineMask.up(face16);
		if (axis == 0) {
			BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(1, 4, 4);
			for (int rem = face16; rem != 0; rem &= rem - 1) {
				int bit = Integer.numberOfTrailingZeros(rem);
				cells.fill(0, bit & 3, bit >> 2);
			}
			return new FaceShape(cells, FaceShape.UNIT, FaceShape.QUARTERS, FaceShape.QUARTERS, axis, mask64);
		}
		if (axis == 1) {
			BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(4, 1, 4);
			for (int rem = face16; rem != 0; rem &= rem - 1) {
				int bit = Integer.numberOfTrailingZeros(rem);
				cells.fill(bit & 3, 0, bit >> 2);
			}
			return new FaceShape(cells, FaceShape.QUARTERS, FaceShape.UNIT, FaceShape.QUARTERS, axis, mask64);
		}
		BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(4, 4, 1);
		for (int rem = face16; rem != 0; rem &= rem - 1) {
			int bit = Integer.numberOfTrailingZeros(rem);
			cells.fill(bit & 3, bit >> 2, 0);
		}
		return new FaceShape(cells, FaceShape.QUARTERS, FaceShape.QUARTERS, FaceShape.UNIT, axis, mask64);
	}

	private static VoxelShape buildFineFace(long mask64, int axis) {
		if (axis == 0) {
			BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(1, 8, 8);
			for (long rem = mask64; rem != 0L; rem &= rem - 1L) {
				int bit = Long.numberOfTrailingZeros(rem);
				cells.fill(0, bit & 7, bit >>> 3);
			}
			return new FaceShape(cells, FaceShape.UNIT, FaceShape.EIGHTHS, FaceShape.EIGHTHS, axis, mask64);
		}
		if (axis == 1) {
			BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(8, 1, 8);
			for (long rem = mask64; rem != 0L; rem &= rem - 1L) {
				int bit = Long.numberOfTrailingZeros(rem);
				cells.fill(bit & 7, 0, bit >>> 3);
			}
			return new FaceShape(cells, FaceShape.EIGHTHS, FaceShape.UNIT, FaceShape.EIGHTHS, axis, mask64);
		}
		BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(8, 8, 1);
		for (long rem = mask64; rem != 0L; rem &= rem - 1L) {
			int bit = Long.numberOfTrailingZeros(rem);
			cells.fill(bit & 7, bit >>> 3, 0);
		}
		return new FaceShape(cells, FaceShape.EIGHTHS, FaceShape.EIGHTHS, FaceShape.UNIT, axis, mask64);
	}

	/** 2D face occlusion shape for a snowy horizontal face (4 columns x 8 eighths packed into 32 bits). */
	public static VoxelShape snowyHorizontalFace(Direction direction, long mask, int floorMask) {
		int axis = direction.getAxis().ordinal();
		int fixed = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 3 : 0;
		int packed = 0;
		for (int h = 0; h < 4; h++) {
			int x = axis == 0 ? fixed : h;
			int z = axis == 0 ? h : fixed;
			int colBits = 0;
			int top = 0;
			for (int y = 0; y < 4; y++) {
				if (QuarterMask.occupied(mask, x, y, z)) {
					colBits |= 3 << (y << 1);
					top = y + 1;
				}
			}
			if (top > 0 && top < 4) {
				colBits |= 1 << (top << 1);
			}
			if (floorMask != 0 && (floorMask & (1 << (x | (z << 2)))) != 0) {
				colBits |= 1;
			}
			packed |= colBits << (h << 3);
		}
		if (packed == 0) {
			return Shapes.empty();
		}
		if (packed == -1) {
			return Shapes.block();
		}
		return SNOWY_FACES.get(((long) axis << 32) | (packed & 0xFFFFFFFFL), QuarterVoxelShapes::buildSnowyFace);
	}

	private static VoxelShape buildSnowyFace(long key) {
		int axis = (int) (key >>> 32);
		int packed = (int) key;
		long mask64 = snowyHorizontalToMask64(axis, packed);
		if (axis == 0) {
			BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(1, 8, 4);
			for (int h = 0; h < 4; h++) {
				int colBits = (packed >>> (h << 3)) & 0xFF;
				for (int rem = colBits; rem != 0; rem &= rem - 1) {
					cells.fill(0, Integer.numberOfTrailingZeros(rem), h);
				}
			}
			return new FaceShape(cells, FaceShape.UNIT, FaceShape.EIGHTHS, FaceShape.QUARTERS, axis, mask64);
		}
		BitSetDiscreteVoxelShape cells = new BitSetDiscreteVoxelShape(4, 8, 1);
		for (int h = 0; h < 4; h++) {
			int colBits = (packed >>> (h << 3)) & 0xFF;
			for (int rem = colBits; rem != 0; rem &= rem - 1) {
				cells.fill(h, Integer.numberOfTrailingZeros(rem), 0);
			}
		}
		return new FaceShape(cells, FaceShape.QUARTERS, FaceShape.EIGHTHS, FaceShape.UNIT, axis, mask64);
	}
}
