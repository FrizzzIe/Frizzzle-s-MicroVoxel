//? if <1.21 {
/*package dev.microvoxel.mixin;

import dev.microvoxel.net.TerrainNetworking;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ChunkMap.class)
public class PlayerChunkSenderMixin {
	@Inject(method = "playerLoadedChunk", at = @At("HEAD"), cancellable = true)
	private void microvoxel$sendGeometry(ServerPlayer player, MutableObject<ClientboundLevelChunkWithLightPacket> packetCache, LevelChunk chunk, CallbackInfo ci) {
		if (!TerrainNetworking.beforeChunk(player, chunk)) {
			ci.cancel();
		}
	}
}
*///?} else {
package dev.microvoxel.mixin;

import dev.microvoxel.net.TerrainNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PlayerChunkSender.class)
public class PlayerChunkSenderMixin {
	@Inject(method = "sendChunk", at = @At("HEAD"), cancellable = true)
	private static void microvoxel$sendGeometry(ServerGamePacketListenerImpl connection, ServerLevel level, LevelChunk chunk, CallbackInfo ci) {
		if (!TerrainNetworking.beforeChunk(connection.player, chunk)) {
			ci.cancel();
		}
	}
}
//?}
