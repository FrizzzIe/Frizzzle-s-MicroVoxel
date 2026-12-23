package dev.microvoxel.worldgen.surface;

import java.util.Arrays;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.locks.StampedLock;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * The height of the topmost ground at the nodes of {@link MacroErosion}, shared by every chunk of a world.
 *
 * <p>A node is found from the router alone, by where it is: never from a chunk's own state, so whichever chunk
 * asks first, all find the same. The density without jaggedness says roughly where the surface is, which is
 * cheap; from well above that, the final density is followed down to the first ground and the boundary is then
 * narrowed down. Structures and blending with old chunks are left out of it.
 */
public final class SurfaceNodes implements MacroErosion.Heights {
	private static final Map<RandomState, SurfaceNodes> WORLDS = new WeakHashMap<>();
	/** How many nodes are kept; they are found again the same way once dropped. */
	private static final int CAPACITY = 1 << 16;
	/** Vanilla's threshold for the preliminary surface. */
	private static final double PRELIMINARY = 0.390625;
	private static final int ABOVE = 64, STEP = 8;

	private static final int SHARDS = 64, SHARD_MASK = SHARDS - 1;
	private static final int SHARD_SIZE = 2048, SHARD_MASK_SLOT = SHARD_SIZE - 1, SHARD_CLEAR = SHARD_SIZE / 2;

	private final DensityFunction rough, density;
	private final int minY, maxY;
	private final NodeShard[] nodeShards = new NodeShard[SHARDS];
	private volatile ColumnCache columnCache;

	public SurfaceNodes(DensityFunction rough, DensityFunction density, int minY, int height) {
		this.rough = rough;
		this.density = density;
		this.minY = minY;
		this.maxY = minY + height - 1;
		for (int i = 0; i < SHARDS; i++) {
			nodeShards[i] = new NodeShard();
		}
	}

	/** Per-thread mutable FunctionContext to eliminate per-probe SinglePointContext allocations. */
	private static final ThreadLocal<MutableContext> PROBE_CTX = ThreadLocal.withInitial(MutableContext::new);

	private static final class MutableContext implements DensityFunction.FunctionContext {
		int x, y, z;

		MutableContext set(int x, int y, int z) {
			this.x = x;
			this.y = y;
			this.z = z;
			return this;
		}

		@Override public int blockX() { return x; }
		@Override public int blockY() { return y; }
		@Override public int blockZ() { return z; }
	}

	/** Striped primitive (x, z) surface node cache avoiding Long/Float boxing and lock contention. */
	private static final class NodeShard {
		final StampedLock lock = new StampedLock();
		final long[] keys = new long[SHARD_SIZE];
		final float[] values = new float[SHARD_SIZE];
		final boolean[] present = new boolean[SHARD_SIZE];
		int size;
	}

	/** Shared world-level eroded column cache keyed by (seed, seaLevel). */
	static final class ColumnCache {
		final long seed;
		final int seaLevel;
		final ColumnShard[] shards = new ColumnShard[SHARDS];

		ColumnCache(long seed, int seaLevel) {
			this.seed = seed;
			this.seaLevel = seaLevel;
			for (int i = 0; i < SHARDS; i++) {
				shards[i] = new ColumnShard();
			}
		}

		long get(long key, long mix) {
			ColumnShard shard = shards[(int) (mix >>> 58) & SHARD_MASK];
			long stamp = shard.lock.tryOptimisticRead();
			if (stamp != 0L) {
				int slot = (int) mix & SHARD_MASK_SLOT;
				int probes = 0;
				while (probes < SHARD_SIZE && shard.present[slot]) {
					if (shard.keys[slot] == key) {
						long val = shard.columns[slot];
						if (shard.lock.validate(stamp)) return val;
						break;
					}
					slot = (slot + 1) & SHARD_MASK_SLOT;
					probes++;
				}
				if (shard.lock.validate(stamp)) return Long.MIN_VALUE;
			}
			stamp = shard.lock.readLock();
			try {
				int slot = (int) mix & SHARD_MASK_SLOT;
				while (shard.present[slot]) {
					if (shard.keys[slot] == key) return shard.columns[slot];
					slot = (slot + 1) & SHARD_MASK_SLOT;
				}
				return Long.MIN_VALUE;
			} finally {
				shard.lock.unlockRead(stamp);
			}
		}

		void put(long key, long mix, long column) {
			ColumnShard shard = shards[(int) (mix >>> 58) & SHARD_MASK];
			long stamp = shard.lock.writeLock();
			try {
				int first = (int) mix & SHARD_MASK_SLOT, slot = first;
				while (shard.present[slot]) {
					if (shard.keys[slot] == key) return;
					slot = (slot + 1) & SHARD_MASK_SLOT;
				}
				if (shard.size >= SHARD_CLEAR) {
					Arrays.fill(shard.present, false);
					shard.size = 0;
					slot = first;
				}
				shard.keys[slot] = key;
				shard.columns[slot] = column;
				shard.present[slot] = true;
				shard.size++;
			} finally {
				shard.lock.unlockWrite(stamp);
			}
		}
	}

	private static final class ColumnShard {
		final StampedLock lock = new StampedLock();
		final long[] keys = new long[SHARD_SIZE];
		final long[] columns = new long[SHARD_SIZE];
		final boolean[] present = new boolean[SHARD_SIZE];
		int size;
	}

	ColumnCache columnCache(long seed, int seaLevel) {
		ColumnCache cache = this.columnCache;
		if (cache != null && cache.seed == seed && cache.seaLevel == seaLevel) {
			return cache;
		}
		synchronized (this) {
			if (this.columnCache == null) {
				this.columnCache = new ColumnCache(seed, seaLevel);
			}
			return this.columnCache.seed == seed && this.columnCache.seaLevel == seaLevel ? this.columnCache : null;
		}
	}

	static long mix64(long z) {
		z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
		z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
		return z ^ (z >>> 31);
	}

	public static SurfaceNodes of(RandomState random, int minY, int height) {
		synchronized (WORLDS) {
			return WORLDS.computeIfAbsent(random, unused -> {
				NoiseRouter router = random.router();
				//? if >=1.21.9 {
/*return new SurfaceNodes(router.preliminarySurfaceLevel(), router.finalDensity(), minY, height);
*///?} else {
return new SurfaceNodes(router.initialDensityWithoutJaggedness(), router.finalDensity(), minY, height);
//?}

			});
		}
	}

	@Override
	public double at(int x, int z) {
		long key = (long) x << 32 | z & 0xFFFFFFFFL;
		long mix = mix64(key);
		NodeShard shard = nodeShards[(int) (mix >>> 58) & SHARD_MASK];
		long stamp = shard.lock.tryOptimisticRead();
		if (stamp != 0L) {
			int slot = (int) mix & SHARD_MASK_SLOT;
			int probes = 0;
			while (probes < SHARD_SIZE && shard.present[slot]) {
				if (shard.keys[slot] == key) {
					float val = shard.values[slot];
					if (shard.lock.validate(stamp)) return val;
					break;
				}
				slot = (slot + 1) & SHARD_MASK_SLOT;
				probes++;
			}
			if (shard.lock.validate(stamp)) {
				// Confirmed miss via optimistic read.
			} else {
				stamp = shard.lock.readLock();
				try {
					slot = (int) mix & SHARD_MASK_SLOT;
					while (shard.present[slot]) {
						if (shard.keys[slot] == key) return shard.values[slot];
						slot = (slot + 1) & SHARD_MASK_SLOT;
					}
				} finally {
					shard.lock.unlockRead(stamp);
				}
			}
		} else {
			stamp = shard.lock.readLock();
			try {
				int slot = (int) mix & SHARD_MASK_SLOT;
				while (shard.present[slot]) {
					if (shard.keys[slot] == key) return shard.values[slot];
					slot = (slot + 1) & SHARD_MASK_SLOT;
				}
			} finally {
				shard.lock.unlockRead(stamp);
			}
		}
		float found = (float) find(x, z);
		stamp = shard.lock.writeLock();
		try {
			int first = (int) mix & SHARD_MASK_SLOT, slot = first;
			while (shard.present[slot]) {
				if (shard.keys[slot] == key) return shard.values[slot];
				slot = (slot + 1) & SHARD_MASK_SLOT;
			}
			if (shard.size >= SHARD_CLEAR) {
				Arrays.fill(shard.present, false);
				shard.size = 0;
				slot = first;
			}
			shard.keys[slot] = key;
			shard.values[slot] = found;
			shard.present[slot] = true;
			shard.size++;
		} finally {
			shard.lock.unlockWrite(stamp);
		}
		return found;
	}

	public double find(int x, int z) {
		MutableContext ctx = PROBE_CTX.get();
		int rough = preliminary(ctx, x, z);
		int top = Math.min(maxY, rough + ABOVE);
		double above = density.compute(ctx.set(x, top, z));
		if (above > 0) return top;
		for (int y = top - STEP; y >= minY; y -= STEP) {
			double value = density.compute(ctx.set(x, y, z));
			if (value > 0) {
				// Narrow the boundary down to a block between this sample and the one above it; noise is only
				// sampled at whole blocks.
				int low = y, high = y + STEP;
				while (high - low > 1) {
					int middle = (low + high) >> 1;
					if (density.compute(ctx.set(x, middle, z)) > 0) low = middle; else high = middle;
				}
				return low + 0.5;
			}
		}
		return minY;
	}

	private int preliminary(MutableContext ctx, int x, int z) {
//? if >=1.21.9 {
/*return net.minecraft.util.Mth.floor(rough.compute(ctx.set(x, 0, z)));
*///?} else {
		// Coarse steps first: the density without jaggedness changes slowly with height.
		for (int y = maxY - 31; y >= minY; y -= 32) {
			if (rough.compute(ctx.set(x, y, z)) > PRELIMINARY) {
				for (int up = y + 8; up < y + 32; up += 8) {
					if (!(rough.compute(ctx.set(x, up, z)) > PRELIMINARY)) return up - 8;
				}
				return y + 24;
			}
		}
		return minY;
//?}

	}
}
