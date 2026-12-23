package dev.microvoxel.debug;

import java.util.Map;
import java.util.TreeMap;

import com.mojang.datafixers.util.Pair;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.nether.QuarterFungi;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Development aid, enabled with {@code -Dmicrovoxel.nether.test=<chunk radius>}: generates the nether about its middle
 * and about the nearest basalt delta and forests, and then the overworld about the nearest mushroom fields and ice spikes, logs
 * what its terrain is made of and how long that took, and stops the server. Run once more with Microvoxel disabled to
 * compare what the features put on it and the time.
 */
public final class NetherProbe {
	private NetherProbe() {
	}

	public static void run(MinecraftServer server, int radius) {
		ServerLevel level = server.getLevel(Level.NETHER);
		report(level, "middle", BlockPos.ZERO, radius);
		report(level, "delta", Biomes.BASALT_DELTAS, radius);
		report(level, "crimson", Biomes.CRIMSON_FOREST, radius);
		report(level, "warped", Biomes.WARPED_FOREST, radius);
		report(server.overworld(), "mushroom", Biomes.MUSHROOM_FIELDS, radius);
		report(server.overworld(), "ice spikes", Biomes.ICE_SPIKES, radius);
		server.halt(false);
	}

	/** As {@link #report(ServerLevel, String, BlockPos, int)}, about the nearest place that is of a biome. */
	private static void report(ServerLevel level, String name, ResourceKey<Biome> biome, int radius) {
		Pair<BlockPos, Holder<Biome>> found = level.findClosestBiome3d(holder -> holder.is(biome), new BlockPos(0, 64, 0), 6400, 32, 64);
		if (found != null) {
			report(level, name, found.getFirst(), radius);
		} else {
			Microvoxel.LOGGER.warn("[nether] no {} found", name);
		}
	}

	private static void report(ServerLevel level, String name, BlockPos center, int radius) {
		Map<String, Integer> partial = new TreeMap<>(), features = new TreeMap<>();
		int lava = 0, water = 0, chunks = 0, partialBlocks = 0;
		long start = System.nanoTime(), slowest = 0;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		int cx = center.getX() >> 4, cz = center.getZ() >> 4;
		for (int x = cx - radius; x <= cx + radius; x++) {
			for (int z = cz - radius; z <= cz + radius; z++) {
				long chunkStart = System.nanoTime();
				LevelChunk chunk = level.getChunk(x, z);
				slowest = Math.max(slowest, System.nanoTime() - chunkStart);
				chunks++;
				for (int bx = 0; bx < 16; bx++) {
					for (int bz = 0; bz < 16; bz++) {
						for (int y = level.dimension() == Level.NETHER ? 0 : 50; y < (level.dimension() == Level.NETHER ? 128 : 200); y++) {
							BlockState state = chunk.getBlockState(pos.set(chunk.getPos().getMinBlockX() + bx, y, chunk.getPos().getMinBlockZ() + bz));
							Block block = state.getBlock();
							if (block instanceof TerrainCarrierBlock carrier) {
								if (TerrainStorage.mask(chunk, pos) == 0) features.merge("empty carrier!", 1, Integer::sum);
								partialBlocks++;
								partial.merge(BuiltInRegistries.BLOCK.getKey(carrier.base()).getPath(), 1, Integer::sum);
								if (state.getValue(TerrainCarrierBlock.LAVALOGGED)) lava++;
								if (state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) water++;
							} else if (block == Blocks.GLOWSTONE || block == Blocks.WEEPING_VINES || block == Blocks.TWISTING_VINES
									|| block == Blocks.CRIMSON_STEM || block == Blocks.WARPED_STEM || block == Blocks.SHROOMLIGHT
									|| block == Blocks.CRIMSON_ROOTS || block == Blocks.WARPED_ROOTS || block == Blocks.NETHER_SPROUTS
									|| block == Blocks.MAGMA_BLOCK || block == Blocks.LAVA || block == Blocks.BASALT || block == Blocks.NETHER_WART_BLOCK
										|| block == Blocks.WARPED_WART_BLOCK || block == Blocks.CRIMSON_HYPHAE || block == Blocks.WARPED_HYPHAE
										|| block instanceof net.minecraft.world.level.block.HugeMushroomBlock || block == Blocks.PACKED_ICE) {
								features.merge(BuiltInRegistries.BLOCK.getKey(block).getPath(), 1, Integer::sum);
							}
						}
					}
				}
			}
		}
		Microvoxel.LOGGER.info("[nether] {} at {}: {} chunks in {} ms, slowest {} ms", name, center.toShortString(), chunks,
				(System.nanoTime() - start) / 1_000_000, slowest / 1_000_000);
		Microvoxel.LOGGER.info("[nether] {} partial blocks: {} ({} hold lava, {} water) {}", name, partialBlocks, lava, water, partial);
		Microvoxel.LOGGER.info("[nether] {} whole blocks: {}", name, features);
		long[] fungi = QuarterFungi.grown();
		Microvoxel.LOGGER.info("[nether] fungi grown so far: {}, of them giants: {}", fungi[0], fungi[1]);
	}
}
