package dev.microvoxel.net;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.core.MappedRegistry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TerrainUpdatePayloadTest {
	private static final ResourceLocation DIMENSION = ResourceLocation.parse("minecraft:overworld");
	private static TerrainCarrierBlock stoneCarrier;

	@BeforeAll static void bootstrapStates() throws Exception {
		SharedConstants.tryDetectVersion();
		Bootstrap.bootStrap();
		Field frozen = MappedRegistry.class.getDeclaredField("frozen");
		frozen.setAccessible(true);
		Field intrusive = MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");
		intrusive.setAccessible(true);
		boolean wasFrozen = frozen.getBoolean(BuiltInRegistries.BLOCK);
		Object previous = intrusive.get(BuiltInRegistries.BLOCK);
		frozen.setBoolean(BuiltInRegistries.BLOCK, false);
		intrusive.set(BuiltInRegistries.BLOCK, new IdentityHashMap<>());
		try {
			stoneCarrier = new TerrainCarrierBlock(Blocks.STONE);
		} finally {
			intrusive.set(BuiltInRegistries.BLOCK, previous);
			frozen.setBoolean(BuiltInRegistries.BLOCK, wasFrozen);
		}
		Block.BLOCK_STATE_REGISTRY.add(stoneCarrier.defaultBlockState());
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

	@Test void protocolTypeAndVersionAreBumpedToV2() {
		assertEquals(Microvoxel.id("terrain_update_v2"), TerrainUpdatePayload.TYPE.id());
		assertEquals("2", TerrainNetworking.PROTOCOL_VERSION);
	}

	@Test void legacyV1CarrierFramesWithoutHybridFlagFailDecodeCleanly() {
		var carrierState = stoneCarrier.defaultBlockState();
		int carrierId = Block.getId(carrierState);
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			// Single-change legacy v1 payload: ends right after fine diffBits=0, missing the v2 hybrid boolean.
			buffer.writeResourceLocation(DIMENSION)
					.writeLong(SectionPos.of(0, 0, 0).asLong())
					.writeVarInt(1)
					.writeShort(5)
					.writeVarInt(carrierId)
					.writeLong(0x0000_0000_0000_000FL)
					.writeByte(0);
			assertThrows(DecoderException.class, () -> TerrainUpdatePayload.CODEC.decode(buffer));

			// Multi-change legacy v1 payload: missing hybrid boolean must fail rather than misaligning the second change.
			buffer.clear();
			buffer.writeResourceLocation(DIMENSION)
					.writeLong(SectionPos.of(0, 0, 0).asLong())
					.writeVarInt(2)
					.writeShort(5)
					.writeVarInt(carrierId)
					.writeLong(0x0000_0000_0000_000FL)
					.writeByte(0)
					.writeShort(6)
					.writeVarInt(Block.getId(Blocks.AIR.defaultBlockState()));
			assertThrows(DecoderException.class, () -> TerrainUpdatePayload.CODEC.decode(buffer));
		} finally {
			buffer.release();
		}
	}

	@Test void fullCarrierNormalizesZeroMaskAndPreservesFineAndHybridAcrossMixedV2Roundtrip() {
		var carrierState = stoneCarrier.defaultBlockState();

		// Default whole-block carrier with mask == 0 normalizes to QuarterMask.FULL instead of throwing.
		var wholeFromZero = new TerrainUpdatePayload.Change(5, carrierState, 0L);
		assertEquals(QuarterMask.FULL, wholeFromZero.mask());
		assertNull(wholeFromZero.fine());
		assertNull(wholeFromZero.hybrid());

		// Dual-material carrier preserves fine and hybrid across mixed carrier/non-carrier v2 encode/decode.
		long mask = 0x0000_0000_FFFF_FFFFL;
		var hybrid = new TerrainHybrid(0x0000_0000_0000_FFFFL, 7);
		var dual = new TerrainUpdatePayload.Change(12, carrierState, mask, null, hybrid);
		var fullDual = new TerrainUpdatePayload.Change(13, carrierState, QuarterMask.FULL, null, hybrid);

		long[] fineLayers = new long[TerrainFine.SIZE];
		fineLayers[0] = 1L | (0x3L << 2); // coarse mask = 0b11L
		TerrainFine fine = TerrainFine.of(fineLayers);
		assertNotNull(fine);
		var fineHybrid = new TerrainHybrid(0b01L, 3);
		var fineOnly = new TerrainUpdatePayload.Change(14, carrierState, 0b11L, fine, null);
		var fineAndHybrid = new TerrainUpdatePayload.Change(15, carrierState, 0b11L, fine, fineHybrid);
		var ordinary = new TerrainUpdatePayload.Change(16, Blocks.AIR.defaultBlockState(), 0L);

		// Invalid hybrid (exceeds mask or attached to non-carrier) must still be rejected.
		assertThrows(IllegalArgumentException.class, () -> new TerrainUpdatePayload.Change(1, Blocks.STONE.defaultBlockState(), 0L, null, hybrid));
		assertThrows(IllegalArgumentException.class, () -> new TerrainUpdatePayload.Change(1, carrierState, 0xFL, null, hybrid));

		var source = new TerrainUpdatePayload(DIMENSION, SectionPos.of(2, 3, -1),
				List.of(wholeFromZero, ordinary, dual, fullDual, fineOnly, fineAndHybrid));
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			TerrainUpdatePayload.CODEC.encode(buffer, source);
			var decoded = TerrainUpdatePayload.CODEC.decode(buffer);
			assertEquals(source, decoded);
			assertEquals(QuarterMask.FULL, decoded.changes().get(0).mask());
			assertEquals(Blocks.AIR.defaultBlockState(), decoded.changes().get(1).state());
			assertEquals(hybrid, decoded.changes().get(2).hybrid());
			assertEquals(hybrid, decoded.changes().get(3).hybrid());
			assertEquals(fine, decoded.changes().get(4).fine());
			assertNull(decoded.changes().get(4).hybrid());
			assertEquals(fine, decoded.changes().get(5).fine());
			assertEquals(fineHybrid, decoded.changes().get(5).hybrid());
			assertEquals(0, buffer.readableBytes());
		} finally { buffer.release(); }
	}
}
