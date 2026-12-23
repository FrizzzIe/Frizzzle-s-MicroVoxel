package dev.microvoxel.mixin.client;

import java.util.function.BiConsumer;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.microvoxel.client.net.TerrainClientUpdates;
import dev.microvoxel.net.TerrainSectionPacket;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ClientPacketListener.class)
public class ClientPacketListenerMixin {
	@Shadow private ClientLevel level;

	@WrapOperation(method = "handleChunkBlocksUpdate", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/protocol/game/ClientboundSectionBlocksUpdatePacket;runUpdates(Ljava/util/function/BiConsumer;)V"))
	private void microvoxel$batchOrdinaryRemovals(ClientboundSectionBlocksUpdatePacket packet, BiConsumer<BlockPos, BlockState> updates, Operation<Void> original) {
		TerrainSectionPacket geometry = (TerrainSectionPacket) packet;
		TerrainClientUpdates.runBatch(level, geometry.microvoxel$sectionPos(), geometry.microvoxel$updateCount(), () -> original.call(packet, updates));
	}
}
