package dev.microvoxel.worldgen.cave;

import dev.microvoxel.MinecraftAccess;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.SharedColumnBitGrid;
import dev.microvoxel.worldgen.cave.SubmergedPassage.Point;
import dev.microvoxel.worldgen.cliff.CliffRelief;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * {@link SqueezePassage Squeezes} from the surface down into dry caves, found from immutable base columns. At most
 * one begins in a tile, where ground above the sea has a cave in reach below it: in about one tile in four or five
 * on land. Writes only the current chunk.
 */
public final class SqueezeCaves {
	static final int TILE = 64;
	/** Farthest a passage reaches from its entrance: the farthest cave, a bend out and the width of the passage. */
	private static final int REACH = 48;
	private static final int[] RINGS = { 18, 24, 30, 36 };
	/** Deepest a cave is under its entrance. */
	private static final int DEPTH = 36;
	private static final Map<NoiseBasedChunkGenerator, SqueezeCaves> ALL = Collections.synchronizedMap(new WeakHashMap<>());
	private final NoiseBasedChunkGenerator generator;
	private volatile Sampler sampler;
	/** Told why a tile has no passage, for the development probe; none in play. */
	public static volatile java.util.function.Consumer<String> audit;
	private static void reject(String why) { var a = audit; if (a != null) a.accept(why); }

	private SqueezeCaves(NoiseBasedChunkGenerator generator) { this.generator = generator; }
	public static SqueezeCaves of(NoiseBasedChunkGenerator generator) { return ALL.computeIfAbsent(generator, SqueezeCaves::new); }

	public void apply(WorldGenRegion region, RandomState random, long seed, ChunkAccess chunk) {
		var settings = MicrovoxelConfig.terrain();
		if (!settings.enabled() || !settings.caves() || region.getLevel().dimension() != Level.OVERWORLD
				|| !DevFlags.surfacePassages()) return;
		List<SqueezePassage.Plan> plans = plans(random, chunk, seed, region.getSeaLevel(), chunk.getPos().x, chunk.getPos().z);
		if (plans.isEmpty()) return;
		TerrainStorage.beginBatch(chunk);
		try {
			for (var plan : plans) carve(chunk, plan);
		} finally { TerrainStorage.endBatch(chunk); }
	}

	/** The passages that reach into a chunk. */
	public List<SqueezePassage.Plan> plans(RandomState random, LevelHeightAccessor height, long seed, int sea, int chunkX, int chunkZ) {
		Sampler s = sampler(random, height, seed, sea);
		int wx = chunkX * 16, wz = chunkZ * 16;
		List<SqueezePassage.Plan> result = new ArrayList<>();
		// An entrance is at least 8 blocks into its tile.
		for (int x = Math.floorDiv(wx - TILE + 8 - REACH, TILE); x <= Math.floorDiv(wx + 16 + REACH - 8, TILE); x++)
			for (int z = Math.floorDiv(wz - TILE + 8 - REACH, TILE); z <= Math.floorDiv(wz + 16 + REACH - 8, TILE); z++) {
				var plan = s.plan(x, z);
				if (plan.isPresent() && plan.get().intersects(wx, wz)) result.add(plan.get());
			}
		return result;
	}

	/** The passage whose entrance is nearest a place, within that many tiles of it. */
	public Optional<SqueezePassage.Plan> nearest(RandomState random, LevelHeightAccessor height, long seed, int sea, int x, int z, int tiles) {
		Sampler s = sampler(random, height, seed, sea);
		SqueezePassage.Plan best = null;
		int tx = Math.floorDiv(x, TILE), tz = Math.floorDiv(z, TILE);
		for (int dx = -tiles; dx <= tiles; dx++) for (int dz = -tiles; dz <= tiles; dz++) {
			var plan = s.plan(tx + dx, tz + dz);
			if (plan.isPresent() && (best == null || distance(plan.get(), x, z) < distance(best, x, z))) best = plan.get();
		}
		return Optional.ofNullable(best);
	}
	private static double distance(SqueezePassage.Plan plan, int x, int z) { return Math.hypot(plan.entrance().x() - x, plan.entrance().z() - z); }

	private Sampler sampler(RandomState random, LevelHeightAccessor height, long seed, int sea) {
		Sampler s = sampler;
		if (s == null || s.random != random) synchronized (this) {
			if (sampler == null || sampler.random != random) sampler = new Sampler(random, height, seed, sea);
			s = sampler;
		}
		return s;
	}

	static void carve(ChunkAccess chunk, SqueezePassage.Plan plan) {
		int wx = chunk.getPos().getMinBlockX(), wz = chunk.getPos().getMinBlockZ();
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
					// Air is already open; structures, ores, fluids and what is not ground keep theirs.
					if (before.isAir() || !before.getFluidState().isEmpty() || !ground(before)) continue;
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
			long old = before.getBlock() instanceof TerrainCarrierBlock ? TerrainStorage.mask(chunk, x, y, z)
					: QuarterMask.FULL;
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
			// As in the flooded passages, one only grazed stays whole, which the clearance keeps out of the body's way.
			if (lost == 0 || mask == QuarterMask.FULL) continue;
			pos.set(x, y, z);
			dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, mask == 0 ? Blocks.AIR.defaultBlockState() : OctantBlocks.carrierOf(base(before)).state(false));
			TerrainStorage.set(chunk, x, y, z, mask);
			TerrainStorage.setFine(chunk, x, y, z, TerrainFine.of(layers, 0));
		}
	}
	private static Block base(BlockState s) {
		return s.getBlock() instanceof TerrainCarrierBlock b ? b.base() : s.getBlock();
	}
	/** Rock, and the soil, sand and snow over it, that a passage is cut through. */
	private static boolean ground(BlockState state) {
		Block b = base(state);
		return OctantBlocks.carrierOf(b) != null && b != Blocks.ICE && b != Blocks.PACKED_ICE && b != Blocks.BLUE_ICE && b != Blocks.POWDER_SNOW;
	}
	/** What base columns are made of where a passage can go: all of their rock, before any surface is laid over it. */
	private static boolean rock(BlockState state) {
		Block b = state.getBlock();
		return b == Blocks.STONE || b == Blocks.DEEPSLATE || b == Blocks.GRANITE || b == Blocks.DIORITE || b == Blocks.ANDESITE
				|| b == Blocks.TUFF || b == Blocks.CALCITE || b == Blocks.SANDSTONE || b == Blocks.RED_SANDSTONE;
	}

	private final class Sampler {
		final RandomState random;
		final LevelHeightAccessor height;
		final long seed;
		final int sea;
		final SharedColumnBitGrid grid;
		final int cellWidth;
		final int cellHeight;
		/** Whole noise cells from 42 under the ground to 8 over it, which all a passage and its cave are within. */
		final int band;
		final Map<Long, Optional<SqueezePassage.Plan>> plans = new ConcurrentHashMap<>();
		Sampler(RandomState random, LevelHeightAccessor height, long seed, int sea) {
			this.random = random; this.seed = seed; this.sea = sea;
			this.height = LevelHeightAccessor.create(MinecraftAccess.minY(height), height.getHeight());
			this.grid = SharedColumnBitGrid.of(generator, random);
			this.cellWidth = grid.cellWidth();
			this.cellHeight = grid.cellHeight();
			this.band = ((42 + 8) + cellHeight - 1) / cellHeight * cellHeight + cellHeight;
		}
		/** The lowest of the whole noise cells that a passage from ground at that height is within. */
		int low(int top) {
			int low = Math.floorDiv(top - 42, cellHeight) * cellHeight;
			return Math.max(MinecraftAccess.minY(height), Math.min(low, Math.floorDiv(MinecraftAccess.maxYExclusive(height) - band, cellHeight) * cellHeight));
		}
		/** A 2-bit packed base cell within the noise cells from {@code low} up, reusing water-cave cells when covered. */
		SharedColumnBitGrid.BitCell cell(int x, int z, int low) {
			int high = Math.min(MinecraftAccess.maxYExclusive(height), low + band);
			return grid.cell(x, z, low, high - low, true);
		}
		Optional<SqueezePassage.Plan> plan(int tx, int tz) {
			if (plans.size() > 4096) plans.clear();
			return plans.computeIfAbsent((long) tx << 32 | tz & 0xffffffffL, key -> {
				// Places under water cost little to pass over; those on land, a search for a cave.
				for (int k = 0, searched = 0; k < 8 && searched < 3; k++) {
					long salt = CliffRelief.hash(tx, k, tz, seed ^ 0x5157EE2EL);
					int ex = tx * TILE + 8 + (int) (SubmergedPassage.unit(CliffRelief.hash(salt, 1, 0, 0)) * (TILE - 16));
					int ez = tz * TILE + 8 + (int) (SubmergedPassage.unit(CliffRelief.hash(salt, 2, 0, 0)) * (TILE - 16));
					int top = generator.getBaseHeight(ex, ez, Heightmap.Types.WORLD_SURFACE_WG, height, random) - 1;
					// Solid ground above the sea, not under water.
					if (top <= sea) { reject("sea"); continue; }
					int low = low(top);
					int topKind = cell(ex, ez, low).kind(ex, top, ez);
					if (topKind != SharedColumnBitGrid.KIND_ROCK) { reject("not rock: kind=" + topKind); continue; }
					searched++;
					var cave = cave(ex, top, ez, low, salt);
					if (cave == null) continue;
					// The floor starts a little into the ground, so that the passage opens out of it.
					var plan = SqueezePassage.connect(new Point(ex + .5, top - .2, ez + .5), cave, salt);
					if (plan == null) { reject("no route"); continue; }
					if (valid(plan, low)) { reject("ok"); return Optional.of(plan); }
				}
				return Optional.empty();
			});
		}
		/**
		 * The floor of a dry cave in reach of an entrance: around it, from 8 blocks down to as deep as a passage
		 * winding there can descend, at least three blocks high and more than a block across, under rock. Looks in
		 * whole noise cells about rings around it, whose columns are all worked out together.
		 */
		Point cave(int ex, int top, int ez, int low, long salt) {
			Point best = null;
			boolean air = false, roofed = false;
			double score = Double.POSITIVE_INFINITY, turn = SubmergedPassage.unit(CliffRelief.hash(salt, 3, 0, 0)) * Math.PI * 2;
			var cells = new LongOpenHashSet();
			// Nearer caves first, which are found with fewer columns worked out.
			for (int ring = 0; ring < RINGS.length && best == null; ring++) for (int a = 0, r = RINGS[ring], count = r / 4; a < count; a++) {
				double angle = turn + (a + .5 * ring) * 2 * Math.PI / count;
				int cx = Math.floorDiv(ex + (int) Math.round(r * Math.cos(angle)), cellWidth), cz = Math.floorDiv(ez + (int) Math.round(r * Math.sin(angle)), cellWidth);
				if (!cells.add((long) cx << 32 | cz & 0xffffffffL)) continue;
				SharedColumnBitGrid.BitCell c = cell(cx * cellWidth, cz * cellWidth, low);
				// The columns within the cell, whose neighbours are too.
				for (int i = 1; i < cellWidth - 1; i++) for (int j = 1; j < cellWidth - 1; j++) {
					int x = cx * cellWidth + i, z = cz * cellWidth + j;
					double distance = Math.hypot(x - ex, z - ez);
					int high = top - 8, deepest = Math.max(MinecraftAccess.minY(height) + 8, top - (int) Math.min(distance * .75, DEPTH));
					if (deepest > high) continue;
					for (int y = high; y >= deepest; y--) {
						if (c.kind(x, y, z) != SharedColumnBitGrid.KIND_AIR
								|| c.kind(x, y + 1, z) != SharedColumnBitGrid.KIND_AIR
								|| c.kind(x, y + 2, z) != SharedColumnBitGrid.KIND_AIR
								|| c.kind(x, y - 1, z) != SharedColumnBitGrid.KIND_ROCK) continue;
						air = true;
						boolean roof = false;
						for (int up = 3; up <= 12 && !roof; up++) {
							int k = c.kind(x, y + up, z);
							if (k == SharedColumnBitGrid.KIND_ROCK) roof = true;
							else if (k != SharedColumnBitGrid.KIND_AIR) break;
						}
						// Open to the sky, lower ground than the entrance: a cave may yet be under it.
						if (!roof) continue;
						roofed = true;
						// Across one way or the other (neighbors lie inside the same cell!).
						boolean wide = (c.kind(x + 1, y, z) == SharedColumnBitGrid.KIND_AIR && c.kind(x + 1, y + 1, z) == SharedColumnBitGrid.KIND_AIR
								&& c.kind(x - 1, y, z) == SharedColumnBitGrid.KIND_AIR && c.kind(x - 1, y + 1, z) == SharedColumnBitGrid.KIND_AIR)
								|| (c.kind(x, y, z + 1) == SharedColumnBitGrid.KIND_AIR && c.kind(x, y + 1, z + 1) == SharedColumnBitGrid.KIND_AIR
								&& c.kind(x, y, z - 1) == SharedColumnBitGrid.KIND_AIR && c.kind(x, y + 1, z - 1) == SharedColumnBitGrid.KIND_AIR);
						if (wide) {
							double candidate = Math.abs(top - y - .5 * distance) + 4 * SubmergedPassage.unit(CliffRelief.hash(x, y, z, salt));
							if (candidate < score) { score = candidate; best = new Point(x + .5, y, z + .5); }
						}
						// Only the highest floor of a column, which a passage meets first.
						break;
					}
				}
			}
			if (best == null) reject(!air ? "cave: none" : !roofed ? "cave: no roof" : "cave: narrow");
			return best;
		}
		/**
		 * Only rock and air about it, never water or lava, ore or a structure; under at least two blocks of rock
		 * after its entrance four times in five, and open over its floor only one time in ten, so that it does not open out into a valley or a big cave.
		 */
		boolean valid(SqueezePassage.Plan plan, int low) {
			if (plan.minY() < MinecraftAccess.minY(height) + 4 || plan.maxY() > MinecraftAccess.maxYExclusive(height) - 2) { reject("height"); return false; }
			var checked = new LongOpenHashSet();
			int covered = 0, open = 0, inside = 0;
			for (var section : plan.sections()) {
				var p = section.floor();
				double side = Math.max(section.width() * 1.12 + .28, .9) + .6, top = Math.max(section.height() + .22, SqueezePassage.HEADROOM) + .6;
				for (int x = (int) Math.floor(p.x() - side); x <= Math.floor(p.x() + side); x++)
					for (int z = (int) Math.floor(p.z() - side); z <= Math.floor(p.z() + side); z++) {
						SharedColumnBitGrid.BitCell c = cell(x, z, low);
						for (int y = (int) Math.floor(p.y() - .6); y <= Math.floor(p.y() + top); y++) {
							if (!checked.add(BlockPos.asLong(x, y, z))) continue;
							int k = c.kind(x, y, z);
							if (k != SharedColumnBitGrid.KIND_AIR && k != SharedColumnBitGrid.KIND_ROCK) { reject("material: kind=" + k); return false; }
						}
					}
				if (section.along() < 5 || section.along() > plan.length() - 3) continue;
				inside++;
				int pcx = (int) Math.floor(p.x()), pcz = (int) Math.floor(p.z());
				SharedColumnBitGrid.BitCell c = cell(pcx, pcz, low);
				int roof = (int) Math.ceil(p.y() + section.height() + .22);
				if (c.kind(pcx, roof, pcz) == SharedColumnBitGrid.KIND_ROCK && c.kind(pcx, roof + 1, pcz) == SharedColumnBitGrid.KIND_ROCK) covered++;
				if (c.kind(pcx, (int) Math.floor(p.y() + .6), pcz) == SharedColumnBitGrid.KIND_AIR) open++;
			}
			boolean ok = inside > 0 && covered >= inside * .8 && open <= inside * .1;
			if (!ok) reject(covered < inside * .8 ? "uncovered " + (10 * covered / Math.max(1, inside)) : "open " + (10 * open / Math.max(1, inside)));
			return ok;
		}
	}
}
