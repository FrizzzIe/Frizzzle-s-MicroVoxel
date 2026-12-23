package dev.microvoxel.sim.rockfall;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.sim.rockfall.RockfallDebris.Parcel;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Track;
import dev.microvoxel.sim.Spectators;
import dev.microvoxel.terrain.storage.TerrainEdits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;

/** One small rockfall per dimension. Only detach/settle operations touch authoritative terrain. */
public final class RockfallRuntime {
	private static final Map<ServerLevel, State> LEVELS = new WeakHashMap<>();
	//? if >=1.21.9 {
/*private static final TicketType TICKET = new TicketType(0, TicketType.FLAG_LOADING | TicketType.FLAG_SIMULATION);
*///?} else {
	//? if >=1.21.5 {
/*private static final TicketType TICKET = new TicketType(0, false, TicketType.TicketUse.LOADING_AND_SIMULATION);
*///?} else {
private static final TicketType<UUID> TICKET = TicketType.create("microvoxel_rockfall", UUID::compareTo);
//?}
//?}
	private static final class State {
		CompletableFuture<List<Track>> pending;
		RockfallWorld.Snapshot snapshot;
		Consumer<Component> feedback;
		Active active;
		int recoveryCursor;
	}
	private static final class Active {
		final Rockfall fall;
		final List<Track> tracks;
		final int width, height;
		final List<Parcel> parcels;
		final List<ChunkPos> chunks;
		final Set<UUID> viewers = new HashSet<>();
		final boolean[] settled;
		final List<Integer> order = new ArrayList<>();
		Active(Rockfall fall, List<Track> tracks, List<Parcel> parcels, List<ChunkPos> chunks, int width, int height) {
			this.fall = fall; this.tracks = tracks;
			this.width = width; this.height = height;
			this.parcels = parcels; this.chunks = chunks; settled = new boolean[parcels.size()];
			for (int i = 0; i < parcels.size(); i++) order.add(i);
			order.sort(Comparator.<Integer>comparingDouble(i -> tracks.get(i).end())
					.thenComparingInt(i -> tracks.get(i).target().y()));
		}
	}
	private RockfallRuntime() { }

 public static void registerTickets() {
  //? if >=1.21.5 {
  /*net.minecraft.core.Registry.register(net.minecraft.core.registries.BuiltInRegistries.TICKET_TYPE, Microvoxel.id("rockfall"), TICKET);
  *///?}
 }

	public static void start(ServerLevel level, BlockPos anchor, Direction direction, int limit, Consumer<Component> feedback) {
		if (!level.getServer().isSameThread()) throw new IllegalStateException("Rockfall requests need the server thread");
		State state = LEVELS.computeIfAbsent(level, ignored -> new State());
		if (state.active != null || state.pending != null || !RockfallDebris.get(level).parcels.isEmpty()) {
			feedback.accept(Component.translatable("microvoxel.command.rockfall.busy")); return;
		}
		try {
			state.snapshot = RockfallWorld.capture(level, anchor, direction, limit); state.feedback = feedback;
			var snapshot = state.snapshot;
			long seed = level.getSeed() ^ anchor.asLong() ^ level.getGameTime();
			// The immutable block snapshot is the only world data crossing the thread boundary.
			state.pending = CompletableFuture.supplyAsync(() -> RockfallSimulation.simulate(snapshot.grid(), snapshot.sources(),
					direction.getStepX(), direction.getStepZ(), seed));
			feedback.accept(Component.translatable("microvoxel.command.rockfall.preparing", snapshot.sources().size()));
		} catch (IllegalArgumentException invalid) { feedback.accept(Component.translatable(invalid.getMessage())); }
	}

	/** Called at the end of the level tick, on both loaders, including dedicated servers. */
	public static void tick(ServerLevel level) {
		State state = LEVELS.computeIfAbsent(level, ignored -> new State());
		RockfallDebris debris = RockfallDebris.get(level);
		if (state.pending != null && state.pending.isDone()) {
			try {
				List<Track> tracks = state.pending.join();
				if (!state.snapshot.unchanged(level)) state.feedback.accept(Component.translatable("microvoxel.command.rockfall.changed"));
				else begin(level, state, tracks, debris);
			} catch (RuntimeException failed) {
				Microvoxel.LOGGER.debug("Rockfall preview rejected", failed);
				state.feedback.accept(Component.translatable("microvoxel.command.rockfall.no_landing"));
			} finally { state.pending = null; state.snapshot = null; state.feedback = null; }
		}
		Active active = state.active;
		if (active == null) {
			// Saved debris may wait for its chunks to load. Keep its volume in the journal until placement succeeds.
			if (level.getGameTime() % 20 != 0) return;
			List<Parcel> waiting = List.copyOf(debris.parcels);
			for (int i = 0; i < Math.min(4, waiting.size()); i++) {
				Parcel parcel = waiting.get(Math.floorMod(state.recoveryCursor++, waiting.size()));
				if (recover(level, parcel)) debris.remove(parcel);
			}
			return;
		}
		for (ServerPlayer player : level.players()) {
			if (player.distanceToSqr(active.fall.origin().getX() + active.width / 2.0, active.fall.origin().getY() + active.height / 2.0, active.fall.origin().getZ() + active.width / 2.0) < 128 * 128
					&& active.viewers.add(player.getUUID())) Spectators.fall(List.of(player), active.fall);
		}
		float age = (level.getGameTime() - active.fall.startTick()) / 20f;
		boolean obstruction = false;
		Map<BlockPos, Landing> landings = new LinkedHashMap<>();
		for (int i : active.order) {
			if (active.settled[i] || age + .0001f < active.tracks.get(i).end()) continue;
			Parcel parcel = active.parcels.get(i);
			if (!stageLanding(level, landings, parcel, i)) { obstruction = true; break; }
		}
		// Large batches can settle dozens of grains in a tick. Rebuild each touched terrain block once.
		for (var entry : landings.entrySet()) {
			Landing landing = entry.getValue();
			if (!RockfallWorld.accepts(level, entry.getKey(), active.fall.material()) || RockfallWorld.volume(level, entry.getKey()) != landing.original
					|| !TerrainEdits.set(level, entry.getKey(), active.fall.material().defaultBlockState(), landing.mask)) { obstruction = true; break; }
			for (int i : landing.stones) { active.settled[i] = true; debris.remove(active.parcels.get(i)); }
		}
		if (obstruction) {
			// A precomputed path is no longer valid: stop the preview and recover its remaining material safely.
			cancel(level, active); finish(level, active, debris); state.active = null;
			Microvoxel.LOGGER.info("Rockfall {} stopped after its landing terrain changed", active.fall.id());
		} else {
			boolean done = true; for (boolean settled : active.settled) done &= settled;
			if (done) { release(level, active); state.active = null; }
		}
	}

	private static void begin(ServerLevel level, State state, List<Track> tracks, RockfallDebris debris) {
		var snapshot = state.snapshot;
		UUID id = UUID.randomUUID();
		Rockfall fall = new Rockfall(id, level.dimension().location(), snapshot.origin(), level.getGameTime() + 4, snapshot.material(), tracks);
		Map<BlockPos, Long> cuts = new LinkedHashMap<>(); List<Parcel> parcels = new ArrayList<>();
		for (Track track : tracks) {
			BlockPos source = snapshot.pos(track.source()); int bit = RockfallWorld.index(track.source());
			cuts.merge(source, RockfallWorld.bit(bit), (a, b) -> a | b);
			parcels.add(new Parcel(source, bit, snapshot.pos(track.target()), RockfallWorld.index(track.target()), snapshot.material()));
		}
		Map<BlockPos, Long> originals = new HashMap<>();
		for (var cut : cuts.entrySet()) originals.put(cut.getKey(), RockfallWorld.volume(level, cut.getKey()));
		List<BlockPos> changed = new ArrayList<>();
		for (var cut : cuts.entrySet()) {
			if (!TerrainEdits.set(level, cut.getKey(), snapshot.material().defaultBlockState(), originals.get(cut.getKey()) & ~cut.getValue())) {
				for (BlockPos pos : changed) TerrainEdits.set(level, pos, snapshot.material().defaultBlockState(), originals.get(pos));
				throw new IllegalStateException("Could not detach terrain");
			}
			changed.add(cut.getKey());
		}
		List<ChunkPos> chunks = new ArrayList<>();
		for (int z = snapshot.origin().getZ() >> 4; z <= (snapshot.origin().getZ() + snapshot.depth() - 1) >> 4; z++) {
			for (int x = snapshot.origin().getX() >> 4; x <= (snapshot.origin().getX() + snapshot.width() - 1) >> 4; x++) {
				ChunkPos chunk = new ChunkPos(x, z); chunks.add(chunk); //? if >=1.21.5 {
/*level.getChunkSource().addTicketWithRadius(TICKET, chunk, 2);
*///?} else {
level.getChunkSource().addRegionTicket(TICKET, chunk, 2, id);
//?}
			}
		}
		parcels.forEach(debris::add); state.active = new Active(fall, tracks, List.copyOf(parcels), chunks, snapshot.width(), snapshot.height());
		state.feedback.accept(Component.translatable("microvoxel.command.rockfall.started", tracks.size()));
		Microvoxel.LOGGER.info("Rockfall {}: {} quarter stones, {} keyframes", id, tracks.size(), tracks.stream().mapToInt(t -> t.points().size()).sum());
	}
	private static final class Landing {
		final long original;
		long mask;
		final List<Integer> stones = new ArrayList<>();
		Landing(long original) { this.original = original; mask = original; }
	}
	private static boolean stageLanding(ServerLevel level, Map<BlockPos, Landing> landings, Parcel parcel, int index) {
		BlockPos pos = parcel.target();
		if (!RockfallWorld.accepts(level, pos, parcel.material())) return false;
		long mask = stagedVolume(level, landings, pos), bit = RockfallWorld.bit(parcel.targetBit());
		if ((mask & bit) != 0) return false;
		int y = parcel.targetBit() >> 4;
		BlockPos below = y == 0 ? pos.below() : pos;
		if (!level.hasChunk(below.getX() >> 4, below.getZ() >> 4) || level.isOutsideBuildHeight(below)) return false;
		int belowBit = y == 0 ? parcel.targetBit() + 48 : parcel.targetBit() - 16;
		if ((stagedVolume(level, landings, below) & RockfallWorld.bit(belowBit)) == 0) return false;
		Landing landing = landings.computeIfAbsent(pos, ignored -> new Landing(mask));
		landing.mask |= bit; landing.stones.add(index); return true;
	}
	private static long stagedVolume(ServerLevel level, Map<BlockPos, Landing> landings, BlockPos pos) {
		Landing landing = landings.get(pos); return landing == null ? RockfallWorld.volume(level, pos) : landing.mask;
	}

	private static boolean place(ServerLevel level, BlockPos pos, int bit, net.minecraft.world.level.block.Block material, boolean supported) {
		if (!RockfallWorld.accepts(level, pos, material)) return false;
		long mask = RockfallWorld.volume(level, pos), cell = RockfallWorld.bit(bit);
		if ((mask & cell) != 0) return false;
		if (supported) {
			int y = bit >> 4;
			BlockPos below = y == 0 ? pos.below() : pos;
			if (!level.hasChunk(below.getX() >> 4, below.getZ() >> 4) || level.isOutsideBuildHeight(below)) return false;
			int belowBit = y == 0 ? bit + 48 : bit - 16;
			if ((RockfallWorld.volume(level, below) & RockfallWorld.bit(belowBit)) == 0) return false;
		}
		return TerrainEdits.set(level, pos, material.defaultBlockState(), mask | cell);
	}
	private static boolean recover(ServerLevel level, Parcel parcel) {
		if (place(level, parcel.target(), parcel.targetBit(), parcel.material(), true)) return true;
		// Search a small loaded neighbourhood without replacing another material or any occupied cell.
		for (int radius = 0; radius <= 3; radius++) for (int dy = 0; dy <= 4; dy++) {
			for (int dz = -radius; dz <= radius; dz++) for (int dx = -radius; dx <= radius; dx++) {
				if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) continue;
				BlockPos pos = parcel.target().offset(dx, dy, dz);
				if (!RockfallWorld.accepts(level, pos, parcel.material())) continue;
				if (level.isOutsideBuildHeight(pos.below())) continue;
				long mask = RockfallWorld.volume(level, pos);
				long support = (mask << 16) | (RockfallWorld.volume(level, pos.below()) >>> 48);
				long available = ~mask & support;
				if (available != 0 && TerrainEdits.set(level, pos, parcel.material().defaultBlockState(), mask | Long.lowestOneBit(available))) return true;
			}
		}
		// Restoring the original cell is safe even where the original cliff was overhanging.
		return place(level, parcel.source(), parcel.sourceBit(), parcel.material(), false);
	}
	private static void finish(ServerLevel level, Active active, RockfallDebris debris) {
		for (int i : active.order) if (!active.settled[i] && recover(level, active.parcels.get(i))) { active.settled[i] = true; debris.remove(active.parcels.get(i)); }
		release(level, active);
	}
	private static void release(ServerLevel level, Active active) {
		for (ChunkPos chunk : active.chunks) //? if >=1.21.5 {
/*level.getChunkSource().removeTicketWithRadius(TICKET, chunk, 2);
*///?} else {
level.getChunkSource().removeRegionTicket(TICKET, chunk, 2, active.fall.id());
//?}
	}
	private static void cancel(ServerLevel level, Active active) {
		List<ServerPlayer> viewers = new ArrayList<>();
		for (ServerPlayer player : level.players()) if (active.viewers.contains(player.getUUID())) viewers.add(player);
		Spectators.stop(viewers, active.fall);
	}
	/** Finish in-flight volume before the server saves and closes its levels. */
	public static void stop(MinecraftServer server) {
		for (ServerLevel level : server.getAllLevels()) {
			State state = LEVELS.remove(level);
			if (state == null) continue;
			if (state.pending != null) state.pending.cancel(false);
			if (state.active != null) { cancel(level, state.active); finish(level, state.active, RockfallDebris.get(level)); }
		}
	}
	public static int inFlight(ServerLevel level) { return RockfallDebris.get(level).parcels.size(); }
	public static boolean busy(ServerLevel level) { State state = LEVELS.get(level); return state != null && (state.pending != null || state.active != null); }
}
