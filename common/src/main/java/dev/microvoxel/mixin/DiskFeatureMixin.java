package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.microvoxel.terrain.block.OctantBlocks;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.DiskFeature;

/** Disks of sand, clay and gravel take the shape of the octants they replace. */
@Mixin(DiskFeature.class)
public class DiskFeatureMixin {
	@WrapOperation(method = "placeColumn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/WorldGenLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
	private boolean microvoxel$keepShape(WorldGenLevel level, BlockPos pos, BlockState state, int flags, Operation<Boolean> original) {
		return original.call(level, pos, OctantBlocks.withShapeOf(level.getBlockState(pos), state), flags);
	}
}
