//? if <1.21 {
/*package dev.microvoxel.mixin;

import dev.microvoxel.net.TerrainNetworking;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public class ServerCommonPacketListenerMixin {
	@Shadow public ServerPlayer player;

	@Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V", at = @At("HEAD"), cancellable = true)
	private void microvoxel$pairUpdate(Packet<?> packet, @Nullable PacketSendListener listener, CallbackInfo ci) {
		if (!TerrainNetworking.beforeUpdate(player, packet, listener)) ci.cancel();
	}
}
*///?} else {
package dev.microvoxel.mixin;

import dev.microvoxel.net.TerrainNetworking;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerCommonPacketListenerImpl.class)
public class ServerCommonPacketListenerMixin {
	@Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lnet/minecraft/network/PacketSendListener;)V", at = @At("HEAD"), cancellable = true)
	private void microvoxel$pairUpdate(Packet<?> packet, PacketSendListener listener, CallbackInfo ci) {
		if ((Object) this instanceof ServerGamePacketListenerImpl play && !TerrainNetworking.beforeUpdate(play.player, packet, listener)) ci.cancel();
	}
}
//?}
