package dev.microvoxel.mixin;

import java.util.List;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.net.TerrainPacketGeometry;
import dev.microvoxel.net.TerrainUpdatePayload;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientboundBlockUpdatePacket.class)
public class BlockUpdatePacketMixin implements TerrainPacketGeometry {
	@Shadow @Final private BlockPos pos;
	@Shadow @Final private BlockState blockState;
	@Unique private Long microvoxel$geometry;
	@Unique private dev.microvoxel.terrain.storage.TerrainFine microvoxel$fine;
	@Unique private dev.microvoxel.terrain.storage.TerrainHybrid microvoxel$hybrid;
	@Unique private TerrainUpdatePayload microvoxel$payload;

	@Inject(method = "<init>(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)V", at = @At("RETURN"))
	private void microvoxel$capture(BlockGetter view, BlockPos pos, CallbackInfo ci) {
		if (blockState.getBlock() instanceof TerrainCarrierBlock) {
			microvoxel$geometry = TerrainStorage.mask(view, pos);
			microvoxel$fine = TerrainStorage.fine(view, pos);
			microvoxel$hybrid = TerrainStorage.hybrid(view, pos);
		}
	}

	@Override
	public boolean microvoxel$hasTerrain() {
		return blockState.getBlock() instanceof TerrainCarrierBlock;
	}

	@Override
	public TerrainUpdatePayload microvoxel$terrainUpdate(ServerLevel level) {
		if (!(blockState.getBlock() instanceof TerrainCarrierBlock)) return null;
		if (microvoxel$payload != null && microvoxel$payload.dimension().equals(level.dimension().location())) return microvoxel$payload;
		// The state-only vanilla constructor has no world. Freeze its geometry at the first synchronous send.
		if (microvoxel$geometry == null) {
			if (level.getBlockState(pos) != blockState) throw new IllegalStateException("A stale state-only carrier packet needs an explicit geometry snapshot");
			microvoxel$geometry = TerrainStorage.mask(level, pos);
			microvoxel$fine = TerrainStorage.fine(level, pos);
			microvoxel$hybrid = TerrainStorage.hybrid(level, pos);
		}
		return microvoxel$payload = new TerrainUpdatePayload(level.dimension().location(), SectionPos.of(pos), List.of(new TerrainUpdatePayload.Change(
				TerrainSectionSnapshot.index(pos.getX(), pos.getY(), pos.getZ()), blockState, microvoxel$geometry, microvoxel$fine, microvoxel$hybrid)));
	}
}
