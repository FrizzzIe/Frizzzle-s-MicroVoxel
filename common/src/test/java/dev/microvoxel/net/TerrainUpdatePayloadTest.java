package dev.microvoxel.net;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TerrainUpdatePayloadTest {
	private static final ResourceLocation DIMENSION = ResourceLocation.parse("minecraft:overworld");

	@BeforeAll static void bootstrapStates() {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
	}

	@Test void realWireRoundtripPairsMixedStatesAndNegativePositions() {
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			var changes = new ArrayList<TerrainUpdatePayload.Change>();
			changes.add(new TerrainUpdatePayload.Change(4095, Blocks.GRAVEL.defaultBlockState(), 0));
			changes.add(new TerrainUpdatePayload.Change(0, Blocks.AIR.defaultBlockState(), 0));
			changes.add(new TerrainUpdatePayload.Change(17, Blocks.STONE.defaultBlockState(), 0));
			var source = new TerrainUpdatePayload(DIMENSION, SectionPos.of(-3, -4, 8), changes);
			changes.clear();
			TerrainUpdatePayload.CODEC.encode(buffer, source);
			var decoded = TerrainUpdatePayload.CODEC.decode(buffer);
			assertEquals(source, decoded);
			assertEquals(new BlockPos(-33, -49, 143), decoded.pos(decoded.changes().getFirst()));
			assertEquals(0, buffer.readableBytes());
		} finally { buffer.release(); }
	}

	@Test void fullSectionFitsBoundedMessageAndAllLocalIndicesArePreserved() {
		var changes = new ArrayList<TerrainUpdatePayload.Change>();
		for (int i = 0; i < 4096; i++) changes.add(new TerrainUpdatePayload.Change(i, Blocks.STONE.defaultBlockState(), 0));
		var source = new TerrainUpdatePayload(DIMENSION, SectionPos.of(-20, 1, 32), changes);
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			TerrainUpdatePayload.CODEC.encode(buffer, source);
			assertTrue(buffer.writerIndex() < 60_000);
			assertEquals(source, TerrainUpdatePayload.CODEC.decode(buffer));
		} finally { buffer.release(); }
	}

	@Test void invalidPairingsCountsDuplicateCellsAndRegistryIdsFailBeforeApplication() {
		assertThrows(IllegalArgumentException.class, () -> new TerrainUpdatePayload.Change(4096, Blocks.STONE.defaultBlockState(), 0));
		assertThrows(IllegalArgumentException.class, () -> new TerrainUpdatePayload.Change(1, Blocks.STONE.defaultBlockState(), -1L));
		assertThrows(IllegalArgumentException.class, () -> new TerrainUpdatePayload.Change(1, Blocks.STONE.defaultBlockState(), 1));
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			for (int count : new int[] {0, -1, 4097}) {
				buffer.clear();
				buffer.writeResourceLocation(DIMENSION).writeLong(0).writeVarInt(count);
				assertThrows(DecoderException.class, () -> TerrainUpdatePayload.CODEC.decode(buffer));
			}
			for (int id : new int[] {-1, Integer.MAX_VALUE}) {
				buffer.clear();
				buffer.writeResourceLocation(DIMENSION).writeLong(0).writeVarInt(1).writeShort(0).writeVarInt(id);
				assertThrows(DecoderException.class, () -> TerrainUpdatePayload.CODEC.decode(buffer));
			}
			var change = new TerrainUpdatePayload.Change(1, Blocks.AIR.defaultBlockState(), 0);
			assertThrows(IllegalArgumentException.class, () -> new TerrainUpdatePayload(DIMENSION, SectionPos.of(0, 0, 0), List.of(change, change)));
			buffer.clear();
			buffer.writeResourceLocation(DIMENSION).writeLong(0).writeVarInt(2);
			for (int i = 0; i < 2; i++) buffer.writeShort(0).writeVarInt(Block.getId(Blocks.AIR.defaultBlockState()));
			assertThrows(DecoderException.class, () -> TerrainUpdatePayload.CODEC.decode(buffer));
		} finally { buffer.release(); }
	}
}
