package dev.microvoxel.worldgen;

import dev.microvoxel.config.TerrainSettings;
import it.unimi.dsi.fastutil.HashCommon;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.concurrent.locks.StampedLock;

/**
 * Thread-safe bounded sharded cache of {@code NoiseChunk.NoiseInterpolator} corner-column slices keyed by
 * {@code (interpId, blockX, blockZ)} for a specific {@link net.minecraft.world.level.levelgen.RandomState}
 * and generator configuration (when {@code blender == Blender.empty()} and {@code beardifier} is empty).
 *
 * <p>Eliminates redundant 3D noise ({@code BlendedNoise} + cave {@code PerlinNoise}) evaluations across:
 * <ul>
 *   <li>Adjacent chunks sharing boundary corner columns in {@code doFill}.</li>
 *   <li>{@code WaterCaveConnections} and {@code SqueezeCaves} ({@link SharedColumnBitGrid}) re-sampling
 *       corners already computed by {@code doFill} or neighboring passage cells.</li>
 *   <li>Vertical sub-bands: tracks valid cell-Y slots via a 64-bit bitmask so a full-height {@code doFill}
 *       column ({@code -64..320}) serves any sub-band ({@code -64..80}, {@code low..low+64}) in one {@code arraycopy}.</li>
 * </ul>
 */
public final class CornerSliceCache {
	private static final int SHARDS = 64;
	private static final int SHARD_MASK = SHARDS - 1;
	private static final int SHARD_CAPACITY = 512; // 32,768 total (interpId, x, z) slices
	private static final int SHARD_SLOT_MASK = SHARD_CAPACITY - 1;
	private static final int SHARD_CLEAR = 384;
	private static final long EMPTY_KEY = Long.MIN_VALUE;

	private final int worldMinCellY;
	private final int worldSlots;
	private final int cellWidth;
	private final int cellHeight;
	private final boolean eroded;
	private final int seaLevel;
	private final TerrainSettings settings;
	private final Shard[] shards = new Shard[SHARDS];

	/** Maps each original NoiseRouter interpolated DensityFunction identity to a dense stable id (0..63). */
	private final IdentityHashMap<Object, Integer> interpIds = new IdentityHashMap<>(16);

	public CornerSliceCache(int fullMinY, int fullHeight, int cellWidth, int cellHeight,
			boolean eroded, int seaLevel, TerrainSettings settings) {
		this.worldMinCellY = Math.floorDiv(fullMinY, cellHeight);
		this.worldSlots = Math.floorDiv(fullHeight, cellHeight) + 1;
		this.cellWidth = cellWidth;
		this.cellHeight = cellHeight;
		this.eroded = eroded;
		this.seaLevel = seaLevel;
		this.settings = settings;
		for (int i = 0; i < SHARDS; i++) {
			shards[i] = new Shard();
		}
	}

	public boolean matches(int fullMinY, int fullHeight, int cellWidth, int cellHeight,
			boolean eroded, int seaLevel, TerrainSettings settings) {
		return this.worldMinCellY == Math.floorDiv(fullMinY, cellHeight)
				&& this.worldSlots == Math.floorDiv(fullHeight, cellHeight) + 1
				&& this.cellWidth == cellWidth
				&& this.cellHeight == cellHeight
				&& this.eroded == eroded
				&& this.seaLevel == seaLevel
				&& Objects.equals(this.settings, settings);
	}

	public boolean supportsBitmask() {
		return worldSlots > 0 && worldSlots <= 64;
	}

	public int worldMinCellY() {
		return worldMinCellY;
	}

	public int worldSlots() {
		return worldSlots;
	}

	public int internInterpolator(Object routerNode) {
		synchronized (interpIds) {
			Integer existing = interpIds.get(routerNode);
			if (existing != null) {
				return existing;
			}
			int id = interpIds.size();
			if (id >= 64) {
				return -1;
			}
			interpIds.put(routerNode, id);
			return id;
		}
	}

	/**
	 * Attempts to copy {@code len} cached cell-Y values starting at {@code bitOff} into {@code dest}.
	 *
	 * @return {@code true} on full hit; {@code false} if any requested Y slot is not yet cached.
	 */
	public boolean get(int interpId, int blockX, int blockZ, int bitOff, int len, double[] dest) {
		if (interpId < 0 || bitOff < 0 || bitOff + len > worldSlots || len <= 0) {
			return false;
		}
		long key = packKey(interpId, blockX, blockZ);
		if (key == EMPTY_KEY) {
			return false;
		}
		long needMask = (len == 64 ? -1L : ((1L << len) - 1L)) << bitOff;
		long mix = HashCommon.mix(key);
		Shard shard = shards[(int) (mix >>> 58) & SHARD_MASK];
		int startSlot = (int) mix & SHARD_SLOT_MASK;

		long stamp = shard.lock.tryOptimisticRead();
		if (stamp != 0L) {
			int slot = startSlot;
			int probes = 0;
			while (probes < SHARD_CAPACITY) {
				long k = shard.keys[slot];
				if (k == key) {
					long mask = shard.validMasks[slot];
					double[] vals = shard.values[slot];
					if ((mask & needMask) == needMask && vals != null) {
						System.arraycopy(vals, bitOff, dest, 0, len);
						if (shard.lock.validate(stamp)) {
							return true;
						}
						break;
					}
					if (shard.lock.validate(stamp)) {
						return false;
					}
					break;
				}
				if (k == EMPTY_KEY) {
					if (shard.lock.validate(stamp)) {
						return false;
					}
					break;
				}
				slot = (slot + 1) & SHARD_SLOT_MASK;
				probes++;
			}
		}

		stamp = shard.lock.readLock();
		try {
			int slot = startSlot;
			while (true) {
				long k = shard.keys[slot];
				if (k == key) {
					if ((shard.validMasks[slot] & needMask) == needMask) {
						System.arraycopy(shard.values[slot], bitOff, dest, 0, len);
						return true;
					}
					return false;
				}
				if (k == EMPTY_KEY) {
					return false;
				}
				slot = (slot + 1) & SHARD_SLOT_MASK;
			}
		} finally {
			shard.lock.unlockRead(stamp);
		}
	}

	/** Merges {@code src[0..len-1]} into the cached column slice starting at {@code bitOff}. */
	public void put(int interpId, int blockX, int blockZ, int bitOff, int len, double[] src) {
		if (interpId < 0 || bitOff < 0 || bitOff + len > worldSlots || len <= 0) {
			return;
		}
		long key = packKey(interpId, blockX, blockZ);
		if (key == EMPTY_KEY) {
			return;
		}
		long addMask = (len == 64 ? -1L : ((1L << len) - 1L)) << bitOff;
		long mix = HashCommon.mix(key);
		Shard shard = shards[(int) (mix >>> 58) & SHARD_MASK];
		int startSlot = (int) mix & SHARD_SLOT_MASK;

		long stamp = shard.lock.writeLock();
		try {
			int slot = startSlot;
			while (true) {
				long k = shard.keys[slot];
				if (k == key) {
					double[] vals = shard.values[slot];
					System.arraycopy(src, 0, vals, bitOff, len);
					shard.validMasks[slot] |= addMask;
					return;
				}
				if (k == EMPTY_KEY) {
					break;
				}
				slot = (slot + 1) & SHARD_SLOT_MASK;
			}
			if (shard.size >= SHARD_CLEAR) {
				Arrays.fill(shard.keys, EMPTY_KEY);
				Arrays.fill(shard.validMasks, 0L);
				Arrays.fill(shard.values, null);
				shard.size = 0;
				slot = startSlot;
			}
			double[] vals = new double[worldSlots];
			System.arraycopy(src, 0, vals, bitOff, len);
			shard.keys[slot] = key;
			shard.validMasks[slot] = addMask;
			shard.values[slot] = vals;
			shard.size++;
		} finally {
			shard.lock.unlockWrite(stamp);
		}
	}

	/**
	 * Packs {@code (interpId:6, blockX:29, blockZ:29)} into 64 bits.
	 * Covers block coordinates in {@code [-268,435,456 .. +268,435,455]} (9x beyond Minecraft's 30M world border).
	 */
	static long packKey(int interpId, int blockX, int blockZ) {
		return ((long) (interpId & 0x3F) << 58)
				| (((long) blockX & 0x1FFFFFFFL) << 29)
				| ((long) blockZ & 0x1FFFFFFFL);
	}

	private static final class Shard {
		final StampedLock lock = new StampedLock();
		final long[] keys = new long[SHARD_CAPACITY];
		final long[] validMasks = new long[SHARD_CAPACITY];
		final double[][] values = new double[SHARD_CAPACITY][];
		int size;

		Shard() {
			Arrays.fill(keys, EMPTY_KEY);
		}
	}
}
