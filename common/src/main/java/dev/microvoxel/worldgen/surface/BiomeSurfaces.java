package dev.microvoxel.worldgen.surface;

import dev.microvoxel.MinecraftAccess;
import java.util.Arrays;
import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.SurfaceSources.Snapshot;
import dev.microvoxel.terrain.storage.SurfaceSources;
import dev.microvoxel.terrain.storage.TerrainReads;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.FeatureWriter;
import dev.microvoxel.worldgen.water.BankInlets;
import dev.microvoxel.worldgen.water.ShoreDriftwood;
import dev.microvoxel.worldgen.water.ShoreNotches;
import dev.microvoxel.worldgen.water.ShorePools;
import dev.microvoxel.worldgen.water.StreamsBankSurface;
import dev.microvoxel.worldgen.water.StreamsRefinement;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.tags.FluidTags;

/** Shapes exposed natural ground before trees, plants, structures and tilted stones are placed. */
public final class BiomeSurfaces {
	private static final SurfaceRelief.Kind[] KINDS = SurfaceRelief.Kind.values();
	private BiomeSurfaces() { }

	public static boolean enabled() {
		var settings = MicrovoxelConfig.terrain();
		return settings.enabled() && settings.biomeDetails();
	}

	/** Captures all writable feature neighbors first, before any of this feature task's writes. */
	public static void prepare(WorldGenLevel level, ChunkAccess chunk, int seaLevel) {
		if (enabled() && !(chunk instanceof ImposterProtoChunk)) sources(level, chunk, seaLevel);
	}

	private record Neighborhood(Snapshot[] sources, boolean[] protectedChunks) { }
	private static Neighborhood sources(WorldGenLevel level, ChunkAccess chunk, int seaLevel) {
		Snapshot[] sources = new Snapshot[9];
		boolean[] protectedChunks = new boolean[9];
		for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
			BlockPos pos = new BlockPos((chunk.getPos().x + dx) * 16, seaLevel, (chunk.getPos().z + dz) * 16);
			ChunkAccess owner = TerrainReads.chunk(level, pos);
			if (owner != null) {
				int index = dx + 1 + 3 * (dz + 1);
				sources[index] = capture(level, owner);
				protectedChunks[index] = protectedChunk(owner);
			}
		}
		return new Neighborhood(sources, protectedChunks);
	}
	private static boolean protectedChunk(ChunkAccess chunk) {
		return chunk.getAllReferences().entrySet().stream().anyMatch(reference -> !reference.getValue().isEmpty()
				&& reference.getKey().step() == GenerationStep.Decoration.SURFACE_STRUCTURES);
	}

	public static void refine(WorldGenLevel level, ChunkAccess chunk, int seaLevel) {
		if (!enabled() || chunk instanceof ImposterProtoChunk) return;
		Neighborhood neighbors = sources(level, chunk, seaLevel);
		Snapshot[] sources = neighbors.sources();
		Snapshot source = sources[4];
		if (source == null || source.applied()) return;
		// Starts/references already exist here, but the structures' blocks have not
		// necessarily been placed yet. Keep their original foundations and entrances.
		if (neighbors.protectedChunks()[4]) {
			SurfaceSources.set(chunk, source.appliedCopy());
			return;
		}
		Field field = new Field(chunk.getPos().getMinBlockX(), chunk.getPos().getMinBlockZ(), sources, neighbors.protectedChunks(), level.getSeed(), seaLevel);
		FeatureWriter writer = new FeatureWriter(level);
		try {
			for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) shape(chunk, writer, field, source, x, z);
			for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) notch(chunk, writer, field, source, x, z);
			if (MicrovoxelConfig.terrain().trees() && DevFlags.FALLEN_LOGS > 0) driftwood(chunk, writer, field, source, level.getSeed());
			SurfaceSources.set(chunk, source.appliedCopy());
		} finally { writer.close(); }
	}

	private static void driftwood(ChunkAccess chunk, FeatureWriter writer, Field field, Snapshot source, long seed) {
		ShoreDriftwood.Log log = ShoreDriftwood.candidate(seed, Math.floorDiv(field.startX, 32), Math.floorDiv(field.startZ, 32));
		if (log == null || (int) Math.floor(log.x()) >> 4 != chunk.getPos().x || (int) Math.floor(log.z()) >> 4 != chunk.getPos().z) return;
		int x = (int) Math.floor(log.x()), z = (int) Math.floor(log.z());
		if (source.profile(x, z) != SurfaceRelief.Kind.BEACH.ordinal() || source.height(x, z) < field.seaLevel
				|| source.height(x, z) > field.seaLevel + 4 || field.waterDistance(x, z) > 6) return;
		double half = log.length() * 0.5;
		double a = ground(chunk, log.x() - log.dx() * half, log.z() - log.dz() * half, source.height(x, z));
		double b = ground(chunk, log.x() + log.dx() * half, log.z() + log.dz() * half, source.height(x, z));
		double middle = ground(chunk, log.x(), log.z(), source.height(x, z));
		if (!Double.isFinite(a + b + middle) || Math.abs(a - b) > 1 || Math.abs(middle - (a + b) * 0.5) > 0.5) return;
		// The lower half is buried; use a rigid line between two actual supports.
		a += 0.12; b += 0.12;
		int bottom = (int) Math.floor(Math.min(a, b) - log.radius()), top = (int) Math.floor(Math.max(a, b) + log.radius());
		int minX = (int) Math.floor(log.x() - half - 1), maxX = (int) Math.floor(log.x() + half + 1);
		int minZ = (int) Math.floor(log.z() - half - 1), maxZ = (int) Math.floor(log.z() + half + 1);
		if (minX < field.startX || maxX >= field.startX + 16 || minZ < field.startZ || maxZ >= field.startZ + 16) return;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int wz = minZ; wz <= maxZ; wz++) for (int wx = minX; wx <= maxX; wx++) for (int y = bottom; y <= top; y++) {
			if (log.mask(wx, y, wz, a, b) == 0) continue;
			BlockState old = chunk.getBlockState(pos.set(wx, y, wz));
			if (!(old.isAir() || old.is(Blocks.WATER) || OctantBlocks.isGround(old)) || old.hasBlockEntity()
					|| TerrainStorage.bodyCells(chunk, wx, y, wz) != 0) return;
		}
		TerrainCarrierBlock wood = OctantBlocks.woodOf(log.spruce() ? Blocks.SPRUCE_LOG : Blocks.OAK_LOG);
		for (int wz = minZ; wz <= maxZ; wz++) for (int wx = minX; wx <= maxX; wx++) for (int y = bottom; y <= top; y++) {
			long cells = log.mask(wx, y, wz, a, b);
			if (cells == 0) continue;
			BlockState old = chunk.getBlockState(pos.set(wx, y, wz));
			long before = StreamsRefinement.volume(chunk, pos, old);
			long visible = cells & ~before;
			if (Long.bitCount(visible) <= 6) continue;
			long mask = before | cells;
			// As with fallen trees, a block has one material. A deeply buried
			// portion stays sand; an exposed portion includes its immediate footing.
			if (mask == QuarterMask.FULL) mask &= ~(1L << QuarterMask.index(1, 1, 1));
			writer.set(pos, old, wood.state(old.getFluidState().is(FluidTags.WATER)), mask);
		}
	}

	private static double ground(ChunkAccess chunk, double x, double z, double reference) {
		int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
		int qx = (int) Math.floor((x - bx) * 4), qz = (int) Math.floor((z - bz) * 4);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(bx, 0, bz);
		for (int y = (int) Math.ceil(reference) + 4; y >= reference - 4; y--) {
			BlockState state = chunk.getBlockState(pos.setY(y));
			if (state.isAir() || state.is(Blocks.WATER)) continue;
			if (!OctantBlocks.isGround(state)) return Double.NaN;
			int height = QuarterMask.height(StreamsRefinement.volume(chunk, pos, state), qx, qz);
			if (height > 0) return y + height * 0.25;
		}
		return Double.NaN;
	}

	/** One immutable snapshot per chunk, shared by concurrent neighbor tasks and kept when promoted to FULL. */
	public static Snapshot capture(WorldGenLevel level, ChunkAccess chunk) {
		Snapshot known = SurfaceSources.get(chunk);
		if (known != null) return known;
		synchronized (chunk.getSection(0)) {
			known = SurfaceSources.get(chunk);
			if (known != null) return known;
			int[] heights = new int[256], water = new int[256];
			Arrays.fill(heights, SurfaceSources.MISSING);
			Arrays.fill(water, SurfaceSources.MISSING);
			Block[] materials = new Block[256];
			byte[] profiles = new byte[256];
			BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
			int startX = chunk.getPos().getMinBlockX(), startZ = chunk.getPos().getMinBlockZ();
			for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
				int index = x + 16 * z;
				int top = Math.min(MinecraftAccess.maxYExclusive(chunk) - 1, chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) + 1);
				for (int y = top; y >= MinecraftAccess.minY(chunk); y--) {
					pos.set(startX + x, y, startZ + z);
					BlockState state = chunk.getBlockState(pos);
					if (water[index] == SurfaceSources.MISSING && state.getFluidState().is(FluidTags.WATER) && state.getFluidState().isSource()) water[index] = y + 1;
					if (state.isAir() || state.is(Blocks.WATER)) continue;
					// Existing structures, trees, thin snow and independent rock bodies are not a surface to grade.
					if (!OctantBlocks.isGround(state) || TerrainStorage.bodyCells(chunk, pos.getX(), y, pos.getZ()) != 0) break;
					long mask = StreamsRefinement.volume(chunk, pos, state);
					if (mask == 0 || !QuarterMask.isHeightField(mask)) break;
					long under = y > MinecraftAccess.minY(chunk) ? StreamsRefinement.volume(chunk, pos.below(), chunk.getBlockState(pos.below())) : 0;
					double sum = 0;
					for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) {
						int h = QuarterMask.height(mask, qx, qz);
						sum += y + (h == 0 ? QuarterMask.height(under, qx, qz) - 4 : h) / 4.0;
					}
					heights[index] = (int) Math.round(sum * 4); // Sixteenths of a quarter, i.e. 1/64 block.
					Block base = material(state);
					materials[index] = base;
					// BiomeManager's fuzzy lookup can reach one more chunk beyond a halo chunk.
					// FEATURES only guarantees BIOMES inside radius one, so read this owner's
					// stored quart biome directly and blend profile offsets in world space below.
					profiles[index] = (byte) kind(chunk.getNoiseBiome(pos.getX() >> 2, y >> 2, pos.getZ() >> 2), base).ordinal();
					break;
				}
			}
			known = new Snapshot(heights, water, materials, profiles, false);
			SurfaceSources.set(chunk, known);
			return known;
		}
	}

	public static Block material(BlockState state) {
		return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base()
				: state.getBlock();
	}

	private static SurfaceRelief.Kind kind(Holder<Biome> biome, Block material) {
		if (material == Blocks.SAND || material == Blocks.RED_SAND) {
			if (biome.is(Biomes.DESERT)) return SurfaceRelief.Kind.DESERT;
			if (biome.is(Biomes.BEACH) || biome.is(Biomes.SNOWY_BEACH)) return SurfaceRelief.Kind.BEACH;
			return SurfaceRelief.Kind.BANK;
		}
		if (biome.is(Biomes.STONY_SHORE) && (material == Blocks.STONE || material == Blocks.GRAVEL || material == Blocks.ANDESITE))
			return SurfaceRelief.Kind.STONY_SHORE;
		if (material == Blocks.GRASS_BLOCK || material == Blocks.DIRT || material == Blocks.COARSE_DIRT || material == Blocks.GRAVEL || material == Blocks.CLAY)
			return SurfaceRelief.Kind.BANK;
		return SurfaceRelief.Kind.NONE;
	}

	private static void shape(ChunkAccess chunk, FeatureWriter writer, Field field, Snapshot source, int x, int z) {
		SurfaceRelief.Kind kind = KINDS[source.profile(x, z)];
		double original = source.height(x, z);
		if (kind == SurfaceRelief.Kind.NONE || !Double.isFinite(original)) return;
		int wx = field.startX + x, wz = field.startZ + z;
		double waterDistance = field.waterDistance(wx, wz);
		Field.PoolPlan pool = kind == SurfaceRelief.Kind.STONY_SHORE ? field.pool(wx, wz) : null;
		Field.InletPlan inlet = kind == SurfaceRelief.Kind.BANK ? field.inlet(wx, wz) : null;
		if (kind == SurfaceRelief.Kind.BANK && waterDistance >= 5 && inlet == null
				|| kind == SurfaceRelief.Kind.STONY_SHORE && waterDistance >= 6 && pool == null) return;
		double[] corners = { field.corner(wx, wz), field.corner(wx + 1, wz), field.corner(wx, wz + 1), field.corner(wx + 1, wz + 1) };
		for (double h : corners) if (!Double.isFinite(h)) return;
		double slope = Math.hypot((corners[1] + corners[3] - corners[0] - corners[2]) / 2,
				(corners[2] + corners[3] - corners[0] - corners[1]) / 2);
		if (slope > 1.1) return;
		double[] heights = new double[16];
		int waterLevel = source.water(x, z);
		if (waterLevel == SurfaceSources.MISSING && waterDistance <= 1.5) waterLevel = field.waterLevel(wx, wz);
		if (pool != null) waterLevel = pool.level();
		if (inlet != null) waterLevel = inlet.level();
		double low = original, high = original;
		for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) {
			double fx = qx * 0.25 + 0.125, fz = qz * 0.25 + 0.125;
			double h = SurfaceRelief.between(corners[0], corners[1], corners[2], corners[3], fx, fz);
			double offset = field.offset(wx + fx, wz + fz, h, slope, waterDistance);
			// Dry bank cuts are shallow; newly exposed cells directly beside water
			// receive that water level as well, rather than enclosing air underneath it.
			if (source.water(x, z) == SurfaceSources.MISSING && kind == SurfaceRelief.Kind.BANK) h = Math.max(original - 0.5, h + offset);
			else h += offset;
			if (kind == SurfaceRelief.Kind.DESERT || kind == SurfaceRelief.Kind.BEACH)
				h += field.apron(wx + fx, wz + fz, h) * (1 - Math.clamp(slope, 0, 1)) * field.structureFade(wx + fx, wz + fz);
			if (pool != null) h = pool.basin().height(h, wx + fx, wz + fz, pool.level());
			if (inlet != null) h = inlet.channel().height(h, wx + fx, wz + fz, inlet.level());
			heights[qx + qz * 4] = h;
			low = Math.min(low, h);
			high = Math.max(high, h);
		}
		int bottom = (int) Math.floor(low) - 1, top = (int) Math.ceil(high);
		if (bottom <= MinecraftAccess.minY(chunk) || top >= MinecraftAccess.maxYExclusive(chunk)) return;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(wx, bottom - 1, wz);
		BlockState support = chunk.getBlockState(pos);
		if (!OctantBlocks.isGround(support) || StreamsRefinement.volume(chunk, pos, support) != QuarterMask.FULL) return;
		// Plan the entire column before writing; a roof, root, building or player block protects all of it.
		for (int y = bottom; y <= top; y++) {
			pos.setY(y);
			BlockState old = chunk.getBlockState(pos);
			if (old.hasBlockEntity() || !(old.isAir() || old.is(Blocks.WATER) || OctantBlocks.isGround(old))
					|| TerrainStorage.bodyCells(chunk, wx, y, wz) != 0) return;
		}
		Block base = source.material(x, z);
		int sedimentWater = waterLevel != SurfaceSources.MISSING ? waterLevel : field.waterLevel(wx, wz);
		SurfaceRelief.Deposit deposit = field.relief.deposit(kind, wx + 0.5, wz + 0.5, original, slope, sedimentWater, waterDistance);
		Block surface = switch (deposit) { case SAND -> Blocks.SAND; case GRAVEL -> Blocks.GRAVEL; default -> base; };
		if (inlet != null && surface == Blocks.GRASS_BLOCK && low < inlet.level() + 0.25) surface = Blocks.DIRT;
		for (int y = bottom; y <= top; y++) {
			pos.setY(y);
			BlockState old = chunk.getBlockState(pos);
			long mask = SurfaceRelief.mask(heights, y);
			long oldMask = StreamsRefinement.volume(chunk, pos, old);
			// Interior materials below the new surface retain their original palette.
			if (mask == QuarterMask.FULL && oldMask == QuarterMask.FULL && y + 1 < low) continue;
			boolean water = waterLevel != SurfaceSources.MISSING && y < waterLevel;
			Block palette = y + 1 >= low ? surface : base == Blocks.GRASS_BLOCK ? Blocks.DIRT : base;
			BlockState next = mask == 0 ? (water ? Blocks.WATER : Blocks.AIR).defaultBlockState()
					: mask == QuarterMask.FULL ? palette.defaultBlockState() : OctantBlocks.carrierOf(palette).state(water);
			if (old == next && oldMask == mask) continue;
			writer.set(pos, old, next, mask);
		}
	}

	/** Carve a vertical band after grading: a height field alone cannot leave an overhanging lip. */
	private static void notch(ChunkAccess chunk, FeatureWriter writer, Field field, Snapshot source, int x, int z) {
		int wx = field.startX + x, wz = field.startZ + z, sea = field.seaLevel;
		if (!field.hasWater || !field.notchRock(wx, wz) || source.height(x, z) > sea + 14 || field.pool(wx, wz) != null) return;
		double[] distances = new double[16];
		boolean reachesSea = false;
		for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) {
			double distance = field.notchDistance(wx + qx * 0.25 + 0.125, wz + qz * 0.25 + 0.125);
			distances[qx + qz * 4] = distance;
			reachesSea |= distance < ShoreNotches.REACH;
		}
		if (!reachesSea) return;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(wx, sea - 2, wz);
		// Protect the complete band before making any edits, including independent bodies and non-rock.
		for (int y = sea - 2; y <= sea + 2; y++) {
			BlockState old = chunk.getBlockState(pos.setY(y));
			if (old.hasBlockEntity() || TerrainStorage.bodyCells(chunk, wx, y, wz) != 0
					|| !(old.isAir() || old.is(Blocks.WATER) || notchMaterial(material(old)))) return;
		}
		// Require a real cap at this quarter; do not cut underneath an already missing roof.
		long roof = StreamsRefinement.volume(chunk, pos.setY(sea + 1), chunk.getBlockState(pos));
		for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++)
			if (!QuarterMask.occupied(roof, qx, 3, qz)) distances[qx + qz * 4] = Double.POSITIVE_INFINITY;
		for (int y = sea - 1; y <= sea + 1; y++) {
			BlockState old = chunk.getBlockState(pos.setY(y));
			if (!notchMaterial(material(old))) continue;
			long before = StreamsRefinement.volume(chunk, pos, old);
			long mask = field.notches.remove(before, wx, y, wz, sea, distances);
			if (mask == before) continue;
			boolean water = y < sea;
			BlockState next = mask == 0 ? (water ? Blocks.WATER : Blocks.AIR).defaultBlockState()
					: OctantBlocks.carrierOf(material(old)).state(water);
			writer.set(pos, old, next, mask);
		}
	}

	private static boolean notchMaterial(Block block) { return block == Blocks.STONE || block == Blocks.ANDESITE; }

	/** Read-only source neighborhood, never the live geometry left by another pass. */
	private static final class Field {
		final int startX, startZ, seaLevel;
		final Snapshot[] sources;
		final boolean[] protectedChunks;
		final SurfaceRelief relief;
		final ShoreNotches notches;
		final long seed;
		final boolean hasWater;
		final Long2DoubleOpenHashMap corners = new Long2DoubleOpenHashMap();
		final Long2DoubleOpenHashMap waters = new Long2DoubleOpenHashMap();
		final Long2DoubleOpenHashMap slopes = new Long2DoubleOpenHashMap();
		final Long2IntOpenHashMap waterLevels = new Long2IntOpenHashMap();
		private record PoolPlan(ShorePools.Pool basin, int level) { }
		private record InletPlan(BankInlets.Inlet channel, int level) { }
		final Long2ObjectOpenHashMap<PoolPlan> pools = new Long2ObjectOpenHashMap<>();
		final Long2ObjectOpenHashMap<InletPlan> inlets = new Long2ObjectOpenHashMap<>();
		Field(int startX, int startZ, Snapshot[] sources, boolean[] protectedChunks, long seed, int seaLevel) {
			this.startX = startX; this.startZ = startZ; this.sources = sources; this.seaLevel = seaLevel;
			this.protectedChunks = protectedChunks;
			this.seed = seed;
			this.relief = new SurfaceRelief(seed);
			this.notches = new ShoreNotches(seed);
			waterLevels.defaultReturnValue(SurfaceSources.MISSING);
			boolean wet = false;
			for (Snapshot source : sources) if (source != null) {
				for (int z = 0; z < 16 && !wet; z++) for (int x = 0; x < 16 && !wet; x++) wet = source.water(x, z) != SurfaceSources.MISSING;
				if (wet) break;
			}
			this.hasWater = wet;
		}
		Snapshot source(int x, int z) {
			int cx = Math.floorDiv(x - startX, 16) + 1, cz = Math.floorDiv(z - startZ, 16) + 1;
			return cx >= 0 && cx < 3 && cz >= 0 && cz < 3 ? sources[cx + 3 * cz] : null;
		}
		double height(int x, int z) { Snapshot s = source(x, z); return s == null ? Double.NaN : s.height(x, z); }
		boolean notchRock(int x, int z) {
			Snapshot s = source(x, z);
			return s != null && s.profile(x, z) == SurfaceRelief.Kind.STONY_SHORE.ordinal()
					&& s.water(x, z) == SurfaceSources.MISSING && notchMaterial(s.material(x, z))
					&& Double.isFinite(s.height(x, z)) && s.height(x, z) >= seaLevel + 2
					&& structureFade(x + 0.5, z + 0.5) == 1;
		}
		double notchDistance(double x, double z) {
			double best = Double.POSITIVE_INFINITY;
			int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
			for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) {
				int wx = ix + dx, wz = iz + dz;
				Snapshot wet = source(wx, wz);
				if (wet == null || wet.water(wx, wz) != seaLevel || !Double.isFinite(wet.height(wx, wz))
						|| wet.height(wx, wz) > seaLevel - 0.25 || structureFade(wx + 0.5, wz + 0.5) < 1) continue;
				double distance = Math.hypot(Math.max(Math.max(wx - x, x - wx - 1), 0), Math.max(Math.max(wz - z, z - wz - 1), 0));
				if (distance >= ShoreNotches.REACH || distance >= best) continue;
				// The opening must lead through original coastal rock all the way to original sea water.
				int steps = (int) Math.ceil(Math.hypot(x - wx - 0.5, z - wz - 0.5) * 4);
				boolean clear = true;
				for (int i = 0; i < steps && clear; i++) {
					double t = i / (double) steps;
					int px = (int) Math.floor(x + (wx + 0.5 - x) * t), pz = (int) Math.floor(z + (wz + 0.5 - z) * t);
					Snapshot s = source(px, pz);
					clear = s != null && (px == wx && pz == wz || notchRock(px, pz));
				}
				if (clear) best = distance;
			}
			return best;
		}
		InletPlan inlet(int x, int z) {
			if (!hasWater) return null;
			int cellX = Math.floorDiv(x, BankInlets.CELL), cellZ = Math.floorDiv(z, BankInlets.CELL);
			long key = (long) cellX << 32 | cellZ & 0xFFFFFFFFL;
			if (!inlets.containsKey(key)) {
				BankInlets.Anchor anchor = BankInlets.candidate(seed, cellX, cellZ);
				inlets.put(key, anchor == null ? null : plan(anchor));
			}
			InletPlan inlet = inlets.get(key);
			if (inlet != null) for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++)
				if (inlet.channel().weight(x + qx * 0.25 + 0.125, z + qz * 0.25 + 0.125) > 0) return inlet;
			return null;
		}
		private InletPlan plan(BankInlets.Anchor anchor) {
			int cx = (int) Math.floor(anchor.x()), cz = (int) Math.floor(anchor.z());
			Snapshot land = source(cx, cz);
			if (land == null || land.profile(cx, cz) != SurfaceRelief.Kind.BANK.ordinal() || land.water(cx, cz) != SurfaceSources.MISSING) return null;
			double distance = 4.01, mouthX = 0, mouthZ = 0;
			int level = SurfaceSources.MISSING;
			for (int z = cz - 4; z <= cz + 4; z++) for (int x = cx - 4; x <= cx + 4; x++) {
				Snapshot s = source(x, z);
				if (s == null || s.water(x, z) == SurfaceSources.MISSING) continue;
				double candidate = Math.hypot(anchor.x() - x - 0.5, anchor.z() - z - 0.5);
				if (candidate < distance) {
					distance = candidate; mouthX = x + 0.5; mouthZ = z + 0.5; level = s.water(x, z);
				}
			}
			if (level == SurfaceSources.MISSING || distance < 0.75 || land.height(cx, cz) < level + 0.25 || land.height(cx, cz) > level + 2) return null;
			BankInlets.Inlet channel = new BankInlets.Inlet(mouthX, mouthZ, (anchor.x() - mouthX) / distance,
					(anchor.z() - mouthZ) / distance, distance + 1.5, anchor.width(), anchor.bend());
			// Inspect the whole mouth/tail from immutable sources, including across chunk boundaries.
			// Anchors have enough cell margin that a channel never enters a different anchor cell.
			int minX = (int) Math.floor(Math.min(mouthX, mouthX + channel.dx() * channel.length()) - channel.width() - 1);
			int maxX = (int) Math.ceil(Math.max(mouthX, mouthX + channel.dx() * channel.length()) + channel.width() + 1);
			int minZ = (int) Math.floor(Math.min(mouthZ, mouthZ + channel.dz() * channel.length()) - channel.width() - 1);
			int maxZ = (int) Math.ceil(Math.max(mouthZ, mouthZ + channel.dz() * channel.length()) + channel.width() + 1);
			boolean wet = false, dry = false;
			for (int z = minZ; z <= maxZ; z++) for (int x = minX; x <= maxX; x++) {
				boolean touches = false;
				for (int qz = 0; qz < 4 && !touches; qz++) for (int qx = 0; qx < 4 && !touches; qx++)
					touches = channel.weight(x + qx * 0.25 + 0.125, z + qz * 0.25 + 0.125) > 0;
				if (!touches) continue;
				Snapshot s = source(x, z);
				if (s == null || s.profile(x, z) != SurfaceRelief.Kind.BANK.ordinal() || structureFade(x + 0.5, z + 0.5) < 1) return null;
				double h = s.height(x, z);
				if (!Double.isFinite(h) || h > level + 2 || h < level - 8) return null;
				if (s.water(x, z) != SurfaceSources.MISSING) {
					if (s.water(x, z) != level) return null;
					wet = true;
				} else {
					if (h < level - 0.25) return null;
					dry = true;
				}
				double a = corner(x, z), b = corner(x + 1, z), c = corner(x, z + 1), d = corner(x + 1, z + 1);
				if (!Double.isFinite(a + b + c + d) || Math.hypot((b + d - a - c) / 2, (c + d - a - b) / 2) > 1.1) return null;
			}
			return wet && dry ? new InletPlan(channel, level) : null;
		}
		PoolPlan pool(int x, int z) {
			int cellX = Math.floorDiv(x, ShorePools.CELL), cellZ = Math.floorDiv(z, ShorePools.CELL);
			long key = (long) cellX << 32 | cellZ & 0xFFFFFFFFL;
			if (!pools.containsKey(key)) {
				ShorePools.Pool candidate = ShorePools.candidate(seed, cellX, cellZ);
				pools.put(key, candidate != null ? plan(candidate) : null);
			}
			PoolPlan pool = pools.get(key);
			if (pool != null) for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++)
				if (pool.basin().weight(x + qx * 0.25 + 0.125, z + qz * 0.25 + 0.125) > 0) return pool;
			return null;
		}
		private PoolPlan plan(ShorePools.Pool pool) {
			int cx = (int) Math.floor(pool.x()), cz = (int) Math.floor(pool.z());
			if (!hasWater || waterDistance(cx, cz) > 6) return null;
			double lowestRim = Double.POSITIVE_INFINITY, highestGround = Double.NEGATIVE_INFINITY;
			// Include a dry rim outside the basin, and inspect the same immutable
			// neighborhood even when the pool crosses a chunk boundary.
			for (int z = cz - 4; z <= cz + 4; z++) for (int x = cx - 4; x <= cx + 4; x++) {
				if (Math.hypot(x + 0.5 - pool.x(), z + 0.5 - pool.z()) > ShorePools.REACH + 0.7) continue;
				Snapshot s = source(x, z);
				if (s == null || s.profile(x, z) != SurfaceRelief.Kind.STONY_SHORE.ordinal()
						|| s.water(x, z) != SurfaceSources.MISSING || structureFade(x + 0.5, z + 0.5) < 1) return null;
				Block material = s.material(x, z);
				if (material != Blocks.STONE && material != Blocks.ANDESITE) return null;
				double h = s.height(x, z);
				if (!Double.isFinite(h) || h < seaLevel + 0.5 || h > seaLevel + 4.5) return null;
				highestGround = Math.max(highestGround, h);
				// Check the final graded rim, including shore cuts and corner filtering.
				// Its lowest quarter remains above the water, sealing the small basin.
				for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) {
					double fx = qx * 0.25 + 0.125, fz = qz * 0.25 + 0.125;
					double wx = x + fx, wz = z + fz;
					if (pool.weight(wx, wz) > 0 || Math.hypot(wx - pool.x(), wz - pool.z()) > ShorePools.REACH + 0.7) continue;
					double base = SurfaceRelief.between(corner(x, z), corner(x + 1, z), corner(x, z + 1), corner(x + 1, z + 1), fx, fz);
					double rim = base + offset(wx, wz, base, slope(x, z), waterDistance(x, z));
					if (!Double.isFinite(rim)) return null;
					lowestRim = Math.min(lowestRim, rim);
				}
			}
			// A slightly raised rock shelf can retain a wave-filled pool one block
			// above mean sea level. Keep a complete quarter of dry rock above it.
			int waterLevel = Math.min(seaLevel + 1, (int) Math.floor(lowestRim - 0.25));
			if (waterLevel < seaLevel || highestGround - waterLevel > 2.5) return null;
			return new PoolPlan(pool, waterLevel);
		}
		double corner(int x, int z) {
			long key = (long) x << 32 | z & 0xFFFFFFFFL;
			if (corners.containsKey(key)) return corners.get(key);
			double h = StreamsBankSurface.corner(this::height, x, z, 0.45);
			corners.put(key, h);
			return h;
		}
		double waterDistance(int x, int z) {
			if (!hasWater) return 8;
			long key = (long) x << 32 | z & 0xFFFFFFFFL;
			if (waters.containsKey(key)) return waters.get(key);
			double distance = 8;
			int waterLevel = SurfaceSources.MISSING;
			double height = height(x, z);
			for (int dz = -6; dz <= 6; dz++) for (int dx = -6; dx <= 6; dx++) {
				Snapshot s = source(x + dx, z + dz);
				if (s == null || s.water(x + dx, z + dz) == SurfaceSources.MISSING) continue;
				int level = s.water(x + dx, z + dz);
				// A roof pond or a cave below a high bank is not its shoreline.
				if (Double.isFinite(height) && Math.abs(level - height) > 6) continue;
				double candidate = Math.hypot(dx, dz);
				if (candidate < distance) { distance = candidate; waterLevel = level; }
			}
			waters.put(key, distance);
			waterLevels.put(key, waterLevel);
			return distance;
		}
		int waterLevel(int x, int z) {
			waterDistance(x, z);
			return waterLevels.get((long) x << 32 | z & 0xFFFFFFFFL);
		}
		double slope(int x, int z) {
			long key = (long) x << 32 | z & 0xFFFFFFFFL;
			if (slopes.containsKey(key)) return slopes.get(key);
			double value = Math.hypot((corner(x + 1, z) - corner(x - 1, z)) * 0.5,
					(corner(x, z + 1) - corner(x, z - 1)) * 0.5);
			slopes.put(key, value);
			return value;
		}
		double apron(double x, double z, double height) {
			double amount = 0;
			int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
			for (int dz = -3; dz <= 3; dz++) for (int dx = -3; dx <= 3; dx++) {
				Snapshot s = source(ix + dx, iz + dz);
				if (s == null) continue;
				Block material = s.material(ix + dx, iz + dz);
				if (material != Blocks.SANDSTONE && material != Blocks.RED_SANDSTONE && material != Blocks.STONE && material != Blocks.ANDESITE) continue;
				double above = s.height(ix + dx, iz + dz) - height;
				if (Double.isFinite(above)) amount = Math.max(amount, relief.sandApron(x - ix - dx - 0.5, z - iz - dz - 0.5, above));
			}
			return amount;
		}
		double structureFade(double x, double z) {
			double distance = 8;
			for (int i = 0; i < 9; i++) if (protectedChunks[i]) {
				double minX = startX + (i % 3 - 1) * 16, minZ = startZ + (i / 3 - 1) * 16;
				double dx = Math.max(Math.max(minX - x, x - minX - 16), 0);
				double dz = Math.max(Math.max(minZ - z, z - minZ - 16), 0);
				distance = Math.min(distance, Math.hypot(dx, dz));
			}
			return SurfaceRelief.structureFade(distance);
		}
		double offset(double x, double z, double height, double slope, double waterDistance) {
			int ix = (int) Math.floor(x - 0.5), iz = (int) Math.floor(z - 0.5);
			double tx = x - 0.5 - ix, tz = z - 0.5 - iz, value = 0;
			// Distances and slope are continuous too: using one value per block
			// would put small seams into otherwise continuous sand/shore relief.
			waterDistance = SurfaceRelief.between(waterDistance(ix, iz), waterDistance(ix + 1, iz),
					waterDistance(ix, iz + 1), waterDistance(ix + 1, iz + 1), tx, tz);
			int sx = (int) Math.floor(x), sz = (int) Math.floor(z);
			double continuousSlope = SurfaceRelief.between(slope(sx, sz), slope(sx + 1, sz), slope(sx, sz + 1), slope(sx + 1, sz + 1), x - sx, z - sz);
			if (Double.isFinite(continuousSlope)) slope = continuousSlope;
			for (int dz = 0; dz < 2; dz++) for (int dx = 0; dx < 2; dx++) {
				Snapshot s = source(ix + dx, iz + dz);
				if (s == null) continue;
				double weight = (dx == 0 ? 1 - tx : tx) * (dz == 0 ? 1 - tz : tz);
				value += weight * relief.offset(KINDS[s.profile(ix + dx, iz + dz)], x, z, height, slope, seaLevel, waterDistance);
			}
			return value * structureFade(x, z);
		}
	}
}
