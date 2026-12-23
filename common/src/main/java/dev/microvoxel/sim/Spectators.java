package dev.microvoxel.sim;

import java.util.Collection;

import dev.microvoxel.sim.impact.BrokenPieces;
import dev.microvoxel.sim.rockfall.Rockfall;
import net.minecraft.server.level.ServerPlayer;

/**
 * Those near what falls or is broken off, who see it: the network has them be told of it, once it has made itself
 * the {@link Audience}. Until then, as before the server has started, no one is.
 */
public final class Spectators {
	public interface Audience {
		void fall(Collection<ServerPlayer> players, Rockfall fall);

		/** A fall they were shown stopped short, and is no longer to be seen. */
		void stop(Collection<ServerPlayer> players, Rockfall fall);

		void broken(Collection<ServerPlayer> players, BrokenPieces broken);
	}

	private static Audience audience = new Audience() {
		@Override public void fall(Collection<ServerPlayer> players, Rockfall fall) { }
		@Override public void stop(Collection<ServerPlayer> players, Rockfall fall) { }
		@Override public void broken(Collection<ServerPlayer> players, BrokenPieces broken) { }
	};

	private Spectators() {
	}

	public static void install(Audience to) {
		audience = to;
	}

	public static void fall(Collection<ServerPlayer> players, Rockfall fall) {
		audience.fall(players, fall);
	}

	public static void stop(Collection<ServerPlayer> players, Rockfall fall) {
		audience.stop(players, fall);
	}

	public static void broken(Collection<ServerPlayer> players, BrokenPieces broken) {
		audience.broken(players, broken);
	}
}
