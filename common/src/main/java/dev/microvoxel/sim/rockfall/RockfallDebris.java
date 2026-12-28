package dev.microvoxel.sim.rockfall;

import dev.microvoxel.NbtAccess;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.saveddata.SavedData;

/** In-flight volume survives ordinary saves. Unplaced debris is retained for recovery, never discarded. */
final class RockfallDebris extends SavedData {
	record Parcel(BlockPos source, int sourceBit, BlockPos target, int targetBit, Block material) { }
	final List<Parcel> parcels = new ArrayList<>();
	static RockfallDebris get(ServerLevel level) {
		//? if >=1.21.5 {
/*return level.getDataStorage().computeIfAbsent(new net.minecraft.world.level.saveddata.SavedDataType<>("microvoxel_rockfall_debris_v1", RockfallDebris::new,
				CompoundTag.CODEC.xmap(tag -> load(tag, null), data -> data.save(new CompoundTag(), null)), DataFixTypes.LEVEL));
*///?} else if >=1.21 {
return level.getDataStorage().computeIfAbsent(new Factory<>(RockfallDebris::new, RockfallDebris::load, DataFixTypes.LEVEL), "microvoxel_rockfall_debris_v1");
//?} else {
/*return level.getDataStorage().computeIfAbsent(tag -> load(tag, null), RockfallDebris::new, "microvoxel_rockfall_debris_v1");
*///?}
	}
	void add(Parcel parcel) { parcels.add(parcel); setDirty(); }
	void remove(Parcel parcel) { parcels.remove(parcel); setDirty(); }
	static RockfallDebris load(CompoundTag tag, HolderLookup.Provider registries) {
		RockfallDebris data = new RockfallDebris(); ListTag entries = NbtAccess.getList(tag, "stones", 10);
		if (entries.size() > RockfallSimulation.MAX_STONES) throw new IllegalArgumentException("Too much saved rockfall debris");
		for (int i = 0; i < entries.size(); i++) {
			CompoundTag entry = NbtAccess.getCompound(entries, i); ResourceLocation id = ResourceLocation.parse(NbtAccess.getString(entry, "material"));
			//? if >=1.21.2 {
			/*			Block material = BuiltInRegistries.BLOCK.getValue(id); int sourceBit = NbtAccess.getInt(entry, "sourceBit"), targetBit = NbtAccess.getInt(entry, "targetBit");
			*///?} else {
			Block material = BuiltInRegistries.BLOCK.get(id); int sourceBit = NbtAccess.getInt(entry, "sourceBit"), targetBit = NbtAccess.getInt(entry, "targetBit");
			//?}
			if (!RockfallWorld.ROCKS.contains(material) || sourceBit < 0 || sourceBit > 63 || targetBit < 0 || targetBit > 63) throw new IllegalArgumentException("Invalid saved debris");
			data.parcels.add(new Parcel(BlockPos.of(NbtAccess.getLong(entry, "source")), sourceBit, BlockPos.of(NbtAccess.getLong(entry, "target")), targetBit, material));
		}
		return data;
	}
	//? if <1.21 {
	/*@Override
	public CompoundTag save(CompoundTag tag) {
		return save(tag, null);
	}
	*///?} else if <1.21.5 {
	@Override
	//?}
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		ListTag entries = new ListTag();
		for (Parcel parcel : parcels) {
			CompoundTag entry = new CompoundTag(); entry.putLong("source", parcel.source.asLong()); entry.putInt("sourceBit", parcel.sourceBit);
			entry.putLong("target", parcel.target.asLong()); entry.putInt("targetBit", parcel.targetBit);
			entry.putString("material", BuiltInRegistries.BLOCK.getKey(parcel.material).toString()); entries.add(entry);
		}
		tag.put("stones", entries); return tag;
	}
}
