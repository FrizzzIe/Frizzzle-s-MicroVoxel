package dev.microvoxel.terrain.storage;

import dev.microvoxel.NbtAccess;
import dev.microvoxel.MinecraftAccess;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.chunk.ChunkAccess;

/** Immutable original column heights/materials, retained across neighbor refinement and partial-generation saves. */
public final class SurfaceSources {
	private static final String TAG = "microvoxel:surface_source";
	public static final int MISSING = Integer.MIN_VALUE;
	private SurfaceSources() { }

	public static final class Snapshot {
		private final int[] heights, water;
		private final Block[] materials;
		private final byte[] profiles;
		private final boolean applied;

		public Snapshot(int[] heights, int[] water, Block[] materials, byte[] profiles, boolean applied) {
			if (heights.length != 256 || water.length != 256 || materials.length != 256 || profiles.length != 256)
				throw new IllegalArgumentException("Surface source must contain 256 columns");
			for (int i = 0; i < 256; i++) {
				if (Byte.toUnsignedInt(profiles[i]) > 4) throw new IllegalArgumentException("Invalid surface profile");
				if (heights[i] != MISSING && materials[i] == null) throw new IllegalArgumentException("Surface height without a material");
			}
			this.heights = heights.clone();
			this.water = water.clone();
			this.materials = materials.clone();
			this.profiles = profiles.clone();
			this.applied = applied;
		}
		private static int index(int x, int z) { return (x & 15) | (z & 15) << 4; }
		public double height(int x, int z) { int value = heights[index(x, z)]; return value == MISSING ? Double.NaN : value / 64.0; }
		public int water(int x, int z) { return water[index(x, z)]; }
		public Block material(int x, int z) { return materials[index(x, z)]; }
		public int profile(int x, int z) { return Byte.toUnsignedInt(profiles[index(x, z)]); }
		public boolean applied() { return applied; }
		public Snapshot appliedCopy() { return new Snapshot(heights, water, materials, profiles, true); }
	}

	public static Snapshot get(ChunkAccess chunk) {
		return ((SurfaceSourceSection) chunk.getSection(0)).microvoxel$surfaceSource();
	}
	public static void set(ChunkAccess chunk, Snapshot source) {
		((SurfaceSourceSection) chunk.getSection(0)).microvoxel$surfaceSource(source);
		MinecraftAccess.markUnsaved(chunk);
	}

	public static CompoundTag encode(Snapshot source) {
		CompoundTag tag = new CompoundTag();
		tag.putInt("version", 1);
		tag.putIntArray("heights", source.heights);
		tag.putIntArray("water", source.water);
		tag.putByteArray("profiles", source.profiles);
		tag.putBoolean("applied", source.applied);
		List<Block> palette = new ArrayList<>();
		byte[] cells = new byte[256];
		for (int i = 0; i < 256; i++) {
			Block block = source.materials[i];
			if (block == null) { cells[i] = -1; continue; }
			int index = palette.indexOf(block);
			if (index < 0) { index = palette.size(); palette.add(block); }
			if (index >= 255) throw new IllegalArgumentException("Too many surface materials");
			cells[i] = (byte) index;
		}
		ListTag names = new ListTag();
		for (Block block : palette) names.add(StringTag.valueOf(BuiltInRegistries.BLOCK.getKey(block).toString()));
		tag.put("palette", names);
		tag.putByteArray("materials", cells);
		return tag;
	}

	public static Snapshot decode(CompoundTag tag) {
		if (NbtAccess.getInt(tag, "version") != 1) throw new IllegalArgumentException("Unknown surface source version");
		int[] heights = NbtAccess.getIntArray(tag, "heights"), water = NbtAccess.getIntArray(tag, "water");
		byte[] profiles = NbtAccess.getByteArray(tag, "profiles"), cells = NbtAccess.getByteArray(tag, "materials");
		if (cells.length != 256) throw new IllegalArgumentException("Invalid surface source materials");
		ListTag names = NbtAccess.getList(tag, "palette", 8);
		if (names.size() > 255) throw new IllegalArgumentException("Invalid surface source palette");
		Block[] palette = new Block[names.size()];
		for (int i = 0; i < palette.length; i++) {
			ResourceLocation name = ResourceLocation.parse(NbtAccess.getString(names, i));
			if (!BuiltInRegistries.BLOCK.containsKey(name)) throw new IllegalArgumentException("Unknown surface material " + name);
			//? if >=1.21.2 {
			/*			palette[i] = BuiltInRegistries.BLOCK.getValue(name);
			*///?} else {
			palette[i] = BuiltInRegistries.BLOCK.get(name);
			//?}
		}
		Block[] materials = new Block[256];
		for (int i = 0; i < 256; i++) {
			int index = Byte.toUnsignedInt(cells[i]);
			if (index == 255) continue;
			if (index >= palette.length) throw new IllegalArgumentException("Invalid surface material index");
			materials[i] = palette[index];
		}
		return new Snapshot(heights, water, materials, profiles, NbtAccess.getBoolean(tag, "applied"));
	}

	static void write(ChunkAccess chunk, CompoundTag root) {
		Snapshot source = get(chunk);
		if (source != null) root.put(TAG, encode(source));
	}
	static void read(ChunkAccess chunk, CompoundTag root) {
		if (NbtAccess.contains(root, TAG, 10)) set(chunk, decode(NbtAccess.getCompound(root, TAG)));
	}
}
