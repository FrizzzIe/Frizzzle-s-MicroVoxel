package dev.microvoxel.client.net;

import dev.microvoxel.MinecraftAccess;
import net.minecraft.core.BlockPos;
import dev.microvoxel.net.TerrainUpdatePayload;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainSection;
import net.minecraft.core.SectionPos;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/** Implemented by a ClientLevel; all calls belong on the client main thread. */
public interface TerrainClientUpdates {
	static void receive(ClientLevel level, TerrainUpdatePayload payload) {
		if (!Minecraft.getInstance().isSameThread()) throw new IllegalStateException("Terrain updates need the client main thread");
		// Silently discard stale cross-dimension or out-of-range section packets instead of kicking the player.
		if (!level.dimension().location().equals(payload.dimension())
				|| payload.section().getY() < MinecraftAccess.minSectionY(level)
				|| payload.section().getY() >= MinecraftAccess.maxSectionYExclusive(level)) {
			return;
		}
		runBatch(level, payload.section(), payload.changes().size(), () -> {
			for (TerrainUpdatePayload.Change change : payload.changes()) {
				((TerrainClientUpdates) level).microvoxel$verifiedUpdate(payload.pos(change), change.state(), change.mask(), change.fine(), change.hybrid(), 19);
			}
		});
	}

	/** A single immutable publication for large messages; small updates keep compact point copies. */
	static void runBatch(ClientLevel level, SectionPos pos, int count, Runnable updates) {
		var chunk = count < 16 ? null : level.getChunkSource().getChunk(pos.getX(), pos.getZ(), false);
		int index = chunk == null ? -1 : chunk.getSectionIndexFromSectionY(pos.getY());
		TerrainSection section = index < 0 || index >= chunk.getSectionsCount() ? null : (TerrainSection) chunk.getSection(index);
		if (section == null) {
			updates.run();
			return;
		}
		section.microvoxel$beginBatch();
		try { updates.run(); } finally { section.microvoxel$endBatch(); }
	}

	/** Whether any part of a block's client-side terrain geometry changed. */
	static boolean geometryChanged(
			long prevMask, @Nullable TerrainFine prevFine, @Nullable TerrainHybrid prevHybrid,
			long nextMask, @Nullable TerrainFine nextFine, @Nullable TerrainHybrid nextHybrid) {
		return prevMask != nextMask
				|| !java.util.Objects.equals(prevFine, nextFine)
				|| !java.util.Objects.equals(prevHybrid, nextHybrid);
	}

	default void microvoxel$verifiedUpdate(BlockPos pos, BlockState state, long mask, int flags) {
		microvoxel$verifiedUpdate(pos, state, mask, null, null, flags);
	}
	default void microvoxel$verifiedUpdate(BlockPos pos, BlockState state, long mask, @Nullable TerrainFine fine, int flags) {
		microvoxel$verifiedUpdate(pos, state, mask, fine, null, flags);
	}
	void microvoxel$verifiedUpdate(BlockPos pos, BlockState state, long mask, @Nullable TerrainFine fine, @Nullable TerrainHybrid hybrid, int flags);
	default void microvoxel$syncPrediction(BlockPos pos, BlockState state, long mask, Vec3 playerPos) {
		microvoxel$syncPrediction(pos, state, mask, null, null, playerPos);
	}
	void microvoxel$syncPrediction(BlockPos pos, BlockState state, long mask, @Nullable TerrainFine fine, @Nullable TerrainHybrid hybrid, Vec3 playerPos);
	int microvoxel$lastAcknowledgedSequence();
}
