package dev.microvoxel.terrain.storage;

import org.jetbrains.annotations.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** Position queries must never request generation or dispatch work to the server thread. */
public final class TerrainReads {
	private TerrainReads() {}

	@Nullable
	public static ChunkAccess chunk(BlockGetter view, BlockPos pos) {
		if (view instanceof TerrainLevelView physics) view = physics.microvoxel$level();
		int x = pos.getX() >> 4, z = pos.getZ() >> 4;
		if (view instanceof ChunkAccess chunk) {
			return chunk.getPos().x == x && chunk.getPos().z == z ? chunk : null;
		}
		if (view instanceof Level level) {
			// ServerChunkCache's lighting lookup reads the visible holder without waiting for FULL.
			// getChunk(..., EMPTY, false) still dispatches and joins when called off the server thread.
			var chunk = level.getChunkSource().getChunkForLighting(x, z);
			return chunk instanceof ChunkAccess access ? access : null;
		}
		if (view instanceof PathNavigationRegion region) {
			// PathNavigationRegion already caches its ChunkAccess[][] window; read directly without chunk loading.
			return region.getChunkForCollisions(x, z) instanceof ChunkAccess access ? access : null;
		}
		if (view instanceof WorldGenRegion region && region.hasChunk(x, z)) {
			// WorldGenRegion only reads the generation task's already available dependency cache.
			return region.getChunk(x, z, ChunkStatus.EMPTY, false);
		}
		return null;
	}

	public static BlockState blockState(BlockGetter view, BlockPos pos) {
		// Sable's block view calls Level.getChunk, which can wait for generation while
		// physics is already handling a chunk's post-processing block changes.
		if (view instanceof TerrainLevelView physics) view = physics.microvoxel$level();
		if (view.isOutsideBuildHeight(pos)) return Blocks.AIR.defaultBlockState();
		if (view instanceof Level || view instanceof ChunkAccess || view instanceof WorldGenRegion) {
			ChunkAccess chunk = chunk(view, pos);
			return chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(pos);
		}
		// Render regions, Sodium slices and other bounded block views own their read policy.
		return view.getBlockState(pos);
	}
}
