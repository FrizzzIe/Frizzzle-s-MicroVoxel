package dev.microvoxel.mixin.client;

import java.util.function.Consumer;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.microvoxel.net.TerrainChunkPayload;
import dev.microvoxel.net.TerrainInbox;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import io.netty.handler.codec.DecoderException;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData.BlockEntityTagOutput;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClientChunkCache.class)
public class ClientChunkCacheMixin implements TerrainInbox {
	@Shadow @Final private ClientLevel level;
	@Unique private final Long2ObjectOpenHashMap<TerrainChunkPayload> microvoxel$pending = new Long2ObjectOpenHashMap<>();

	@Override
	public void microvoxel$stage(TerrainChunkPayload payload) {
		if (!level.dimension().location().equals(payload.dimension())) {
			throw new DecoderException("Microvoxel geometry belongs to another dimension");
		}
		long key = payload.pos().toLong();
		if (payload.partCount() == 1) {
			if (microvoxel$pending.size() >= 256 || microvoxel$pending.putIfAbsent(key, payload) != null) {
				throw new DecoderException("Unpaired Microvoxel chunk geometry packets");
			}
			return;
		}
		TerrainChunkPayload existing = microvoxel$pending.get(key);
		if (existing == null) {
			if (microvoxel$pending.size() >= 256 || payload.partIndex() != 0) {
				throw new DecoderException("Out-of-order Microvoxel chunk geometry part");
			}
			microvoxel$pending.put(key, payload);
			return;
		}
		if (existing.partCount() != payload.partCount() || payload.partIndex() != existing.partIndex() + 1) {
			throw new DecoderException("Mismatched Microvoxel chunk geometry part sequence");
		}
		java.util.ArrayList<TerrainChunkPayload.Section> merged = new java.util.ArrayList<>(existing.sections().size() + payload.sections().size());
		merged.addAll(existing.sections());
		merged.addAll(payload.sections());
		microvoxel$pending.put(key, new TerrainChunkPayload(payload.dimension(), payload.pos(), payload.partIndex(), payload.partCount(), merged));
	}

	//? if >=1.21.5 {
/*@WrapOperation(method = "replaceWithPacketData", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunk;replaceWithPacketData(Lnet/minecraft/network/FriendlyByteBuf;Ljava/util/Map;Ljava/util/function/Consumer;)V"), require = 2)
*///?} else {
@WrapOperation(method = "replaceWithPacketData", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/chunk/LevelChunk;replaceWithPacketData(Lnet/minecraft/network/FriendlyByteBuf;Lnet/minecraft/nbt/CompoundTag;Ljava/util/function/Consumer;)V"), require = 2)
//?}

	private void microvoxel$pairGeometry(LevelChunk chunk, FriendlyByteBuf buffer, //? if >=1.21.5 {
/*java.util.Map<net.minecraft.world.level.levelgen.Heightmap.Types, long[]> heightmaps,
*///?} else {
CompoundTag heightmaps,
//?}
 Consumer<BlockEntityTagOutput> entities,
			Operation<Void> original) {
		original.call(chunk, buffer, heightmaps, entities);
		for (int i = 0; i < chunk.getSectionsCount(); i++) {
			((TerrainSection) chunk.getSection(i)).microvoxel$replace(TerrainSectionSnapshot.EMPTY);
		}
		TerrainChunkPayload payload = microvoxel$pending.remove(chunk.getPos().toLong());
		if (payload != null) {
			for (TerrainChunkPayload.Section section : payload.sections()) {
				int i = chunk.getSectionIndexFromSectionY(section.y());
				if (i < 0 || i >= chunk.getSectionsCount()) {
					throw new DecoderException("Microvoxel geometry section outside the client dimension");
				}
				((TerrainSection) chunk.getSection(i)).microvoxel$replace(section.geometry());
			}
		}
	}

	@Inject(method = "replaceWithPacketData", at = @At("RETURN"))
	private void microvoxel$discardOutOfRange(int x, int z, FriendlyByteBuf buffer, //? if >=1.21.5 {
/*java.util.Map<net.minecraft.world.level.levelgen.Heightmap.Types, long[]> heightmaps,
*///?} else {
CompoundTag heightmaps,
//?}
 Consumer<BlockEntityTagOutput> entities,
			CallbackInfoReturnable<LevelChunk> cir) {
		if (cir.getReturnValue() == null) {
			microvoxel$pending.remove(net.minecraft.world.level.ChunkPos.asLong(x, z));
		}
	}
}
