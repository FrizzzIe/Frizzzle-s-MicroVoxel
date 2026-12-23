package dev.microvoxel.net;

import java.util.ArrayList;
import java.util.List;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.sim.impact.BrokenPieces;
import dev.microvoxel.sim.impact.BrokenPieces.Piece;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.Vec3;

/** What a shot broke off the terrain, sent to be drawn falling. */
public record ImpactPayload(BrokenPieces broken) implements CustomPacketPayload {
	public static final Type<ImpactPayload> TYPE = new Type<>(Microvoxel.id("impact_v1"));
	public static final StreamCodec<FriendlyByteBuf, ImpactPayload> CODEC = StreamCodec.of(ImpactPayload::write, ImpactPayload::read);

	public ImpactPayload {
		if (broken == null) {
			throw new IllegalArgumentException("Invalid impact");
		}
	}

	private static void write(FriendlyByteBuf buf, ImpactPayload payload) {
		BrokenPieces broken = payload.broken;
		buf.writeDouble(broken.at().x).writeDouble(broken.at().y).writeDouble(broken.at().z);
		buf.writeFloat((float) broken.direction().x).writeFloat((float) broken.direction().y).writeFloat((float) broken.direction().z);
		buf.writeVarInt(broken.pieces().size());
		for (Piece piece : broken.pieces()) {
			buf.writeBlockPos(piece.pos());
			buf.writeVarInt(Block.getId(piece.material()));
			buf.writeLong(piece.cells());
		}
	}

	private static ImpactPayload read(FriendlyByteBuf buf) {
		try {
			Vec3 at = new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
			Vec3 direction = new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
			int count = buf.readVarInt();
			if (count <= 0 || count > BrokenPieces.MAX_PIECES) {
				throw new IllegalArgumentException("Invalid number of impact pieces: " + count);
			}
			List<Piece> pieces = new ArrayList<>(count);
			for (int piece = 0; piece < count; piece++) {
				pieces.add(new Piece(buf.readBlockPos(), Block.stateById(buf.readVarInt()), buf.readLong()));
			}
			return new ImpactPayload(new BrokenPieces(at, direction, pieces));
		} catch (IllegalArgumentException invalid) {
			throw new DecoderException("Invalid Microvoxel impact", invalid);
		}
	}

	@Override
	public Type<ImpactPayload> type() {
		return TYPE;
	}
}
