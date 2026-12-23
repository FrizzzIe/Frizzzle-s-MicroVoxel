package dev.microvoxel.terrain.storage;

import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.SnowTerrainBlock;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Authoritative gameplay edits. World generation uses TerrainStorage directly in its section batch. */
public final class TerrainEdits {
	private TerrainEdits() {
	}

	/** Authoritative 1/8 fine edit: publishes both coarse 1/4 mask and 1/8 fine geometry atomically. */
	public static boolean setFine(ServerLevel level, BlockPos pos, BlockState material, @org.jetbrains.annotations.Nullable TerrainFine fine) {
		if (fine == null) {
			return set(level, pos, material, 0L);
		}
		long mask = fine.coarse();
		if (mask == 0L || mask == QuarterMask.FULL) {
			return set(level, pos, material, mask);
		}
		if (!level.getServer().isSameThread()) throw new IllegalStateException("Terrain edits need the server thread");
		if (level.isOutsideBuildHeight(pos) || level.isDebug()) return false;
		var chunk = level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, false);
		if (chunk == null) return false;
		BlockState state = resolve(material, mask);
		BlockState previousState = level.getBlockState(pos);
		long previousMask = TerrainStorage.mask(chunk, pos.getX(), pos.getY(), pos.getZ());
		TerrainFine previousFine = TerrainStorage.fine(chunk, pos.getX(), pos.getY(), pos.getZ());
		if (previousState == state && previousMask == mask && java.util.Objects.equals(previousFine, fine)) return false;
		TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), mask);
		TerrainStorage.setFine(chunk, pos.getX(), pos.getY(), pos.getZ(), fine);
		if (previousState != state && !level.setBlock(pos, state, Block.UPDATE_ALL)) {
			TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), previousMask);
			if (previousMask != 0L) TerrainStorage.setFine(chunk, pos.getX(), pos.getY(), pos.getZ(), previousFine);
			return false;
		}
		level.getChunkSource().getLightEngine().checkBlock(pos);
		((TerrainNavigationUpdates) level).microvoxel$invalidateTerrainPaths(pos);
		if (previousState == state) {
			level.sendBlockUpdated(pos, state, state, Block.UPDATE_ALL);
			//? if >=1.21.5 {
/*level.updateNeighborsAt(pos, state.getBlock());
*///?} else {
level.blockUpdated(pos, state.getBlock());
//?}
			state.updateIndirectNeighbourShapes(level, pos, Block.UPDATE_CLIENTS, 511);
			state.updateNeighbourShapes(level, pos, Block.UPDATE_CLIENTS, 511);
			RockBodyEdits.changed(level, chunk, pos);
		}
		return true;
	}

	/** Publish geometry before block callbacks, normalize empty/full volumes, and notify shape-dependent systems. */
	public static boolean set(ServerLevel level, BlockPos pos, BlockState material, long mask) {
		if (!level.getServer().isSameThread()) throw new IllegalStateException("Terrain edits need the server thread");
		if (level.isOutsideBuildHeight(pos) || level.isDebug()) return false;
		var chunk = level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, false);
		if (chunk == null) return false;
		BlockState state = resolve(material, mask);
		long geometry = mask == 0 || mask == QuarterMask.FULL ? 0 : mask;
		BlockState previousState = level.getBlockState(pos);
		long previousMask = TerrainStorage.mask(chunk, pos.getX(), pos.getY(), pos.getZ());
		if (previousState == state && previousMask == geometry) return false;
		TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), geometry);
		if (previousState != state && !level.setBlock(pos, state, Block.UPDATE_ALL)) {
			TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), previousMask);
			return false;
		}
		if (previousMask != geometry) {
			level.getChunkSource().getLightEngine().checkBlock(pos);
			((TerrainNavigationUpdates) level).microvoxel$invalidateTerrainPaths(pos);
		}
		if (previousState == state) {
			// Level.setBlock short-circuits on equal states, so geometry changes must run these explicitly.
			level.sendBlockUpdated(pos, state, state, Block.UPDATE_ALL);
			//? if >=1.21.5 {
/*level.updateNeighborsAt(pos, state.getBlock());
*///?} else {
level.blockUpdated(pos, state.getBlock());
//?}

			state.updateIndirectNeighbourShapes(level, pos, Block.UPDATE_CLIENTS, 511);
			state.updateNeighbourShapes(level, pos, Block.UPDATE_CLIENTS, 511);
			// And a stone that the block is of is not told of it by the chunk, which only tells of changed states.
			RockBodyEdits.changed(level, chunk, pos);
		}
		return true;
	}

	/** The state that a block is left as, holding {@code mask} of {@code material}: what {@link #set} puts there. */
	public static BlockState resolve(BlockState material, long mask) {
		boolean carrierInput = material.getBlock() instanceof TerrainCarrierBlock;
		Block base = carrierInput ? ((TerrainCarrierBlock) material.getBlock()).base() : material.getBlock();
		boolean water = material.hasProperty(TerrainCarrierBlock.WATERLOGGED) && material.getValue(TerrainCarrierBlock.WATERLOGGED);
		boolean snow = carrierInput && material.getValue(TerrainCarrierBlock.SNOW);
		boolean lava = carrierInput && material.getValue(TerrainCarrierBlock.LAVALOGGED);
		BlockState state;
		if (mask == 0) {
			state = (water ? Blocks.WATER : lava ? Blocks.LAVA : Blocks.AIR).defaultBlockState();
		} else if (mask == QuarterMask.FULL) {
			if (snow) throw new IllegalArgumentException("Full snowy edits require an explicit snow layer above the block");
			state = carrierInput ? base.defaultBlockState() : material;
		} else {
			// A carrier is its own, which leaves are, that no vanilla block is the carrier of.
			TerrainCarrierBlock carrier = carrierInput ? (TerrainCarrierBlock) material.getBlock() : OctantBlocks.carrierOf(base);
			if (carrier == null) throw new IllegalArgumentException("Material has no terrain carrier: " + base);
			state = carrier.state(water).setValue(TerrainCarrierBlock.SNOW, snow).setValue(TerrainCarrierBlock.LAVALOGGED, lava);
			// And packed snow stays packed, as what has been skied on does.
			if (carrierInput && material.hasProperty(SnowTerrainBlock.PACKED) && state.hasProperty(SnowTerrainBlock.PACKED)) {
				state = state.setValue(SnowTerrainBlock.PACKED, material.getValue(SnowTerrainBlock.PACKED));
			}
		}
		return state;
	}
}
