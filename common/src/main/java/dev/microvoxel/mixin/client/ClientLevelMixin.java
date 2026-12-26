package dev.microvoxel.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.client.net.TerrainClientUpdates;
import dev.microvoxel.client.net.TerrainPrediction;
import dev.microvoxel.terrain.storage.TerrainStorage;
import io.netty.handler.codec.DecoderException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public class ClientLevelMixin implements TerrainClientUpdates {
	@Shadow @Final private BlockStatePredictionHandler blockStatePredictionHandler;
	@Unique private int microvoxel$lastAck = -1;

	@Inject(method = "handleBlockChangedAck", at = @At("RETURN"))
	private void microvoxel$recordAck(int sequence, CallbackInfo ci) {
		microvoxel$lastAck = sequence;
	}

	@Override
	public int microvoxel$lastAcknowledgedSequence() {
		return microvoxel$lastAck;
	}

	@WrapMethod(method = "setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;II)Z")
	private boolean microvoxel$retainBeforePrediction(BlockPos pos, BlockState state, int flags, int depth, Operation<Boolean> original) {
		boolean predicting = blockStatePredictionHandler.isPredicting();
		ClientLevel level = (ClientLevel) (Object) this;
		long mask = predicting ? TerrainStorage.mask(level, pos) : 0L;
		dev.microvoxel.terrain.storage.TerrainFine fine = predicting && mask != 0L ? TerrainStorage.fine(level, pos) : null;
		dev.microvoxel.terrain.storage.TerrainHybrid hybrid = predicting && mask != 0L ? TerrainStorage.hybrid(level, pos) : null;
		boolean changed = original.call(pos, state, flags, depth);
		if (predicting && changed) ((TerrainPrediction) blockStatePredictionHandler).microvoxel$retainGeometry(pos, mask, fine, hybrid);
		return changed;
	}

	@WrapMethod(method = "setServerVerifiedBlockState")
	private void microvoxel$ordinaryUpdate(BlockPos pos, BlockState state, int flags, Operation<Void> original) {
		if (state.getBlock() instanceof TerrainCarrierBlock) throw new DecoderException("Carrier update arrived without paired Microvoxel geometry");
		original.call(pos, state, flags);
		((TerrainPrediction) blockStatePredictionHandler).microvoxel$updateGeometry(pos, 0L, null, null);
	}

	@Override
	public void microvoxel$verifiedUpdate(BlockPos pos, BlockState state, long mask,
			@org.jetbrains.annotations.Nullable dev.microvoxel.terrain.storage.TerrainFine fine,
			@org.jetbrains.annotations.Nullable dev.microvoxel.terrain.storage.TerrainHybrid hybrid, int flags) {
		if (blockStatePredictionHandler.updateKnownServerState(pos, state)) {
			((TerrainPrediction) blockStatePredictionHandler).microvoxel$updateGeometry(pos, mask, fine, hybrid);
			return;
		}
		ClientLevel level = (ClientLevel) (Object) this;
		long previous = TerrainStorage.mask(level, pos);
		dev.microvoxel.terrain.storage.TerrainFine prevFine = TerrainStorage.fine(level, pos);
		dev.microvoxel.terrain.storage.TerrainHybrid prevHybrid = TerrainStorage.hybrid(level, pos);
		if (!microvoxel$publish(pos, state, mask, fine, hybrid)) return;
		level.setBlock(pos, state, flags);
		if (TerrainClientUpdates.geometryChanged(previous, prevFine, prevHybrid, mask, fine, hybrid)) {
			microvoxel$geometryChanged(pos, state, flags);
		}
	}

	@Override
	public void microvoxel$syncPrediction(BlockPos pos, BlockState state, long mask,
			@org.jetbrains.annotations.Nullable dev.microvoxel.terrain.storage.TerrainFine fine,
			@org.jetbrains.annotations.Nullable dev.microvoxel.terrain.storage.TerrainHybrid hybrid, Vec3 playerPos) {
		ClientLevel level = (ClientLevel) (Object) this;
		long previous = TerrainStorage.mask(level, pos);
		dev.microvoxel.terrain.storage.TerrainFine prevFine = TerrainStorage.fine(level, pos);
		dev.microvoxel.terrain.storage.TerrainHybrid prevHybrid = TerrainStorage.hybrid(level, pos);
		boolean sameState = level.getBlockState(pos) == state;
		if (!microvoxel$publish(pos, state, mask, fine, hybrid)) return;
		level.syncBlockState(pos, state, playerPos);
		if (TerrainClientUpdates.geometryChanged(previous, prevFine, prevHybrid, mask, fine, hybrid)) {
			microvoxel$geometryChanged(pos, state, 19);
			var player = Minecraft.getInstance().player;
			//? if >=1.21.5 {
/*if (sameState && player != null && player.level() == level && player.isColliding(pos, state)) player.snapTo(playerPos.x, playerPos.y, playerPos.z);
*///?} else {
if (sameState && player != null && player.level() == level && player.isColliding(pos, state)) player.absMoveTo(playerPos.x, playerPos.y, playerPos.z);
//?}
		}
	}

	@Unique
	private boolean microvoxel$publish(BlockPos pos, BlockState state, long mask,
			@org.jetbrains.annotations.Nullable dev.microvoxel.terrain.storage.TerrainFine fine,
			@org.jetbrains.annotations.Nullable dev.microvoxel.terrain.storage.TerrainHybrid hybrid) {
		ClientLevel level = (ClientLevel) (Object) this;
		boolean isCarrier = state.getBlock() instanceof TerrainCarrierBlock;
		if (isCarrier && mask == 0L) {
			mask = QuarterMask.FULL;
		}
		if (isCarrier != (mask != 0L)) throw new DecoderException("Invalid predicted terrain geometry");
		if (level.isOutsideBuildHeight(pos)) return false;
		var chunk = level.getChunkSource().getChunk(pos.getX() >> 4, pos.getZ() >> 4, false);
		if (chunk == null) return false;
		TerrainStorage.set(chunk, pos.getX(), pos.getY(), pos.getZ(), mask);
		if (mask != 0L) {
			TerrainStorage.setFine(chunk, pos.getX(), pos.getY(), pos.getZ(), fine);
			TerrainStorage.setHybrid(chunk, pos.getX(), pos.getY(), pos.getZ(), hybrid);
		}
		return true;
	}

	@Unique
	private void microvoxel$geometryChanged(BlockPos pos, BlockState state, int flags) {
		ClientLevel level = (ClientLevel) (Object) this;
		level.getChunkSource().getLightEngine().checkBlock(pos);
		level.setBlocksDirty(pos, state, state);
		level.sendBlockUpdated(pos, state, state, flags);
	}
}
