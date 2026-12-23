package dev.microvoxel.worldgen.water;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.cave.SubmergedPassage;
import dev.microvoxel.worldgen.cliff.CliffRelief;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/** Frozen pre-0.2.37 sampler for distribution audits; fullColumns also checks the pre-0.2.36 height range. */
public final class WaterCaveReference {
	public record Event(ChunkAccess chunk, SubmergedPassage.Plan plan, int removedEighths) { }
	private record Key(int x, int y, int z, int direction) { }
	private static final int[][] DIRECTIONS = { {1,0,0}, {0,1,0}, {1,1,0}, {1,-1,0}, {0,0,16}, {1,0,16}, {0,1,16} };
	private final NoiseBasedChunkGenerator generator;
	private volatile Sampler sampler;
	private final boolean fullColumns;
	public WaterCaveReference(NoiseBasedChunkGenerator generator, boolean fullColumns) { this.generator = generator; this.fullColumns = fullColumns; }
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
		for (int y = sea - 16; y >= Math.max(height.getMinBuildHeight() + 12, sea - 112); y -= 16) {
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

	private static void carve(ChunkAccess chunk, SubmergedPassage.Plan plan) { WaterCaveConnections.carve(chunk, plan); }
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
		int maxY = Math.min(height.getMaxBuildHeight(), (Math.floorDiv(sea + 16, cellHeight) + 1) * cellHeight);
		maxY = Math.max(height.getMinBuildHeight() + cellHeight, maxY);
		return LevelHeightAccessor.create(height.getMinBuildHeight(), maxY - height.getMinBuildHeight());
	}

	private final class Sampler {
		final RandomState random;
		final LevelHeightAccessor height;
		final LevelHeightAccessor columnHeight;
		final long seed;
		final int sea;
		final Map<Long, NoiseColumn> columns = new LinkedHashMap<>(256, 0.75F, true);
		final Map<Key, Optional<SubmergedPassage.Node>> nodes = new ConcurrentHashMap<>();
		final Map<Key, Optional<SubmergedPassage.Plan>> edges = new ConcurrentHashMap<>();
		Sampler(RandomState random, LevelHeightAccessor height, long seed, int sea) {
			this.random = random; this.height = height; this.seed = seed; this.sea = sea;
			this.columnHeight = fullColumns ? height : columnHeight(generator, height, sea);
		}
		NoiseColumn column(int x, int z) {
			long key = (long) x << 32 | z & 0xffffffffL;
			synchronized (columns) { NoiseColumn cached = columns.get(key); if (cached != null) return cached; }
			NoiseColumn result = generator.getBaseColumn(x, z, columnHeight, random);
			synchronized (columns) {
				columns.put(key, result);
				while (columns.size() > 4096) columns.remove(columns.keySet().iterator().next());
			}
			return result;
		}
		Optional<SubmergedPassage.Node> node(int x, int y, int z) {
			if (nodes.size() > 4096) nodes.clear();
			return nodes.computeIfAbsent(new Key(x, y, z, -1), key -> {
				SubmergedPassage.Node best = null;
				double score = Double.POSITIVE_INFINITY;
				int preferred=y+(int)Math.floorMod(CliffRelief.hash(x,y,z,seed),11)-5;
				for (int dx = 4; dx <= 28; dx += 6) for (int dz = 4; dz <= 28; dz += 6) {
					int px = x * 32 + dx, pz = z * 32 + dz;
					NoiseColumn c = column(px, pz);
					for(int py=y-6;py<=y+6;py++) {
					if(py<height.getMinBuildHeight()+6 || py>sea-4) continue;
					if (!c.getBlock(py - 1).is(Blocks.WATER) || !c.getBlock(py).is(Blocks.WATER) || !c.getBlock(py + 1).is(Blocks.WATER)) continue;
					boolean roof = false;
					for (int up = 2; up <= 20; up++) {
						BlockState state = c.getBlock(py + up);
						if (rock(state)) { roof = true; break; }
						if (!state.is(Blocks.WATER)) break;
					}
					if (!roof) continue;
					boolean wide = true;
					for (int[] off : new int[][]{{1,0},{-1,0},{0,1},{0,-1}}) {
						if (!column(px + off[0], pz + off[1]).getBlock(py).is(Blocks.WATER)) { wide = false; break; }
					}
					if (!wide) continue;
					double candidate = Math.hypot(dx - 16, dz - 16)*.3 + Math.abs(py-preferred)
							+ ((CliffRelief.hash(px, py, pz, seed) >>> 11) * 0x1.0p-53);
					if (candidate < score) { best = new SubmergedPassage.Node(x, z, py, px + 0.5, pz + 0.5); score = candidate; }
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
				if(plan.minY()<height.getMinBuildHeight()+3 || plan.maxY()>sea-2) return Optional.empty();
				var checked = new HashSet<Long>();
				int solid = 0;
				for (var section:plan.sections()) {
					var p=section.center(); var e=section.extent();
					if (rock(column((int)Math.floor(p.x()),(int)Math.floor(p.z())).getBlock((int)Math.floor(p.y())))) solid++;
					for(int x=(int)Math.floor(p.x()-e.x()-.6);x<=Math.floor(p.x()+e.x()+.6);x++) {
						for(int z=(int)Math.floor(p.z()-e.z()-.6);z<=Math.floor(p.z()+e.z()+.6);z++) {
							NoiseColumn c=column(x,z);
							for(int y=(int)Math.floor(p.y()-e.y()-.6);y<=Math.floor(p.y()+e.y()+.6);y++) {
								if(checked.add(BlockPos.asLong(x,y,z)) && !safe(c.getBlock(y))) return Optional.empty();
							}
						}
					}
				}
				return solid >= 8 ? Optional.of(plan) : Optional.empty();
			});
		}
	}
}
