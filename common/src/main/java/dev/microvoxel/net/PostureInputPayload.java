package dev.microvoxel.net;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.entity.BodyRotation;
import dev.microvoxel.entity.PlayerPosture;
import org.joml.Quaternionf;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/** Requested orientation and controls; the server derives dimensions and checks the entire rotation arc. */
public record PostureInputPayload(boolean crawl, boolean diving, int rollDirection, int rise, float x, float y, float z, float w) implements CustomPacketPayload {
	public static final Type<PostureInputPayload> TYPE = new Type<>(Microvoxel.id("posture_input_v3"));
	public static final StreamCodec<FriendlyByteBuf, PostureInputPayload> CODEC = StreamCodec.of(
			(buffer, p) -> { buffer.writeBoolean(p.crawl); buffer.writeBoolean(p.diving); buffer.writeByte(p.rollDirection); buffer.writeByte(p.rise);
				buffer.writeFloat(p.x); buffer.writeFloat(p.y); buffer.writeFloat(p.z); buffer.writeFloat(p.w); },
			buffer -> new PostureInputPayload(buffer.readBoolean(), buffer.readBoolean(), buffer.readByte(), buffer.readByte(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat(), buffer.readFloat()));

	public PostureInputPayload {
		if (rollDirection < -1 || rollDirection > 1) throw new IllegalArgumentException("Invalid roll direction");
		if (rise < -1 || rise > 1) throw new IllegalArgumentException("Invalid body rise direction");
		BodyRotation.checked(x, y, z, w);
	}
	public Quaternionf rotation() { return BodyRotation.checked(x, y, z, w); }
	/** Has the server's posture of the player who sent this take it as what they asked for. */
	public void apply(PlayerPosture posture) { posture.input(crawl, rollDirection, diving, rise, rotation()); }

	@Override public Type<PostureInputPayload> type() { return TYPE; }
}
