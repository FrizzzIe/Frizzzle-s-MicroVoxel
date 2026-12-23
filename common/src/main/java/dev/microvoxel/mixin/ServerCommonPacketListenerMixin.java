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
