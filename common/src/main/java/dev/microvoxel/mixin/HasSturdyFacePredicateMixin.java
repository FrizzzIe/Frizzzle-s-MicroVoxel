package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.microvoxel.terrain.block.OctantGround;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.blockpredicates.HasSturdyFacePredicate;

/**
 * Where generation looks for a roof to hang vines and spore blossoms from, cells over the middle of a block are as
 * good as its whole underside, as they are to those once they hang there.
 */
@Mixin(HasSturdyFacePredicate.class)
public class HasSturdyFacePredicateMixin {
	@WrapOperation(method = "test(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/core/BlockPos;)Z", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isFaceSturdy(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"))
	private boolean microvoxel$cellsInTheMiddle(BlockState state, BlockGetter level, BlockPos pos, Direction face, Operation<Boolean> original) {
		return original.call(state, level, pos, face) || OctantGround.holdsMiddle(state, level, pos, face);
	}
}
