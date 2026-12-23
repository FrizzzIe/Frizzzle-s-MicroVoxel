package dev.microvoxel.worldgen.cliff;

import dev.microvoxel.MinecraftAccess;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.CliffSnow;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.TerrainRecovery;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;

/** Colors exposed rock after biome surfaces, then pairs collapse scars with grounded fallen slabs. */
public final class CliffMaterials {
	private static final Direction[] SIDES = {Direction.WEST, Direction.EAST, Direction.NORTH, Direction.SOUTH};

	private CliffMaterials() { }

	/** Dirt features run after surface coloring and may cross chunks; check at placement, not a later sweep. */
	public static boolean rejectsSoilDeposit(WorldGenLevel level, BlockPos pos, BlockState replacement) {
		if (!replacement.is(Blocks.DIRT) && !replacement.is(Blocks.COARSE_DIRT)) return false;
		TerrainSettings settings = TerrainRecovery.settings();
		if (!settings.enabled() || !settings.cliffs()) return false;
		ChunkAccess chunk = level.getChunk(pos.getX() >> 4, pos.getZ() >> 4);
		if (!((CliffFaces) chunk).microvoxel$isCliffFace(pos.getX(), pos.getY(), pos.getZ())) return false;
		int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, pos.getX() & 15, pos.getZ() & 15);
		return pos.getY() < top - 8 && exposed(level, chunk, pos, new BlockPos.MutableBlockPos())
				&& !CliffSnow.retains(level, chunk, pos);
	}

	public static void apply(WorldGenRegion region, RandomState random, ChunkAccess chunk) {
		TerrainSettings settings = TerrainRecovery.settings();
		if (!settings.enabled() || !settings.cliffs()) return;
		long seed = random.getOrCreateRandomFactory(Microvoxel.randomId("cliff_geology")).fromHashOf("provinces").nextLong();
		CliffGeology geology = new CliffGeology(seed);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(), adjacent = new BlockPos.MutableBlockPos();
		int low = Math.max(MinecraftAccess.minY(chunk), region.getSeaLevel() - 8);
		it.unimi.dsi.fastutil.longs.LongSet faces = ((CliffFaces) chunk).microvoxel$cliffFaces();
		TerrainStorage.beginBatch(chunk);
		try {
			if (faces != null && !faces.isEmpty()) {
				BlockState[] columnMaterials = new BlockState[256];
				int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
				int minBuildY = MinecraftAccess.minY(chunk);
				var sections = chunk.getSections();
				BlockState stoneState = Blocks.STONE.defaultBlockState();
				var it = faces.iterator();
				while (it.hasNext()) {
					long packed = it.nextLong();
					int wx = BlockPos.getX(packed), y = BlockPos.getY(packed), wz = BlockPos.getZ(packed);
					if (y < low) continue;
					int lx = wx - minX, lz = wz - minZ;
					if ((lx | lz) < 0 || lx >= 16 || lz >= 16) continue;
					int secIdx = (y - minBuildY) >> 4;
					if (secIdx < 0 || secIdx >= sections.length) continue;
					var sec = sections[secIdx];
					int ly = y & 15;
					BlockState state = sec.getBlockState(lx, ly, lz);
					boolean isCarrier = state.getBlock() instanceof TerrainCarrierBlock;
					BlockState base = isCarrier ? ((TerrainCarrierBlock) state.getBlock()).base().defaultBlockState() : state;
					boolean isStone = base == stoneState;
					boolean isSnow = !isStone && base.is(Blocks.SNOW_BLOCK);
					boolean isSoil = !isStone && !isSnow && (base.is(Blocks.DIRT) || base.is(Blocks.GRASS_BLOCK)
							|| base.is(Blocks.COARSE_DIRT) || base.is(Blocks.PODZOL));
					if (!isStone && !isSnow && !isSoil) continue;
					int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, lx, lz);
					if (y > top) continue;
					int colIdx = (lz << 4) | lx;
					BlockState material = columnMaterials[colIdx];
					if (material == null) {
						material = material(geology.rock(wx + 0.5, wz + 0.5));
						columnMaterials[colIdx] = material;
					}
					if (isStone) {
						if (material == stoneState) continue;
						pos.set(wx, y, wz);
						if (exposed(region, chunk, sec, state, isCarrier, lx, ly, lz, pos, adjacent)) {
							if (!isCarrier) {
								sec.getStates().getAndSetUnchecked(lx, ly, lz, material);
							} else {
								dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, OctantBlocks.withShapeOf(state, material));
							}
						}
						continue;
					}
					if (isSoil) {
						if (y < top - 8) {
							pos.set(wx, y, wz);
							if (exposed(region, chunk, sec, state, isCarrier, lx, ly, lz, pos, adjacent) && !CliffSnow.retains(region, chunk, pos)) {
								dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, OctantBlocks.withShapeOf(state, material));
							}
						}
						continue;
					}
					// isSnow
					pos.set(wx, y, wz);
					if (!CliffSnow.retains(region, chunk, pos)) {
						BlockState rock = exposed(region, chunk, sec, state, isCarrier, lx, ly, lz, pos, adjacent) ? material : stoneState;
						dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, OctantBlocks.withShapeOf(state, rock));
					}
				}
			}
			CliffTalus.apply(chunk, geology, seed, region.getSeaLevel());
		} finally {
			TerrainStorage.endBatch(chunk);
		}
	}

	static BlockState material(CliffGeology.Rock kind) {
		return switch (kind) {
			case STONE -> Blocks.STONE.defaultBlockState();
			case SANDSTONE -> Blocks.SANDSTONE.defaultBlockState();
			case GRANITE -> Blocks.GRANITE.defaultBlockState();
			case LIMESTONE -> Blocks.CALCITE.defaultBlockState();
			case BASALT -> Blocks.BASALT.defaultBlockState();
		};
	}

	private static boolean exposed(WorldGenLevel region, ChunkAccess chunk, BlockPos pos, BlockPos.MutableBlockPos adjacent) {
		BlockState own = chunk.getBlockState(pos);
		boolean ownCarrier = own.getBlock() instanceof TerrainCarrierBlock;
		int secIdx = chunk.getSectionIndex(pos.getY());
		var sec = secIdx >= 0 && secIdx < chunk.getSectionsCount() ? chunk.getSection(secIdx) : null;
		return exposed(region, chunk, sec, own, ownCarrier, pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, pos, adjacent);
	}

	private static boolean exposed(WorldGenLevel region, ChunkAccess chunk, net.minecraft.world.level.chunk.LevelChunkSection sec,
			BlockState own, boolean ownCarrier, int lx, int ly, int lz, BlockPos pos, BlockPos.MutableBlockPos adjacent) {
		long mask = ownCarrier ? TerrainStorage.mask(chunk, pos.getX(), pos.getY(), pos.getZ()) : QuarterMask.FULL;
		if (CliffSurface.internalSide(mask)) return true;
		for (Direction side : SIDES) {
			int nlx = lx + side.getStepX(), nlz = lz + side.getStepZ();
			boolean local = sec != null && (nlx | nlz) >= 0 && nlx < 16 && nlz < 16;
			BlockState state;
			if (local) {
				state = sec.getBlockState(nlx, ly, nlz);
			} else {
				adjacent.setWithOffset(pos, side);
				state = region.getBlockState(adjacent);
			}
			boolean nCarrier = state.getBlock() instanceof TerrainCarrierBlock;
			if (!ownCarrier && !nCarrier && !state.isAir() && state.isSolid()) {
				continue;
			}
			long neighbor;
			if (state.isAir() || (!state.isSolid() && !nCarrier)) {
				neighbor = 0;
			} else if (nCarrier) {
				if (local) {
					neighbor = TerrainStorage.mask(chunk, pos.getX() + side.getStepX(), pos.getY(), pos.getZ() + side.getStepZ());
				} else {
					neighbor = TerrainStorage.mask(region.getChunk(adjacent.getX() >> 4, adjacent.getZ() >> 4), adjacent.getX(), adjacent.getY(), adjacent.getZ());
				}
			} else {
				neighbor = QuarterMask.FULL;
			}
			int axis = side.getAxis() == Direction.Axis.X ? 0 : 2;
			boolean positive = side.getAxisDirection() == Direction.AxisDirection.POSITIVE;
			if ((QuarterMask.boundary(mask, axis, positive) & ~QuarterMask.boundary(neighbor, axis, !positive)) != 0) return true;
		}
		return false;
	}
}
