package dev.microvoxel.net;

import java.util.Collection;
import java.util.List;

import dev.microvoxel.sim.Spectators;
import dev.microvoxel.sim.impact.BrokenPieces;
import dev.microvoxel.sim.rockfall.Rockfall;
import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.terrain.storage.RockBodyEdits;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/** Tells the players, as this mod's packets, what the terrain and what moves on it have them see. */
final class PlayerUpdates implements RockBodyEdits.Watchers, Spectators.Audience {
	static void install() {
		PlayerUpdates updates = new PlayerUpdates();
		RockBodyEdits.watchedBy(updates);
		Spectators.install(updates);
	}

	@Override
	public void dissolved(ServerLevel level, RockBody body, Collection<ServerPlayer> watching) {
		RockDissolvePayload payload = new RockDissolvePayload(level.dimension().location(), body);
		for (ServerPlayer player : watching) TerrainNetworking.send(player, payload);
	}

	@Override
	public void fall(Collection<ServerPlayer> players, Rockfall fall) {
		if (players.isEmpty()) return;
		List<RockfallPayload> packets = RockfallPayload.of(fall);
		for (ServerPlayer player : players) for (RockfallPayload packet : packets) TerrainNetworking.send(player, packet);
	}

	@Override
	public void stop(Collection<ServerPlayer> players, Rockfall fall) {
		RockfallPayload packet = RockfallPayload.cancel(fall);
		for (ServerPlayer player : players) TerrainNetworking.send(player, packet);
	}

	@Override
	public void broken(Collection<ServerPlayer> players, BrokenPieces broken) {
		ImpactPayload payload = new ImpactPayload(broken);
		for (ServerPlayer player : players) TerrainNetworking.send(player, payload);
	}
}
