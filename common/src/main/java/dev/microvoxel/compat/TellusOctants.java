package dev.microvoxel.compat;

import dev.microvoxel.MinecraftAccess;
import java.util.concurrent.atomic.AtomicBoolean;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.surface.OctantHeightSampler;
import dev.microvoxel.worldgen.surface.QuarterColumns;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

/** Refines Tellus's completed natural surface before roads, buildings and trees are applied. */
public final class TellusOctants {
	private static final int MAX_DEPTH = 8;
	private static final AtomicBoolean ANNOUNCED = new AtomicBoolean();
	private final TellusAccess access;

	public TellusOctants(Object generator) {
		TellusAccess candidate = null;
		try {
			candidate = new TellusAccess(generator);
		} catch (ReflectiveOperationException | RuntimeException error) {
			Microvoxel.LOGGER.error("Tellus octant sampling is unavailable: incompatible Tellus API", error);
		}
		access = candidate;
	}

	/** Whether there is anything to do: the settings can change while the generator is in use. */
	private boolean refines() {
		TerrainSettings settings = MicrovoxelConfig.terrain();
		return access != null && settings.enabled() && settings.tellus();
	}

	/** refinement is null during initial generation, or Tellus's completed refinement record. */
	public void refine(ChunkAccess chunk, Object refinement) {
		if (!refines()) {
			return;
		}
		try {
			TellusAccess.Surface surface = refinement == null ? access.surface(chunk.getPos()) : access.refinement(refinement);
			if (surface != null) {
				int changed = refine(chunk, surface);
				if (changed > 0 && ANNOUNCED.compareAndSet(false, true)) {
					Microvoxel.LOGGER.info("Tellus terrain octants enabled: refined {} blocks in {} using cached elevation", changed, chunk.getPos());
				}
			}
		} catch (ReflectiveOperationException error) {
			throw new IllegalStateException("Failed to sample Tellus terrain for octants in " + chunk.getPos(), error);
		}
	}

	private int refine(ChunkAccess chunk, TellusAccess.Surface surface) throws ReflectiveOperationException {
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		TerrainSettings settings = MicrovoxelConfig.terrain();
		byte[] levels = new byte[16];
		int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
		int changed = 0;
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				int index = z * 16 + x, top = surface.heights()[index];
				int worldX = minX + x, worldZ = minZ + z;
				// Built-up land, mangrove water, lava and unsupported surface materials keep Tellus's geometry.
				if (surface.cover()[index] == 50 || surface.cover()[index] == 95
						|| top < MinecraftAccess.minY(chunk) || top >= MinecraftAccess.maxYExclusive(chunk)) {
					continue;
				}
				BlockState originalTop = chunk.getBlockState(pos.set(worldX, top, worldZ));
				Block topBase = base(originalTop);
				if (topBase == null || !originalTop.getFluidState().isEmpty()) {
					continue;
				}
				double center = access.scaled(worldX, worldZ);
				double[] heights = new double[4];
				boolean valid = true;
				for (int column = 0; column < 4; column++) {
					double sampleX = worldX + ((column & 1) == 0 ? -0.25 : 0.25);
					double sampleZ = worldZ + ((column & 2) == 0 ? -0.25 : 0.25);
					double scaled = access.scaled(sampleX, sampleZ);
					// Apply the final Tellus column's correction equally to the four subcolumns. Re-rounding
					// each sample here would destroy precisely the fractional detail being preserved.
					heights[column] = Double.isFinite(center) && Double.isFinite(scaled)
							? access.boundary(center, top) + scaled - center : access.fallback(sampleX, sampleZ);
					valid &= Double.isFinite(heights[column]);
				}
				if (!valid) {
					continue;
				}
				int bottom = Math.max(MinecraftAccess.minY(chunk), top - MAX_DEPTH);
				int upper = Math.min(MinecraftAccess.maxYExclusive(chunk) - 1, top + 1);
				for (int y = bottom; y <= upper; y++) {
					if (surface.water()[index] && y > top) {
						continue;
					}
					pos.set(worldX, y, worldZ);
					BlockState existing = chunk.getBlockState(pos);
					Block material = base(existing);
					boolean fine = existing.getBlock() instanceof TerrainCarrierBlock;
					boolean open = existing.isAir() || existing.is(Blocks.WATER);
					// Ore veins, cave air and every non-terrain material are retained.
					if (existing.is(Blocks.CAVE_AIR) || material == null && !open) {
						continue;
					}
					// Do not refill a cave entrance or a carved-out part of the terrain.
					if (open && y < top) {
						continue;
					}
					int mask = settings.superSmooth() ? OctantHeightSampler.rawMask(y, heights[0], heights[1], heights[2], heights[3])
							: OctantHeightSampler.mask(y, heights[0], heights[1], heights[2], heights[3], top, settings.stepWidth());
					long cells = cells(y, heights, mask, settings, levels);
					boolean empty = cells == 0, whole = cells == QuarterMask.FULL;
					boolean wet = existing.is(Blocks.WATER) || fine && existing.getValue(TerrainCarrierBlock.WATERLOGGED);
					// A submerged ground block's newly opened space belongs to the water column above it.
					wet |= surface.water()[index] && y <= top && chunk.getBlockState(pos.above()).is(Blocks.WATER);
					BlockState replacement;
					if (empty) {
						replacement = wet ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState();
					} else if (whole) {
						replacement = open ? topBase.defaultBlockState() : fine ? material.defaultBlockState() : existing;
					} else {
						if (material == null || y >= top - 1) {
							material = topBase;
						}
						replacement = OctantBlocks.carrierOf(material).state(wet);
						if (fine && existing.getValue(TerrainCarrierBlock.SNOW)) {
							replacement = replacement.setValue(TerrainCarrierBlock.SNOW, true);
						}
					}
					// A carrier's shape is kept beside its state, so the same state can stand for another shape.
					boolean carried = !empty && !whole;
					if (replacement != existing || carried && TerrainStorage.mask(chunk, worldX, y, worldZ) != cells) {
						dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, replacement);
						if (carried) {
							TerrainStorage.set(chunk, worldX, y, worldZ, cells);
						}
						if (wet) {
							chunk.markPosForPostprocessing(pos);
						}
						changed++;
					}
				}
				settleSnow(chunk, new BlockPos(worldX, top + 1, worldZ));
			}
		}
		return changed;
	}

	/** Tellus's custom snow writer runs outside vanilla's snow feature. */
	public void settleSnow(ChunkAccess chunk) {
		if (!refines()) {
			return;
		}
		try {
			TellusAccess.Surface surface = access.surface(chunk.getPos());
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					if (surface != null) {
						settleSnow(chunk, new BlockPos(chunk.getPos().getMinBlockX() + x,
								surface.heights()[z * 16 + x] + 1, chunk.getPos().getMinBlockZ() + z));
					} else {
						// Tellus discards its decoration context after generation; later weather updates
						// must use the loaded chunk's heightmap. Its top may be the ground or the snow.
						int top = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
						BlockPos above = new BlockPos(chunk.getPos().getMinBlockX() + x, top + 1, chunk.getPos().getMinBlockZ() + z);
						settleSnow(chunk, above);
						settleSnow(chunk, above.below());
					}
				}
			}
		} catch (ReflectiveOperationException error) {
			throw new IllegalStateException("Failed to resolve Tellus snow surface", error);
		}
	}

	/**
	 * The quarter cells of block y under the surface, where octants would leave {@code mask}.
	 *
	 * @param levels scratch space for sixteen column heights
	 */
	private static long cells(int y, double[] heights, int mask, TerrainSettings settings, byte[] levels) {
		double reach = settings.superSmooth() ? Double.POSITIVE_INFINITY
				: Math.hypot(heights[1] + heights[3] - heights[0] - heights[2], heights[2] + heights[3] - heights[0] - heights[1])
						* settings.stepWidth() / 2;
		if (reach == 0) {
			// Level ground is whole or absent, and the mask has settled which where it lies on the boundary.
			return QuarterMask.fromLegacyOctants(mask);
		}
		// Block y is centred on height y.
		QuarterColumns.ofHeights(heights[0] - y + 0.5, heights[1] - y + 0.5, heights[2] - y + 0.5, heights[3] - y + 0.5,
				QuarterColumns.scale(reach), levels);
		return QuarterMask.fromColumns(levels);
	}

	private static void settleSnow(ChunkAccess chunk, BlockPos above) {
		if (!MicrovoxelConfig.terrain().snow()) {
			return;
		}
		BlockState snow = chunk.getBlockState(above);
		BlockState ground = chunk.getBlockState(above.below());
		if (!snow.is(Blocks.SNOW) || snow.getValue(BlockStateProperties.LAYERS) != 1) {
			return;
		}
		if (ground.getBlock() instanceof TerrainCarrierBlock) {
			settleCarrierSnow(chunk, above, ground);
		}
	}

	/** A carrier wears its own snow, as {@link OctantGround#snow} leaves it, in place of the layer above it. */
	private static void settleCarrierSnow(ChunkAccess chunk, BlockPos above, BlockState ground) {
		BlockPos.MutableBlockPos pos = above.below().mutable();
		if (!OctantGround.holdsSnow(ground, chunk, pos)
				|| QuarterMask.boundary(TerrainStorage.mask(chunk, pos), 1, true) == 0xFFFF) {
			return;
		}
		dev.microvoxel.MinecraftAccess.setBlockState(chunk, above, Blocks.AIR.defaultBlockState());
		for (int depth = 0; depth < 4 && ground.getBlock() instanceof TerrainCarrierBlock; depth++) {
			if (OctantGround.holdsSnow(ground, chunk, pos) && !ground.getValue(TerrainCarrierBlock.SNOW)) {
				dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, ground.setValue(TerrainCarrierBlock.SNOW, true));
			}
			if (!OctantGround.exposesBelow(ground, chunk, pos)) {
				break;
			}
			ground = chunk.getBlockState(pos.move(Direction.DOWN));
		}
	}

	/** The vanilla block that the terrain here is of, whichever way it is shaped, or null if it is not terrain. */
	private static Block base(BlockState state) {
		Block block = state.getBlock();
		if (block instanceof TerrainCarrierBlock carrier) {
			return carrier.ground() ? carrier.base() : null;
		}
		return OctantBlocks.isTerrain(block) ? block : null;
	}
}
