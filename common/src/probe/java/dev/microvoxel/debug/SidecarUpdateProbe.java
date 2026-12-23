package dev.microvoxel.debug;

import java.util.ArrayList;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.net.TerrainPacketGeometry;
import dev.microvoxel.net.TerrainUpdatePayload;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import dev.microvoxel.terrain.storage.TerrainStorage;
import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import it.unimi.dsi.fastutil.shorts.ShortOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** Exercises registered carrier state IDs and packet construction in a real Minecraft lifecycle. */
public final class SidecarUpdateProbe {
	private SidecarUpdateProbe() {
	}

	public static void check(ServerLevel level, BlockPos spawn) {
		BlockPos pos = new BlockPos((spawn.getX() & ~15) + 4, level.getMaxBuildHeight() - 6, (spawn.getZ() & ~15) + 4);
		var chunk = level.getChunkAt(pos);
		var before = level.getBlockState(pos);
		var neighbor = level.getBlockState(pos.east());
		long previous = TerrainStorage.mask(level, pos), previousNeighbor = TerrainStorage.mask(level, pos.east());
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			var carrier = OctantBlocks.carrierOf(Blocks.STONE).state(false);
			require(TerrainEdits.set(level, pos, Blocks.STONE.defaultBlockState(), Long.MIN_VALUE), "Creating signed carrier failed");
			var packet = new ClientboundBlockUpdatePacket(level, pos);
			var section = (TerrainSection) chunk.getSection(chunk.getSectionIndex(pos.getY()));
			long revision = section.microvoxel$snapshot().revision();
			require(!TerrainEdits.set(level, pos, carrier, Long.MIN_VALUE) && section.microvoxel$snapshot().revision() == revision, "No-op edit changed its revision");
			require(TerrainEdits.set(level, pos, carrier, 1L) && level.getBlockState(pos) == carrier, "Same-state edit did not publish geometry");
			var frozen = ((TerrainPacketGeometry) packet).microvoxel$terrainUpdate(level);
			require(frozen.changes().getFirst().mask() == Long.MIN_VALUE, "Block packet geometry changed after construction");
			TerrainUpdatePayload.CODEC.encode(buffer, frozen);
			require(TerrainUpdatePayload.CODEC.decode(buffer).equals(frozen) && buffer.readableBytes() == 0, "Actual registered carrier wire codec changed geometry");

			TerrainEdits.set(level, pos.east(), Blocks.STONE.defaultBlockState(), QuarterMask.FULL);
			var positions = new ShortOpenHashSet();
			positions.add(SectionPos.sectionRelativePos(pos));
			positions.add(SectionPos.sectionRelativePos(pos.east()));
			var batch = new ClientboundSectionBlocksUpdatePacket(SectionPos.of(pos), positions, chunk.getSection(chunk.getSectionIndex(pos.getY())));
			TerrainEdits.set(level, pos, carrier, Long.MIN_VALUE);
			TerrainEdits.set(level, pos.east(), Blocks.STONE.defaultBlockState(), 0);
			var captured = ((TerrainPacketGeometry) batch).microvoxel$terrainUpdate(level);
			int target = TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ());
			require(captured.changes().stream().filter(change -> change.index() == target).findFirst().orElseThrow().mask() == 1L, "Section packet geometry changed after construction");
			require(captured.changes().stream().filter(change -> change.index() != target).findFirst().orElseThrow().state().is(Blocks.STONE), "Mixed packet lost its ordinary state");

			var changes = new ArrayList<TerrainUpdatePayload.Change>();
			for (int index = 0; index < 4096; index++) changes.add(new TerrainUpdatePayload.Change(index, carrier, 1L << (index & 63)));
			var full = new TerrainUpdatePayload(level.dimension().location(), SectionPos.of(-3, -4, 8), changes);
			buffer.clear();
			TerrainUpdatePayload.CODEC.encode(buffer, full);
			int bytes = buffer.writerIndex();
			require(bytes < 60_000 && TerrainUpdatePayload.CODEC.decode(buffer).equals(full), "Full signed-mask section exceeded its budget or changed geometry");
			for (long invalid : new long[] {0, -1L}) {
				buffer.clear();
				buffer.writeResourceLocation(level.dimension().location()).writeLong(0).writeVarInt(1).writeShort(0).writeVarInt(Block.getId(carrier)).writeLong(invalid);
				boolean rejected = false;
				try { TerrainUpdatePayload.CODEC.decode(buffer); } catch (DecoderException expected) { rejected = true; }
				require(rejected, "Malformed carrier geometry was accepted");
			}
			require(TerrainEdits.set(level, pos, carrier, QuarterMask.FULL) && level.getBlockState(pos).is(Blocks.STONE) && TerrainStorage.mask(level, pos) == 0, "Full edit was not normalized");
			TerrainEdits.set(level, pos, OctantBlocks.carrierOf(Blocks.STONE).state(true), 1L);
			require(TerrainEdits.set(level, pos, level.getBlockState(pos), 0) && level.getBlockState(pos).is(Blocks.WATER) && TerrainStorage.mask(level, pos) == 0, "Empty waterlogged edit lost its water");
			require(!TerrainEdits.set(level, pos.above(16), carrier, 1), "Out-of-height edit was accepted");
			Microvoxel.LOGGER.info("[sidecar-update-probe] PASS signedWireCells=4096 encodedBytes={} packetSnapshots=true normalizedEdits=true", bytes);
		} finally {
			buffer.release();
			TerrainStorage.set(chunk, pos.getX() + 1, pos.getY(), pos.getZ(), previousNeighbor);
			level.setBlock(pos.east(), neighbor, Block.UPDATE_ALL);
			TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), previous);
			level.setBlock(pos, before, Block.UPDATE_ALL);
		}
	}

	private static void require(boolean value, String message) {
		if (!value) throw new IllegalStateException(message);
	}
}
