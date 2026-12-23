package dev.microvoxel.terrain.storage;

import dev.microvoxel.NbtAccess;
import dev.microvoxel.MinecraftAccess;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import dev.microvoxel.terrain.rock.RockBody;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Chunk-owned geometry access and an independently versioned NBT extension. */
public final class TerrainStorage {
	private static final String TAG = "microvoxel:terrain";
	private static final String VERIFIED_TAG = "microvoxel:verified";
	/** Tracks the chunk currently inside a single-thread exclusive batch on this thread to coalesce markUnsaved. */
	private static final ThreadLocal<ChunkAccess> EXCLUSIVE_CHUNK = new ThreadLocal<>();

	private TerrainStorage() {
	}

	public static long mask(BlockGetter view, BlockPos pos) {
		if (view instanceof TerrainView terrain) {
			return terrain.microvoxel$mask(pos);
		}
		ChunkAccess chunk = TerrainReads.chunk(view, pos);
		return chunk == null ? 0 : mask(chunk, pos.getX(), pos.getY(), pos.getZ());
	}

	public static long mask(ChunkAccess chunk, int x, int y, int z) {
		int section = chunk.getSectionIndex(y);
		return section < 0 || section >= chunk.getSectionsCount() ? 0
				: ((TerrainSection) chunk.getSection(section)).microvoxel$mask(TerrainSectionSnapshot.index(x, y, z));
	}

	public static void set(ChunkAccess chunk, int x, int y, int z, long mask) {
		((TerrainSection) chunk.getSection(chunk.getSectionIndex(y))).microvoxel$setMask(TerrainSectionSnapshot.index(x, y, z), mask);
		if (EXCLUSIVE_CHUNK.get() != chunk) {
			MinecraftAccess.markUnsaved(chunk);
		}
	}

	/** The second material of a block, or null if it has none. */
	public static TerrainHybrid hybrid(BlockGetter view, BlockPos pos) {
		if (view instanceof TerrainView terrain) {
			return terrain.microvoxel$hybrid(pos);
		}
		ChunkAccess chunk = TerrainReads.chunk(view, pos);
		return chunk == null ? null : hybrid(chunk, pos.getX(), pos.getY(), pos.getZ());
	}

	public static TerrainHybrid hybrid(ChunkAccess chunk, int x, int y, int z) {
		int section = chunk.getSectionIndex(y);
		return section < 0 || section >= chunk.getSectionsCount() ? null
				: ((TerrainSection) chunk.getSection(section)).microvoxel$hybrid(TerrainSectionSnapshot.index(x, y, z));
	}

	/** Gives a block a second material, which its mask must have room for, or takes it away with null. */
	public static void setHybrid(ChunkAccess chunk, int x, int y, int z, TerrainHybrid hybrid) {
		((TerrainSection) chunk.getSection(chunk.getSectionIndex(y))).microvoxel$setHybrid(TerrainSectionSnapshot.index(x, y, z), hybrid);
		if (EXCLUSIVE_CHUNK.get() != chunk) {
			MinecraftAccess.markUnsaved(chunk);
		}
	}

	/** How a block looks finer than its cells, or null if it does not. */
	public static TerrainFine fine(BlockGetter view, BlockPos pos) {
		if (view instanceof TerrainView terrain) {
			return terrain.microvoxel$fine(pos);
		}
		ChunkAccess chunk = TerrainReads.chunk(view, pos);
		return chunk == null ? null : fine(chunk, pos.getX(), pos.getY(), pos.getZ());
	}

	public static TerrainFine fine(ChunkAccess chunk, int x, int y, int z) {
		int section = chunk.getSectionIndex(y);
		return section < 0 || section >= chunk.getSectionsCount() ? null
				: ((TerrainSection) chunk.getSection(section)).microvoxel$fine(TerrainSectionSnapshot.index(x, y, z));
	}

	/** Has a block look finer than its cells, which its mask must be those of, or as they are with null. */
	public static void setFine(ChunkAccess chunk, int x, int y, int z, TerrainFine fine) {
		((TerrainSection) chunk.getSection(chunk.getSectionIndex(y))).microvoxel$setFine(TerrainSectionSnapshot.index(x, y, z), fine);
		if (EXCLUSIVE_CHUNK.get() != chunk) {
			MinecraftAccess.markUnsaved(chunk);
		}
	}

	/** The tilted stones of the section a block is in, some of which may have cells in it. Not to be changed. */
	public static RockBody[] bodies(BlockGetter view, BlockPos pos) {
		if (view instanceof TerrainView terrain) {
			return terrain.microvoxel$bodies(pos);
		}
		ChunkAccess chunk = TerrainReads.chunk(view, pos);
		return chunk == null ? RockBody.NONE : bodies(chunk, pos.getY());
	}

	public static RockBody[] bodies(ChunkAccess chunk, int y) {
		int section = chunk.getSectionIndex(y);
		return section < 0 || section >= chunk.getSectionsCount() ? RockBody.NONE : ((TerrainSection) chunk.getSection(section)).microvoxel$bodies();
	}

	/** The cells of a block that are the solid of tilted stones, and are drawn as those and not as themselves. */
	public static long bodyCells(BlockGetter view, BlockPos pos) {
		long cells = 0;
		for (RockBody body : bodies(view, pos)) {
			cells |= body.cells(pos.getX(), pos.getY(), pos.getZ());
		}
		return cells;
	}

	public static long bodyCells(ChunkAccess chunk, int x, int y, int z) {
		long cells = 0;
		for (RockBody body : bodies(chunk, y)) {
			cells |= body.cells(x, y, z);
		}
		return cells;
	}

	/** Has a section of a chunk keep a stone, if it does not yet. False if it has as many as it can keep. */
	public static boolean addBody(ChunkAccess chunk, int section, RockBody body) {
		TerrainSection terrain = (TerrainSection) chunk.getSection(section);
		RockBody[] bodies = terrain.microvoxel$bodies();
		for (RockBody known : bodies) {
			if (known.equals(body)) {
				return true;
			}
		}
		if (bodies.length >= RockBody.MAX_PER_SECTION) {
			return false;
		}
		RockBody[] more = Arrays.copyOf(bodies, bodies.length + 1);
		more[bodies.length] = body;
		terrain.microvoxel$setBodies(more);
		MinecraftAccess.markUnsaved(chunk);
		return true;
	}

	/** Has a section of a chunk forget a stone. False if it did not know it. */
	public static boolean removeBody(ChunkAccess chunk, int section, RockBody body) {
		TerrainSection terrain = (TerrainSection) chunk.getSection(section);
		RockBody[] bodies = terrain.microvoxel$bodies();
		for (int i = 0; i < bodies.length; i++) {
			if (bodies[i].equals(body)) {
				RockBody[] fewer = new RockBody[bodies.length - 1];
				System.arraycopy(bodies, 0, fewer, 0, i);
				System.arraycopy(bodies, i + 1, fewer, i, fewer.length - i);
				terrain.microvoxel$setBodies(fewer);
				MinecraftAccess.markUnsaved(chunk);
				return true;
			}
		}
		return false;
	}

	public static void beginBatch(ChunkAccess chunk) {
		if (chunk instanceof net.minecraft.world.level.chunk.ProtoChunk) {
			beginExclusiveBatch(chunk);
			return;
		}
		for (LevelChunkSection section : chunk.getSections()) {
			((TerrainSection) section).microvoxel$beginBatch();
		}
	}

	public static void endBatch(ChunkAccess chunk) {
		if (chunk instanceof net.minecraft.world.level.chunk.ProtoChunk) {
			endExclusiveBatch(chunk);
			return;
		}
		for (LevelChunkSection section : chunk.getSections()) {
			((TerrainSection) section).microvoxel$endBatch();
		}
	}

	/** Single-thread-owned batch for worldgen ProtoChunks: lock-free section writes and coalesced markUnsaved. */
	public static void beginExclusiveBatch(ChunkAccess chunk) {
		if (EXCLUSIVE_CHUNK.get() == null) {
			EXCLUSIVE_CHUNK.set(chunk);
		}
		for (LevelChunkSection section : chunk.getSections()) {
			((TerrainSection) section).microvoxel$beginExclusiveBatch();
		}
	}

	public static void endExclusiveBatch(ChunkAccess chunk) {
		try {
			for (LevelChunkSection section : chunk.getSections()) {
				((TerrainSection) section).microvoxel$endExclusiveBatch();
			}
		} finally {
			if (EXCLUSIVE_CHUNK.get() == chunk) {
				EXCLUSIVE_CHUNK.remove();
				MinecraftAccess.markUnsaved(chunk);
			}
		}
	}

	public static void write(ChunkAccess chunk, CompoundTag root) {
		ListTag sections = new ListTag();
		for (int i = 0; i < chunk.getSectionsCount(); i++) {
			TerrainSectionSnapshot geometry = ((TerrainSection) chunk.getSection(i)).microvoxel$snapshot();
			if (geometry.size() != 0) {
				CompoundTag entry = new CompoundTag();
				entry.putInt("Y", chunk.getSectionYFromSectionIndex(i));
				entry.putByteArray("data", TerrainSectionCodec.encode(geometry));
				sections.add(entry);
			}
		}
		if (!sections.isEmpty()) {
			root.put(TAG, sections);
		}
		if (chunk instanceof TerrainRecoveryState recovery && !recovery.microvoxel$needsRecovery()) {
			root.putBoolean(VERIFIED_TAG, true);
		}
		FrozenSources.write(chunk, root);
		SurfaceSources.write(chunk, root);
	}

	/** Whether a serialized chunk tag carries the verified sidecar flag so clean reloads can skip full 4096-block scans. */
	public static boolean isVerified(CompoundTag root) {
		return root != null && NbtAccess.getBoolean(root, VERIFIED_TAG);
	}

	/** Detach only our extension when Minecraft turns NBT into an asynchronous chunk snapshot. */
	public static CompoundTag extension(CompoundTag root) {
		CompoundTag extension = new CompoundTag();
		for (String key : new String[] { TAG, VERIFIED_TAG, "microvoxel:frozen_source", "microvoxel:surface_source" }) {
			var value = root.get(key);
			if (value != null) extension.put(key, value.copy());
		}
		return extension;
	}

	public static void read(ChunkAccess chunk, CompoundTag root) {
		ListTag sections = NbtAccess.getList(root, TAG, 10);
		boolean[] seen = new boolean[chunk.getSectionsCount()];
		for (int i = 0; i < sections.size(); i++) {
			CompoundTag entry = NbtAccess.getCompound(sections, i);
			int index = chunk.getSectionIndexFromSectionY(NbtAccess.getInt(entry, "Y"));
			if (index < 0 || index >= seen.length || seen[index]) {
				throw new IllegalArgumentException("Invalid or duplicate Microvoxel geometry section in " + chunk.getPos());
			}
			seen[index] = true;
			try {
				TerrainSectionSnapshot geometry = TerrainSectionCodec.decode(NbtAccess.getByteArray(entry, "data"));
				((TerrainSection) chunk.getSection(index)).microvoxel$replace(geometry);
			} catch (IOException invalid) {
				throw new UncheckedIOException("Invalid Microvoxel geometry in " + chunk.getPos() + " section " + NbtAccess.getInt(entry, "Y"), invalid);
			}
		}
		FrozenSources.read(chunk, root);
		SurfaceSources.read(chunk, root);
	}
}
