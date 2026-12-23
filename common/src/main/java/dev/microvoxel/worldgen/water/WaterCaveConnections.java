package dev.microvoxel.worldgen.water;

import dev.microvoxel.MinecraftAccess;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.SharedColumnBitGrid;
import dev.microvoxel.worldgen.WorldgenProbes;
import dev.microvoxel.worldgen.cave.SubmergedPassage;
import dev.microvoxel.worldgen.cliff.CliffRelief;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/** Connects naturally flooded caves using immutable base columns; writes only the current chunk. */
public final class WaterCaveConnections {
	public record Event(ChunkAccess chunk, SubmergedPassage.Plan plan, int removedEighths) { }
	private record Key(int x, int y, int z, int direction) { }
	private static final int[][] DIRECTIONS = { {1,0,0}, {0,1,0}, {1,1,0}, {1,-1,0}, {0,0,16}, {1,0,16}, {0,1,16} };
	private static final int[][] NEIGHBORS = {{1,0},{-1,0},{0,1},{0,-1}};
	private final NoiseBasedChunkGenerator generator;
	private volatile Sampler sampler;
	public record SamplingStats(long requests, long hits, long grids, long evictions, int cachedGrids, int cacheCapacity) { }
	public SamplingStats samplingStats() {
		Sampler s = sampler;
		if (s == null) return new SamplingStats(0, 0, 0, 0, 0, 0);
		SharedColumnBitGrid g = s.grid;
		return new SamplingStats(g.requests.sum(), g.hits.sum(), g.grids.sum(), g.evictions.sum(), g.cachedGrids(), g.cacheCapacity());
	}
	public WaterCaveConnections(NoiseBasedChunkGenerator generator) { this.generator = generator; }
	public String diagnostics() {
		Sampler s = sampler;
		return s == null ? "unused" : "nodes=" + s.nodes.size() + " flooded=" + s.nodes.values().stream().filter(Optional::isPresent).count()
				+ " edges=" + s.edges.size() + " accepted=" + s.edges.values().stream().filter(Optional::isPresent).count();
	}

	public void apply(WorldGenRegion region, RandomState random, long seed, ChunkAccess chunk) {
		var settings = MicrovoxelConfig.terrain();
		if (!settings.enabled() || !settings.caves() || region.getLevel().dimension() != Level.OVERWORLD
				|| !DevFlags.waterPassages()) return;
		List<SubmergedPassage.Plan> plans = plans(random, chunk, seed, region.getSeaLevel(), chunk.getPos().x, chunk.getPos().z);
		if (plans.isEmpty()) return;
		TerrainStorage.beginBatch(chunk);
		try {
			for (var plan : plans) carve(chunk, plan);
		} finally { TerrainStorage.endBatch(chunk); }
	}

	/** Also used by development audits to find the same natural routes without modifying terrain. */
	public List<SubmergedPassage.Plan> plans(RandomState random, LevelHeightAccessor height, long seed, int sea, int chunkX, int chunkZ) {
		Sampler s = sampler;
		if (s == null || s.random != random) synchronized (this) {
			if (sampler == null || sampler.random != random) sampler = new Sampler(random, height, seed, sea);
			s = sampler;
		}
		int wx=chunkX*16,wz=chunkZ*16;
		List<SubmergedPassage.Plan> result = new ArrayList<>();
		for (int y = sea - 16; y >= Math.max(MinecraftAccess.minY(height) + 12, sea - 112); y -= 16) {
			// Include ribbons that bend out of their endpoint tiles, including across a negative-coordinate seam.
			for(int x=Math.floorDiv(wx-40,32);x<=Math.floorDiv(wx+24,32);x++)
				for(int z=Math.floorDiv(wz-40,32);z<=Math.floorDiv(wz+56,32);z++) {
				for (int d = 0; d < DIRECTIONS.length; d++) {
					int ex = x + DIRECTIONS[d][0], ez = z + DIRECTIONS[d][1];
					// Cheap tile bounds before sampling any columns.
					if ((Math.min(x, ex) * 32 - 8) > wx + 16 || (Math.max(x, ex) * 32 + 40) < wx
							|| (Math.min(z, ez) * 32 - 8) > wz + 16 || (Math.max(z, ez) * 32 + 40) < wz) continue;
					var plan = s.edge(new Key(x, y, z, d));
					if (plan.isPresent() && plan.get().intersects(wx, wz)) result.add(plan.get());
				}
			}
		}
		return result;
	}

	static void carve(ChunkAccess chunk, SubmergedPassage.Plan plan) {
		int removed = 0, wx = chunk.getPos().getMinBlockX(), wz = chunk.getPos().getMinBlockZ();
		int minY = Math.max(MinecraftAccess.minY(chunk) + 1, (int) Math.floor(plan.minY()));
		int maxY = Math.min(MinecraftAccess.maxYExclusive(chunk) - 1, (int) Math.ceil(plan.maxY()));
		int minX = Math.max(wx, (int) Math.floor(plan.minX())), maxX = Math.min(wx + 16, (int) Math.ceil(plan.maxX()));
		int minZ = Math.max(wz, (int) Math.floor(plan.minZ())), maxZ = Math.min(wz + 16, (int) Math.ceil(plan.maxZ()));
		if (minX >= maxX || minY >= maxY || minZ >= maxZ) return;

		int cap = (maxX - minX) * (maxZ - minZ) * (maxY - minY);
		int[] coords = new int[cap * 3];
		BlockState[] candidates = new BlockState[cap];
		int count = 0;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int x = minX; x < maxX; x++) {
			for (int z = minZ; z < maxZ; z++) {
				for (int y = minY; y < maxY; y++) {
					pos.set(x, y, z);
					BlockState before = chunk.getBlockState(pos);
					if (before.is(Blocks.WATER)) continue;
					if (!rock(before) && !before.isAir()) continue; // Structures, ores and non-terrain features retain ownership.
					int cOff = count * 3;
					coords[cOff] = x;
					coords[cOff + 1] = y;
					coords[cOff + 2] = z;
					candidates[count++] = before;
				}
			}
		}
		if (count == 0) return;

		long[] cutBatch = new long[count * TerrainFine.SIZE];
		int[] hitIdx = new int[count];
		int hits = plan.fineBatch(coords, count, cutBatch, hitIdx);
		if (hits == 0) return;

		long[] layers = new long[TerrainFine.SIZE];
		for (int h = 0; h < hits; h++) {
			int b = hitIdx[h];
			int cOff = b * 3;
			int x = coords[cOff], y = coords[cOff + 1], z = coords[cOff + 2];
			BlockState before = candidates[b];
			Block material = base(before);
			long old = before.isAir() ? 0L : before.getBlock() instanceof TerrainCarrierBlock
					? TerrainStorage.mask(chunk, x, y, z) : QuarterMask.FULL;
			TerrainFine had = before.getBlock() instanceof TerrainCarrierBlock ? TerrainStorage.fine(chunk, x, y, z) : null;
			TerrainFine.whole(old, layers, 0);
			int cutBase = h * TerrainFine.SIZE;
			int lost = 0;
			for (int layer = 0; layer < TerrainFine.SIZE; layer++) {
				if (had != null && had.fits(old)) layers[layer] = had.layer(layer);
				long cut = cutBatch[cutBase + layer];
				lost += Long.bitCount(layers[layer] & cut);
				layers[layer] &= ~cut;
			}
			long mask = TerrainFine.coarse(layers, 0);
			// A carrier's mask is never all of its cells where it is sent: one only grazed stays whole, which
			// the clearance keeps out of the body's way.
			if (lost == 0 && !before.isAir() || mask == QuarterMask.FULL) continue;
			removed += lost;
			// Every quarter cell that any eighth is left of is the rock's, which is as solid as its eighths.
			TerrainFine fine = TerrainFine.of(layers, 0);
			pos.set(x, y, z);
			dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, mask == 0 ? Blocks.WATER.defaultBlockState() : OctantBlocks.carrierOf(material).state(true));
			TerrainStorage.set(chunk, x, y, z, mask);
			TerrainStorage.setFine(chunk, x, y, z, fine);
		}
		if (removed != 0) WorldgenProbes.waterPassage(new Event(chunk, plan, removed));
	}
	private static Block base(BlockState s) {
		return s.getBlock() instanceof TerrainCarrierBlock b ? b.base() : s.getBlock();
	}
	private static boolean rock(BlockState state) {
		Block b = base(state);
		return OctantBlocks.carrierOf(b) != null && (b == Blocks.STONE || b == Blocks.DEEPSLATE || b == Blocks.GRANITE
				|| b == Blocks.DIORITE || b == Blocks.ANDESITE || b == Blocks.TUFF || b == Blocks.CALCITE || b == Blocks.BASALT
				|| b == Blocks.SANDSTONE || b == Blocks.RED_SANDSTONE || b == Blocks.DRIPSTONE_BLOCK);
	}
	private static boolean safe(BlockState state) { return rock(state) || state.is(Blocks.WATER); }

	/** Retains every Y read by node roofs and accepted passage bounds, aligned to complete noise cells. */
	public static LevelHeightAccessor columnHeight(NoiseBasedChunkGenerator generator, LevelHeightAccessor height, int sea) {
		int cellHeight = generator.generatorSettings().value().noiseSettings().getCellHeight();
		// Nodes stop at sea - 4 and look up at most 20 blocks; include the sample at sea + 16.
		int maxY = Math.min(MinecraftAccess.maxYExclusive(height), (Math.floorDiv(sea + 16, cellHeight) + 1) * cellHeight);
		maxY = Math.max(MinecraftAccess.minY(height) + cellHeight, maxY);
		return LevelHeightAccessor.create(MinecraftAccess.minY(height), maxY - MinecraftAccess.minY(height));
	}

	private final class Sampler {
		final RandomState random;
		final LevelHeightAccessor height;
		final int columnMinY;
		final int columnHeightBlocks;
		final long seed;
		final int sea;
		final SharedColumnBitGrid grid;
		final Map<Key, Optional<SubmergedPassage.Node>> nodes = new ConcurrentHashMap<>();
		final Map<Key, Optional<SubmergedPassage.Plan>> edges = new ConcurrentHashMap<>();
		Sampler(RandomState random, LevelHeightAccessor height, long seed, int sea) {
			this.random = random; this.height = height; this.seed = seed; this.sea = sea;
			LevelHeightAccessor ch = columnHeight(generator, height, sea);
			this.columnMinY = MinecraftAccess.minY(ch);
			this.columnHeightBlocks = ch.getHeight();
			this.grid = SharedColumnBitGrid.of(generator, random);
			this.grid.registerWaterBand(ch);
		}
		SharedColumnBitGrid.BitCell cell(int x, int z) {
			return grid.cell(x, z, columnMinY, columnHeightBlocks, false);
		}
		Optional<SubmergedPassage.Node> node(int x, int y, int z) {
			if (nodes.size() > 4096) nodes.clear();
			return nodes.computeIfAbsent(new Key(x, y, z, -1), key -> {
				SubmergedPassage.Node best = null;
				double score = Double.POSITIVE_INFINITY;
				int preferred=y+(int)Math.floorMod(CliffRelief.hash(x,y,z,seed),11)-5;
				int low = Math.max(y - 6, MinecraftAccess.minY(height) + 6), high = Math.min(y + 6, sea - 4);
				for (int dx = 4; dx <= 28; dx += 6) for (int dz = 4; dz <= 28; dz += 6) {
					int px = x * 32 + dx, pz = z * 32 + dz;
					double horizontal = Math.hypot(dx - 16, dz - 16) * .3;
					// The random score is nonnegative, so this entire column cannot improve the winner.
					if (low > high || horizontal + Math.abs(preferred - Math.clamp(preferred, low, high)) >= score) continue;
					SharedColumnBitGrid.BitCell c = null;
					for(int py=low;py<=high;py++) {
						double candidate = horizontal + Math.abs(py-preferred)
								+ ((CliffRelief.hash(px, py, pz, seed) >>> 11) * 0x1.0p-53);
						if (candidate >= score) continue;
						if (c == null) c = cell(px, pz);
					if (c.kind(px, py - 1, pz) != SharedColumnBitGrid.KIND_WATER
							|| c.kind(px, py, pz) != SharedColumnBitGrid.KIND_WATER
							|| c.kind(px, py + 1, pz) != SharedColumnBitGrid.KIND_WATER) continue;
					boolean roof = false;
					for (int up = 2; up <= 20; up++) {
						int k = c.kind(px, py + up, pz);
						if (k == SharedColumnBitGrid.KIND_ROCK) { roof = true; break; }
						if (k != SharedColumnBitGrid.KIND_WATER) break;
					}
					if (!roof) continue;
					boolean wide = true;
					for (int[] off : NEIGHBORS) {
						int nx = px + off[0], nz = pz + off[1];
						if (cell(nx, nz).kind(nx, py, nz) != SharedColumnBitGrid.KIND_WATER) { wide = false; break; }
					}
					if (!wide) continue;
					best = new SubmergedPassage.Node(x, z, py, px + 0.5, pz + 0.5); score = candidate;
					}
				}
				return Optional.ofNullable(best);
			});
		}
		Optional<SubmergedPassage.Plan> edge(Key key) {
			if (edges.size() > 8192) edges.clear();
			return edges.computeIfAbsent(key, k -> {
				var a = node(k.x, k.y, k.z);
				var b = node(k.x + DIRECTIONS[k.direction][0], k.y+DIRECTIONS[k.direction][2], k.z + DIRECTIONS[k.direction][1]);
				if (a.isEmpty() || b.isEmpty()) return Optional.empty();
				if(a.get().center().subtract(b.get().center()).length()<8) return Optional.empty();
				var plan = SubmergedPassage.connect(a.get(), b.get(), seed);
				if(plan.minY()<MinecraftAccess.minY(height)+3 || plan.maxY()>sea-2) return Optional.empty();
				var checked = new LongOpenHashSet();
				int solid = 0;
				for (var section:plan.sections()) {
					var p=section.center(); var e=section.extent();
					int pcx = (int) Math.floor(p.x()), pcy = (int) Math.floor(p.y()), pcz = (int) Math.floor(p.z());
					if (cell(pcx, pcz).kind(pcx, pcy, pcz) == SharedColumnBitGrid.KIND_ROCK) solid++;
					for(int x=(int)Math.floor(p.x()-e.x()-.6);x<=Math.floor(p.x()+e.x()+.6);x++) {
						for(int z=(int)Math.floor(p.z()-e.z()-.6);z<=Math.floor(p.z()+e.z()+.6);z++) {
							SharedColumnBitGrid.BitCell c = cell(x, z);
							for(int y=(int)Math.floor(p.y()-e.y()-.6);y<=Math.floor(p.y()+e.y()+.6);y++) {
								if (checked.add(BlockPos.asLong(x, y, z))) {
									int kind = c.kind(x, y, z);
									if (kind != SharedColumnBitGrid.KIND_ROCK && kind != SharedColumnBitGrid.KIND_WATER) return Optional.empty();
								}
							}
						}
					}
				}
				return solid >= 8 ? Optional.of(plan) : Optional.empty();
			});
		}
	}
}
