package dev.microvoxel.net;

import static org.junit.jupiter.api.Assertions.*;
import java.util.Collections;
import java.util.List;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import dev.microvoxel.sim.impact.BrokenPieces;
import dev.microvoxel.sim.impact.ImpactHardness;

class ImpactPayloadTest {
	@BeforeAll static void bootstrap() { SharedConstants.tryDetectVersion(); Bootstrap.bootStrap(); }

	@Test void piecesRoundtripOverTheWire() {
		var packet = new ImpactPayload(new BrokenPieces(new Vec3(-12.5, 70.25, 300.75), new Vec3(0.5, -0.25, 0.75), List.of(
				new BrokenPieces.Piece(new BlockPos(-13, 70, 300), Blocks.GRASS_BLOCK.defaultBlockState(), 0x8000_0000_0000_0001L),
				new BrokenPieces.Piece(new BlockPos(-12, 70, 300), Blocks.OAK_WOOD.defaultBlockState(), -1L))));
		var buf = new FriendlyByteBuf(Unpooled.buffer());
		try {
			ImpactPayload.CODEC.encode(buf, packet);
			assertEquals(packet, ImpactPayload.CODEC.decode(buf));
			assertEquals(0, buf.readableBytes());
		} finally { buf.release(); }
	}

	@Test void tooManyOrNoPiecesFail() {
		var piece = new BrokenPieces.Piece(BlockPos.ZERO, Blocks.STONE.defaultBlockState(), 1);
		assertThrows(IllegalArgumentException.class, () -> new BrokenPieces(Vec3.ZERO, new Vec3(1, 0, 0), List.of()));
		assertThrows(IllegalArgumentException.class, () -> new BrokenPieces(Vec3.ZERO, new Vec3(1, 0, 0), Collections.nCopies(BrokenPieces.MAX_PIECES + 1, piece)));
		assertThrows(IllegalArgumentException.class, () -> new BrokenPieces.Piece(BlockPos.ZERO, Blocks.STONE.defaultBlockState(), 0));
		var buf = new FriendlyByteBuf(Unpooled.buffer());
		try {
			buf.writeDouble(0).writeDouble(0).writeDouble(0).writeFloat(1).writeFloat(0).writeFloat(0).writeVarInt(BrokenPieces.MAX_PIECES + 1);
			assertThrows(DecoderException.class, () -> ImpactPayload.CODEC.decode(buf));
		} finally { buf.release(); }
	}

	@Test void shotsOfMaterialsThatAreNotTerrainLeaveThemAsTheyAre() {
		assertEquals(Float.POSITIVE_INFINITY, ImpactHardness.of(Blocks.OAK_PLANKS));
		assertEquals(Float.POSITIVE_INFINITY, ImpactHardness.of(Blocks.BEDROCK));
		assertTrue(ImpactHardness.of(Blocks.SAND) < ImpactHardness.of(Blocks.DIRT));
		assertTrue(ImpactHardness.of(Blocks.OAK_WOOD) < ImpactHardness.of(Blocks.STONE));
		assertTrue(ImpactHardness.of(Blocks.STONE) < ImpactHardness.of(Blocks.DEEPSLATE));
	}
}
