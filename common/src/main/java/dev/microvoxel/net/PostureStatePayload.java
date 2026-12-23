package dev.microvoxel.net;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.entity.BodyRotation;
import dev.microvoxel.entity.PlayerPostureAccess;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

/** Server-owned posture for tracked players, independent of vanilla synced-data IDs. */
public record PostureStatePayload(int entityId, boolean active, boolean diving, float x, float y, float z, float w)
		implements CustomPacketPayload {
	public static final Type<PostureStatePayload> TYPE = new Type<>(Microvoxel.id("posture_state_v1"));
	public static final StreamCodec<FriendlyByteBuf, PostureStatePayload> CODEC = StreamCodec.of(
			(buffer, payload) -> {
				buffer.writeVarInt(payload.entityId);
				buffer.writeBoolean(payload.active); buffer.writeBoolean(payload.diving);
				buffer.writeFloat(payload.x); buffer.writeFloat(payload.y); buffer.writeFloat(payload.z); buffer.writeFloat(payload.w);
			},
			buffer -> new PostureStatePayload(buffer.readVarInt(), buffer.readBoolean(), buffer.readBoolean(),
					buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat()));

	public PostureStatePayload { BodyRotation.checked(x, y, z, w); }
	@Override public Type<PostureStatePayload> type() { return TYPE; }

	public static PostureStatePayload of(Player player) {
		var access = (PlayerPostureAccess) player;
		var rotation = access.microvoxel$bodyRotation();
		return new PostureStatePayload(player.getId(), access.microvoxel$bodyActive(), access.microvoxel$bodyDiving(),
				rotation.x, rotation.y, rotation.z, rotation.w);
	}

	public void apply(Player player) {
		((PlayerPostureAccess) player).microvoxel$syncBody(active, diving, BodyRotation.checked(x, y, z, w));
	}

	public static void broadcast(ServerPlayer subject) {
		//? if >=1.21.9 {
		/*var chunks = dev.microvoxel.MinecraftAccess.serverLevel(subject).getChunkSource();
		var packet = new net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket(of(subject));
		chunks.sendToTrackingPlayersAndSelf(subject, packet);
		*///?} else if >=1.21.8 {
		/*dev.microvoxel.MinecraftAccess.serverLevel(subject).getChunkSource().broadcastAndSend(subject,
				new net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket(of(subject)));
		*///?}
	}
}
