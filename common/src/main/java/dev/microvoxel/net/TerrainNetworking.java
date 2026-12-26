package dev.microvoxel.net;

import dev.microvoxel.config.DevFlags;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.chunk.LevelChunk;

/** Loader-provided transport; gameplay and storage do not depend on either loader API. */
public final class TerrainNetworking {
	/** Network protocol version negotiated during handshake; bump on any wire-format change. */
	public static final String PROTOCOL_VERSION = "2";

	@FunctionalInterface
	public interface Sender {
		boolean send(ServerPlayer player, CustomPacketPayload payload, PacketSendListener listener);
	}

	private static Sender sender;
	private static long singleUpdates, sectionUpdates;

	public record UpdateCounts(long single, long section) {
	}

	public static UpdateCounts testCounts() {
		return new UpdateCounts(singleUpdates, sectionUpdates);
	}

	private TerrainNetworking() {
	}

	/** Has the players be told of the terrain, and of what falls and is broken off it, through {@code transport}. */
	public static void install(Sender transport) {
		sender = transport;
		PlayerUpdates.install();
	}

	/** Tells a player something of the terrain that is of no one block or chunk. */
	public static void send(ServerPlayer player, CustomPacketPayload payload) {
		if (sender == null) {
			throw new IllegalStateException("Microvoxel geometry transport was not installed");
		}
		sender.send(player, payload, null);
	}

	public static boolean beforeChunk(ServerPlayer player, LevelChunk chunk) {
		dev.microvoxel.worldgen.TerrainRecovery.recover(dev.microvoxel.MinecraftAccess.serverLevel(player), chunk);
		dev.microvoxel.terrain.storage.RockBodyEdits.mend(dev.microvoxel.MinecraftAccess.serverLevel(player), chunk);
		java.util.List<TerrainChunkPayload> parts = TerrainChunkPayload.captureParts(chunk);
		if (parts.isEmpty()) {
			return true;
		}
		if (sender == null) {
			throw new IllegalStateException("Microvoxel geometry transport was not installed");
		}
		for (TerrainChunkPayload part : parts) {
			if (!sender.send(player, part, null)) {
				return false;
			}
		}
		return true;
	}

	/** Replace a vanilla carrier update with one atomic state/geometry payload; ordinary updates stay vanilla. */
	public static boolean beforeUpdate(ServerPlayer player, Packet<?> packet, PacketSendListener listener) {
		if (!(packet instanceof TerrainPacketGeometry geometry) || !geometry.microvoxel$hasTerrain()) return true;
		if (!dev.microvoxel.MinecraftAccess.serverLevel(player).getServer().isSameThread()) throw new IllegalStateException("Terrain updates must be sent on the server thread");
		TerrainUpdatePayload payload = geometry.microvoxel$terrainUpdate(dev.microvoxel.MinecraftAccess.serverLevel(player));
		if (payload == null) return true;
		if (sender == null) throw new IllegalStateException("Microvoxel geometry transport was not installed");
		if (DevFlags.INTERACTION_TEST) {
			if (packet instanceof net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket) singleUpdates++;
			else sectionUpdates++;
		}
		sender.send(player, payload, listener);
		return false;
	}
}
