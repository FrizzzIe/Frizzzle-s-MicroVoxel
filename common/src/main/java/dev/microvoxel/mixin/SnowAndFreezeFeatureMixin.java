package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.CliffSnow;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.SnowAndFreezeFeature;

/** The snow that world generation covers cold ground with. */
@Mixin(SnowAndFreezeFeature.class)
public class SnowAndFreezeFeatureMixin {
	@WrapOperation(method = "place", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/WorldGenLevel;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
	private boolean microvoxel$snowOnOctants(WorldGenLevel level, BlockPos pos, BlockState state, int flags, Operation<Boolean> original) {
		if (state.is(Blocks.SNOW) && CliffSnow.rejectsLayer(level, pos)) return false;
		if (state.is(Blocks.SNOW) && OctantGround.snow(level, pos, flags)) {
			return true;
		}
		return original.call(level, pos, state, flags);
	}
}
