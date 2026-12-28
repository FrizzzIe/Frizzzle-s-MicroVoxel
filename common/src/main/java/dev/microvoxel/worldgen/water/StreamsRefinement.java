package dev.microvoxel.worldgen.water;

import dev.microvoxel.MinecraftAccess;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.mixin.WorldGenRegionAccessor;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/** Refines the three-dimensional surface exposed or placed by Streams Reflowing. */
public final class StreamsRefinement {
	private static final ThreadLocal<Pass> ACTIVE = new ThreadLocal<>();
	private static final AtomicBoolean ANNOUNCED = new AtomicBoolean();
	/** How many cells terrain has to a block along each side. */
	private static final int QUARTERS = 4;

	private StreamsRefinement() { }
	public static boolean active() { return ACTIVE.get() != null; }
	public static void begin(WorldGenLevel level, String feature) { ACTIVE.set(new Pass(level, feature)); }
	public static void cancel() { ACTIVE.remove(); }

	public static void end() {
		Pass pass = ACTIVE.get();
		ACTIVE.remove();
		if (pass != null && MicrovoxelConfig.terrain().enabled()) pass.refine();
	}

	/** A river's sediment palette changes the material, never the occupied volume of existing fine ground. */
	public static BlockState replacement(ChunkAccess chunk, BlockPos pos, BlockState requested) {
		Pass pass = ACTIVE.get();
		if (pass == null || !OctantBlocks.isGround(requested)) return requested;
		BlockState before = chunk.getBlockState(pos);
		// The upstream carver can copy a sampled bank state to a different cell. A carrier's
		// sidecar belongs to its original position, so that copy must start as a whole base block.
		if (requested.getBlock() instanceof TerrainCarrierBlock carrier && !(before.getBlock() instanceof TerrainCarrierBlock))
			requested = carrier.base().defaultBlockState();
		if (!OctantBlocks.isGround(before) || before.hasBlockEntity()) return requested;
		BlockState shaped = OctantBlocks.withShapeOf(before, requested);
		if (shaped != requested) pass.preserved++;
		return shaped;
	}

	/** Terrain deposits must not trigger the support completion intended for trunks and buildings. */
	public static boolean terrainWrite(BlockState state) {
		return active() && OctantBlocks.isGround(state);
	}

	/** Exact occupancy, including waterlogged carriers. Fluids are open space for the terrain surface. */
	public static long volume(ChunkAccess chunk, BlockPos pos, BlockState state) {
		if (state.getBlock() instanceof TerrainCarrierBlock) return TerrainStorage.mask(chunk, pos);
		return state.blocksMotion() ? QuarterMask.FULL : 0;
	}

	public static void changed(ChunkAccess chunk, BlockPos pos, BlockState before, BlockState after, long beforeMask) {
		Pass pass = ACTIVE.get();
		if (pass != null && before != null && before != after && !after.hasBlockEntity()) {
			pass.chunks.put(chunk.getPos().toLong(), chunk);
			// Palette-only passes are idempotent and do not progressively erode the bank.
			if (beforeMask != volume(chunk, pos, after)) mark(pass.writes, chunk, pos.getX(), pos.getY(), pos.getZ());
		}
	}

	private static void mark(Map<ChunkAccess, BitSet> cells, ChunkAccess chunk, int x, int y, int z) {
		if (y >= MinecraftAccess.minY(chunk) && y < MinecraftAccess.maxYExclusive(chunk))
			cells.computeIfAbsent(chunk, ignored -> new BitSet()).set(((y - MinecraftAccess.minY(chunk)) << 8) | (z & 15) << 4 | (x & 15));
	}

	private record Change(BlockPos pos, BlockState state, long mask) { }

	private static final class Pass {
		private final WorldGenLevel level;
		private final String feature;
		private final boolean banks;
		private final Map<ChunkAccess, BitSet> writes = new IdentityHashMap<>();
		private final Long2ObjectOpenHashMap<ChunkAccess> chunks = new Long2ObjectOpenHashMap<>();
		private final Long2LongOpenHashMap volumes = new Long2LongOpenHashMap();
		private final Long2DoubleOpenHashMap heights = new Long2DoubleOpenHashMap();
		private final Long2ObjectOpenHashMap<double[]> profiles = new Long2ObjectOpenHashMap<>();
		private final LongOpenHashSet supports = new LongOpenHashSet();
		private final BlockPos.MutableBlockPos sample = new BlockPos.MutableBlockPos();
		private int preserved;

		private Pass(WorldGenLevel level, String feature) {
			this.level = level;
			this.feature = feature.substring(feature.lastIndexOf('.') + 1);
			banks = this.feature.equals("RiverCarverFeature") || this.feature.equals("WaterSkinFeature");
		}

		/** Never request a new chunk or write outside this generation step's writable region. */
		private ChunkAccess neighbor(int x, int z, boolean writing) {
			if (!level.hasChunk(x >> 4, z >> 4)) return null;
			if (writing && level instanceof WorldGenRegion region) {
				//? if >=1.21 {
				int radius = ((WorldGenRegionAccessor) region).microvoxel$generatingStep().blockStateWriteRadius();
				//?} else {
				/*int radius = ((WorldGenRegionAccessor) region).microvoxel$writeRadiusCutoff();
				*///?}
				if (Math.max(Math.abs(region.getCenter().x - (x >> 4)), Math.abs(region.getCenter().z - (z >> 4))) > radius) return null;
			}
			return chunks.computeIfAbsent(ChunkPos.asLong(x >> 4, z >> 4), ignored -> level.getChunk(x >> 4, z >> 4));
		}

		private long volume(int x, int y, int z) {
			long key = BlockPos.asLong(x, y, z);
			if (!volumes.containsKey(key)) {
				ChunkAccess owner = neighbor(x, z, false);
				long mask = owner == null || y < MinecraftAccess.minY(level) ? QuarterMask.FULL : 0;
				if (owner != null && y >= MinecraftAccess.minY(level) && y < MinecraftAccess.maxYExclusive(level))
					mask = StreamsRefinement.volume(owner, sample.set(x, y, z), owner.getBlockState(sample));
				volumes.put(key, mask);
			}
			return volumes.get(key);
		}

		private double height(int x, int z) {
			long key = ChunkPos.asLong(x, z);
			if (heights.containsKey(key)) return heights.get(key);
			ChunkAccess chunk = neighbor(x, z, false);
			double result = Double.NaN;
			if (chunk != null) {
				int top = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, x, z);
				for (int y = Math.min(top, MinecraftAccess.maxYExclusive(chunk) - 1); y >= MinecraftAccess.minY(chunk); y--) {
					BlockState state = chunk.getBlockState(sample.set(x, y, z));
					if (!OctantBlocks.isGround(state)) continue;
					// Tilted stones have independent geometry and must never become a bank height field.
					if (TerrainStorage.bodyCells(chunk, x, y, z) != 0) break;
					long mask = volume(x, y, z);
					if (mask == 0) continue;
					if (!QuarterMask.isHeightField(mask)) break;
					BlockState above = chunk.getBlockState(sample.set(x, y + 1, z));
					if (!OctantBlocks.isGround(above) && !above.getCollisionShape(chunk, sample).isEmpty()) supports.add(key);
					double sum = 0;
					for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) {
						int h = QuarterMask.height(mask, qx, qz);
						if (h == 0) h = QuarterMask.height(volume(x, y - 1, z), qx, qz) - 4;
						sum += y + h / 4.0;
					}
					result = sum / 16;
					break;
				}
			}
			heights.put(key, result);
			return result;
		}

		private double[] profile(int x, int z, double width) {
			return profiles.computeIfAbsent(ChunkPos.asLong(x, z), ignored -> new double[]{
					StreamsBankSurface.corner(this::height, x, z, width), StreamsBankSurface.corner(this::height, x + 1, z, width),
					StreamsBankSurface.corner(this::height, x, z + 1, width), StreamsBankSurface.corner(this::height, x + 1, z + 1, width)});
		}

		private Map<ChunkAccess, BitSet> candidates() {
			Map<ChunkAccess, BitSet> result = new IdentityHashMap<>();
			// The exposed bank can be in a column the carver never writes. Include a
			// two-block halo at every changed height, including across chunk borders.
			for (var entry : writes.entrySet()) {
				ChunkAccess owner = entry.getKey();
				for (int index = entry.getValue().nextSetBit(0); index >= 0; index = entry.getValue().nextSetBit(index + 1)) {
					int x = owner.getPos().getMinBlockX() + (index & 15), y = MinecraftAccess.minY(owner) + (index >> 8);
					int z = owner.getPos().getMinBlockZ() + (index >> 4 & 15);
					int radius = banks ? 2 : 1;
					for (int dz = -radius; dz <= radius; dz++) for (int dx = -radius; dx <= radius; dx++) {
						ChunkAccess chunk = neighbor(x + dx, z + dz, true);
						if (chunk != null) for (int dy = -1; dy <= 1; dy++) mark(result, chunk, x + dx, y + dy, z + dz);
					}
				}
			}
			return result;
		}

		/** Resolve cuts against their final neighbours before committing, including already generated banks. */
		private void connect(Map<ChunkAccess, List<Change>> changes) {
			Long2ObjectOpenHashMap<Change> planned = new Long2ObjectOpenHashMap<>();
			LongArrayFIFOQueue queue = new LongArrayFIFOQueue();
			for (var group : changes.values()) for (Change change : group) {
				planned.put(change.pos.asLong(), change);
				queue.enqueue(change.pos.asLong());
				for (Direction side : Direction.values()) queue.enqueue(change.pos.relative(side).asLong());
			}
			long[] stencil = new long[27];
			while (!queue.isEmpty()) {
				long key = queue.dequeueLong();
				int x = BlockPos.getX(key), y = BlockPos.getY(key), z = BlockPos.getZ(key);
				if (y < MinecraftAccess.minY(level) || y >= MinecraftAccess.maxYExclusive(level)) continue;
				ChunkAccess chunk = neighbor(x, z, true);
				if (chunk == null) continue;
				Change change = planned.get(key);
				BlockState state = change == null ? chunk.getBlockState(sample.set(x, y, z)) : change.state;
				if (!OctantBlocks.isGround(state) || TerrainStorage.bodyCells(chunk, x, y, z) != 0) continue;
				long source = plannedVolume(planned, x, y, z);
				if (source == 0) continue;
				stencil[StreamsSurface.index(0, 0, 0)] = source;
				for (Direction side : Direction.values()) stencil[StreamsSurface.index(side.getStepX(), side.getStepY(), side.getStepZ())]
						= plannedVolume(planned, x + side.getStepX(), y + side.getStepY(), z + side.getStepZ());
				long held = StreamsSurface.connected(stencil);
				if (held == source) continue;
				long mask = held;
				Block base = state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base()
						: state.getBlock();
				BlockState next = mask == 0 ? state.getFluidState().createLegacyBlock()
						: OctantBlocks.carrierOf(base).state(state.getFluidState().isSource());
				BlockPos pos = new BlockPos(x, y, z);
				planned.put(key, new Change(pos, next, mask));
				// Removal is monotone. Revisit affected neighbours until the final masks agree,
				// regardless of queue order; a neighbouring feature may already have finished.
				for (Direction side : Direction.values()) queue.enqueue(pos.relative(side).asLong());
			}
			changes.clear();
			for (Change change : planned.values()) {
				ChunkAccess chunk = neighbor(change.pos.getX(), change.pos.getZ(), true);
				changes.computeIfAbsent(chunk, ignored -> new ArrayList<>()).add(change);
			}
		}

		private long plannedVolume(Long2ObjectOpenHashMap<Change> planned, int x, int y, int z) {
			Change change = planned.get(BlockPos.asLong(x, y, z));
			return change == null ? volume(x, y, z) : change.mask;
		}

		private void refine() {
			if (writes.isEmpty()) {
				if (preserved > 0 && DevFlags.streamsTest())
					Microvoxel.LOGGER.info("[streams] {}: {} shape-preserving material writes, no terrain cuts", feature, preserved);
				return;
			}
			TerrainSettings settings = MicrovoxelConfig.terrain();
			double width = settings.superSmooth() ? 1 : settings.stepWidth();
			if (width <= 0) return;
			// Compute all replacements before writes: sampling must not depend on traversal order.
			Map<ChunkAccess, List<Change>> changes = new IdentityHashMap<>();
			long[] stencil = new long[27];
			int partials = 0, walls = 0, wetBlocks = 0, removed = 0;
			for (var entry : candidates().entrySet()) {
				ChunkAccess chunk = entry.getKey();
				for (int index = entry.getValue().nextSetBit(0); index >= 0; index = entry.getValue().nextSetBit(index + 1)) {
					int x = chunk.getPos().getMinBlockX() + (index & 15), y = MinecraftAccess.minY(chunk) + (index >> 8);
					int z = chunk.getPos().getMinBlockZ() + (index >> 4 & 15);
					BlockState old = chunk.getBlockState(sample.set(x, y, z));
					if (!OctantBlocks.isGround(old) || old.hasBlockEntity() || TerrainStorage.bodyCells(chunk, x, y, z) != 0) continue;
					Block base = old.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base() : old.getBlock();
					if (!OctantBlocks.isTerrain(base)) continue;
					long source = volume(x, y, z);
					BlockState above = y + 1 < MinecraftAccess.maxYExclusive(chunk) ? chunk.getBlockState(sample.set(x, y + 1, z)) : null;
					if (above != null && !OctantBlocks.isGround(above) && !above.getCollisionShape(chunk, sample.set(x, y + 1, z)).isEmpty()) continue;
					boolean wet = old.getFluidState().is(FluidTags.WATER) && old.getFluidState().isSource()
							|| above != null && above.getFluidState().is(FluidTags.WATER) && above.getFluidState().isSource();
					for (int dy = -1; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++)
						stencil[StreamsSurface.index(dx, dy, dz)] = volume(x + dx, y + dy, z + dz);
					long mask = StreamsSurface.mask(stencil, QUARTERS, width);
					if (banks) {
						double[] bank = profile(x, z, width);
						if (!supports.contains(ChunkPos.asLong(x, z))) mask = StreamsBankSurface.mask(bank, y, QUARTERS, mask);
					}
					if (mask == source) continue;
					BlockState state = mask == 0 ? (wet ? net.minecraft.world.level.block.Blocks.WATER : net.minecraft.world.level.block.Blocks.AIR).defaultBlockState()
							: OctantBlocks.carrierOf(base).state(wet);
					changes.computeIfAbsent(chunk, ignored -> new ArrayList<>()).add(new Change(new BlockPos(x, y, z), state, mask));
				}
			}
			connect(changes);
			for (var entry : changes.entrySet()) {
				ChunkAccess chunk = entry.getKey();
				TerrainStorage.beginBatch(chunk);
				try {
					for (Change change : entry.getValue()) {
						if (change.mask == 0) removed++; else partials++;
						if (change.pos.getY() < chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, change.pos.getX(), change.pos.getZ())) walls++;
						if (!change.state.getFluidState().isEmpty()) wetBlocks++;
						dev.microvoxel.MinecraftAccess.setBlockState(chunk, change.pos, change.state);
						if (change.mask != 0) TerrainStorage.set(chunk, change.pos.getX(), change.pos.getY(), change.pos.getZ(), change.mask);
						if (!change.state.getFluidState().isEmpty()) chunk.markPosForPostprocessing(change.pos);
					}
				} finally { TerrainStorage.endBatch(chunk); }
			}
			if (partials > 0 && (DevFlags.streamsTest() || ANNOUNCED.compareAndSet(false, true)))
				Microvoxel.LOGGER.info("[streams] {} at {}: {} partial blocks, {} removed, {} below surface, {} waterlogged, {} material shapes preserved",
						feature, level instanceof WorldGenRegion region ? region.getCenter() : "level", partials, removed, walls, wetBlocks, preserved);
		}
	}
}
