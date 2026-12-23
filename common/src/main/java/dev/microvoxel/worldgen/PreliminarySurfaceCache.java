package dev.microvoxel.worldgen;

import dev.microvoxel.config.TerrainSettings;
import it.unimi.dsi.fastutil.HashCommon;
import java.util.Objects;

/**
 * Thread-safe bounded sharded cache of {@code NoiseChunk.preliminarySurfaceLevel(x, z)} keyed by quart-aligned
 * {@code ColumnPos.asLong(qx, qz)} for a specific {@code RandomState} and terrain configuration.
 */
public final class PreliminarySurfaceCache {
	private static final int SHARD_COUNT = 64;
	private static final int SHARD_MASK = SHARD_COUNT - 1;
	private static final long EMPTY_KEY = Long.MIN_VALUE;
	public static final int MISS = Integer.MIN_VALUE;

	private final int minY;
	private final int height;
	private final int cellHeight;
	private final boolean eroded;
	private final TerrainSettings settings;
	private final Shard[] shards = new Shard[SHARD_COUNT];

	public PreliminarySurfaceCache(int minY, int height, int cellHeight, boolean eroded, TerrainSettings settings) {
		this.minY = minY;
		this.height = height;
		this.cellHeight = cellHeight;
		this.eroded = eroded;
		this.settings = settings;
		for (int i = 0; i < SHARD_COUNT; i++) {
			this.shards[i] = new Shard();
		}
	}

	public boolean matches(int minY, int height, int cellHeight, boolean eroded, TerrainSettings settings) {
		return this.minY == minY
				&& this.height == height
				&& this.cellHeight == cellHeight
				&& this.eroded == eroded
				&& Objects.equals(this.settings, settings);
	}

	public int get(long columnKey) {
		if (columnKey == EMPTY_KEY) {
			return MISS;
		}
		long mix = HashCommon.mix(columnKey);
		Shard shard = this.shards[(int) (mix >>> 32) & SHARD_MASK];
		return shard.get(columnKey, (int) mix);
	}

	public void put(long columnKey, int surfaceY) {
		if (columnKey == EMPTY_KEY) {
			return;
		}
		long mix = HashCommon.mix(columnKey);
		Shard shard = this.shards[(int) (mix >>> 32) & SHARD_MASK];
		shard.put(columnKey, (int) mix, surfaceY);
	}

	private static final class Shard {
		private static final int CAPACITY = 512;
		private static final int MASK = CAPACITY - 1;
		private static final int MAX_LOAD = 384;

		private final long[] keys = new long[CAPACITY];
		private final int[] values = new int[CAPACITY];
		private int size;

		Shard() {
			java.util.Arrays.fill(this.keys, EMPTY_KEY);
		}

		synchronized int get(long key, int hash) {
			int slot = hash & MASK;
			while (true) {
				long k = this.keys[slot];
				if (k == key) {
					return this.values[slot];
				}
				if (k == EMPTY_KEY) {
					return MISS;
				}
				slot = (slot + 1) & MASK;
			}
		}

		synchronized void put(long key, int hash, int value) {
			if (this.size >= MAX_LOAD) {
				java.util.Arrays.fill(this.keys, EMPTY_KEY);
				this.size = 0;
			}
			int slot = hash & MASK;
			while (true) {
				long k = this.keys[slot];
				if (k == EMPTY_KEY) {
					this.keys[slot] = key;
					this.values[slot] = value;
					this.size++;
					return;
				}
				if (k == key) {
					this.values[slot] = value;
					return;
				}
				slot = (slot + 1) & MASK;
			}
		}
	}
}
