package dev.microvoxel.net;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.rock.RockBody;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * A tilted stone that is one no longer, because some of it was taken away or changed. What is left of it stays
 * where it is as terrain, and is told as that; this only has it be drawn as that.
 */
public record RockDissolvePayload(ResourceLocation dimension, RockBody body) implements CustomPacketPayload {
	public static final Type<RockDissolvePayload> TYPE = new Type<>(Microvoxel.id("rock_dissolve_v1"));
	public static final StreamCodec<FriendlyByteBuf, RockDissolvePayload> CODEC = StreamCodec.of(RockDissolvePayload::write, RockDissolvePayload::read);

	public RockDissolvePayload {
		if (dimension == null || body == null) {
			throw new IllegalArgumentException("Invalid stone header");
		}
	}

	private static void write(FriendlyByteBuf buf, RockDissolvePayload payload) {
		RockBody body = payload.body;
		buf.writeResourceLocation(payload.dimension);
		buf.writeDouble(body.x()).writeDouble(body.y()).writeDouble(body.z());
		buf.writeByte(body.material()).writeByte(body.planeCount());
		for (int plane = 0; plane < body.planeCount(); plane++) {
			for (int part = 0; part < 4; part++) {
				buf.writeFloat(body.plane(plane, part));
			}
		}
	}

	private static RockDissolvePayload read(FriendlyByteBuf buf) {
		try {
			ResourceLocation dimension = buf.readResourceLocation();
			double x = buf.readDouble(), y = buf.readDouble(), z = buf.readDouble();
			int material = buf.readUnsignedByte(), planes = buf.readUnsignedByte();
			if (planes < RockBody.MIN_PLANES || planes > RockBody.MAX_PLANES) {
				throw new IllegalArgumentException("Invalid number of sides of a stone: " + planes);
			}
			float[] values = new float[planes * 4];
			for (int at = 0; at < values.length; at++) {
				values[at] = buf.readFloat();
			}
			return new RockDissolvePayload(dimension, new RockBody(x, y, z, values, material));
		} catch (IllegalArgumentException invalid) {
			throw new DecoderException("Invalid Microvoxel stone", invalid);
		}
	}

	@Override
	public Type<RockDissolvePayload> type() {
		return TYPE;
	}
}
