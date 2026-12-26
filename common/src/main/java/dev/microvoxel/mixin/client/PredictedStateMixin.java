package dev.microvoxel.mixin.client;

import dev.microvoxel.client.net.TerrainPredictedState;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockStatePredictionHandler.ServerVerifiedState.class)
public class PredictedStateMixin implements TerrainPredictedState {
	@Unique private long microvoxel$mask;
	@Unique private @Nullable TerrainFine microvoxel$fine;
	@Unique private @Nullable TerrainHybrid microvoxel$hybrid;
	@Unique private boolean microvoxel$hasGeometry;

	@Override
	public void microvoxel$retain(long mask, @Nullable TerrainFine fine, @Nullable TerrainHybrid hybrid) {
		if (!microvoxel$hasGeometry) microvoxel$update(mask, fine, hybrid);
	}

	@Override
	public void microvoxel$update(long mask, @Nullable TerrainFine fine, @Nullable TerrainHybrid hybrid) {
		microvoxel$mask = mask;
		microvoxel$fine = mask != 0L ? fine : null;
		microvoxel$hybrid = mask != 0L ? hybrid : null;
		microvoxel$hasGeometry = true;
	}

	@Override
	public long microvoxel$geometry() {
		if (!microvoxel$hasGeometry) throw new IllegalStateException("Prediction has no retained terrain geometry");
		return microvoxel$mask;
	}

	@Override
	public @Nullable TerrainFine microvoxel$fine() {
		if (!microvoxel$hasGeometry) throw new IllegalStateException("Prediction has no retained terrain geometry");
		return microvoxel$fine;
	}

	@Override
	public @Nullable TerrainHybrid microvoxel$hybrid() {
		if (!microvoxel$hasGeometry) throw new IllegalStateException("Prediction has no retained terrain geometry");
		return microvoxel$hybrid;
	}
}
