package dev.microvoxel.worldgen;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.Nullable;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.levelgen.Heightmap;

/** Puts blocks into the world as it is generated, or into one that is there. */
public final class FeatureWriter {
	public final WorldGenLevel level;
	/** The world, if it is there already. */
	@Nullable
	public final ServerLevel server;
	/** The chunk that is being generated otherwise. Those next to it may be written to as well. */
	@Nullable
	private final ChunkPos centre;
	private final List<ChunkAccess> batched = new ArrayList<>();

	public FeatureWriter(WorldGenLevel level) {
		this.level = level;
		this.server = level instanceof ServerLevel world ? world : null;
		this.centre = level instanceof WorldGenRegion region ? region.getCenter() : null;
	}

	public boolean within(BlockPos pos) {
		if (level.isOutsideBuildHeight(pos)) {
			return false;
		}
		int x = pos.getX() >> 4, z = pos.getZ() >> 4;
		return server != null ? server.hasChunk(x, z) : Math.abs(x - centre.x) <= 1 && Math.abs(z - centre.z) <= 1;
	}

	public long mask(BlockPos pos) {
		return TerrainStorage.mask(level.getChunk(pos), pos.getX(), pos.getY(), pos.getZ());
	}

	/** How high the ground is some way from a tree, in blocks, or as high as at the tree if that is not to be told. */
	public int ground(Heightmap.Types surface, BlockPos origin, int x, int z) {
		BlockPos pos = origin.offset(x, 0, z);
		int height = within(pos) ? level.getHeight(surface, pos.getX(), pos.getZ()) : origin.getY();
		return Math.abs(height - origin.getY()) > 4 ? origin.getY() : height;
	}

	/**
	 * @param old  what is there
	 * @param mask the cells of a block of terrain, or nothing for a block that is whole
	 * @return whether it is there now
	 */
	public boolean set(BlockPos pos, BlockState old, BlockState state, long mask) {
		if (mask == QuarterMask.FULL) {
			mask = 0;
		}
		if (old.getBlock() instanceof DoublePlantBlock && old != state) {
			// The other half of a plant goes with the half that is in the way.
			BlockPos other = old.getValue(DoublePlantBlock.HALF) == DoubleBlockHalf.LOWER ? pos.above() : pos.below();
			BlockState half = within(other) ? level.getBlockState(other) : old;
			if (half.is(old.getBlock()) && half != old) {
				put(other, half.getFluidState().createLegacyBlock(), 0);
			}
		}
		return put(pos, state, mask);
	}

	private boolean put(BlockPos pos, BlockState state, long mask) {
		boolean terrain = state.getBlock() instanceof TerrainCarrierBlock;
		if (server != null) {
			if (terrain || server.getBlockState(pos).getBlock() instanceof TerrainCarrierBlock) {
				TerrainEdits.set(server, pos, state, terrain ? mask : QuarterMask.FULL);
			} else {
				server.setBlock(pos, state, 19);
			}
			return true;
		}
		ChunkAccess chunk = level.getChunk(pos);
		if (chunk instanceof ImposterProtoChunk) {
			// It is done with, and takes nothing more.
			return false;
		}
		if (!batched.contains(chunk)) {
			batched.add(chunk);
			TerrainStorage.beginBatch(chunk);
		}
		if (terrain) {
			TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), mask);
		}
		// Whatever is not terrain has its cells taken from it as it is put.
		dev.microvoxel.MinecraftAccess.setBlockState(chunk, pos, state);
		return true;
	}

	/** How a block of terrain looks finer than its cells, or null. */
	@Nullable
	public TerrainFine fine(BlockPos pos) {
		return TerrainStorage.fine(level.getChunk(pos), pos.getX(), pos.getY(), pos.getZ());
	}

	/**
	 * Has a block of terrain that is there look finer than its cells, which are to be those of it. That is only
	 * done where its chunk is being generated, as it is that which goes to the players with it.
	 */
	public void fine(BlockPos pos, @Nullable TerrainFine fine) {
		ChunkAccess chunk = level.getChunk(pos);
		if (server == null && !(chunk instanceof ImposterProtoChunk)) {
			TerrainStorage.setFine(chunk, pos.getX(), pos.getY(), pos.getZ(), fine);
		}
	}

	/**
	 * Has a block of terrain that is there be partly of a second material, or of one only. That too is only done
	 * where its chunk is being generated, see {@link #fine(BlockPos, TerrainFine)}.
	 *
	 * @return whether it is so now
	 */
	public boolean hybrid(BlockPos pos, @Nullable TerrainHybrid hybrid) {
		ChunkAccess chunk = level.getChunk(pos);
		if (server != null || chunk instanceof ImposterProtoChunk) {
			return false;
		}
		TerrainStorage.setHybrid(chunk, pos.getX(), pos.getY(), pos.getZ(), hybrid);
		return true;
	}

	public void close() {
		for (ChunkAccess chunk : batched) {
			TerrainStorage.endBatch(chunk);
		}
	}
}
