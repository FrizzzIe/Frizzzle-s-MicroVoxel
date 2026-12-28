//? if >=1.21.2 {
/*package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.TerrainRecovery;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.storage.SerializableChunkData;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;

@Mixin(SerializableChunkData.class)
public class ChunkSerializerMixin {
	@Unique private CompoundTag microvoxel$terrain;

	@WrapMethod(method = "parse")
	private static SerializableChunkData microvoxel$parse(LevelHeightAccessor height, RegistryAccess registries, CompoundTag tag,
			Operation<SerializableChunkData> original) {
		SerializableChunkData data = original.call(height, registries, tag);
		if (data != null) ((ChunkSerializerMixin) (Object) data).microvoxel$terrain = TerrainStorage.extension(tag);
		return data;
	}

	@WrapMethod(method = "read")
	private ProtoChunk microvoxel$read(ServerLevel level, PoiManager poi, RegionStorageInfo storage, ChunkPos pos, Operation<ProtoChunk> original) {
		ProtoChunk chunk = original.call(level, poi, storage, pos);
		if (microvoxel$terrain != null) TerrainStorage.read(chunk, microvoxel$terrain);
		TerrainRecovery.inspect(chunk, TerrainStorage.isVerified(microvoxel$terrain));
		TerrainRecovery.recover(level, chunk);
		return chunk;
	}

	@WrapMethod(method = "copyOf")
	private static SerializableChunkData microvoxel$snapshot(ServerLevel level, ChunkAccess chunk, Operation<SerializableChunkData> original) {
		TerrainRecovery.recover(level, chunk);
		SerializableChunkData data = original.call(level, chunk);
		CompoundTag terrain = new CompoundTag();
		TerrainStorage.write(chunk, terrain);
		((ChunkSerializerMixin) (Object) data).microvoxel$terrain = terrain;
		return data;
	}

	@WrapMethod(method = "write")
	private CompoundTag microvoxel$write(Operation<CompoundTag> original) {
		CompoundTag tag = original.call();
		if (microvoxel$terrain != null) tag.merge(microvoxel$terrain);
		return tag;
	}
}
*///?} else {
package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.TerrainRecovery;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
//? if >=1.21 {
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
//?}

@Mixin(ChunkSerializer.class)
public class ChunkSerializerMixin {
	//? if >=1.21 {
	@WrapMethod(method = "read")
	private static ProtoChunk microvoxel$read(ServerLevel level, PoiManager poi, RegionStorageInfo storage, ChunkPos pos, CompoundTag tag,
			Operation<ProtoChunk> original) {
		ProtoChunk chunk = original.call(level, poi, storage, pos, tag);
		TerrainStorage.read(chunk, tag);
		TerrainRecovery.inspect(chunk, TerrainStorage.isVerified(tag));
		TerrainRecovery.recover(level, chunk);
		return chunk;
	}
	//?} else {
	/*@WrapMethod(method = "read")
	private static ProtoChunk microvoxel$read(ServerLevel level, PoiManager poi, ChunkPos pos, CompoundTag tag,
			Operation<ProtoChunk> original) {
		ProtoChunk chunk = original.call(level, poi, pos, tag);
		TerrainStorage.read(chunk, tag);
		TerrainRecovery.inspect(chunk, TerrainStorage.isVerified(tag));
		TerrainRecovery.recover(level, chunk);
		return chunk;
	}
	*///?}

	// RETURN callbacks after a cancellable callback (e.g. Tectonic's blending tag)
	// can be skipped. Wrap the complete serializer, including its injected returns.
	@WrapMethod(method = "write")
	private static CompoundTag microvoxel$write(ServerLevel level, ChunkAccess chunk, Operation<CompoundTag> original) {
		TerrainRecovery.recover(level, chunk);
		CompoundTag tag = original.call(level, chunk);
		TerrainStorage.write(chunk, tag);
		return tag;
	}
}

//?}