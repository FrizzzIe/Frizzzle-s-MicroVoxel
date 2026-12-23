package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.microvoxel.terrain.block.OctantBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.RootSystemFeature;

/** The rooted dirt under an azalea takes the shape of the ground it goes through, as far as the roof of the cave under it. */
@Mixin(RootSystemFeature.class)
public class RootSystemFeatureMixin {
	@WrapOperation(method = "placeRootedDirt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/WorldGenLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
	private static boolean microvoxel$keepShape(WorldGenLevel level, BlockPos pos, BlockState state, int flags, Operation<Boolean> original) {
		return original.call(level, pos, OctantBlocks.withShapeOf(level.getBlockState(pos), state), flags);
	}
}
