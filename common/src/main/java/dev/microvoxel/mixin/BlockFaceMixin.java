package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import com.llamalad7.mixinextras.sugar.Local;

import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Position-dependent shapes must never enter Minecraft's state-pair occlusion cache. */
@Mixin(Block.class)
public class BlockFaceMixin {
	//? if <1.21.2 {
	@Inject(method = "shouldRenderFace", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;canOcclude()Z"), cancellable = true)
	private static void microvoxel$dynamicFace(BlockState state, BlockGetter level, BlockPos pos, Direction side, BlockPos neighborPos,
			CallbackInfoReturnable<Boolean> cir, @Local(ordinal = 1) BlockState neighbor) {
		if (!TerrainFaceOcclusion.involvesCarrier(state, neighbor)) {
			return;
		}
		cir.setReturnValue(TerrainFaceOcclusion.shouldDraw(state, neighbor, level, pos, side, neighborPos));
	}
	//?}
}
