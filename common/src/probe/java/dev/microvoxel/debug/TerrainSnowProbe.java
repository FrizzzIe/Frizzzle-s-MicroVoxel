package dev.microvoxel.debug;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.levelgen.Heightmap;

/** Isolated snow-biome generation and real block support/neighbor/persistence regression. */
public final class TerrainSnowProbe {
	private TerrainSnowProbe() {}

	public static void run(MinecraftServer server) {
		try {
			ServerLevel level = server.overworld();
			var found = level.findClosestBiome3d(b -> b.is(ResourceLocation.parse("minecraft:snowy_plains")),
					level.getSharedSpawnPos(), 6400, 32, 64);
			require(found != null, "No snowy plains for generation regression");
			int snowed = 0, dry = 0, carriers = 0, wet = 0, cold = 0, supported = 0;
			BlockPos snowSample = null;
			Microvoxel.LOGGER.info("[snow-probe] biome={} settings={}", found.getFirst(), dev.microvoxel.config.MicrovoxelConfig.terrain());
			BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
			for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
				var chunk = level.getChunk((found.getFirst().getX() >> 4) + dx, (found.getFirst().getZ() >> 4) + dz);
				for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) {
					int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
					cursor.set(chunk.getPos().getBlockX(x), top, chunk.getPos().getBlockZ(z));
					var state = chunk.getBlockState(cursor);
					if (state.is(Blocks.SNOW)) state = chunk.getBlockState(cursor.move(0, -1, 0));
					if (state.getBlock() instanceof TerrainCarrierBlock) {
						carriers++;
						if (state.getValue(TerrainCarrierBlock.WATERLOGGED)) wet++;
						if (level.getBiome(cursor).value().coldEnoughToSnow(cursor)) cold++;
						if (OctantGround.holdsSnow(state, level, cursor)) supported++;
					}
					if (state.getBlock() instanceof TerrainCarrierBlock && !state.getValue(TerrainCarrierBlock.WATERLOGGED)
							&& level.getBiome(cursor).value().coldEnoughToSnow(cursor)
							&& OctantGround.holdsSnow(state, level, cursor)) {
						if (state.getValue(TerrainCarrierBlock.SNOW)) {
							snowed++;
							if (snowSample == null) snowSample = cursor.immutable();
						}
						else if (QuarterMask.boundary(TerrainStorage.mask(level, cursor), 1, true) != 0xFFFF
								&& level.getBiome(cursor.above()).value().shouldSnow(level, cursor.above())) dry++;
					}
				}
			}
			Microvoxel.LOGGER.info("[snow-probe] surface carriers={} wet={} cold={} supported={} snowy={} bareCold={}", carriers, wet, cold, supported, snowed, dry);
			require(snowed > 0, "Snow feature never snowed on generated carriers");
			require(dry == 0, "Bare supported cold surface carriers: " + dry);

			BlockPos pos = snowSample.above(8);
			level.setBlock(pos.below(), Blocks.GRASS_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
			byte[] heights = {0, 1, 2, 3, 4, 3, 2, 1, 1, 2, 3, 4, 4, 3, 2, 1};
			long mask = QuarterMask.fromColumns(heights);
			TerrainEdits.set(level, pos, Blocks.DIRT.defaultBlockState(), mask);
			var snow = Blocks.SNOW.defaultBlockState();
			require(snow.canSurvive(level, pos.above()), "Vanilla shouldSnow support rejected carrier");
			require(level.getBiome(pos).value().shouldSnow(level, pos.above()), "Precipitation cannot reach carrier snow writer");
			require(OctantGround.snow(level, pos.above(), Block.UPDATE_ALL), "Carrier snow writer declined partial ground");
			require(level.getBlockState(pos).getValue(TerrainCarrierBlock.SNOW), "Snow flag missing");
			require(level.getBlockState(pos.above()).isAir(), "A floating vanilla sheet was created");
			require(TerrainStorage.mask(level, pos) == mask, "Snow update lost terrain geometry");
			require(level.getBlockState(pos.below()).getValue(SnowyDirtBlock.SNOWY), "Floor gap did not snow on grass below");
			var shape = level.getBlockState(pos).getShape(level, pos);
			for (int cell = 0; cell < 16; cell++) {
				double x = (cell & 3) * 0.25 + 0.125, z = (cell >> 2) * 0.25 + 0.125;
				double y = heights[cell] * 0.25 + 0.0625;
				require(shape.toAabbs().stream().anyMatch(box -> box.contains(x, y, z)), "Snow absent at quarter column " + cell);
			}
			var saved = ChunkSerializer.write(level, level.getChunkAt(pos));
			boolean savedSnow = false;
			var sections = saved.getList("sections", 10);
			for (int i = 0; i < sections.size(); i++) {
				var palette = sections.getCompound(i).getCompound("block_states").getList("palette", 10);
				for (int j = 0; j < palette.size(); j++) {
					savedSnow |= palette.getCompound(j).getCompound("Properties").getString("snow").equals("true");
				}
			}
			require(saved.contains("microvoxel:terrain") && savedSnow, "Snow state or geometry not serialized");
			level.setBlock(pos.above(), Blocks.STONE.defaultBlockState(), Block.UPDATE_ALL);
			require(!level.getBlockState(pos).getValue(TerrainCarrierBlock.SNOW), "Built-over snow did not clear");
			level.setBlock(pos.above(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			TerrainEdits.set(level, pos, OctantBlocks.carrierOf(Blocks.DIRT).state(true), mask);
			require(!snow.canSurvive(level, pos.above()), "Snow survived on open water");
			TerrainEdits.set(level, pos, Blocks.DIRT.defaultBlockState(), mask);
			level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
			require(snow.canSurvive(level, pos.above()), "Unsupported gaps rejected snow on occupied terrain columns");
			OctantGround.snow(level, pos.above(), Block.UPDATE_ALL);
			var unsupported = level.getBlockState(pos).getShape(level, pos);
			require(unsupported.toAabbs().stream().noneMatch(box -> box.contains(0.125, 0.0625, 0.125)), "Snow floated over unsupported floor gap");
			Microvoxel.LOGGER.info("[snow-probe] PASS naturallySnowed={} bareColdCarriers={} quarterHeights=0..4 geometryPreserved=true support/weather/neighbor/NBT=true", snowed, dry);
		} finally {
			server.halt(false);
		}
	}

	private static void require(boolean condition, String message) {
		if (!condition) throw new IllegalStateException(message);
	}
}
