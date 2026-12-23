package dev.microvoxel.worldgen.surface;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.worldgen.MemoizingVisitor;
import dev.microvoxel.worldgen.TerrainRecovery;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

/**
 * Moves the ground of each column up or down by what {@link MacroErosion} has for it, before the generator
 * interpolates it.
 *
 * <p>A noise chunk evaluates what it interpolates only at the corners of its cells; wrapped in this, those are
 * evaluated as many blocks higher or lower as the ground is moved there. Everything that is made from the
 * interpolated density then has the moved ground, aquifers, surface rules and octants alike, and nothing has to
 * be found out about the surface twice. The shift is whole blocks, as the noise is only sampled at those, but is
 * smoothed out between the corners by the interpolation.
 *
 * <p>Deep under the surface, the shift fades out, slowly enough that no layer of ground is ever passed over.
 *
 * <p>It is a record so that the generator, which wraps its functions twice and looks the second time for those it
 * wrapped the first, finds them again.
 */
public record ErodedDensity(DensityFunction input, Field field) implements DensityFunction {
	/** How far under the surface the full shift reaches, and how far below that it has faded at least. */
	private static final double FULL_DEPTH = 24, FADE = 24;

	/**
	 * The shift that the density of a noise chunk is wrapped in, one per chunk as it keeps state; null where the
	 * ground is left where it is.
	 */
	@Nullable
	public static Field field(RandomState random, long seed, int minY, int height, int seaLevel) {
		TerrainSettings settings = TerrainRecovery.settings();
		if (!settings.enabled() || !settings.erosion()) return null;
		SurfaceNodes nodes = SurfaceNodes.of(random, minY, height);
		return new Field(new MacroErosion(seed, nodes), seaLevel, nodes.columnCache(seed, seaLevel));
	}

	private static final KeyDispatchDataCodec<? extends DensityFunction> INTERPOLATED = DensityFunctions.interpolated(DensityFunctions.zero()).codec();

	/** Has what a noise chunk is about to interpolate moved by the field. */
	public static DensityFunction interpolated(DensityFunction function, @Nullable Field field) {
		if (field != null && function instanceof DensityFunctions.Marker marker && marker.codec() == INTERPOLATED
				&& !(marker.wrapped() instanceof ErodedDensity)) {
			return DensityFunctions.interpolated(new ErodedDensity(marker.wrapped(), field));
		}
		return function;
	}

	/** Has a function the noise chunk evaluates by itself, outside its interpolation, moved by the field. */
	public static DensityFunction moved(DensityFunction function, @Nullable Field field) {
		return field == null ? function : new ErodedDensity(function, field);
	}

public static DensityFunction surfaceHeight(DensityFunction input, @Nullable Field field) {
  return field == null ? input : new SurfaceHeight(input, field);
 }
 private record SurfaceHeight(DensityFunction input, Field field) implements DensityFunction {
  @Override public double compute(FunctionContext context) {
   double height = input.compute(context);
   return height + field.shift(context.blockX(), (int)Math.floor(height), context.blockZ());
  }
  @Override public void fillArray(double[] values, ContextProvider provider) { provider.fillAllDirectly(values, this); }
  @Override public DensityFunction mapAll(Visitor visitor) {
   if (visitor instanceof MemoizingVisitor memo) {
    DensityFunction cached = memo.get(this);
    if (cached != null) return cached;
    DensityFunction mapped = visitor.apply(new SurfaceHeight(input.mapAll(visitor), field));
    memo.put(this, mapped);
    return mapped;
   }
   return visitor.apply(new SurfaceHeight(input.mapAll(visitor), field));
  }
  @Override public double minValue() { return input.minValue() - 36; }
  @Override public double maxValue() { return input.maxValue() + 36; }
  @Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return input.codec(); }
 }

	/** Where the ground of a column is moved to, by column. */
	public static final class Field {
		private final MacroErosion erosion;
		private final MacroErosion.Sample sample = new MacroErosion.Sample();
		private final int seaLevel;
		@Nullable
		private final SurfaceNodes.ColumnCache sharedColumns;
		/** Whether a column is being filled at a moved place already, which nested interpolations are not to move again. */
		private boolean moving;
		/** The shift and the spline's height of a column, as two floats. */
		private final Long2LongOpenHashMap columns = new Long2LongOpenHashMap(64);
		private int lastX, lastZ;
		private long lastColumn;
		private boolean hasLastColumn;

		private Field(MacroErosion erosion, int seaLevel, @Nullable SurfaceNodes.ColumnCache sharedColumns) {
			this.erosion = erosion;
			this.seaLevel = seaLevel;
			this.sharedColumns = sharedColumns;
			columns.defaultReturnValue(Long.MIN_VALUE);
		}

		/** How many blocks the ground at a place has been moved up. */
		public int shift(int x, int y, int z) {
			long column;
			if (hasLastColumn && x == lastX && z == lastZ) {
				column = lastColumn;
			} else {
				long key = (long) x << 32 | z & 0xFFFFFFFFL;
				column = columns.get(key);
				if (column == Long.MIN_VALUE) {
					long mix = sharedColumns != null ? SurfaceNodes.mix64(key) : 0;
					if (sharedColumns != null) {
						column = sharedColumns.get(key, mix);
					}
					if (column == Long.MIN_VALUE) {
						erosion.sample(x, z, sample);
						column = (long) Float.floatToRawIntBits((float) MacroErosion.shift(sample, seaLevel)) << 32
								| Float.floatToRawIntBits((float) sample.height) & 0xFFFFFFFFL;
						if (sharedColumns != null) {
							sharedColumns.put(key, mix, column);
						}
					}
					if (columns.size() >= 4096) columns.clear();
					columns.put(key, column);
				}
				lastX = x; lastZ = z; lastColumn = column; hasLastColumn = true;
			}
			double shift = Float.intBitsToFloat((int) (column >>> 32));
			if (shift == 0) return 0;
			double height = Float.intBitsToFloat((int) column);
			// The fade is no steeper than a third of a block per block for every block of shift, so the moved
			// column keeps its order.
			double fade = Math.max(FADE, 3 * Math.abs(shift));
			double t = Math.clamp((y - (height - FULL_DEPTH - fade)) / fade, 0, 1);
			return (int) Math.round(shift * t * t * (3 - 2 * t));
		}

		/** Whether no part of a column is moved. */
		boolean still(int x, int z) {
			return shift(x, Integer.MAX_VALUE / 2, z) == 0;
		}

		/**
		 * Prefetches all uncached cell-corner columns of a chunk that lie in its primary {@code 16 x 16} spline cell
		 * in a single batched AVX2 JNI call, populating both the chunk-local and shared column caches.
		 */
		public void prefetchChunk(int startX, int startZ, int cellCountXZ, int cellWidth) {
			if (cellCountXZ <= 1 || cellWidth <= 0) return;
			int ix = Math.floorDiv(startX, MacroErosion.SPACING);
			int iz = Math.floorDiv(startZ, MacroErosion.SPACING);
			int maxX = (ix + 1) * MacroErosion.SPACING;
			int maxZ = (iz + 1) * MacroErosion.SPACING;
			int maxPts = (cellCountXZ + 1) * (cellCountXZ + 1);
			double[] xs = new double[maxPts];
			double[] zs = new double[maxPts];
			long[] keys = new long[maxPts];
			long[] mixes = new long[maxPts];
			int count = 0;
			for (int cx = 0; cx <= cellCountXZ; cx++) {
				int x = startX + cx * cellWidth;
				if (x >= maxX) continue;
				for (int cz = 0; cz <= cellCountXZ; cz++) {
					int z = startZ + cz * cellWidth;
					if (z >= maxZ) continue;
					long key = (long) x << 32 | z & 0xFFFFFFFFL;
					if (columns.get(key) != Long.MIN_VALUE) continue;
					long mix = sharedColumns != null ? SurfaceNodes.mix64(key) : 0L;
					if (sharedColumns != null) {
						long cached = sharedColumns.get(key, mix);
						if (cached != Long.MIN_VALUE) {
							columns.put(key, cached);
							continue;
						}
					}
					xs[count] = x;
					zs[count] = z;
					keys[count] = key;
					mixes[count] = mix;
					count++;
				}
			}
			if (count == 0) return;
			double[] out4 = new double[count * 4];
			erosion.sampleCellBatch(ix, iz, xs, zs, count, out4);
			MacroErosion.Sample tmp = this.sample;
			for (int i = 0; i < count; i++) {
				int b = i * 4;
				tmp.height = out4[b];
				tmp.slope = out4[b + 1];
				tmp.relief = out4[b + 2];
				tmp.offset = out4[b + 3];
				long col = (long) Float.floatToRawIntBits((float) MacroErosion.shift(tmp, seaLevel)) << 32
						| Float.floatToRawIntBits((float) tmp.height) & 0xFFFFFFFFL;
				if (sharedColumns != null) {
					sharedColumns.put(keys[i], mixes[i], col);
				}
				columns.put(keys[i], col);
			}
		}
	}

	/** A place that has been moved already, so that nested interpolations are not moved twice. */
	private record Moved(int blockX, int blockY, int blockZ, Blender getBlender) implements FunctionContext { }

	@Override
	public double compute(FunctionContext context) {
		if (context instanceof Moved || field.moving) return input.compute(context);
		int x = context.blockX(), y = context.blockY(), z = context.blockZ();
		int shift = field.shift(x, y, z);
		return input.compute(shift == 0 ? context : new Moved(x, y - shift, z, context.getBlender()));
	}

	@Override
	public void fillArray(double[] values, ContextProvider provider) {
		// The generator fills one column at a time, and most are not moved.
		FunctionContext first = provider.forIndex(0);
		if (field.moving || first instanceof Moved || field.still(first.blockX(), first.blockZ())) {
			input.fillArray(values, provider);
		} else if (first instanceof NoiseChunk chunk) {
			// The chunk is told it is elsewhere, rather than given another place, so that what it caches is still
			// shared between the functions it interpolates, all of which are moved alike.
			field.moving = true;
			try {
				input.fillArray(values, new Moving(provider, chunk, field, first.blockX(), first.blockZ()));
			} finally {
				field.moving = false;
				chunk.inCellY = 0;
			}
		} else {
			for (int i = 0; i < values.length; i++) {
				values[i] = compute(provider.forIndex(i));
			}
		}
	}

	private record Moving(ContextProvider provider, NoiseChunk chunk, Field field, int x, int z) implements ContextProvider {
		@Override
		public FunctionContext forIndex(int index) {
			provider.forIndex(index);
			chunk.inCellY -= field.shift(x, chunk.blockY(), z);
			return chunk;
		}

		@Override
		public void fillAllDirectly(double[] values, DensityFunction function) {
			for (int i = 0; i < values.length; i++) {
				values[i] = function.compute(forIndex(i));
			}
		}
	}

	@Override
	public DensityFunction mapAll(Visitor visitor) {
		if (visitor instanceof MemoizingVisitor memo) {
			DensityFunction cached = memo.get(this);
			if (cached != null) return cached;
			DensityFunction mapped = visitor.apply(new ErodedDensity(input.mapAll(visitor), field));
			memo.put(this, mapped);
			return mapped;
		}
		return visitor.apply(new ErodedDensity(input.mapAll(visitor), field));
	}

	@Override
	public double minValue() {
		return input.minValue();
	}

	@Override
	public double maxValue() {
		return input.maxValue();
	}

	@Override
	public KeyDispatchDataCodec<? extends DensityFunction> codec() {
		return input.codec();
	}
}
