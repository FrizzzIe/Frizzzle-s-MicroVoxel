package dev.microvoxel.mixin.client;

import dev.microvoxel.client.net.TerrainPredictedState;
import net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(BlockStatePredictionHandler.ServerVerifiedState.class)
public class PredictedStateMixin implements TerrainPredictedState {
	@Unique private long microvoxel$mask;
	@Unique private boolean microvoxel$hasGeometry;

	@Override
	public void microvoxel$retain(long mask) {
		if (!microvoxel$hasGeometry) microvoxel$update(mask);
	}

	@Override
	public void microvoxel$update(long mask) {
		microvoxel$mask = mask;
		microvoxel$hasGeometry = true;
	}

	@Override
	public long microvoxel$geometry() {
		if (!microvoxel$hasGeometry) throw new IllegalStateException("Prediction has no retained terrain geometry");
		return microvoxel$mask;
	}
}
