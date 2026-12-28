package dev.microvoxel.mixin;

import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(ChunkMap.class)
public interface ChunkMapAccessor {
	@Invoker("getVisibleChunkIfPresent")
	ChunkHolder microvoxel$visibleChunk(long pos);
	//? if <1.21 {
	/*@Invoker("playerLoadedChunk")
	void microvoxel$sendChunk(net.minecraft.server.level.ServerPlayer player,
			org.apache.commons.lang3.mutable.MutableObject<net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket> packetCache,
			net.minecraft.world.level.chunk.LevelChunk chunk);
	*///?}
}
