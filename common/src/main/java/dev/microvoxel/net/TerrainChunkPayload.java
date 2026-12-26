package dev.microvoxel.net;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionCodec;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import io.netty.handler.codec.DecoderException;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.jetbrains.annotations.Nullable;

/**
 * An immutable precursor to the immediately following vanilla full-chunk packet.
 * Supports automatic multi-part splitting ({@code partIndex / partCount}) so even dense tall-world or 1/8 chunks
 * never exceed the protocol frame budget.
 */
public record TerrainChunkPayload(ResourceLocation dimension, ChunkPos pos, int partIndex, int partCount, List<Section> sections)
		implements CustomPacketPayload {
	public static final Type<TerrainChunkPayload> TYPE = new Type<>(Microvoxel.id("terrain_chunk_v1"));
	public static final StreamCodec<FriendlyByteBuf, TerrainChunkPayload> CODEC = StreamCodec.of(TerrainChunkPayload::write, TerrainChunkPayload::read);
	private static final int MAX_SECTIONS = 256;
	private static final int MAX_PARTS = 16;
	private static final int MAX_GEOMETRY_BYTES = 900_000;

	/**
	 * A section entry inside a {@link TerrainChunkPayload}. Caches its pre-encoded wire bytes when produced by
	 * {@link #captureParts(LevelChunk)} so {@link #write} never encodes the same section twice.
	 */
	public static final class Section {
		private final int y;
		private final TerrainSectionSnapshot geometry;
		private final byte @Nullable [] encoded;

		public Section(int y, TerrainSectionSnapshot geometry) {
			this(y, geometry, null);
		}

		Section(int y, TerrainSectionSnapshot geometry, byte @Nullable [] encoded) {
			this.y = y;
			this.geometry = Objects.requireNonNull(geometry, "geometry");
			this.encoded = encoded;
		}

		public int y() {
			return y;
		}

		public TerrainSectionSnapshot geometry() {
			return geometry;
		}

		byte[] encoded() {
			return encoded != null ? encoded : TerrainSectionCodec.encode(geometry);
		}

		@Override
		public boolean equals(Object o) {
			return this == o || (o instanceof Section other && y == other.y && geometry.equals(other.geometry));
		}

		@Override
		public int hashCode() {
			return 31 * Integer.hashCode(y) + geometry.hashCode();
		}

		@Override
		public String toString() {
			return "Section[y=" + y + ", geometry=" + geometry + "]";
		}
	}

	public TerrainChunkPayload(ResourceLocation dimension, ChunkPos pos, List<Section> sections) {
		this(dimension, pos, 0, 1, sections);
	}

	public TerrainChunkPayload {
		if (partCount < 1 || partCount > MAX_PARTS || partIndex < 0 || partIndex >= partCount) {
			throw new IllegalArgumentException("Invalid Microvoxel chunk payload part: " + partIndex + "/" + partCount);
		}
		sections = List.copyOf(sections);
	}

	public static TerrainChunkPayload capture(LevelChunk chunk) {
		List<Section> sections = new ArrayList<>();
		for (int i = 0; i < chunk.getSectionsCount(); i++) {
			TerrainSectionSnapshot geometry = ((TerrainSection) chunk.getSection(i)).microvoxel$snapshot();
			if (geometry.size() > 0) {
				sections.add(new Section(chunk.getSectionYFromSectionIndex(i), geometry));
			}
		}
		return new TerrainChunkPayload(chunk.getLevel().dimension().location(), chunk.getPos(), 0, 1, sections);
	}

	/** Captures a chunk's non-empty sections into one or more protocol-bounded parts (usually 1 after Codec v5 LZ4). */
	public static List<TerrainChunkPayload> captureParts(LevelChunk chunk) {
		ResourceLocation dim = chunk.getLevel().dimension().location();
		ChunkPos pos = chunk.getPos();
		List<List<Section>> buckets = new ArrayList<>();
		List<Section> current = new ArrayList<>();
		int currentBytes = 0;
		for (int i = 0; i < chunk.getSectionsCount(); i++) {
			TerrainSectionSnapshot geometry = ((TerrainSection) chunk.getSection(i)).microvoxel$snapshot();
			if (geometry.size() == 0) continue;
			byte[] encoded = TerrainSectionCodec.encode(geometry);
			int estBytes = encoded.length;
			if (estBytes > MAX_GEOMETRY_BYTES) {
				throw new IllegalArgumentException("Single Microvoxel section exceeds protocol budget: " + estBytes);
			}
			if (!current.isEmpty() && (currentBytes + estBytes > MAX_GEOMETRY_BYTES || current.size() >= MAX_SECTIONS)) {
				buckets.add(current);
				current = new ArrayList<>();
				currentBytes = 0;
			}
			current.add(new Section(chunk.getSectionYFromSectionIndex(i), geometry, encoded));
			currentBytes += estBytes;
		}
		if (!current.isEmpty()) {
			buckets.add(current);
		}
		if (buckets.isEmpty()) {
			return List.of();
		}
		int totalParts = buckets.size();
		if (totalParts > MAX_PARTS) {
			throw new IllegalArgumentException("Microvoxel chunk requires too many protocol parts: " + totalParts);
		}
		List<TerrainChunkPayload> parts = new ArrayList<>(totalParts);
		for (int p = 0; p < totalParts; p++) {
			parts.add(new TerrainChunkPayload(dim, pos, p, totalParts, buckets.get(p)));
		}
		return parts;
	}

	private static void write(FriendlyByteBuf buffer, TerrainChunkPayload payload) {
		buffer.writeResourceLocation(payload.dimension);
		buffer.writeChunkPos(payload.pos);
		buffer.writeByte(payload.partIndex);
		buffer.writeByte(payload.partCount);
		buffer.writeVarInt(payload.sections.size());
		int bytes = 0;
		for (Section section : payload.sections) {
			byte[] data = section.encoded();
			bytes += data.length;
			if (bytes > MAX_GEOMETRY_BYTES || payload.sections.size() > MAX_SECTIONS) {
				throw new IllegalArgumentException("Microvoxel chunk geometry exceeds the protocol budget");
			}
			buffer.writeInt(section.y);
			buffer.writeByteArray(data);
		}
	}

	private static TerrainChunkPayload read(FriendlyByteBuf buffer) {
		ResourceLocation dimension = buffer.readResourceLocation();
		ChunkPos pos = buffer.readChunkPos();
		int partIndex = buffer.readUnsignedByte();
		int partCount = buffer.readUnsignedByte();
		if (partCount < 1 || partCount > MAX_PARTS || partIndex >= partCount) {
			throw new DecoderException("Invalid Microvoxel chunk part header");
		}
		int count = buffer.readVarInt();
		if (count < 0 || count > MAX_SECTIONS) {
			throw new DecoderException("Invalid Microvoxel section count");
		}
		List<Section> sections = new ArrayList<>(count);
		HashSet<Integer> seen = new HashSet<>();
		int bytes = 0;
		for (int i = 0; i < count; i++) {
			int y = buffer.readInt();
			byte[] data = buffer.readByteArray(Math.min(TerrainSectionCodec.MAX_BYTES, MAX_GEOMETRY_BYTES - bytes));
			bytes += data.length;
			if (!seen.add(y)) {
				throw new DecoderException("Duplicate Microvoxel geometry section");
			}
			try {
				sections.add(new Section(y, TerrainSectionCodec.decode(data)));
			} catch (IOException invalid) {
				throw new DecoderException("Invalid Microvoxel geometry payload", invalid);
			}
		}
		return new TerrainChunkPayload(dimension, pos, partIndex, partCount, sections);
	}

	@Override
	public Type<TerrainChunkPayload> type() {
		return TYPE;
	}
}
