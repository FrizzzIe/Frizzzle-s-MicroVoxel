package dev.microvoxel.mixin.compat.moreculling;

import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Preserve More Culling for other blocks while bypassing its positionless shape/state-pair caches. */
@Pseudo
@Mixin(targets = "ca.fxco.moreculling.utils.CullingUtils", remap = false)
public class MoreCullingUtilsMixin {
	@Inject(method = "shouldDrawSideCulling", at = @At("HEAD"), cancellable = true)
	private static void microvoxel$positionOwnedFaces(BlockState state, BlockGetter view, BlockPos pos, Direction side,
			BlockPos neighborPos, CallbackInfoReturnable<Boolean> cir) {
		BlockState neighbor = view.getBlockState(neighborPos);
		if (TerrainFaceOcclusion.involvesCarrier(state, neighbor)) {
			cir.setReturnValue(TerrainFaceOcclusion.shouldDraw(state, neighbor, view, pos, side, neighborPos));
		}
	}
}
