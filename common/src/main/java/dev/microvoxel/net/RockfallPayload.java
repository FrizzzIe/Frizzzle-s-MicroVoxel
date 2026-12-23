package dev.microvoxel.net;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.sim.rockfall.Rockfall;
import dev.microvoxel.sim.rockfall.RockfallSimulation;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Cell;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Point;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Track;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** A bounded part of a trajectory upload. An empty track list cancels the entire event. */
public record RockfallPayload(UUID id, ResourceLocation dimension, BlockPos origin, long startTick, Block material,
		int partIndex, int partCount, List<Track> tracks) implements CustomPacketPayload {
	public static final int STONES_PER_PART = 128;
	public static final int MAX_PARTS = (RockfallSimulation.MAX_STONES + STONES_PER_PART - 1) / STONES_PER_PART;
	public static final Type<RockfallPayload> TYPE = new Type<>(Microvoxel.id("rockfall_v2"));
	public static final StreamCodec<FriendlyByteBuf, RockfallPayload> CODEC = StreamCodec.of(RockfallPayload::write, RockfallPayload::read);
	public RockfallPayload(UUID id, ResourceLocation dimension, BlockPos origin, long startTick, Block material, List<Track> tracks) {
		this(id, dimension, origin, startTick, material, 0, 1, tracks);
	}
	public RockfallPayload {
		if (id == null || dimension == null || origin == null || material == null || material == Blocks.AIR) throw new IllegalArgumentException("Invalid rockfall header");
		origin = origin.immutable(); tracks = List.copyOf(tracks);
		if (partCount < 1 || partCount > MAX_PARTS || partIndex < 0 || partIndex >= partCount) throw new IllegalArgumentException("Invalid rockfall part");
		if (tracks.size() > STONES_PER_PART || tracks.isEmpty() && (partIndex != 0 || partCount != 1)
				|| partIndex < partCount - 1 && tracks.size() != STONES_PER_PART) throw new IllegalArgumentException("Invalid rockfall part size");
		for (Track track : tracks) { Rockfall.checked(track.source()); Rockfall.checked(track.target()); }
	}
	/** The parts a fall is sent in. */
	public static List<RockfallPayload> of(Rockfall fall) {
		return split(fall.id(), fall.dimension(), fall.origin(), fall.startTick(), fall.material(), fall.tracks());
	}
	/** Has a fall that was sent be seen no more. */
	public static RockfallPayload cancel(Rockfall fall) {
		return new RockfallPayload(fall.id(), fall.dimension(), fall.origin(), 0, fall.material(), List.of());
	}
	public static List<RockfallPayload> split(UUID id, ResourceLocation dimension, BlockPos origin, long startTick, Block material, List<Track> tracks) {
		if (tracks.isEmpty() || tracks.size() > RockfallSimulation.MAX_STONES) throw new IllegalArgumentException("Invalid rockfall batch size");
		int count = (tracks.size() + STONES_PER_PART - 1) / STONES_PER_PART;
		List<RockfallPayload> packets = new ArrayList<>(count);
		for (int part = 0; part < count; part++) {
			int from = part * STONES_PER_PART;
			packets.add(new RockfallPayload(id, dimension, origin, startTick, material, part, count, tracks.subList(from, Math.min(from + STONES_PER_PART, tracks.size()))));
		}
		return List.copyOf(packets);
	}
	private static void write(FriendlyByteBuf buf, RockfallPayload payload) {
		buf.writeUUID(payload.id); buf.writeResourceLocation(payload.dimension); buf.writeBlockPos(payload.origin);
		buf.writeLong(payload.startTick); buf.writeResourceLocation(BuiltInRegistries.BLOCK.getKey(payload.material));
		buf.writeVarInt(payload.partIndex); buf.writeVarInt(payload.partCount); buf.writeVarInt(payload.tracks.size());
		for (Track track : payload.tracks) {
			writeCell(buf, track.source()); writeCell(buf, track.target()); buf.writeVarInt(track.points().size());
			for (Point point : track.points()) buf.writeFloat(point.x()).writeFloat(point.y()).writeFloat(point.z()).writeFloat(point.time());
		}
	}
	private static void writeCell(FriendlyByteBuf buf, Cell cell) { buf.writeByte(cell.x()).writeByte(cell.y()).writeByte(cell.z()); }
	private static Cell readCell(FriendlyByteBuf buf) { return new Cell(buf.readUnsignedByte(), buf.readUnsignedByte(), buf.readUnsignedByte()); }
	private static RockfallPayload read(FriendlyByteBuf buf) {
		try {
			UUID id = buf.readUUID(); ResourceLocation dimension = buf.readResourceLocation(); BlockPos origin = buf.readBlockPos();
			long tick = buf.readLong(); ResourceLocation materialId = buf.readResourceLocation();
			if (!BuiltInRegistries.BLOCK.containsKey(materialId)) throw new IllegalArgumentException("Unknown rock material");
			//? if >=1.21.2 {
			/*			Block material = BuiltInRegistries.BLOCK.getValue(materialId);
			*///?} else {
			Block material = BuiltInRegistries.BLOCK.get(materialId);
			//?}
			int part = buf.readVarInt(), parts = buf.readVarInt(), count = buf.readVarInt();
			if (part < 0 || parts < 1 || parts > MAX_PARTS || part >= parts || count < 0 || count > STONES_PER_PART) throw new IllegalArgumentException("Invalid rockfall part header");
			List<Track> tracks = new ArrayList<>(count);
			for (int i = 0; i < count; i++) {
				Cell source = readCell(buf), target = readCell(buf); int size = buf.readVarInt();
				if (size < 2 || size > RockfallSimulation.MAX_POINTS) throw new IllegalArgumentException("Invalid trajectory length");
				List<Point> points = new ArrayList<>(size);
				for (int j = 0; j < size; j++) points.add(new Point(buf.readFloat(), buf.readFloat(), buf.readFloat(), buf.readFloat()));
				tracks.add(new Track(source, target, points));
			}
			return new RockfallPayload(id, dimension, origin, tick, material, part, parts, tracks);
		} catch (IllegalArgumentException invalid) { throw new DecoderException("Invalid Microvoxel rockfall", invalid); }
	}
	@Override public Type<RockfallPayload> type() { return TYPE; }
}
