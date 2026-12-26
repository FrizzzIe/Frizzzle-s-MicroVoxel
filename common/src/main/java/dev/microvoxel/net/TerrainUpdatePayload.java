package dev.microvoxel.net;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/** One authoritative section update: palette values and position-owned 1/4 or 1/8 geometry travel together. */
public record TerrainUpdatePayload(ResourceLocation dimension, SectionPos section, List<Change> changes) implements CustomPacketPayload {
	public static final Type<TerrainUpdatePayload> TYPE = new Type<>(Microvoxel.id("terrain_update_v2"));
	public static final StreamCodec<FriendlyByteBuf, TerrainUpdatePayload> CODEC = StreamCodec.of(TerrainUpdatePayload::write, TerrainUpdatePayload::read);

	public record Change(int index, BlockState state, long mask, @Nullable TerrainFine fine, @Nullable TerrainHybrid hybrid) {
		public Change(int index, BlockState state, long mask) {
			this(index, state, mask, null, null);
		}

		public Change(int index, BlockState state, long mask, @Nullable TerrainFine fine) {
			this(index, state, mask, fine, null);
		}

		public Change {
			if (index < 0 || index >= 4096 || state == null) {
				throw new IllegalArgumentException("Invalid terrain update cell");
			}
			boolean isCarrier = state.getBlock() instanceof TerrainCarrierBlock;
			if (isCarrier) {
				// Default whole-block TerrainCarrierBlock without a sidecar record normalizes to full occupancy.
				if (mask == 0L) {
					mask = QuarterMask.FULL;
				}
			} else if (mask != 0L || fine != null || hybrid != null) {
				throw new IllegalArgumentException("Invalid terrain update cell");
			}
			if (fine != null && !fine.fits(mask)) {
				throw new IllegalArgumentException("Fine geometry does not fit terrain update mask");
			}
			if (hybrid != null && !TerrainHybrid.fits(mask, hybrid.cells())) {
				throw new IllegalArgumentException("Hybrid geometry does not fit terrain update mask");
			}
		}
	}

	public TerrainUpdatePayload {
		Objects.requireNonNull(dimension, "dimension");
		section = SectionPos.of(section.asLong());
		changes = List.copyOf(changes);
		if (changes.isEmpty() || changes.size() > 4096) throw new IllegalArgumentException("Invalid terrain update count");
		if (changes.size() > 1) {
			BitSet seen = new BitSet(4096);
			for (Change change : changes) {
				if (seen.get(change.index)) throw new IllegalArgumentException("Duplicate terrain update position");
				seen.set(change.index);
			}
		}
	}

	public BlockPos pos(Change change) {
		return new BlockPos(section.minBlockX() + (change.index & 15), section.minBlockY() + (change.index >> 8), section.minBlockZ() + ((change.index >> 4) & 15));
	}

	private static void write(FriendlyByteBuf buffer, TerrainUpdatePayload payload) {
		buffer.writeResourceLocation(payload.dimension);
		buffer.writeLong(payload.section.asLong());
		buffer.writeVarInt(payload.changes.size());
		for (Change change : payload.changes) {
			buffer.writeShort(change.index);
			buffer.writeVarInt(Block.getId(change.state));
			if (change.state.getBlock() instanceof TerrainCarrierBlock) {
				buffer.writeLong(change.mask);
				TerrainFine fine = change.fine;
				if (fine == null) {
					buffer.writeByte(0);
				} else {
					int diffBits = 0;
					long prev = 0L;
					for (int y = 0; y < TerrainFine.SIZE; y++) {
						long layer = fine.layer(y);
						if ((layer ^ prev) != 0L) diffBits |= 1 << y;
						prev = layer;
					}
					buffer.writeByte(diffBits);
					prev = 0L;
					for (int y = 0; y < TerrainFine.SIZE; y++) {
						long layer = fine.layer(y);
						long delta = layer ^ prev;
						if (delta != 0L) buffer.writeLong(delta);
						prev = layer;
					}
				}
				TerrainHybrid hybrid = change.hybrid;
				if (hybrid == null) {
					buffer.writeBoolean(false);
				} else {
					buffer.writeBoolean(true);
					buffer.writeLong(hybrid.cells());
					buffer.writeByte(hybrid.material());
				}
			}
		}
	}

	private static TerrainUpdatePayload read(FriendlyByteBuf buffer) {
		ResourceLocation dimension = buffer.readResourceLocation();
		SectionPos section = SectionPos.of(buffer.readLong());
		int count = buffer.readVarInt();
		if (count <= 0 || count > 4096) throw new DecoderException("Invalid terrain update count");
		List<Change> changes = new ArrayList<>(count);
		long[] layers = new long[TerrainFine.SIZE];
		try {
			for (int i = 0; i < count; i++) {
				int index = buffer.readUnsignedShort(), id = buffer.readVarInt();
				BlockState state = Block.BLOCK_STATE_REGISTRY.byId(id);
				if (id < 0 || state == null) throw new IllegalArgumentException("Invalid terrain block state ID");
				if (state.getBlock() instanceof TerrainCarrierBlock) {
					long mask = buffer.readLong();
					int diffBits = buffer.readUnsignedByte();
					TerrainFine fine = null;
					if (diffBits != 0) {
						long acc = 0L;
						for (int y = 0; y < TerrainFine.SIZE; y++) {
							if (((diffBits >>> y) & 1) != 0) acc ^= buffer.readLong();
							layers[y] = acc;
						}
						fine = TerrainFine.of(layers);
					}
					TerrainHybrid hybrid = null;
					if (buffer.readBoolean()) {
						long hybridCells = buffer.readLong();
						int hybridMaterial = buffer.readUnsignedByte();
						hybrid = new TerrainHybrid(hybridCells, hybridMaterial);
					}
					changes.add(new Change(index, state, mask, fine, hybrid));
				} else {
					changes.add(new Change(index, state, 0, null, null));
				}
			}
			return new TerrainUpdatePayload(dimension, section, changes);
		} catch (IllegalArgumentException | IndexOutOfBoundsException invalid) {
			throw new DecoderException("Invalid terrain update", invalid);
		}
	}

	@Override
	public Type<TerrainUpdatePayload> type() {
		return TYPE;
	}
}
