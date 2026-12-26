package dev.microvoxel.net;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;

class TerrainChunkPayloadTest {
	@Test void realWireCodecPreservesDimensionNegativeCoordinatesAndHighestBit() {
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			var source = TerrainSectionSnapshot.EMPTY.with(4095, Long.MIN_VALUE).with(1, -1L).withRevision(76);
			var packet = new TerrainChunkPayload(ResourceLocation.parse("minecraft:overworld"), new ChunkPos(-31, 17), List.of(new TerrainChunkPayload.Section(-4, source)));
			TerrainChunkPayload.CODEC.encode(buffer, packet);
			var decoded = TerrainChunkPayload.CODEC.decode(buffer);
			assertEquals(packet.dimension(), decoded.dimension());
			assertEquals(packet.pos(), decoded.pos());
			assertEquals(-4, decoded.sections().getFirst().y());
			assertEquals(76, decoded.sections().getFirst().geometry().revision());
			assertEquals(Long.MIN_VALUE, decoded.sections().getFirst().geometry().mask(4095));
			assertEquals(-1L, decoded.sections().getFirst().geometry().mask(1));
			assertEquals(0, buffer.readableBytes());
		} finally { buffer.release(); }
	}

	@Test void malformedWireCountsDuplicateSectionsAndOversizedPayloadsAreRejected() {
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			buffer.writeResourceLocation(ResourceLocation.parse("minecraft:overworld"));
			buffer.writeChunkPos(new ChunkPos(0, 0));
			buffer.writeVarInt(257);
			assertThrows(DecoderException.class, () -> TerrainChunkPayload.CODEC.decode(buffer));
			buffer.clear();
			var section = new TerrainChunkPayload.Section(0, TerrainSectionSnapshot.EMPTY.with(1, 10));
			var packet = new TerrainChunkPayload(ResourceLocation.parse("minecraft:overworld"), new ChunkPos(0, 0), List.of(section, section));
			TerrainChunkPayload.CODEC.encode(buffer, packet);
			assertThrows(DecoderException.class, () -> TerrainChunkPayload.CODEC.decode(buffer));
		} finally { buffer.release(); }
	}

	@Test void preEncodedSectionBytesAreReusedWithoutReencoding() {
		var snapshot = TerrainSectionSnapshot.EMPTY.with(3, 0x00FF_00FFL).withRevision(11);
		byte[] encoded = dev.microvoxel.terrain.storage.TerrainSectionCodec.encode(snapshot);
		var section = new TerrainChunkPayload.Section(2, snapshot, encoded);
		assertSame(encoded, section.encoded());
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			var packet = new TerrainChunkPayload(ResourceLocation.parse("minecraft:overworld"), new ChunkPos(1, -2), List.of(section));
			TerrainChunkPayload.CODEC.encode(buffer, packet);
			var decoded = TerrainChunkPayload.CODEC.decode(buffer);
			assertEquals(1, decoded.sections().size());
			assertEquals(2, decoded.sections().getFirst().y());
			assertEquals(0x00FF_00FFL, decoded.sections().getFirst().geometry().mask(3));
			assertEquals(0, buffer.readableBytes());
		} finally { buffer.release(); }
	}
}
