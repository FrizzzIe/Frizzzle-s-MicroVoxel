package dev.microvoxel.mixin.compat.sodium;

import com.llamalad7.mixinextras.sugar.Local;
import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Reuse quarter face masks after Sodium's material and platform render-skip checks. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockOcclusionCache", remap = false)
public class SodiumBlockOcclusionCacheMixin {
	@Shadow private BlockPos.MutableBlockPos cachedPositionObject;

	@Inject(method = "shouldDrawSide", at = @At(value = "INVOKE", ordinal = 0, remap = true,
			target = "Lnet/minecraft/world/level/block/state/BlockState;getFaceOcclusionShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Lnet/minecraft/world/phys/shapes/VoxelShape;"), cancellable = true)
	private void microvoxel$quarterFaces(BlockState state, BlockGetter view, BlockPos pos, Direction side,
			CallbackInfoReturnable<Boolean> cir, @Local(ordinal = 1) BlockState neighbor) {
		if (TerrainFaceOcclusion.involvesCarrier(state, neighbor)) {
			cir.setReturnValue(TerrainFaceOcclusion.shouldDraw(state, neighbor, view, pos, side, cachedPositionObject));
		}
	}
}
