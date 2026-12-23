package dev.microvoxel.terrain.storage;

import dev.microvoxel.NbtAccess;
import dev.microvoxel.MinecraftAccess;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Keeps the pre-refinement ice field when smoothing removes a block or fills a stair's inside corner. */
public final class FrozenSources {
	private static final String TAG = "microvoxel:frozen_source";
	private static final Block[] MATERIALS = { null, Blocks.AIR, Blocks.WATER, Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE, Blocks.SNOW_BLOCK };
	private FrozenSources() { }

	public static BlockState original(ChunkAccess chunk, BlockPos pos, BlockState live) {
		byte[] source = ((FrozenSection) chunk.getSection(chunk.getSectionIndex(pos.getY()))).microvoxel$frozenOriginals();
		int code = source == null ? 0 : source[TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ())];
		return code == 0 ? live : MATERIALS[code].defaultBlockState();
	}

	/** Publish the original before changing the live block, including when its new shape is empty. */
	public static void remember(ChunkAccess chunk, BlockPos pos, BlockState state) {
		int code = 0;
		if (state.isAir()) code = 1;
		else for (int i = 2; i < MATERIALS.length; i++) if (state.is(MATERIALS[i])) { code = i; break; }
		if (code == 0) return;
		((FrozenSection) chunk.getSection(chunk.getSectionIndex(pos.getY()))).microvoxel$rememberFrozen(
				TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ()), (byte) code);
		MinecraftAccess.markUnsaved(chunk);
	}

	static void write(ChunkAccess chunk, CompoundTag root) {
		ListTag sections = new ListTag();
		for (int i = 0; i < chunk.getSectionsCount(); i++) {
			byte[] source = ((FrozenSection) chunk.getSection(i)).microvoxel$frozenOriginals();
			if (source == null) continue;
			source = source.clone();
			int count = 0;
			for (byte code : source) if (code != 0) count++;
			int[] entries = new int[count];
			int next = 0;
			for (int index = 0; index < source.length; index++) if (source[index] != 0) entries[next++] = index << 3 | source[index];
			CompoundTag entry = new CompoundTag();
			entry.putInt("Y", chunk.getSectionYFromSectionIndex(i));
			entry.putIntArray("data", entries);
			sections.add(entry);
		}
		if (!sections.isEmpty()) root.put(TAG, sections);
	}

	static void read(ChunkAccess chunk, CompoundTag root) {
		ListTag sections = NbtAccess.getList(root, TAG, 10);
		boolean[] seen = new boolean[chunk.getSectionsCount()];
		for (int i = 0; i < sections.size(); i++) {
			CompoundTag entry = NbtAccess.getCompound(sections, i);
			int section = chunk.getSectionIndexFromSectionY(NbtAccess.getInt(entry, "Y"));
			if (section < 0 || section >= seen.length || seen[section]) throw new IllegalArgumentException("Invalid frozen source section in " + chunk.getPos());
			seen[section] = true;
			byte[] source = new byte[4096];
			for (int packed : NbtAccess.getIntArray(entry, "data")) {
				int index = packed >>> 3, code = packed & 7;
				if (index >= source.length || code == 0 || code >= MATERIALS.length || source[index] != 0) throw new IllegalArgumentException("Invalid frozen source entry in " + chunk.getPos());
				source[index] = (byte) code;
			}
			((FrozenSection) chunk.getSection(section)).microvoxel$loadFrozen(source);
		}
	}
}
