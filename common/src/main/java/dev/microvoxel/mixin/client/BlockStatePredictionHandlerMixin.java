package dev.microvoxel.mixin.client;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.microvoxel.client.net.TerrainClientUpdates;
import dev.microvoxel.client.net.TerrainPredictedState;
import dev.microvoxel.client.net.TerrainPrediction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockStatePredictionHandler.class)
public class BlockStatePredictionHandlerMixin implements TerrainPrediction {
	@Shadow @Final private Long2ObjectOpenHashMap<?> serverVerifiedStates;

	@Override
	public void microvoxel$retainGeometry(BlockPos pos, long mask) {
		Object known = serverVerifiedStates.get(pos.asLong());
		if (known == null) throw new IllegalStateException("Geometry has no matching prediction state");
		((TerrainPredictedState) known).microvoxel$retain(mask);
	}

	@Override
	public Long microvoxel$knownGeometry(BlockPos pos) {
		Object known = serverVerifiedStates.get(pos.asLong());
		return known == null ? null : ((TerrainPredictedState) known).microvoxel$geometry();
	}

	@Override
	public void microvoxel$updateGeometry(BlockPos pos, long mask) {
		Object known = serverVerifiedStates.get(pos.asLong());
		if (known != null) ((TerrainPredictedState) known).microvoxel$update(mask);
	}

	@WrapOperation(method = "endPredictionsUpTo", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/multiplayer/ClientLevel;syncBlockState(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/phys/Vec3;)V"))
	private void microvoxel$restoreGeometry(ClientLevel level, BlockPos pos, BlockState state, Vec3 playerPos, Operation<Void> original,
			@Local BlockStatePredictionHandler.ServerVerifiedState known) {
		((TerrainClientUpdates) level).microvoxel$syncPrediction(pos, state, ((TerrainPredictedState) (Object) known).microvoxel$geometry(), playerPos);
	}
}
