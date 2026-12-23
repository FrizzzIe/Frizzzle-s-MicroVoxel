package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.HugeBrownMushroomFeature;
import net.minecraft.world.level.levelgen.feature.HugeRedMushroomFeature;

/**
 * The cap of a huge mushroom is put wherever there is no whole block, without a look at what is there. Ground
 * that is finer than blocks is none, and neither is a tilted stone, and the cap is not put in place of them.
 */
@Mixin({HugeRedMushroomFeature.class, HugeBrownMushroomFeature.class})
public class HugeMushroomFeatureMixin {
// Minecraft 1.21.5 only replaces air and explicitly tagged mushroom-replaceable blocks.
//? if <1.21.5 {
//? if >=1.21.2 {
/*	@WrapOperation(method = "makeCap", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isSolidRender()Z"))
	private boolean microvoxel$keepGround(BlockState state, Operation<Boolean> original) {
		return original.call(state) || state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.ground();
	}
*///?} else {
	@WrapOperation(method = "makeCap", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;isSolidRender(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)Z"))
	private boolean microvoxel$keepGround(BlockState state, BlockGetter level, BlockPos pos, Operation<Boolean> original) {
		return original.call(state, level, pos) || state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.ground();
	}
//?}

//?}

}
