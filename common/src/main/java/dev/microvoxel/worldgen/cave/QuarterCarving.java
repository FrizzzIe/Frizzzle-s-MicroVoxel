package dev.microvoxel.worldgen.cave;

import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import org.apache.commons.lang3.mutable.MutableBoolean;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.carver.CarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.NetherWorldCarver;
import net.minecraft.world.level.levelgen.carver.WorldCarver;

/**
 * Cuts the tunnels, rooms and canyons of carvers out of the terrain in quarter cells, where vanilla takes out the
 * blocks whose middles they reach.
 *
 * <p>A carver cuts its way as a row of ellipsoids, and asks of each block whether its middle is in one. The same
 * question is asked here of the middle of each quarter cell, in the same measure: vanilla takes its heights from a
 * block lower than the block, and so do the cells. Only the blocks at the edge of an ellipsoid can be part in it,
 * those of which some block around has its middle on the other side; the others are taken out or left whole as
 * vanilla has them. What is cut away of a block is filled as vanilla would fill all of it, with air or water; a
 * block that would be lava, or that is not a ground with quarters, is left to vanilla.
 *
 * <p>A block is only marked carved once all of it is gone, so that the next ellipsoid along can take more of it.
 * Whatever is left in the air over a tunnel is taken away afterwards by {@link dev.microvoxel.worldgen.FloatingTerrain}.
 */
public final class QuarterCarving {
	/** What a carver lends to cutting its blocks. */
	public interface Carver {
		boolean microvoxel$carveBlock(CarvingContext context, CarverConfiguration config, ChunkAccess chunk, Function<BlockPos, Holder<Biome>> biomes,
				CarvingMask carved, BlockPos.MutableBlockPos pos, BlockPos.MutableBlockPos check, Aquifer aquifer, MutableBoolean surface);

		boolean microvoxel$canReplace(CarverConfiguration config, BlockState state);

		@Nullable
		BlockState microvoxel$carveState(CarvingContext context, CarverConfiguration config, BlockPos pos, Aquifer aquifer);
	}

	/** What becomes of a block at the edge: nothing, part of it taken out, all of it, or as vanilla would have it. */
	private enum Cut { NONE, DONE, WHOLE, VANILLA }

	private QuarterCarving() {
	}

	/** Whether a carver's ellipsoids are cut in quarters. Nether carvers fill their own way and keep whole blocks. */
	public static boolean applies(Object carver, CarverConfiguration config) {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		return settings.enabled() && settings.caves() && !(carver instanceof NetherWorldCarver)
				&& !config.debugSettings.isDebugMode();
	}

	/** As {@code WorldCarver.carveEllipsoid}, with the same bounds, order and marks for the blocks it takes out whole. */
	public static boolean carve(Carver carver, CarvingContext context, CarverConfiguration config, ChunkAccess chunk,
			Function<BlockPos, Holder<Biome>> biomes, Aquifer aquifer, double x, double y, double z, double horizontal, double vertical,
			CarvingMask carved, WorldCarver.CarveSkipChecker skip) {
		ChunkPos chunkPos = chunk.getPos();
		double reach = 16.0 + horizontal * 2.0;
		if (Math.abs(x - chunkPos.getMiddleBlockX()) > reach || Math.abs(z - chunkPos.getMiddleBlockZ()) > reach) {
			return false;
		}
		int minX = chunkPos.getMinBlockX(), minZ = chunkPos.getMinBlockZ();
		int x0 = Math.max(Mth.floor(x - horizontal) - minX - 1, 0), x1 = Math.min(Mth.floor(x + horizontal) - minX, 15);
		int z0 = Math.max(Mth.floor(z - horizontal) - minZ - 1, 0), z1 = Math.min(Mth.floor(z + horizontal) - minZ, 15);
		// Vanilla goes from the top down to just over the bottom; no cell of a block outside that is in the ellipsoid.
		int bottom = Math.max(Mth.floor(y - vertical) - 1, context.getMinGenY() + 1) + 1;
		int top = Math.min(Mth.floor(y + vertical) + 1, context.getMinGenY() + context.getGenDepth() - 1 - (chunk.isUpgrading() ? 0 : 7));
		if (x0 > x1 || z0 > z1 || bottom > top) {
			return false;
		}
		// Which blocks vanilla takes out, here and one block around: those over the next chunk too, as its carving
		// asks the same. Above and below the heights vanilla goes to, nothing is.
		int sizeX = x1 - x0 + 3, sizeZ = z1 - z0 + 3, sizeY = top - bottom + 3;
		boolean[] middles = new boolean[sizeX * sizeZ * sizeY];
		for (int i = 0; i < sizeX; i++) {
			int wx = minX + x0 - 1 + i;
			double dx = (wx + 0.5 - x) / horizontal;
			double dx2 = dx * dx;
			if (dx2 >= 1.0) continue;
			for (int k = 0; k < sizeZ; k++) {
				int wz = minZ + z0 - 1 + k;
				double dz = (wz + 0.5 - z) / horizontal;
				if (dx2 + dz * dz >= 1.0) continue;
				int base = (i * sizeZ + k) * sizeY;
				for (int j = 1; j < sizeY - 1; j++) {
					int wy = bottom - 1 + j;
					middles[base + j] = !skip.shouldSkip(context, dx, (wy - 0.5 - y) / vertical, dz, wy);
				}
			}
		}
		boolean any = false;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(), check = new BlockPos.MutableBlockPos();
		for (int lx = x0; lx <= x1; lx++) {
			int wx = chunkPos.getBlockX(lx), i = lx - x0 + 1;
			for (int lz = z0; lz <= z1; lz++) {
				int wz = chunkPos.getBlockZ(lz), k = lz - z0 + 1;
				MutableBoolean surface = new MutableBoolean(false);
				for (int wy = top; wy >= bottom; wy--) {
					int j = wy - bottom + 1;
					boolean middle = middles[(i * sizeZ + k) * sizeY + j];
					boolean edge = edge(middles, sizeZ, sizeY, i, j, k, middle);
					if (!middle && !edge || carved.get(lx, wy, lz)) {
						continue;
					}
					pos.set(wx, wy, wz);
					if (edge) {
						long cells = cells(context, skip, x, y, z, horizontal, vertical, wx, wy, wz);
						if (cells == 0) {
							continue;
						}
						if (cells != QuarterMask.FULL) {
							Cut cut = cut(carver, context, config, chunk, aquifer, pos, cells, surface);
							any |= cut == Cut.DONE;
							if (cut == Cut.NONE || cut == Cut.DONE || cut == Cut.VANILLA && !middle) {
								continue;
							}
						}
					}
					carved.set(lx, wy, lz);
					any |= carver.microvoxel$carveBlock(context, config, chunk, biomes, carved, pos, check, aquifer, surface);
				}
			}
		}
		return any;
	}

	/** Whether a block is on the other side of the ellipsoid's edge from one of the 26 around it. */
	private static boolean edge(boolean[] middles, int sizeZ, int sizeY, int i, int j, int k, boolean middle) {
		for (int di = -1; di <= 1; di++) {
			for (int dk = -1; dk <= 1; dk++) {
				int row = ((i + di) * sizeZ + k + dk) * sizeY + j;
				if (middles[row - 1] != middle || middles[row] != middle || middles[row + 1] != middle) {
					return true;
				}
			}
		}
		return false;
	}

	/** The quarter cells of a block whose middles are in the ellipsoid, as a {@link QuarterMask}. */
	public static long cells(CarvingContext context, WorldCarver.CarveSkipChecker skip, double x, double y, double z,
			double horizontal, double vertical, int wx, int wy, int wz) {
		double dx0 = (wx + 0.125 - x) / horizontal, dx1 = (wx + 0.375 - x) / horizontal,
				dx2 = (wx + 0.625 - x) / horizontal, dx3 = (wx + 0.875 - x) / horizontal;
		double dx0Sq = dx0 * dx0, dx1Sq = dx1 * dx1, dx2Sq = dx2 * dx2, dx3Sq = dx3 * dx3;
		if (dx0Sq >= 1.0 && dx1Sq >= 1.0 && dx2Sq >= 1.0 && dx3Sq >= 1.0) {
			return 0L;
		}
		double dz0 = (wz + 0.125 - z) / horizontal, dz1 = (wz + 0.375 - z) / horizontal,
				dz2 = (wz + 0.625 - z) / horizontal, dz3 = (wz + 0.875 - z) / horizontal;
		double dz0Sq = dz0 * dz0, dz1Sq = dz1 * dz1, dz2Sq = dz2 * dz2, dz3Sq = dz3 * dz3;
		long cells = 0;
		for (int qy = 0; qy < 4; qy++) {
			double dy = (wy + (2 * qy + 1) / 8.0 - 1 - y) / vertical;
			for (int qz = 0; qz < 4; qz++) {
				double dz = qz == 0 ? dz0 : qz == 1 ? dz1 : qz == 2 ? dz2 : dz3;
				double dzSq = qz == 0 ? dz0Sq : qz == 1 ? dz1Sq : qz == 2 ? dz2Sq : dz3Sq;
				if (dzSq >= 1.0) continue;
				if (dx0Sq + dzSq < 1.0 && !skip.shouldSkip(context, dx0, dy, dz, wy)) cells |= 1L << QuarterMask.index(0, qy, qz);
				if (dx1Sq + dzSq < 1.0 && !skip.shouldSkip(context, dx1, dy, dz, wy)) cells |= 1L << QuarterMask.index(1, qy, qz);
				if (dx2Sq + dzSq < 1.0 && !skip.shouldSkip(context, dx2, dy, dz, wy)) cells |= 1L << QuarterMask.index(2, qy, qz);
				if (dx3Sq + dzSq < 1.0 && !skip.shouldSkip(context, dx3, dy, dz, wy)) cells |= 1L << QuarterMask.index(3, qy, qz);
			}
		}
		return cells;
	}

	/** As vanilla asks it: inside the ellipsoid's outline from above, and not left out by the carver. */
	private static boolean inside(CarvingContext context, WorldCarver.CarveSkipChecker skip, double dx, double dy, double dz, int wy) {
		return dx * dx + dz * dz < 1.0 && !skip.shouldSkip(context, dx, dy, dz, wy);
	}

	/** Takes the cells away from a block at the edge, if it is ground that can be part of a block. */
	private static Cut cut(Carver carver, CarvingContext context, CarverConfiguration config, ChunkAccess chunk, Aquifer aquifer,
			BlockPos.MutableBlockPos pos, long cells, MutableBoolean surface) {
		BlockState state = chunk.getBlockState(pos);
		Block block = state.getBlock();
		Block base = block instanceof TerrainCarrierBlock carrier ? carrier.base() : block;
		TerrainCarrierBlock carrier = OctantBlocks.carrierOf(base);
		if (carrier == null || !carrier.ground() || !carver.microvoxel$canReplace(config, state)) {
			return Cut.VANILLA;
		}
		long stored = block instanceof TerrainCarrierBlock ? TerrainStorage.mask(chunk, pos.getX(), pos.getY(), pos.getZ()) : 0;
		long solid = stored == 0 ? QuarterMask.FULL : stored;
		long rest = solid & ~cells;
		if (rest == solid) {
			return Cut.NONE;
		}
		if (rest == 0) {
			return Cut.WHOLE;
		}
		BlockState fill = carver.microvoxel$carveState(context, config, pos, aquifer);
		if (fill == null) {
			// The aquifer keeps a wall there.
			return Cut.NONE;
		}
		boolean water = fill.is(Blocks.WATER);
		if (!water && !fill.isAir()) {
			return Cut.VANILLA;
		}
		if (base == Blocks.GRASS_BLOCK || base == Blocks.MYCELIUM) {
			surface.setTrue();
		}
		boolean waterlogged = water || state.hasProperty(TerrainCarrierBlock.WATERLOGGED) && state.getValue(TerrainCarrierBlock.WATERLOGGED);
		dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, block == carrier ? state.setValue(TerrainCarrierBlock.WATERLOGGED, waterlogged) : carrier.state(waterlogged));
		TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), rest);
		return Cut.DONE;
	}
}
