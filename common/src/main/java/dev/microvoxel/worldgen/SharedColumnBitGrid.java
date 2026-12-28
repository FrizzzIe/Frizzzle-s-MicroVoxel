package dev.microvoxel.worldgen;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.microvoxel.MinecraftAccess;
import dev.microvoxel.mixin.NoiseChunkAccessor;
import dev.microvoxel.mixin.NoiseGeneratorAccessor;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.LongAdder;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import org.jetbrains.annotations.Nullable;

/**
 * Unified 2-bit packed base-column cache shared between {@link dev.microvoxel.worldgen.water.WaterCaveConnections}
 * and {@link dev.microvoxel.worldgen.cave.SqueezeCaves}.
 *
 * <p>Base columns queried by passage planners only distinguish four states (2 bits per block = 36–40 bytes per
 * 144-block column instead of ~600+ bytes of {@code BlockState[]} + {@code NoiseColumn} objects — ~16x smaller).
 * Sharding across 64 primitive open-addressed LRU maps removes global lock contention and {@code Long} boxing,
 * while letting {@code SqueezeCaves} reuse already-sampled water-passage cells covering the same vertical range.
 */
public final class SharedColumnBitGrid {
	public static final int KIND_AIR = 0;
	public static final int KIND_WATER = 1;
	public static final int KIND_ROCK = 2;
	public static final int KIND_OTHER = 3;

	private static final int SHARDS = 64;
	private static final int SHARD_MASK = SHARDS - 1;
	private static final int DEFAULT_PER_SHARD_CAP = 256; // 16,384 cells (~10 MiB total across 64 shards)

	private static final DensityFunctions.BeardifierOrMarker BEARDIFIER = (DensityFunctions.BeardifierOrMarker)
			//? if >=1.21 {
			DensityFunctions.BeardifierOrMarker.CODEC.codec().codec().parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
			//?} else {
			/*DensityFunctions.BeardifierOrMarker.CODEC.codec().parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow(false, msg -> {});
			*///?}

	private static final Map<NoiseBasedChunkGenerator, Map<RandomState, SharedColumnBitGrid>> CACHE =
			Collections.synchronizedMap(new WeakHashMap<>());

	public static SharedColumnBitGrid of(NoiseBasedChunkGenerator generator, RandomState random) {
		synchronized (CACHE) {
			Map<RandomState, SharedColumnBitGrid> byRandom = CACHE.computeIfAbsent(generator, g -> new WeakHashMap<>());
			return byRandom.computeIfAbsent(random, r -> new SharedColumnBitGrid(generator, r));
		}
	}

	/** Compact 2-bit packed 1-noise-cell column block. */
	public static final class BitCell {
		final int width;
		final int minY;
		final int maxYExclusive;
		final int stride; // longs per column
		final long[] data;

		BitCell(int width, int minY, int height, long[] data, int stride) {
			this.width = width;
			this.minY = minY;
			this.maxYExclusive = minY + height;
			this.stride = stride;
			this.data = data;
		}

		/** Returns {@link #KIND_AIR}, {@link #KIND_WATER}, {@link #KIND_ROCK}, or {@link #KIND_OTHER}. */
		public int kind(int worldX, int worldY, int worldZ) {
			int ly = worldY - minY;
			if (ly < 0 || worldY >= maxYExclusive) {
				return KIND_AIR;
			}
			int col = Math.floorMod(worldX, width) * width + Math.floorMod(worldZ, width);
			return (int) ((data[col * stride + (ly >>> 5)] >>> ((ly & 31) << 1)) & 3L);
		}

		public boolean covers(int queryMinY, int queryMaxYExclusive) {
			return minY <= queryMinY && maxYExclusive >= queryMaxYExclusive;
		}
	}

	private static final class Shard {
		final Long2ObjectLinkedOpenHashMap<CompletableFuture<BitCell>> cells =
				new Long2ObjectLinkedOpenHashMap<>(64, 0.75F);
	}

	private final NoiseBasedChunkGenerator generator;
	private final RandomState random;
	private final int cellWidth;
	private final int cellHeight;
	private final int worldMinY;
	private final int worldMaxY;
	private final int perShardCap;
	private final Shard[] shards = new Shard[SHARDS];
	/** Optional water-band reference height so SqueezeCaves can opportunistically hit WaterCaveConnections cells. */
	private volatile int waterMinCellY = Integer.MIN_VALUE;
	private volatile int waterCountY = 0;

	public final LongAdder requests = new LongAdder();
	public final LongAdder hits = new LongAdder();
	public final LongAdder grids = new LongAdder();
	public final LongAdder evictions = new LongAdder();

	private SharedColumnBitGrid(NoiseBasedChunkGenerator generator, RandomState random) {
		this.generator = generator;
		this.random = random;
		var noise = generator.generatorSettings().value().noiseSettings();
		this.cellWidth = noise.getCellWidth();
		this.cellHeight = noise.getCellHeight();
		this.worldMinY = noise.minY();
		this.worldMaxY = noise.minY() + noise.height();
		this.perShardCap = DEFAULT_PER_SHARD_CAP;
		for (int i = 0; i < SHARDS; i++) {
			shards[i] = new Shard();
		}
	}

	public int cellWidth() {
		return cellWidth;
	}

	public int cellHeight() {
		return cellHeight;
	}

	public int cacheCapacity() {
		return SHARDS * perShardCap;
	}

	public int cachedGrids() {
		int total = 0;
		for (Shard s : shards) {
			synchronized (s) {
				total += s.cells.size();
			}
		}
		return total;
	}

	/** Registers the active water-passage vertical band so squeeze-cave queries can reuse those cells directly. */
	public void registerWaterBand(LevelHeightAccessor waterHeight) {
		var noise = generator.generatorSettings().value().noiseSettings().clampToHeightAccessor(waterHeight);
		this.waterMinCellY = Math.floorDiv(noise.minY(), cellHeight);
		this.waterCountY = Math.floorDiv(noise.height(), cellHeight);
	}

	/**
	 * Fetches (or builds once) the 2-bit packed {@link BitCell} containing block column {@code (worldX, worldZ)}
	 * across {@code [minY, minY + height)} with zero heap allocations on cache hit.
	 */
	public BitCell cell(int worldX, int worldZ, int reqMinY, int reqHeight, boolean allowWaterBandReuse) {
		int cx = Math.floorDiv(worldX, cellWidth);
		int cz = Math.floorDiv(worldZ, cellWidth);
		int clampedMinY = Math.max(worldMinY, reqMinY);
		int clampedMaxY = Math.min(worldMaxY, reqMinY + reqHeight);
		int clampedHeight = Math.max(0, clampedMaxY - clampedMinY);
		int minCellY = Math.floorDiv(clampedMinY, cellHeight);
		int countY = Math.floorDiv(clampedHeight, cellHeight);
		long key = packKey(cx, cz, minCellY, countY);
		Shard shard = shards[shardIndex(cx, cz)];

		requests.increment();
		CompletableFuture<BitCell> pending;
		boolean owner;
		synchronized (shard) {
			pending = shard.cells.getAndMoveToLast(key);
			if (pending == null && allowWaterBandReuse) {
				int wMin = this.waterMinCellY;
				int wCnt = this.waterCountY;
				if (wCnt > 0 && wMin <= minCellY && wMin + wCnt >= minCellY + countY) {
					long wKey = packKey(cx, cz, wMin, wCnt);
					CompletableFuture<BitCell> wide = shard.cells.getAndMoveToLast(wKey);
					if (wide != null) {
						pending = wide;
					}
				}
			}
			owner = pending == null;
			if (owner) {
				pending = new CompletableFuture<>();
				shard.cells.put(key, pending);
				grids.increment();
			} else {
				hits.increment();
			}
		}
		if (owner) {
			try {
				BitCell built = buildCell(cx, cz, LevelHeightAccessor.create(clampedMinY, clampedHeight));
				pending.complete(built);
				synchronized (shard) {
					if (shard.cells.size() > perShardCap) {
						var it = shard.cells.long2ObjectEntrySet().fastIterator();
						while (shard.cells.size() > perShardCap && it.hasNext()) {
							if (it.next().getValue().isDone()) {
								it.remove();
								evictions.increment();
							}
						}
					}
				}
			} catch (Throwable error) {
				pending.completeExceptionally(error);
				synchronized (shard) {
					shard.cells.remove(key, pending);
				}
				throw error;
			}
		}
		return pending.join();
	}

	private BitCell buildCell(int cellX, int cellZ, LevelHeightAccessor height) {
		var settings = generator.generatorSettings().value();
		var noise = settings.noiseSettings().clampToHeightAccessor(height);
		int w = noise.getCellWidth();
		int ch = noise.getCellHeight();
		int minY = noise.minY();
		int totalH = noise.height();
		int minCellY = Math.floorDiv(minY, ch);
		int countY = Math.floorDiv(totalH, ch);
		int wx = cellX * w;
		int wz = cellZ * w;
		int stride = (totalH + 31) >>> 5;
		long[] data = new long[w * w * stride];

		if (generator.getClass() != NoiseBasedChunkGenerator.class) {
			for (int dx = 0; dx < w; dx++) {
				for (int dz = 0; dz < w; dz++) {
					NoiseColumn col = generator.getBaseColumn(wx + dx, wz + dz, height, random);
					int base = (dx * w + dz) * stride;
					for (int ly = 0; ly < totalH; ly++) {
						int k = classify(col.getBlock(minY + ly));
						if (k != 0) {
							data[base + (ly >>> 5)] |= ((long) k) << ((ly & 31) << 1);
						}
					}
				}
			}
			return new BitCell(w, minY, totalH, data, stride);
		}

		BlockState defaultBlock = settings.defaultBlock();
		int defaultKind = classify(defaultBlock);
		var chunk = new NoiseChunk(1, random, wx, wz, noise, BEARDIFIER,
				settings, ((NoiseGeneratorAccessor) (Object) generator).microvoxel$fluidPicker().get(), Blender.empty());
		OctantNoiseChunk octChunk = (OctantNoiseChunk) chunk;
		chunk.initializeForFirstCellX();
		try {
			chunk.advanceCellX(0);
			int cols = w * w;
			for (int cy = countY - 1; cy >= 0; cy--) {
				if (defaultKind == KIND_ROCK && octChunk.microvoxel$isSolidRockCell(cy, 0)) {
					int lyBase = cy * ch;
					if (ch == 8 && (lyBase & 31) <= 24) {
						int word = lyBase >>> 5;
						long rockBits = 0xAAAAL << ((lyBase & 31) << 1);
						for (int col = 0; col < cols; col++) {
							data[col * stride + word] |= rockBits;
						}
					} else {
						for (int dy = 0; dy < ch; dy++) {
							int ly = lyBase + dy;
							int word = ly >>> 5;
							long bit = ((long) KIND_ROCK) << ((ly & 31) << 1);
							for (int col = 0; col < cols; col++) {
								data[col * stride + word] |= bit;
							}
						}
					}
					continue;
				}
				chunk.selectCellYZ(cy, 0);
				for (int dy = ch - 1; dy >= 0; dy--) {
					int ly = cy * ch + dy;
					int word = ly >>> 5;
					int shift = (ly & 31) << 1;
					chunk.updateForY((minCellY + cy) * ch + dy, (double) dy / ch);
					for (int dx = 0; dx < w; dx++) {
						chunk.updateForX(wx + dx, (double) dx / w);
						int colRow = dx * w;
						for (int dz = 0; dz < w; dz++) {
							chunk.updateForZ(wz + dz, (double) dz / w);
							BlockState state = ((NoiseChunkAccessor) chunk).microvoxel$interpolatedState();
							int k = state == null ? defaultKind : classify(state);
							if (k != 0) {
								data[(colRow + dz) * stride + word] |= ((long) k) << shift;
							}
						}
					}
				}
			}
		} finally {
			chunk.stopInterpolation();
		}
		return new BitCell(w, minY, totalH, data, stride);
	}

	/** Classifies a base-column {@link BlockState} into 2 bits: AIR(0), WATER(1), ROCK(2), OTHER(3). */
	public static int classify(BlockState state) {
		if (state.isAir()) return KIND_AIR;
		if (state.is(Blocks.WATER)) return KIND_WATER;
		Block b = state.getBlock();
		if (b == Blocks.STONE || b == Blocks.DEEPSLATE || b == Blocks.GRANITE || b == Blocks.DIORITE
				|| b == Blocks.ANDESITE || b == Blocks.TUFF || b == Blocks.CALCITE
				|| b == Blocks.SANDSTONE || b == Blocks.RED_SANDSTONE) {
			return KIND_ROCK;
		}
		return KIND_OTHER;
	}

	static long packKey(int cx, int cz, int minCellY, int countY) {
		return ((long) cx & 0x1FFFFFL)
				| (((long) cz & 0x1FFFFFL) << 21)
				| (((long) minCellY & 0x7FFL) << 42)
				| (((long) countY & 0x7FFL) << 53);
	}

	static int shardIndex(int cx, int cz) {
		int h = cx * 0x9E3779B9 ^ cz * 0x85EBCA6B;
		return (h ^ (h >>> 16)) & SHARD_MASK;
	}

	/** Helper for tests: packs a standalone 2-bit {@link BitCell} from explicit kinds. */
	static BitCell fromKinds(int width, int minY, int height, int[] kindsByColThenY) {
		int stride = (height + 31) >>> 5;
		long[] data = new long[width * width * stride];
		for (int col = 0; col < width * width; col++) {
			int dstBase = col * stride;
			int srcBase = col * height;
			for (int ly = 0; ly < height; ly++) {
				int k = kindsByColThenY[srcBase + ly] & 3;
				if (k != 0) {
					data[dstBase + (ly >>> 5)] |= ((long) k) << ((ly & 31) << 1);
				}
			}
		}
		return new BitCell(width, minY, height, data, stride);
	}
}
