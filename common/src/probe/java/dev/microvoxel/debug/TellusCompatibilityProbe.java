package dev.microvoxel.debug;

import dev.microvoxel.terrain.geometry.OctantMask;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.util.HashMap;
import java.util.EnumSet;
import java.util.Map;

import com.google.common.cache.Cache;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.compat.TellusOctants;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.FixedBiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.UpgradeData;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

/** Explicit development-only probe using a real Tellus JAR and deterministic, in-memory DEM tiles. */
public final class TellusCompatibilityProbe {
	private TellusCompatibilityProbe() {
	}

	public static void run(MinecraftServer server) {
		try {
			test(server.overworld());
			Microvoxel.LOGGER.info("[tellus-test] PASS: real Tellus generation, adjacent chunks, late refinement, water, snow, solid support and protected materials");
			server.halt(false);
		} catch (ReflectiveOperationException | RuntimeException | AssertionError error) {
			throw new IllegalStateException("Tellus compatibility probe failed", error);
		}
	}

	@SuppressWarnings("unchecked")
	private static void test(ServerLevel level) throws ReflectiveOperationException {
		Class<?> settingType = Class.forName("com.yucareux.tellus.worldgen.EarthGeneratorSettings");
		Codec<Object> codec = (Codec<Object>) settingType.getField("CODEC").get(null);
		Object settings = codec.parse(JsonOps.INSTANCE, JsonParser.parseString("""
				{"world_scale":30,"height_offset":64,"spawn_latitude":0,"spawn_longitude":0,
				 "max_altitude":384,"enable_water":false,"enable_roads":false,"enable_buildings":false,
				 "custom_trees":false,"automatic_height_scaling":false,"thin_shell_terrain":false,
				 "river_lake_shoreline_blend":0,"ocean_shoreline_blend":0}
				""")).getOrThrow();
		Class<?> generatorType = Class.forName("com.yucareux.tellus.worldgen.EarthChunkGenerator");
		BiomeSource biome = new FixedBiomeSource(level.registryAccess().registryOrThrow(Registries.BIOME).getHolderOrThrow(Biomes.PLAINS));
		ChunkGenerator generator = (ChunkGenerator) generatorType.getConstructor(BiomeSource.class, settingType).newInstance(biome, settings);
		seedElevation(generatorType);
		RandomState random = RandomState.create(level.registryAccess().registryOrThrow(Registries.NOISE_SETTINGS)
				.getHolderOrThrow(NoiseGeneratorSettings.OVERWORLD).value(),
				level.registryAccess().registryOrThrow(Registries.NOISE).asLookup(), 17);
		ProtoChunk[] chunks = new ProtoChunk[3];
		int total = 0, totalQuarter = 0;
		for (int i = 0; i < chunks.length; i++) {
			ChunkPos pos = new ChunkPos(i - 1, 0);
			ProtoChunk chunk = new ProtoChunk(pos, UpgradeData.EMPTY, level, level.registryAccess().registryOrThrow(Registries.BIOME), null);
			generator.createBiomes(random, Blender.empty(), level.structureManager(), chunk).join();
			generator.fillFromNoise(Blender.empty(), random, level.structureManager(), chunk).join();
			chunks[i] = chunk;
			int count = count(chunk);
			if (MicrovoxelConfig.terrain().enabled()) {
				require(count > 0, "No octants generated in " + pos + "; Tellus Mixin did not refine its natural surface");
			}
			total += count;
			totalQuarter += countQuarter(chunk);
			Microvoxel.LOGGER.info("[tellus-test] chunk {}: {} partial terrain blocks", pos, count);
		}
		if (!MicrovoxelConfig.terrain().enabled()) {
			require(total == 0, "Disabled octants modified Tellus terrain");
			return;
		}
		require(totalQuarter > 0, "Tellus generated no quarter cells");
		Map<Long, Object> contexts = (Map<Long, Object>) field(generatorType, "chunkDecorationContexts").get(generator);
		// Regeneration after both neighbors exist must reproduce the same surface at the chunk boundary.
		ProtoChunk repeated = new ProtoChunk(chunks[0].getPos(), UpgradeData.EMPTY, level,
				level.registryAccess().registryOrThrow(Registries.BIOME), null);
		generator.createBiomes(random, Blender.empty(), level.structureManager(), repeated).join();
		generator.fillFromNoise(Blender.empty(), random, level.structureManager(), repeated).join();
		BlockPos.MutableBlockPos edge = new BlockPos.MutableBlockPos();
		for (int z = 0; z < 16; z++) {
			for (int y = repeated.getMinBuildHeight(); y < repeated.getMaxBuildHeight(); y++) {
				for (int x : new int[] { -2, -1 }) {
					edge.set(x, y, z);
					require(repeated.getBlockState(edge) == chunks[0].getBlockState(edge), "Chunk edge depends on generation order");
				}
			}
		}
		testRefinement(generator, chunks[2], contexts.get(chunks[2].getPos().toLong()));
		ProtoChunk chunk = chunks[1];
		Object context = contexts.get(chunk.getPos().toLong());
		int[] heights = (int[]) method(context.getClass(), "terrainSurfaces").invoke(context);
		boolean[] water = (boolean[]) method(context.getClass(), "waterFlags").invoke(context);
		TellusOctants adapter = new TellusOctants(generator);
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		// Replacing a generated block with an ore must never make that ore an octant or remove it.
		int oreY = heights[0];
		chunk.setBlockState(new BlockPos(0, oreY, 0), Blocks.DIAMOND_ORE.defaultBlockState(), false);
		adapter.refine(chunk, null);
		require(chunk.getBlockState(new BlockPos(0, oreY, 0)).is(Blocks.DIAMOND_ORE), "Ore was changed");
		// A water column is kept flat and the opened part of its bank becomes waterlogged.
		for (int z = 0; z < 16; z++) {
			for (int x = 1; x < 16; x++) {
				int index = z * 16 + x;
				water[index] = true;
				chunk.setBlockState(cursor.set(x, heights[index], z), Blocks.STONE.defaultBlockState(), false);
				chunk.setBlockState(cursor.set(x, heights[index] + 1, z), Blocks.WATER.defaultBlockState(), false);
				chunk.setBlockState(cursor.set(x, heights[index] + 2, z), Blocks.WATER.defaultBlockState(), false);
			}
		}
		adapter.refine(chunk, null);
		int wet = 0;
		for (int z = 0; z < 16; z++) {
			for (int x = 1; x < 16; x++) {
				int index = z * 16 + x;
				BlockState state = chunk.getBlockState(cursor.set(x, heights[index], z));
				if (state.getBlock() instanceof TerrainCarrierBlock && state.getValue(TerrainCarrierBlock.WATERLOGGED)) {
					wet++;
				}
				require(chunk.getBlockState(cursor.set(x, heights[index] + 1, z)).is(Blocks.WATER), "Water surface was replaced");
			}
		}
		require(wet > 0, "Underwater banks have no waterlogged cells");
		// Tellus's direct snow writer must settle its layer onto lower cells.
		BlockPos ground = new BlockPos(0, heights[16], 1);
		lowerGrass(chunk, ground);
		chunk.setBlockState(ground.above(), Blocks.SNOW.defaultBlockState(), false);
		adapter.settleSnow(chunk);
		require(chunk.getBlockState(ground).getValue(TerrainCarrierBlock.SNOW), "Snow did not settle onto lower cells");
		require(chunk.getBlockState(ground.above()).isAir(), "Snow layer still floats above lower cells");
		// Weather can add snow after Tellus has discarded the generation context.
		lowerGrass(chunk, ground);
		chunk.setBlockState(ground.above(), Blocks.SNOW.defaultBlockState(), false);
		for (int y = ground.getY() + 2; y < chunk.getMaxBuildHeight(); y++) {
			chunk.setBlockState(new BlockPos(ground.getX(), y, ground.getZ()), Blocks.AIR.defaultBlockState(), false);
		}
		Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES));
		contexts.remove(chunk.getPos().toLong());
		adapter.settleSnow(chunk);
		require(chunk.getBlockState(ground).getValue(TerrainCarrierBlock.SNOW), "Weather snow needs a discarded generation context");
		contexts.put(chunk.getPos().toLong(), context);
		BlockState trunk = Blocks.OAK_LOG.defaultBlockState();
		method(generatorType, "setChunkBlock", net.minecraft.world.level.WorldGenLevel.class,
				net.minecraft.world.level.chunk.ChunkAccess.class, BlockPos.MutableBlockPos.class, BlockState.class)
				.invoke(generator, null, chunk, ground.above().mutable(), trunk);
		require(chunk.getBlockState(ground).is(Blocks.GRASS_BLOCK), "Solid feature support left a gap under the trunk");
		Microvoxel.LOGGER.info("[tellus-test] {} initial octants, {} quarter templates; {} waterlogged bank blocks; edge, ore, snow and support assertions passed", total, totalQuarter, wet);
	}

	private static void testRefinement(ChunkGenerator generator, ProtoChunk chunk, Object decoration) throws ReflectiveOperationException {
		int[] heights = (int[]) method(decoration.getClass(), "terrainSurfaces").invoke(decoration);
		int[] cover = (int[]) method(decoration.getClass(), "coverClasses").invoke(decoration);
		Map<String, Object> data = new HashMap<>();
		data.put("pos", chunk.getPos());
		data.put("minY", chunk.getMinBuildHeight());
		data.put("maxY", chunk.getMaxBuildHeight() - 1);
		data.put("terrainSurfaces", heights);
		data.put("waterSurfaces", heights.clone());
		data.put("waterFlags", new boolean[256]);
		data.put("coverClasses", cover);
		data.put("visualCoverClasses", cover);
		data.put("surfaceCoverClasses", cover);
		data.put("oceanFlags", new boolean[256]);
		data.put("biomeCache", method(decoration.getClass(), "biomeCache").invoke(decoration));
		data.put("fallbackBiome", method(decoration.getClass(), "fallbackBiome").invoke(decoration));
		data.put("generationStamp", 1L);
		data.put("shell", record("TerrainShellBuildResult", data));
		data.put("context", record("ChunkGenerationContext", data));
		Object grid = method(generator.getClass(), "buildHeightGrid", ChunkPos.class, int.class, int.class, boolean.class, boolean.class)
				.invoke(generator, chunk.getPos(), 4, 24, false, true);
		int[] gridHeights = (int[]) method(grid.getClass(), "heightGrid").invoke(grid);
		for (String field : new String[] { "terrainShellBedrockSkinTopYs", "terrainShellBedrockCurtainBottomYs" }) {
			String compute = "compute" + Character.toUpperCase(field.charAt(0)) + field.substring(1);
			data.put(field, method(generator.getClass(), compute, int[].class, int[].class, int.class, int.class, int.class, int.class)
					.invoke(generator, heights, gridHeights, 24, 4, chunk.getMinBuildHeight(), chunk.getMaxBuildHeight() - 1));
		}
		data.put("slopeDiffs", new int[256]);
		data.put("convexities", new int[256]);
		Object refinement = record("PreparedTerrainRefinement", data);
		method(generator.getClass(), "applyTerrainRefinementPatch", net.minecraft.world.level.chunk.ChunkAccess.class,
				refinement.getClass()).invoke(generator, chunk, refinement);
		require(count(chunk) > 0, "Tellus's late terrain rewrite erased the octants");
		Microvoxel.LOGGER.info("[tellus-test] late terrain rewrite retained {} partial blocks", count(chunk));
	}

	private static Object record(String name, Map<String, Object> values) throws ReflectiveOperationException {
		Class<?> type = Class.forName("com.yucareux.tellus.worldgen.EarthChunkGenerator$" + name);
		RecordComponent[] components = type.getRecordComponents();
		Class<?>[] signature = new Class<?>[components.length];
		Object[] arguments = new Object[components.length];
		for (int i = 0; i < components.length; i++) {
			signature[i] = components[i].getType();
			arguments[i] = values.get(components[i].getName());
		}
		Constructor<?> constructor = type.getDeclaredConstructor(signature);
		constructor.setAccessible(true);
		return constructor.newInstance(arguments);
	}

	@SuppressWarnings("unchecked")
	private static void seedElevation(Class<?> generatorType) throws ReflectiveOperationException {
		Object source = field(generatorType, "ELEVATION_SOURCE").get(null);
		Cache<Object, Object> cache = (Cache<Object, Object>) field(source.getClass(), "cache").get(source);
		Class<?> rasterType = Class.forName("com.yucareux.tellus.world.data.elevation.ShortRaster");
		Method wrap = method(rasterType, "wrap", int.class, int.class, short[].class);
		Class<?> keyType = Class.forName("com.yucareux.tellus.world.data.elevation.TellusElevationSource$TileKey");
		Constructor<?> keyConstructor = keyType.getDeclaredConstructor(int.class, int.class, int.class);
		keyConstructor.setAccessible(true);
		for (int zoom = 8; zoom <= 18; zoom++) {
			int center = 1 << (zoom - 1);
			double pixelMeters = 40_075_017.0 / ((1 << zoom) * 512.0);
			for (int tileX = center - 1; tileX <= center + 1; tileX++) {
				short[] samples = new short[512 * 512];
				for (int x = 0; x < 512; x++) {
					double meters = 3000 + ((tileX - center) * 512.0 + x) * pixelMeters * 0.6;
					short height = (short) Math.clamp(Math.round(meters), Short.MIN_VALUE, Short.MAX_VALUE);
					for (int z = 0; z < 512; z++) {
						samples[z * 512 + x] = height;
					}
				}
				Object raster = wrap.invoke(null, 512, 512, samples);
				for (int tileZ = center - 1; tileZ <= center + 1; tileZ++) {
					cache.put(keyConstructor.newInstance(zoom, tileX, tileZ), raster);
				}
			}
		}
	}

	private static int count(ProtoChunk chunk) {
		int count = 0;
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				for (int y = chunk.getMinBuildHeight(); y < chunk.getMaxBuildHeight(); y++) {
					if (chunk.getBlockState(cursor.set(chunk.getPos().getMinBlockX() + x, y, z)).getBlock() instanceof TerrainCarrierBlock) {
						count++;
					}
				}
			}
		}
		return count;
	}

	private static int countQuarter(ProtoChunk chunk) {
		int count = 0;
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				for (int y = chunk.getMinBuildHeight(); y < chunk.getMaxBuildHeight(); y++) {
					BlockState state = chunk.getBlockState(cursor.set(chunk.getPos().getMinBlockX() + x, y, z));
					long mask = state.getBlock() instanceof TerrainCarrierBlock ? TerrainStorage.mask(chunk, cursor.getX(), y, z) : 0;
					// Of cells that halves could not make.
					if (mask != 0 && mask != QuarterMask.FULL && QuarterMask.halved(mask) != mask) {
						count++;
					}
				}
			}
		}
		return count;
	}

	/** Grass of only the lower half of its cells, which leaves room for snow on top. */
	private static void lowerGrass(ProtoChunk chunk, BlockPos pos) {
		chunk.setBlockState(pos, OctantBlocks.carrierOf(Blocks.GRASS_BLOCK).state(false), false);
		TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), QuarterMask.fromLegacyOctants(OctantMask.LOWER));
	}

	private static void require(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}

	private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
		Field field = type.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	private static Method method(Class<?> type, String name, Class<?>... parameters) throws ReflectiveOperationException {
		Method method = type.getDeclaredMethod(name, parameters);
		method.setAccessible(true);
		return method;
	}
}
