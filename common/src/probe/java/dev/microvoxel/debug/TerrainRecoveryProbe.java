package dev.microvoxel.debug;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.storage.TerrainRecoveryState;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import dev.microvoxel.worldgen.TerrainRecovery;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;

/** Deliberately loses metadata in an isolated test chunk; never enabled in ordinary gameplay. */
public final class TerrainRecoveryProbe {
	private record Cell(int section, int index, long mask, BlockState block) { }
	private TerrainRecoveryProbe() { }

	public static boolean check(ServerLevel level, LevelChunk chunk) {
		// No structure dependencies: recovery must complete while the server thread cannot service requests.
		if (chunk.getAllReferences().keySet().stream().anyMatch(structure -> structure.terrainAdaptation() != TerrainAdjustment.NONE)) return false;
		List<Cell> cells = new ArrayList<>();
		List<TerrainSectionSnapshot> snapshots = new ArrayList<>();
		for (int s = 0; s < chunk.getSectionsCount(); s++) {
			var section = chunk.getSection(s);
			var data = ((TerrainSection) section).microvoxel$snapshot();
			snapshots.add(data);
			for (int i = 0; i < 4096; i++) if (data.mask(i) != 0) {
				cells.add(new Cell(s, i, data.mask(i), section.getBlockState(i & 15, i >> 8, (i >> 4) & 15)));
			}
		}
		if (cells.size() < 16) return false;
		try {
			for (int pass = 0; pass < 2; pass++) {
				Cell edited = cells.get(0);
				long custom = edited.mask == 1 ? Long.MIN_VALUE : 1;
				for (int i = 0; i < cells.size(); i++) {
					Cell cell = cells.get(i);
					((TerrainSection) chunk.getSection(cell.section)).microvoxel$setMask(cell.index,
							pass == 1 || i % 3 == 1 ? 0 : i == 0 ? custom : cell.mask);
				}
				TerrainRecovery.inspect(chunk);
				CompletableFuture<Void> completion = new CompletableFuture<>();
				Thread worker = new Thread(() -> {
					try { TerrainRecovery.recover(level, chunk); completion.complete(null); }
					catch (Throwable error) { completion.completeExceptionally(error); }
				}, "Microvoxel recovery regression worker");
				worker.setDaemon(true);
				worker.start();
				completion.get(5, TimeUnit.SECONDS);
				if (((TerrainRecoveryState) chunk).microvoxel$needsRecovery()) throw new AssertionError("Recovery requested unavailable dependencies");
				for (int i = 0; i < cells.size(); i++) {
					Cell cell = cells.get(i);
					var section = chunk.getSection(cell.section);
					long expected = pass == 0 && i == 0 ? custom : cell.mask;
					if (((TerrainSection) section).microvoxel$mask(cell.index) != expected) throw new AssertionError("Recovery changed or failed to restore geometry");
					if (section.getBlockState(cell.index & 15, cell.index >> 8, (cell.index >> 4) & 15) != cell.block) throw new AssertionError("Recovery rewrote terrain blocks");
					if (snapshots.get(cell.section).mask(cell.index) != cell.mask) throw new AssertionError("Recovery mutated an old render snapshot");
				}
			}
			Microvoxel.LOGGER.info("[sidecar-recovery-probe] PASS cells={} partialLoss=true completeLoss=true existingEditPreserved=true blocksPreserved=true immutableSnapshots=true nonblockingWorker=true", cells.size());
			return true;
		} catch (Exception error) {
			throw new IllegalStateException("Recovery worker failed while the server thread was unavailable", error);
		} finally {
			for (int s = 0; s < snapshots.size(); s++) ((TerrainSection) chunk.getSection(s)).microvoxel$replace(snapshots.get(s));
			((TerrainRecoveryState) chunk).microvoxel$needsRecovery(false);
		}
	}
}
