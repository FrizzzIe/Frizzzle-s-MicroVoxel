package dev.microvoxel.worldgen.cliff;

import dev.microvoxel.worldgen.MemoizingVisitor;
import java.util.HashMap;
import java.util.Map;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;

/** Evaluates the generator's interpolation markers without relying on its mutable current cell. */
public final class CliffDensity {
	private CliffDensity() { }
	public record Position(double x, double y, double z) implements DensityFunction.FunctionContext {
		@Override public int blockX() { return (int)Math.floor(x); }
		@Override public int blockY() { return (int)Math.floor(y); }
		@Override public int blockZ() { return (int)Math.floor(z); }
	}

	/** Mutable block context reused across sequential envelope evaluations inside a single NoiseChunk. */
	public static final class MutableBlockContext implements DensityFunction.FunctionContext {
		private int x, y, z;
		public MutableBlockContext set(int x, int y, int z) { this.x = x; this.y = y; this.z = z; return this; }
		@Override public int blockX() { return x; }
		@Override public int blockY() { return y; }
		@Override public int blockZ() { return z; }
	}

	/** Mutable continuous-position context reused for sequential wall-envelope evaluations inside a single NoiseChunk. */
	public static final class MutablePosition implements DensityFunction.FunctionContext {
		private double x, y, z;
		private int bx, by, bz;
		public MutablePosition set(double x, double y, double z) {
			this.x = x; this.y = y; this.z = z;
			this.bx = (int) Math.floor(x);
			this.by = (int) Math.floor(y);
			this.bz = (int) Math.floor(z);
			return this;
		}
		@Override public int blockX() { return bx; }
		@Override public int blockY() { return by; }
		@Override public int blockZ() { return bz; }
	}

	public static DensityFunction reference(DensityFunction density, int width, int height) {
		var interpolated=DensityFunctions.interpolated(DensityFunctions.zero()).codec();
		var flat=DensityFunctions.flatCache(DensityFunctions.zero()).codec();
		var cache2d=DensityFunctions.cache2d(DensityFunctions.zero()).codec();
		// A router is a shared graph. mapAll visits a shared marker through every branch;
		// keep one reference/cache per equivalent node, as NoiseChunk's wrapping does.
		Map<DensityFunction, DensityFunction> references = new HashMap<>();
		return density.mapAll(new MemoizingVisitor(function -> references.computeIfAbsent(function, original -> {
			if (original instanceof DensityFunctions.MarkerOrMarked wrapped
					&& wrapped.codec() == cache2d
					&& !(original instanceof DensityFunctions.Marker)) {
				return new Cache2D(wrapped.wrapped());
			}
			if (!(original instanceof DensityFunctions.Marker marker)) return original;
			DensityFunction input=marker.wrapped();
			if (marker.codec()==interpolated) {
				MutableBlockContext ctx = new MutableBlockContext();
				CliffEnvelope grid=new CliffEnvelope((x,y,z)->input.compute(ctx.set(x,y,z)),width,height);
				return new Point(input,grid);
			}
			if (marker.codec()==flat) return new Flat(input);
			if (marker.codec()==cache2d) return new Cache2D(input);
			return input;
		})));
	}

	private record Point(DensityFunction input, CliffEnvelope grid) implements DensityFunction.SimpleFunction {
		@Override public double compute(FunctionContext context) {
			if (context instanceof MutablePosition p) return grid.sample(p.x, p.y, p.z);
			return context instanceof Position p?grid.sample(p.x,p.y,p.z):grid.sample(context.blockX(),context.blockY(),context.blockZ());
		}
		@Override public double minValue() { return input.minValue(); }
		@Override public double maxValue() { return input.maxValue(); }
		@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return input.codec(); }
	}

	/** A flat marker depends only on the quart-aligned X/Z column, including outside the owner chunk. */
	private static final class Flat implements DensityFunction.SimpleFunction {
		private final DensityFunction input;
		private final Long2DoubleOpenHashMap columns = new Long2DoubleOpenHashMap(128);
		private final MutableBlockContext context = new MutableBlockContext();
		Flat(DensityFunction input) { this.input = input; columns.defaultReturnValue(Double.NaN); }
		@Override public double compute(FunctionContext context) {
			int x = Math.floorDiv(context.blockX(), 4) * 4, z = Math.floorDiv(context.blockZ(), 4) * 4;
			long key = (long) x << 32 | z & 0xffffffffL;
			double cached = columns.get(key);
			if (!Double.isNaN(cached)) return cached;
			double value = input.compute(this.context.set(x, 0, z));
			if (columns.size() >= 4096) columns.clear();
			columns.put(key, value);
			return value;
		}
		@Override public double minValue() { return input.minValue(); }
		@Override public double maxValue() { return input.maxValue(); }
		@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return input.codec(); }
	}

	/** Exact block-(X, Z) 2D cache preventing 1-column thrashing when probing outside the owner chunk. */
	private static final class Cache2D implements DensityFunction.SimpleFunction {
		private final DensityFunction input;
		private final Long2DoubleOpenHashMap columns = new Long2DoubleOpenHashMap(256);
		Cache2D(DensityFunction input) { this.input = input; columns.defaultReturnValue(Double.NaN); }
		@Override public double compute(FunctionContext context) {
			long key = (long) context.blockX() << 32 | context.blockZ() & 0xffffffffL;
			double cached = columns.get(key);
			if (!Double.isNaN(cached)) return cached;
			double value = input.compute(context);
			if (columns.size() >= 4096) columns.clear();
			columns.put(key, value);
			return value;
		}
		@Override public double minValue() { return input.minValue(); }
		@Override public double maxValue() { return input.maxValue(); }
		@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return input.codec(); }
	}
}
