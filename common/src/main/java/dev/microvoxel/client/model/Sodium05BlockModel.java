//? if <1.21 {
/*package dev.microvoxel.client.model;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

// Implemented by Fabric 1.20.1 dynamic terrain models so Sodium 0.5's BlockRenderer can resolve
// position-owned microvoxel geometry even when Indium is not installed.
public interface Sodium05BlockModel {
	// Resolves the baked model to draw at pos, this to keep the original model, or null to skip drawing.
	@Nullable
	BakedModel microvoxel$resolve(BlockAndTintGetter level, BlockPos pos, BlockState state);
}
*///?} else {
package dev.microvoxel.client.model;

/** Marker stub on 1.21+ where Sodium 0.8 integrates via {@code SodiumDirectMesher}. */
public interface Sodium05BlockModel {
}
//?}
