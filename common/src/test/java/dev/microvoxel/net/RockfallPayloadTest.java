package dev.microvoxel.net;

import static org.junit.jupiter.api.Assertions.*;
import java.util.List;
import java.util.UUID;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Cell;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Point;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Track;
import dev.microvoxel.sim.rockfall.Rockfall;
import dev.microvoxel.sim.rockfall.RockfallSimulation;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class RockfallPayloadTest {
	@BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }
	@Test void realWireRoundtripPreservesSparseTrajectoriesAndCancellation() {
		var cell = new Cell(1, 4, 8); var target = new Cell(3, 1, 9);
		var track = new Track(cell, target, List.of(cell.center(0), cell.center(.35f), target.center(2)));
		var packet = new RockfallPayload(UUID.randomUUID(), ResourceLocation.parse("minecraft:overworld"), new BlockPos(-17, -30, 31), 99999999999L, Blocks.STONE, List.of(track));
		var buf = new FriendlyByteBuf(Unpooled.buffer());
		try {
			RockfallPayload.CODEC.encode(buf, packet); assertEquals(packet, RockfallPayload.CODEC.decode(buf)); assertEquals(0, buf.readableBytes());
			var cancel = new RockfallPayload(packet.id(), packet.dimension(), packet.origin(), 0, packet.material(), List.of());
			buf.clear(); RockfallPayload.CODEC.encode(buf, cancel); assertEquals(cancel, RockfallPayload.CODEC.decode(buf));
		} finally { buf.release(); }
	}
	@Test void maximumPacketStaysBelowClientboundLimitAndInvalidFloatsAndLengthsFail() {
		var cell = new Cell(4, 5, 6); var points = new java.util.ArrayList<Point>();
		for (int i = 0; i < RockfallSimulation.MAX_POINTS; i++) points.add(cell.center(i / 20f));
		var track = new Track(cell, cell, points);
		var packet = new RockfallPayload(UUID.randomUUID(), ResourceLocation.parse("minecraft:overworld"), BlockPos.ZERO, 50, Blocks.STONE, java.util.Collections.nCopies(RockfallPayload.STONES_PER_PART, track));
		var buf = new FriendlyByteBuf(Unpooled.buffer());
		try {
			RockfallPayload.CODEC.encode(buf, packet); assertTrue(buf.readableBytes() < 1024 * 1024); assertEquals(packet, RockfallPayload.CODEC.decode(buf));
			buf.clear(); buf.writeUUID(packet.id()).writeResourceLocation(packet.dimension()).writeBlockPos(packet.origin()).writeLong(0).writeResourceLocation(ResourceLocation.parse("minecraft:stone")).writeVarInt(0).writeVarInt(1).writeVarInt(RockfallPayload.STONES_PER_PART + 1);
			assertThrows(DecoderException.class, () -> RockfallPayload.CODEC.decode(buf));
		} finally { buf.release(); }
		assertThrows(IllegalArgumentException.class, () -> new Point(Float.NaN, 0, 0, 0));
		assertThrows(IllegalArgumentException.class, () -> new Track(cell, cell, List.of(cell.center(1), cell.center(1))));
	}
	@Test void aMaximumEventAndPartialFinalPartRoundtripWithoutOversizedPackets() {
		var cell = new Cell(4, 5, 6); var points = new java.util.ArrayList<Point>();
		for (int i = 0; i < RockfallSimulation.MAX_POINTS; i++) points.add(cell.center(i / 20f));
		var track = new Track(cell, cell, points);
		for (int count : new int[]{129, 513, RockfallSimulation.MAX_STONES}) {
			var tracks = java.util.Collections.nCopies(count, track);
			var packets = RockfallPayload.split(UUID.randomUUID(), ResourceLocation.parse("minecraft:overworld"), BlockPos.ZERO, 50, Blocks.STONE, tracks);
			var decoded = new java.util.ArrayList<Track>();
			for (int i = 0; i < packets.size(); i++) {
				var packet = packets.get(i); var buf = new FriendlyByteBuf(Unpooled.buffer());
				try {
					RockfallPayload.CODEC.encode(buf, packet);
					assertTrue(buf.readableBytes() < 1024 * 1024);
					assertEquals(i, packet.partIndex()); assertEquals(packets.size(), packet.partCount());
					var received = RockfallPayload.CODEC.decode(buf); assertEquals(packet, received); assertEquals(0, buf.readableBytes());
					decoded.addAll(received.tracks());
				} finally { buf.release(); }
			}
			assertEquals(tracks, decoded);
		}
		assertThrows(IllegalArgumentException.class, () -> RockfallPayload.split(UUID.randomUUID(), ResourceLocation.parse("minecraft:overworld"), BlockPos.ZERO, 0, Blocks.STONE, java.util.Collections.nCopies(RockfallSimulation.MAX_STONES + 1, track)));
		assertThrows(IllegalArgumentException.class, () -> new RockfallPayload(UUID.randomUUID(), ResourceLocation.parse("minecraft:overworld"), BlockPos.ZERO, 0, Blocks.STONE, 0, RockfallPayload.MAX_PARTS + 1, List.of(track)));
		assertThrows(IllegalArgumentException.class, () -> new RockfallPayload(UUID.randomUUID(), ResourceLocation.parse("minecraft:overworld"), BlockPos.ZERO, 0, Blocks.STONE, 0, 2, List.of(track)));
	}
	@Test void aFallIsSentInItsPartsAndCancelledByItsId() {
		var cell = new Cell(4, 5, 6); var track = new Track(cell, cell, List.of(cell.center(0), cell.center(1)));
		var overworld = ResourceLocation.parse("minecraft:overworld");
		var fall = new Rockfall(UUID.randomUUID(), overworld, new BlockPos(1, 2, 3), 50, Blocks.STONE, java.util.Collections.nCopies(RockfallPayload.STONES_PER_PART + 1, track));
		var packets = RockfallPayload.of(fall);
		assertEquals(RockfallPayload.split(fall.id(), overworld, fall.origin(), 50, Blocks.STONE, fall.tracks()), packets);
		assertEquals(2, packets.size());
		var cancel = RockfallPayload.cancel(fall);
		assertEquals(fall.id(), cancel.id()); assertTrue(cancel.tracks().isEmpty());
		// What could not be sent is no fall.
		assertThrows(IllegalArgumentException.class, () -> new Rockfall(UUID.randomUUID(), overworld, BlockPos.ZERO, 0, Blocks.STONE, List.of()));
		assertThrows(IllegalArgumentException.class, () -> new Rockfall(UUID.randomUUID(), overworld, BlockPos.ZERO, 0, Blocks.STONE, java.util.Collections.nCopies(RockfallSimulation.MAX_STONES + 1, track)));
		assertThrows(IllegalArgumentException.class, () -> new Rockfall(UUID.randomUUID(), overworld, BlockPos.ZERO, 0, Blocks.AIR, List.of(track)));
	}
}
