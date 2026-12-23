package dev.microvoxel.debug;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** Exercises lighting's real ServerLevel view while the server thread cannot service chunk requests. */
public final class TerrainLightingProbe {
	private record Saved(BlockPos pos, BlockState state, long mask) {}
	private static final long MASK = 0xFFFFL;

	private TerrainLightingProbe() {}

	public static void check(ServerLevel level, BlockPos ground) {
		ChunkAccess chunk = level.getChunkAt(ground);
		List<Saved> saved = install(chunk, ground);
		try {
			checkWorker(level, ground, true);
			BlockPos absent = new BlockPos(29_000_000, ground.getY(), 29_000_000);
			require(level.getChunkSource().getChunkForLighting(absent.getX() >> 4, absent.getZ() >> 4) == null, "Missing-chunk fixture already exists");
			checkWorker(level, absent, false);
			require(level.getChunkSource().getChunkForLighting(absent.getX() >> 4, absent.getZ() >> 4) == null, "Shape query generated a missing chunk");
			Microvoxel.LOGGER.info("[sidecar-lighting-probe] PASS workerQueries=3072 loadedGeometry=true missingChunkFallback=true serverThreadRequests=0");
		} finally {
			restore(chunk, saved);
		}
	}

	/** Request FEATURES first, plant cane, then finish native lighting and FULL generation. */
	public static void checkGeneration(ServerLevel level) {
		int cx = level.getSharedSpawnPos().getX() >> 4, cz = level.getSharedSpawnPos().getZ() >> 4;
		int fresh = 0;
		for (int index = 0; index < 4; index++) {
			int x = cx + (index % 2 == 0 ? 128 : -128), z = cz + (index < 2 ? 128 : -128);
			ChunkAccess chunk = level.getChunk(x, z, ChunkStatus.FEATURES, true);
			boolean preLight = chunk.getPersistedStatus().isBefore(ChunkStatus.LIGHT);
			if (preLight) fresh++;
			// A saved FULL chunk is returned here as a read-only ImposterProtoChunk.
			// Obtain its live writable chunk before installing a fixture on restart.
			else chunk = level.getChunk(x, z);
			BlockPos ground = new BlockPos(x * 16 + 15, level.getMaxBuildHeight() - 8, z * 16 + 15);
			List<Saved> saved = install(chunk, ground);
			try {
				require(level.getChunkSource().getChunkForLighting(x, z) != null, "FEATURES chunk was invisible to the lighting view");
				checkWorker(level, ground, true);
				if (preLight) require(level.getChunkSource().getChunkNow(x, z) == null, "Worker promoted a FEATURES chunk to FULL");
				var full = level.getChunk(x, z);
				require(full.isLightCorrect(), "Native lighting did not complete");
				require(TerrainStorage.mask(full, ground) == MASK, "Native lighting lost sidecar geometry");
				chunk = full;
			} finally {
				restore(chunk, saved);
			}
		}
		Microvoxel.LOGGER.info("[sidecar-lighting-probe] PASS chunkCases=4 freshPreLightChunks={} fullChunksReady=true caneStacks=true", fresh);
	}

	private static List<Saved> install(ChunkAccess chunk, BlockPos ground) {
		List<Saved> saved = new ArrayList<>();
		for (int y = 0; y <= 3; y++) {
			BlockPos pos = ground.above(y);
			saved.add(new Saved(pos, chunk.getBlockState(pos), TerrainStorage.mask(chunk, pos)));
			TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), y == 0 ? MASK : 0);
			chunk.setBlockState(pos, y == 0 ? OctantBlocks.carrierOf(Blocks.SAND).state(false) : Blocks.SUGAR_CANE.defaultBlockState(), false);
		}
		return saved;
	}

	private static void restore(ChunkAccess chunk, List<Saved> saved) {
		for (Saved cell : saved) {
			TerrainStorage.set(chunk, cell.pos.getX(), cell.pos.getY(), cell.pos.getZ(), cell.mask);
			chunk.setBlockState(cell.pos, cell.state, false);
		}
	}

	private static void checkWorker(ServerLevel level, BlockPos ground, boolean present) {
		CompletableFuture<Void> result = new CompletableFuture<>();
		Thread worker = new Thread(() -> {
			try {
				BlockState cane = Blocks.SUGAR_CANE.defaultBlockState();
				BlockState carrier = OctantBlocks.carrierOf(Blocks.SAND).state(false);
				for (int sample = 0; sample < 256; sample++) {
					require(cane.getLightBlock(level, ground.above(3)) == 0, "Cane unexpectedly blocks skylight");
					require(cane.getShape(level, ground.above(3)).min(Direction.Axis.Y) == (present ? -0.75 : 0), "Lighting view resolved an incorrect cane root");
					require(carrier.getCollisionShape(level, ground).max(Direction.Axis.Y) == (present ? 0.25 : 1), "Worker read an incorrect carrier collision shape");
					require(TerrainCarrierBlock.mask(level, ground) == (present ? MASK : -1L), "Worker read an incorrect geometry snapshot");
					require(carrier.getLightBlock(level, ground) == (present ? 0 : 15), "Worker read an incorrect carrier opacity");
					require(carrier.getOcclusionShape(level, ground).max(Direction.Axis.Y) == (present ? 0.25 : 1), "Worker read an incorrect light occlusion shape");
				}
				result.complete(null);
			} catch (Throwable error) {
				result.completeExceptionally(error);
			}
		}, "Microvoxel lighting regression worker");
		worker.setDaemon(true);
		worker.start();
		try {
			// The real server thread deliberately does not pump its task queue during this wait.
			result.get(3, TimeUnit.SECONDS);
		} catch (Exception error) {
			throw new IllegalStateException("Lighting/shape worker blocked or failed while the server thread was unavailable", error);
		}
	}

	private static void require(boolean value, String message) {
		if (!value) throw new AssertionError(message);
	}
}
