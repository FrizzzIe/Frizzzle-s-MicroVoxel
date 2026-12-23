package dev.microvoxel.client.debug;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.client.net.TerrainClientUpdates;
import dev.microvoxel.client.net.TerrainPrediction;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.mixin.client.ClientLevelAccessor;
import dev.microvoxel.net.TerrainNetworking;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.terrain.storage.TerrainSection;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.client.renderer.chunk.RenderChunkRegion;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Isolated real-network edits, mixed batches, boundary updates, and vanilla prediction acknowledgements. */
public final class SidecarInteractionProbe {
	private static final boolean ENABLED = Boolean.getBoolean("microvoxel.sidecar.interactionTest");
	private static final long INITIAL = 0xffffL, MIXED = 0x00ff00ff00ff00ffL, CONFIRMED = 0xffff0000L;
	private enum Phase { START, INITIAL, EDIT, MIXED, DEFERRED, ROLLBACK, EARLY_ACK, REPEAT_ROLLBACK, REMOVE_DEFERRED, REMOVE_ACK, RESTORE, BULK, BULK_CLEAR, DONE }
	private static Phase phase = Phase.START;
	private static int phaseTicks, sequence, earlySequence;
	private static List<BlockPos> cells;
	private static ResourceKey<Level> dimension;
	private static UUID playerId;
	private static CompletableFuture<?> pending;
	private static RenderChunkRegion oldRenderView;
	private static long batchRevision;

	private SidecarInteractionProbe() {
	}

	public static void tick(Minecraft minecraft) {
		if (!ENABLED || phase == Phase.DONE || minecraft.level == null || minecraft.player == null || minecraft.getSingleplayerServer() == null) return;
		if (!SidecarClientProbe.complete()) return;
		try {
			if (++phaseTicks > 200) throw new AssertionError("Interaction stage timed out: " + phase);
			if (pending != null) {
				if (!pending.isDone()) return;
				pending.join();
			}
			BlockState carrier = OctantBlocks.carrierOf(Blocks.STONE).state(false);
			BlockState dirt = OctantBlocks.carrierOf(Blocks.DIRT).state(false);
			BlockState air = Blocks.AIR.defaultBlockState();
			var handler = ((ClientLevelAccessor) minecraft.level).microvoxel$predictionHandler();
			switch (phase) {
				case START -> {
					int x = (minecraft.player.getBlockX() & ~15) + 15, z = minecraft.player.getBlockZ();
					int y = minecraft.level.getMaxBuildHeight() - 12;
					cells = List.of(new BlockPos(x, y, z), new BlockPos(x - 1, y, z), new BlockPos(x + 1, y, z), new BlockPos(x - 2, y, z));
					if (minecraft.level.getChunkSource().getChunk(x >> 4, z >> 4, false) == null || minecraft.level.getChunkSource().getChunk((x + 1) >> 4, z >> 4, false) == null) return;
					dimension = minecraft.level.dimension();
					playerId = minecraft.player.getUUID();
					move(Phase.INITIAL, task(minecraft, level -> {
						for (BlockPos pos : cells) require(level.getBlockState(pos).isAir(), "Interaction fixture must be empty before testing");
						require(TerrainEdits.set(level, cells.get(0), Blocks.STONE.defaultBlockState(), INITIAL), "Creating carrier failed");
						TerrainEdits.set(level, cells.get(1), Blocks.DIRT.defaultBlockState(), Long.MIN_VALUE);
						TerrainEdits.set(level, cells.get(2), Blocks.STONE.defaultBlockState(), QuarterMask.fromCorners(0, 8, 0, 8));
						TerrainEdits.set(level, cells.get(3), Blocks.STONE.defaultBlockState(), QuarterMask.FULL);
						sendBatch(level);
						sendSingle(level, cells.get(2));
					}));
				}
				case INITIAL -> {
					if (!matches(minecraft, 0, carrier, INITIAL) || !matches(minecraft, 1, dirt, Long.MIN_VALUE)
							|| !matches(minecraft, 2, carrier, QuarterMask.fromCorners(0, 8, 0, 8)) || !matches(minecraft, 3, Blocks.STONE.defaultBlockState(), 0)) return;
					oldRenderView = new RenderRegionCache().createRegion(minecraft.level, SectionPos.of(cells.get(0)));
					require(oldRenderView != null && TerrainStorage.mask(oldRenderView, cells.get(0)) == INITIAL, "Initial worker snapshot is wrong");
					move(Phase.EDIT, task(minecraft, level -> {
						BlockState before = level.getBlockState(cells.get(0));
						require(TerrainEdits.set(level, cells.get(0), before, Long.MIN_VALUE), "Same-state geometry edit was ignored");
						require(level.getBlockState(cells.get(0)) == before, "Geometry edit registered a different block state");
						sendSingle(level, cells.get(0));
					}));
				}
				case EDIT -> {
					if (!matches(minecraft, 0, carrier, Long.MIN_VALUE)) return;
					require(TerrainStorage.mask(oldRenderView, cells.get(0)) == INITIAL, "A worker snapshot mutated after an edit");
					var updated = new RenderRegionCache().createRegion(minecraft.level, SectionPos.of(cells.get(0)));
					require(updated != null && TerrainStorage.mask(updated, cells.get(0)) == Long.MIN_VALUE, "Fresh worker snapshot missed an edit");
					checkCollision(minecraft, cells.get(0), Long.MIN_VALUE);
					move(Phase.MIXED, task(minecraft, level -> {
						TerrainEdits.set(level, cells.get(0), Blocks.STONE.defaultBlockState(), MIXED);
						TerrainEdits.set(level, cells.get(1), Blocks.DIRT.defaultBlockState(), 0);
						TerrainEdits.set(level, cells.get(2), Blocks.STONE.defaultBlockState(), 1L);
						TerrainEdits.set(level, cells.get(3), Blocks.GRAVEL.defaultBlockState(), QuarterMask.FULL);
						sendBatch(level);
						sendSingle(level, cells.get(2));
					}));
				}
				case MIXED -> {
					if (!matches(minecraft, 0, carrier, MIXED) || !matches(minecraft, 1, air, 0) || !matches(minecraft, 2, carrier, 1L) || !matches(minecraft, 3, Blocks.GRAVEL.defaultBlockState(), 0)) return;
					predict(minecraft, handler, air);
					sequence = handler.currentSequence();
					require(matches(minecraft, 0, air, 0), "Predicted breaking left occupied geometry");
					move(Phase.DEFERRED, task(minecraft, level -> {
						TerrainEdits.set(level, cells.get(0), Blocks.STONE.defaultBlockState(), CONFIRMED);
						sendSingle(level, cells.get(0));
					}));
				}
				case DEFERRED -> {
					if (!Objects.equals(((TerrainPrediction) handler).microvoxel$knownGeometry(cells.get(0)), CONFIRMED)) return;
					require(matches(minecraft, 0, air, 0), "Deferred server geometry leaked into predicted air");
					move(Phase.ROLLBACK, ack(minecraft, sequence));
				}
				case ROLLBACK -> {
					if (!matches(minecraft, 0, carrier, CONFIRMED) || ((TerrainPrediction) handler).microvoxel$knownGeometry(cells.get(0)) != null) return;
					checkCollision(minecraft, cells.get(0), CONFIRMED);
					predict(minecraft, handler, air);
					earlySequence = handler.currentSequence();
					predict(minecraft, handler, Blocks.STONE.defaultBlockState());
					sequence = handler.currentSequence();
					require(Objects.equals(((TerrainPrediction) handler).microvoxel$knownGeometry(cells.get(0)), CONFIRMED), "Repeated prediction overwrote authoritative geometry");
					move(Phase.EARLY_ACK, ack(minecraft, earlySequence));
				}
				case EARLY_ACK -> {
					if (((TerrainClientUpdates) minecraft.level).microvoxel$lastAcknowledgedSequence() < earlySequence) return;
					require(matches(minecraft, 0, Blocks.STONE.defaultBlockState(), 0) && ((TerrainPrediction) handler).microvoxel$knownGeometry(cells.get(0)) != null, "An earlier acknowledgement ended a newer prediction");
					move(Phase.REPEAT_ROLLBACK, ack(minecraft, sequence));
				}
				case REPEAT_ROLLBACK -> {
					if (!matches(minecraft, 0, carrier, CONFIRMED) || ((TerrainPrediction) handler).microvoxel$knownGeometry(cells.get(0)) != null) return;
					predict(minecraft, handler, air);
					sequence = handler.currentSequence();
					move(Phase.REMOVE_DEFERRED, task(minecraft, level -> {
						TerrainEdits.set(level, cells.get(0), Blocks.STONE.defaultBlockState(), 0);
						sendSingle(level, cells.get(0));
					}));
				}
				case REMOVE_DEFERRED -> {
					if (!Objects.equals(((TerrainPrediction) handler).microvoxel$knownGeometry(cells.get(0)), 0L)) return;
					move(Phase.REMOVE_ACK, ack(minecraft, sequence));
				}
				case REMOVE_ACK -> {
					if (!matches(minecraft, 0, air, 0) || ((TerrainPrediction) handler).microvoxel$knownGeometry(cells.get(0)) != null) return;
					move(Phase.RESTORE, task(minecraft, level -> {
						for (BlockPos pos : cells) TerrainEdits.set(level, pos, Blocks.STONE.defaultBlockState(), 0);
						for (BlockPos pos : cells) sendSingle(level, pos);
						var counts = TerrainNetworking.testCounts();
						require(counts.single() >= 4 && counts.section() >= 2, "Both vanilla update paths must use the geometry transport");
						Microvoxel.LOGGER.info("[sidecar-interaction-server] PASS singleUpdates={} sectionUpdates={} fixturesRestored=true", counts.single(), counts.section());
					}));
				}
				case RESTORE -> {
					for (int i = 0; i < cells.size(); i++) if (!matches(minecraft, i, air, 0)) return;
					var source = minecraft.level.getChunkAt(cells.get(0));
					var data = (TerrainSection) source.getSection(source.getSectionIndex(cells.get(0).getY()));
					require(source.getSection(source.getSectionIndex(cells.get(0).getY())).hasOnlyAir() && data.microvoxel$snapshot().size() == 0, "Bulk fixture section is not empty");
					batchRevision = data.microvoxel$snapshot().revision();
					move(Phase.BULK, task(minecraft, level -> bulkEdit(level, false)));
				}
				case BULK -> {
					var source = minecraft.level.getChunkAt(cells.get(0));
					var data = ((TerrainSection) source.getSection(source.getSectionIndex(cells.get(0).getY()))).microvoxel$snapshot();
					if (data.size() != 4096) return;
					for (int i = 0; i < 4096; i++) require(data.mask(i) == (1L << (i & 63)), "Large custom update changed a cell");
					require(data.revision() == batchRevision + 1, "Large custom update published more than one geometry snapshot");
					for (int i = 0; i < 64; i++) checkCollision(minecraft, bulkPos(i), 1L << i);
					batchRevision = data.revision();
					move(Phase.BULK_CLEAR, task(minecraft, level -> bulkEdit(level, true)));
				}
				case BULK_CLEAR -> {
					var source = minecraft.level.getChunkAt(cells.get(0));
					var section = source.getSection(source.getSectionIndex(cells.get(0).getY()));
					var data = ((TerrainSection) section).microvoxel$snapshot();
					if (data.size() != 0 || !section.hasOnlyAir()) return;
					require(data.revision() == batchRevision + 1, "Large vanilla removal published more than one geometry snapshot");
					require(TerrainStorage.mask(oldRenderView, cells.get(0)) == INITIAL, "Bulk updates mutated an old worker snapshot");
					phase = Phase.DONE;
					Microvoxel.LOGGER.info("[sidecar-interaction-probe] PASS sameStateEdit=true mixedBatch=true chunkBoundary=true deferredGeometry=true rollback=true repeatedPrediction=true ordinaryRemoval=true immutableRenderView=true collision=true bulkCells=4096 customPublications=1 vanillaRemovalPublications=1");
				}
				case DONE -> { }
			}
		} catch (Throwable error) {
			if (cells != null && dimension != null) task(minecraft, level -> {
				if (phase == Phase.BULK || phase == Phase.BULK_CLEAR) bulkEdit(level, true);
				for (BlockPos pos : cells) TerrainEdits.set(level, pos, Blocks.STONE.defaultBlockState(), 0);
			});
			throw new IllegalStateException("Sidecar interaction probe failed in " + phase, error);
		}
	}

	private static void move(Phase next, CompletableFuture<?> future) {
		phase = next;
		phaseTicks = 0;
		pending = future;
	}

	private static CompletableFuture<?> task(Minecraft minecraft, java.util.function.Consumer<ServerLevel> action) {
		var server = minecraft.getSingleplayerServer();
		return server.submit(() -> { action.accept(server.getLevel(dimension)); return null; });
	}

	private static CompletableFuture<?> ack(Minecraft minecraft, int value) {
		return task(minecraft, level -> player(level).connection.send(new ClientboundBlockChangedAckPacket(value)));
	}

	private static ServerPlayer player(ServerLevel level) {
		return level.getServer().getPlayerList().getPlayer(playerId);
	}

	private static void sendSingle(ServerLevel level, BlockPos pos) {
		player(level).connection.send(new ClientboundBlockUpdatePacket(level, pos));
	}

	private static void sendBatch(ServerLevel level) {
		ShortOpenHashSet positions = new ShortOpenHashSet();
		for (int index : new int[] {0, 1, 3}) positions.add(SectionPos.sectionRelativePos(cells.get(index)));
		var chunk = level.getChunkAt(cells.get(0));
		player(level).connection.send(new ClientboundSectionBlocksUpdatePacket(SectionPos.of(cells.get(0)), positions, chunk.getSection(chunk.getSectionIndex(cells.get(0).getY()))));
	}

	private static BlockPos bulkPos(int index) {
		BlockPos anchor = cells.get(0);
		return new BlockPos((anchor.getX() & ~15) + (index & 15), (anchor.getY() & ~15) + (index >> 8), (anchor.getZ() & ~15) + ((index >> 4) & 15));
	}

	private static void bulkEdit(ServerLevel level, boolean clear) {
		var chunk = level.getChunkAt(cells.get(0));
		var section = chunk.getSection(chunk.getSectionIndex(cells.get(0).getY()));
		TerrainSection data = (TerrainSection) section;
		data.microvoxel$beginBatch();
		try {
			for (int i = 0; i < 4096; i++) TerrainEdits.set(level, bulkPos(i), Blocks.STONE.defaultBlockState(), clear ? 0 : 1L << (i & 63));
		} finally { data.microvoxel$endBatch(); }
		ShortOpenHashSet positions = new ShortOpenHashSet();
		for (int i = 0; i < 4096; i++) positions.add(SectionPos.sectionRelativePos(bulkPos(i)));
		player(level).connection.send(new ClientboundSectionBlocksUpdatePacket(SectionPos.of(cells.get(0)), positions, section));
	}

	private static void predict(Minecraft minecraft, BlockStatePredictionHandler handler, BlockState state) {
		try (var ignored = handler.startPredicting()) {
			require(minecraft.level.setBlock(cells.get(0), state, 19), "Local prediction did not modify its state");
		}
	}

	private static boolean matches(Minecraft minecraft, int index, BlockState state, long mask) {
		BlockPos pos = cells.get(index);
		return minecraft.level.getBlockState(pos) == state && TerrainStorage.mask(minecraft.level, pos) == mask;
	}

	private static void checkCollision(Minecraft minecraft, BlockPos pos, long mask) {
		var boxes = minecraft.level.getBlockState(pos).getCollisionShape(minecraft.level, pos).toAabbs();
		for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++) {
			Vec3 center = new Vec3((x + .5) * .25, (y + .5) * .25, (z + .5) * .25);
			require(boxes.stream().anyMatch(box -> box.contains(center)) == QuarterMask.occupied(mask, x, y, z), "Client collision differs after an edit or rollback");
		}
	}

	private static void require(boolean value, String message) {
		if (!value) throw new AssertionError(message);
	}
}
