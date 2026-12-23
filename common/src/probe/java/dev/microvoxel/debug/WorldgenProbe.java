package dev.microvoxel.debug;

import dev.microvoxel.terrain.geometry.OctantMask;
import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;

import org.jetbrains.annotations.Nullable;

import com.mojang.datafixers.util.Pair;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.FloatingTerrain;
import dev.microvoxel.worldgen.cave.QuarterDripstone;
import dev.microvoxel.worldgen.feature.QuarterCorals;
import dev.microvoxel.worldgen.feature.QuarterTrees;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Development aid, enabled with {@code -Dmicrovoxel.probe=<chunk radius>[,<biome>]}: generates the chunks around
 * spawn, or around the nearest place with that biome, on server start, logs what the terrain is made of, and
 * stops the server.
 */
public final class WorldgenProbe {
	private static final String PROPERTY = "microvoxel.probe";
	private static final int SECTION_HALF_WIDTH = 48;

	private WorldgenProbe() {
	}

	/** To be called by the loader once a server has started. */
	public static void onServerStarted(MinecraftServer server) {
		if (Boolean.getBoolean("microvoxel.fingerprint")) {
			WorldgenFingerprint.run(server);
			return;
		}
		if (Boolean.getBoolean("microvoxel.biome.test")) {
			BiomeSurfaceProbe.run(server);
			return;
		}
		if (Boolean.getBoolean("microvoxel.ice.test")) {
			FrozenTerrainProbe.run(server);
			return;
		}
		if (Boolean.getBoolean("microvoxel.worldgen.benchmark")) {
			WorldgenSpeedProbe.run(server);
			return;
		}
		if (Integer.getInteger("microvoxel.nether.test", 0) > 0) {
			NetherProbe.run(server, Integer.getInteger("microvoxel.nether.test"));
			return;
		}
		if (Integer.getInteger("microvoxel.squeeze.test", 0) > 0) {
			SqueezeProbe.run(server, Integer.getInteger("microvoxel.squeeze.test"));
			return;
		}
		if (Boolean.getBoolean("microvoxel.impact.test")) {
			ImpactProbe.run(server);
			return;
		}
		if (Boolean.getBoolean("microvoxel.snow.test")) {
			TerrainSnowProbe.run(server);
			return;
		}
		Microvoxel.LOGGER.info("[terrain] superSmooth={} disabled={}", MicrovoxelConfig.terrain().superSmooth(), !MicrovoxelConfig.terrain().enabled());
		if (Boolean.getBoolean("microvoxel.sidecar.test")) {
			SidecarProbe.run(server);
			return;
		}
		if (Boolean.getBoolean("microvoxel.tellus.test")) {
			TellusCompatibilityProbe.run(server);
			return;
		}
		String property = System.getProperty(PROPERTY);
		if (property != null) {
			String[] parts = property.split(",");
			run(server, Integer.parseInt(parts[0]), parts.length > 1 ? ResourceLocation.parse(parts[1]) : null);
		}
	}

	private static void run(MinecraftServer server, int radius, @Nullable ResourceLocation biome) {
		ServerLevel level = server.overworld();
		BlockPos spawn = level.getSharedSpawnPos();
		String fixedPosition = System.getProperty("microvoxel.probePosition");
		if (fixedPosition != null) {
			String[] coordinates = fixedPosition.split(",");
			spawn = new BlockPos(Integer.parseInt(coordinates[0]), spawn.getY(), Integer.parseInt(coordinates[1]));
		}
		spawn = spawn.offset(Integer.getInteger("microvoxel.probeOffset", 0), 0, Integer.getInteger("microvoxel.probeOffset", 0));
		if (biome != null) {
			Pair<BlockPos, Holder<Biome>> found = level.findClosestBiome3d(holder -> holder.is(biome), spawn, 6400, 32, 64);
			if (found == null) {
				Microvoxel.LOGGER.error("[probe] no {} near spawn", biome);
				server.halt(false);
				return;
			}
			spawn = found.getFirst();
		}
		int centerX = spawn.getX() >> 4, centerZ = spawn.getZ() >> 4;

		System.gc();
		Runtime runtime = Runtime.getRuntime();
		Microvoxel.LOGGER.info("[probe] {} block states, {} MB of heap in use before generating, {} s after the JVM started",
				Block.BLOCK_STATE_REGISTRY.size(),
				(runtime.totalMemory() - runtime.freeMemory()) >> 20, java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() / 1000.0);

		Map<String, Integer> partials = new TreeMap<>();
		Map<String, Integer> surface = new TreeMap<>();
		Map<String, Integer> onPartials = new TreeMap<>();
		Map<String, Integer> onWholeBlocks = new TreeMap<>();
		Map<Long, Integer> masks = new java.util.HashMap<>();
		long[] timings = new long[(radius * 2 + 1) * (radius * 2 + 1)];
		int waterlogged = 0, snowed = 0, chunks = 0, levelWhole = 0, levelHalf = 0, levelQuarter = 0;
		int columns = 0, hanging = 0, hangingBlocks = 0, overhangs = 0, shelves = 0;
		Map<String, Integer> hangingKinds = new TreeMap<>();
		long start = System.nanoTime();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int chunkX = centerX - radius; chunkX <= centerX + radius; chunkX++) {
			for (int chunkZ = centerZ - radius; chunkZ <= centerZ + radius; chunkZ++) {
				long chunkStart = System.nanoTime();
				LevelChunk chunk = level.getChunk(chunkX, chunkZ);
				timings[chunks] = System.nanoTime() - chunkStart;
				chunks++;
				for (int x = 0; x < 16; x++) {
					for (int z = 0; z < 16; z++) {
						int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
						for (int y = top; y >= top - 24 && y >= level.getMinBuildHeight(); y--) {
							BlockState state = chunk.getBlockState(pos.set(x, y, z));
							if (state.getBlock() instanceof TerrainCarrierBlock) {
								long shape = TerrainStorage.mask(chunk, x, y, z);
								partials.merge(name(state), 1, Integer::sum);
								masks.merge(shape, 1, Integer::sum);
								if (state.getValue(TerrainCarrierBlock.WATERLOGGED)) {
									waterlogged++;
								}
								if (state.getValue(TerrainCarrierBlock.SNOW)) {
									snowed++;
								}
								int footprint = footprint(shape);
								columns += Integer.bitCount(footprint);
								if ((shape >>> 16 & ~shape & 0x0000FFFFFFFFFFFFL) != 0) {
									// A cell over an absent one: the terrain itself overhangs here.
									overhangs++;
								} else {
									BlockState below = chunk.getBlockState(pos.set(x, y - 1, z));
									long belowShape = below.getBlock() instanceof TerrainCarrierBlock ? TerrainStorage.mask(chunk, x, y - 1, z) : 0;
									int resting = footprint & ~covered(below, belowShape);
									hanging += Integer.bitCount(resting);
									if (resting != 0) {
										hangingBlocks++;
										// Columns that stop short of the block's top are a shelf sticking out of the slope;
										// the others are the foot of a wall, with a notch under it.
										boolean shelf = (resting & ~covered(state, shape)) != 0;
										String kind = (shelf ? "shelf on " : "wall on ")
												+ (below.getBlock() instanceof TerrainCarrierBlock ? "quarters" : name(below));
										hangingKinds.merge(kind, 1, Integer::sum);
										if (shelf && shelves++ < 12) {
											Microvoxel.LOGGER.info("[probe] shelf at {} {} {}: {} on {}", chunk.getPos().getBlockX(x), y,
													chunk.getPos().getBlockZ(z), Long.toHexString(shape),
													below.getBlock() instanceof TerrainCarrierBlock ? Long.toHexString(belowShape) : name(below));
										}
									}
								}
							}
						}
						BlockState ground = chunk.getBlockState(pos.set(x, top, z));
						boolean partial = ground.getBlock() instanceof TerrainCarrierBlock;
						surface.merge(name(ground), 1, Integer::sum);
						(partial ? onPartials : onWholeBlocks).merge(name(chunk.getBlockState(pos.set(x, top + 1, z))), 1, Integer::sum);
					}
				}
				for (int x = 1; x < 15; x++) {
					for (int z = 1; z < 15; z++) {
						int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
						int kind = groundKind(chunk, pos.set(x, top, z));
						boolean level3x3 = kind != 0;
						for (int dx = -1; dx <= 1 && level3x3; dx++) {
							for (int dz = -1; dz <= 1 && level3x3; dz++) {
								level3x3 = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz) == top
										&& groundKind(chunk, pos.set(x + dx, top, z + dz)) == kind;
							}
						}
						if (level3x3) {
							if (kind == 1) {
								levelWhole++;
							} else if (kind == 2) {
								levelHalf++;
							} else {
								levelQuarter++;
							}
						}
					}
				}
			}
		}
		double seconds = (System.nanoTime() - start) / 1e9;
		Arrays.sort(timings);
		Microvoxel.LOGGER.info("[probe] chunks={} generation median={} ms p95={} ms total={} ms partial blocks={}",
				chunks, timings[chunks / 2] / 1e6,
				timings[(int) Math.ceil(chunks * 0.95) - 1] / 1e6, Arrays.stream(timings).sum() / 1e6,
				masks.values().stream().mapToInt(Integer::intValue).sum());
		// Terrain that is kept beside the blocks: how much of it is far under the surface, and whether any of it is in the air.
		long partial = 0, deep = 0, floating = 0;
		// What the geometry takes: in memory, as it is saved and sent, and how much of it is the same mask again.
		long memory = 0, encoded = 0;
		int counted = 0, sections = 0, dense = 0;
		java.util.HashSet<Long> distinct = new java.util.HashSet<>();
		for (int chunkX = centerX - radius + 1; chunkX < centerX + radius; chunkX++) {
			for (int chunkZ = centerZ - radius + 1; chunkZ < centerZ + radius; chunkZ++) {
				LevelChunk chunk = level.getChunk(chunkX, chunkZ);
				floating += FloatingTerrain.floating(level, chunk);
				counted++;
				for (int section = 0; section < chunk.getSectionsCount(); section++) {
					int bottom = chunk.getSectionYFromSectionIndex(section) << 4;
					long[] counts = new long[2];
					var geometry = ((TerrainSection) chunk.getSection(section)).microvoxel$snapshot();
					if (geometry.size() != 0) {
						sections++;
						dense += geometry.size() >= 2048 ? 1 : 0;
						memory += geometry.storedBytes();
						encoded += dev.microvoxel.terrain.storage.TerrainSectionCodec.encode(geometry).length;
					}
					geometry.forEach((cell, mask) -> {
						distinct.add(mask);
						if (mask != QuarterMask.FULL) {
							counts[0]++;
							if (bottom + (cell >> 8) < chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, cell & 15, cell >> 4 & 15) - 12) {
								counts[1]++;
							}
						}
					});
					partial += counts[0];
					deep += counts[1];
				}
			}
		}
		trees(level, centerX, centerZ, radius - 1);
		corals(level, centerX, centerZ, radius - 1);
		dripstone(level, centerX, centerZ, radius - 1);
		long[] settled = FloatingTerrain.settled();
		Microvoxel.LOGGER.info("[probe] caves={} sidecar partial blocks={} of which {} more than 12 under the ground; {} blocks had {} quarter cells taken out of the air; {} quarter cells still in the air in the inner chunks",
				MicrovoxelConfig.terrain().caves(), partial, deep, settled[0], settled[1], floating);
		Microvoxel.LOGGER.info("[probe] geometry of {} chunks: {} bytes of arrays in memory ({} a chunk, {} a block of it) in {} sections of which {} are dense; {} bytes as saved; {} masks that differ",
				counted, memory, memory / Math.max(1, counted), String.format(java.util.Locale.ROOT, "%.2f", (double) memory / Math.max(1, partial)),
				sections, dense, encoded, distinct.size());
		FaceMergeProbe.run(level, centerX, centerZ, radius - 1);

		Microvoxel.LOGGER.info("[probe] {} chunks around {} in {} s ({} ms/chunk)", chunks, spawn, String.format("%.1f", seconds), String.format("%.1f", seconds * 1000 / chunks));
		Microvoxel.LOGGER.info("[probe] partial blocks near the surface: {} ({} waterlogged, {} with snow)", partials, waterlogged, snowed);
		Microvoxel.LOGGER.info("[probe] quarter columns of those with nothing under them: {} of {}, in {} blocks {}; {} more blocks overhang",
				hanging, columns, hangingBlocks, hangingKinds, overhangs);
		Microvoxel.LOGGER.info("[probe] ground blocks: {}", surface);
		Microvoxel.LOGGER.info("[probe] above partial ground: {}", onPartials);
		Microvoxel.LOGGER.info("[probe] above whole-block ground: {}", onWholeBlocks);
		StringBuilder common = new StringBuilder();
		masks.entrySet().stream().sorted(Map.Entry.<Long, Integer>comparingByValue().reversed()).limit(24)
				.forEach(entry -> common.append(String.format(" %016x:%d", entry.getKey(), entry.getValue())));
		Microvoxel.LOGGER.info("[probe] {} masks, the commonest:{}", masks.size(), common);
		Microvoxel.LOGGER.info("[probe] ground level with all eight columns around it: {} of whole blocks, {} of lower halves", levelWhole, levelHalf);
		Microvoxel.LOGGER.info("[probe] level fractional quarter ground (3x3): {}", levelQuarter);
		Microvoxel.LOGGER.info("[probe] section along x at z={}:\n{}", spawn.getZ(), section(level, spawn));
		server.halt(false);
	}

	/** What the trees of the inner chunks are made of, and whether any of it is not as it should be. */
	private static void trees(ServerLevel level, int centerX, int centerZ, int radius) {
		Map<String, Integer> wood = new TreeMap<>(), logs = new TreeMap<>(), leaves = new TreeMap<>();
		int shapeless = 0, cells = 0, decaying = 0, bare = 0;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int chunkX = centerX - radius; chunkX <= centerX + radius; chunkX++) {
			for (int chunkZ = centerZ - radius; chunkZ <= centerZ + radius; chunkZ++) {
				LevelChunk chunk = level.getChunk(chunkX, chunkZ);
				for (int x = 0; x < 16; x++) {
					for (int z = 0; z < 16; z++) {
						int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
						for (int y = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 4; y <= top; y++) {
							BlockState state = chunk.getBlockState(pos.set(chunk.getPos().getBlockX(x), y, chunk.getPos().getBlockZ(z)));
							if (state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.wood()) {
								long mask = TerrainStorage.mask(chunk, x, y, z);
								wood.merge(name(state), 1, Integer::sum);
								cells += Long.bitCount(mask);
								if (mask == 0 || mask == QuarterMask.FULL) {
									shapeless++;
								}
								// Wood that nothing is next to is a limb that was cut off where the tree was not let grow.
								boolean alone = true;
								for (Direction direction : Direction.values()) {
									BlockState next = level.getBlockState(pos.relative(direction));
									alone &= !(next.getBlock() instanceof TerrainCarrierBlock) && !next.isSolid();
								}
								if (alone) {
									bare++;
								}
							} else if (state.is(BlockTags.LOGS)) {
								logs.merge(name(state), 1, Integer::sum);
							} else if (state.getBlock() instanceof LeavesBlock) {
								leaves.merge(name(state), 1, Integer::sum);
								if (!state.getValue(LeavesBlock.PERSISTENT) && state.getValue(LeavesBlock.DISTANCE) == LeavesBlock.DECAY_DISTANCE) {
									decaying++;
								}
							}
						}
					}
				}
			}
		}
		Microvoxel.LOGGER.info("[probe] trees={} wood of round trees: {} ({} quarter cells, {} without a shape, {} with nothing beside them); whole logs: {}; leaves: {} ({} that will decay)",
				MicrovoxelConfig.terrain().trees(), wood, cells, shapeless, bare, logs, leaves, decaying);
		long[] fallen = QuarterTrees.fallen();
		Microvoxel.LOGGER.info("[probe] fallen logs: {} of the {} trees that were to come down, {} of them clear of the ground somewhere", fallen[1], fallen[0], fallen[2]);
	}

	/** What the corals of the inner chunks are made of, and whether any of it is not as it should be. */
	private static void corals(ServerLevel level, int centerX, int centerZ, int radius) {
		Map<String, Integer> colonies = new TreeMap<>(), whole = new TreeMap<>(), small = new TreeMap<>();
		int shapeless = 0, cells = 0, dry = 0, bare = 0, grown = 0, highest = Integer.MIN_VALUE;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int chunkX = centerX - radius; chunkX <= centerX + radius; chunkX++) {
			for (int chunkZ = centerZ - radius; chunkZ <= centerZ + radius; chunkZ++) {
				LevelChunk chunk = level.getChunk(chunkX, chunkZ);
				for (int x = 0; x < 16; x++) {
					for (int z = 0; z < 16; z++) {
						for (int y = level.getSeaLevel() - 48; y <= level.getSeaLevel() + 2; y++) {
							BlockState state = chunk.getBlockState(pos.set(chunk.getPos().getBlockX(x), y, chunk.getPos().getBlockZ(z)));
							if (state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.coral()) {
								long mask = TerrainStorage.mask(chunk, x, y, z);
								colonies.merge(name(state), 1, Integer::sum);
								cells += Long.bitCount(mask);
								highest = Math.max(highest, y - level.getSeaLevel());
								if (mask == 0 || mask == QuarterMask.FULL) {
									shapeless++;
								}
								if (!state.getValue(TerrainCarrierBlock.WATERLOGGED)) {
									dry++;
								}
								// Coral that nothing is next to is a piece that was cut off where the colony was not let grow.
								boolean alone = true;
								for (Direction direction : Direction.values()) {
									BlockState next = level.getBlockState(pos.relative(direction));
									alone &= !(next.getBlock() instanceof TerrainCarrierBlock) && !next.isSolid();
								}
								if (alone) {
									bare++;
								}
								BlockState over = level.getBlockState(pos.above());
								if (!over.is(Blocks.WATER) && !over.isAir() && !(over.getBlock() instanceof TerrainCarrierBlock)) {
									grown++;
									small.merge(name(over), 1, Integer::sum);
								}
							} else if (state.is(BlockTags.CORAL_BLOCKS) || state.is(BlockTags.CORALS) || state.is(BlockTags.WALL_CORALS)) {
								whole.merge(name(state), 1, Integer::sum);
							}
						}
					}
				}
			}
		}
		Microvoxel.LOGGER.info("[probe] corals={} blocks of colonies: {} ({} quarter cells, {} without a shape, {} without water in them, {} with nothing beside them, the highest {} from the top of the sea); vanilla's: {}; grown on {} of them: {}",
				MicrovoxelConfig.terrain().corals(), colonies, cells, shapeless, dry, bare, highest, whole, grown, small);
		long[] colony = QuarterCorals.grown();
		Microvoxel.LOGGER.info("[probe] colonies: {} of the {} corals that were to grow; of each shape {}", colony[1], colony[0], Arrays.toString(Arrays.copyOfRange(colony, 2, colony.length)));
	}

	/** What the dripstone of the inner chunks is made of, and whether any of it is not as it should be. */
	private static void dripstone(ServerLevel level, int centerX, int centerZ, int radius) {
		Map<String, Integer> vanilla = new TreeMap<>();
		int stones = 0, shapeless = 0, wet = 0, bare = 0, whole = 0, lowest = Integer.MAX_VALUE, highest = Integer.MIN_VALUE;
		long cells = 0;
		int[] sizes = new int[8];
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int chunkX = centerX - radius; chunkX <= centerX + radius; chunkX++) {
			for (int chunkZ = centerZ - radius; chunkZ <= centerZ + radius; chunkZ++) {
				LevelChunk chunk = level.getChunk(chunkX, chunkZ);
				for (int x = 0; x < 16; x++) {
					for (int z = 0; z < 16; z++) {
						for (int y = level.getMinBuildHeight(); y < chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z); y++) {
							BlockState state = chunk.getBlockState(pos.set(chunk.getPos().getBlockX(x), y, chunk.getPos().getBlockZ(z)));
							if (state.is(Blocks.DRIPSTONE_BLOCK)) {
								whole++;
							} else if (state.is(Blocks.POINTED_DRIPSTONE)) {
								vanilla.merge(name(state), 1, Integer::sum);
							} else if (state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.base() == Blocks.DRIPSTONE_BLOCK) {
								long mask = TerrainStorage.mask(chunk, x, y, z);
								stones++;
								cells += Long.bitCount(mask);
								sizes[Math.min(7, Long.bitCount(mask) / 8)]++;
								lowest = Math.min(lowest, y);
								highest = Math.max(highest, y);
								if (mask == 0 || mask == QuarterMask.FULL) {
									shapeless++;
								}
								if (state.getValue(TerrainCarrierBlock.WATERLOGGED)) {
									wet++;
								}
								// Stone that nothing is next to is a piece that was cut off where the rest of it was not let be.
								boolean alone = true;
								for (Direction direction : Direction.values()) {
									BlockState next = level.getBlockState(pos.relative(direction));
									alone &= !(next.getBlock() instanceof TerrainCarrierBlock) && !next.isSolid();
								}
								if (alone) {
									bare++;
								}
							}
						}
					}
				}
			}
		}
		Microvoxel.LOGGER.info("[probe] dripstone={} blocks of stones finer than blocks: {} ({} quarter cells, {} without a shape, {} with water in them, {} with nothing beside them, from y={} to y={}; by eighths of a block {}); whole dripstone blocks: {}; vanilla's points: {}",
				MicrovoxelConfig.terrain().dripstone(), stones, cells, shapeless, wet, bare, lowest, highest, Arrays.toString(sizes), whole, vanilla);
		long[] grown = QuarterDripstone.grown();
		Microvoxel.LOGGER.info("[probe] great stones: {} of the {} that were to be; clusters: {} of {}; small stones: {} of {}; in {} blocks", grown[1], grown[0], grown[3], grown[2], grown[5], grown[4], grown[6]);
	}

	private static final long LOWER_HALF = QuarterMask.fromLegacyOctants(OctantMask.LOWER);

	/** 1 for whole ground, 2 for a lower half, 0 otherwise. */
	private static int groundKind(LevelChunk chunk, BlockPos pos) {
		BlockState state = chunk.getBlockState(pos);
		if (state.getBlock() instanceof TerrainCarrierBlock) {
			return TerrainStorage.mask(chunk, pos.getX(), pos.getY(), pos.getZ()) == LOWER_HALF ? 2 : 0;
		}
		return state.is(BlockTags.DIRT) || state.is(BlockTags.SAND) || state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(Blocks.GRAVEL) ? 1 : 0;
	}

	/** The quarter columns that a block fills up to its top, for what is on it to rest on; shape is its cells if it has them. */
	private static int covered(BlockState state, long shape) {
		if (!(state.getBlock() instanceof TerrainCarrierBlock)) {
			return state.isAir() || !state.getFluidState().isEmpty() ? 0 : 0xFFFF;
		}
		return QuarterMask.plane(shape, 1, 3);
	}

	/** The quarter columns that have any cell of the shape. */
	private static int footprint(long shape) {
		return (int) (shape | shape >>> 16 | shape >>> 32 | shape >>> 48) & 0xFFFF;
	}

	private static String name(BlockState state) {
		return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString().replace("minecraft:", "");
	}

	/** Draws a vertical slice through spawn, two characters per block in each direction. */
	private static String section(ServerLevel level, BlockPos spawn) {
		int minX = spawn.getX() - SECTION_HALF_WIDTH, maxX = spawn.getX() + SECTION_HALF_WIDTH, z = spawn.getZ();
		// Centre on the typical ground height so one cliff or ravine does not stretch the picture.
		int[] tops = new int[maxX - minX + 1];
		for (int x = minX; x <= maxX; x++) {
			tops[x - minX] = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
		}
		Arrays.sort(tops);
		int minY = tops[tops.length / 2] - 8, maxY = tops[tops.length / 2] + 10;
		StringBuilder out = new StringBuilder();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int halfY = maxY * 2 + 1; halfY >= minY * 2; halfY--) {
			out.append(String.format("%4d ", halfY >> 1));
			for (int halfX = minX * 2; halfX <= maxX * 2 + 1; halfX++) {
				BlockState state = level.getBlockState(pos.set(halfX >> 1, halfY >> 1, z));
				char symbol;
				if (state.getBlock() instanceof TerrainCarrierBlock) {
					long shape = TerrainStorage.mask(level, pos);
					boolean present = QuarterMask.occupied(shape, (halfX & 1) * 2 + 1, (halfY & 1) * 2 + 1, 1);
					symbol = present ? 'o' : state.getValue(TerrainCarrierBlock.WATERLOGGED) ? '~' : ' ';
				} else if (state.isAir()) {
					symbol = ' ';
				} else if (!state.getFluidState().isEmpty()) {
					symbol = '~';
				} else {
					symbol = state.isCollisionShapeFullBlock(level, pos) ? '#' : '\'';
				}
				out.append(symbol);
			}
			out.append('\n');
		}
		return out.toString();
	}
}
