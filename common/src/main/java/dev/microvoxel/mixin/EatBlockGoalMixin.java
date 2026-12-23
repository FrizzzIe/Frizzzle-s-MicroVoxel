package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.block.TerrainMobRules;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.EatBlockGoal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EatBlockGoal.class)
public class EatBlockGoalMixin {
	@Shadow @Final private Mob mob;
	@Shadow @Final private Level level;

	@ModifyExpressionValue(method = {"canUse", "tick"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;below()Lnet/minecraft/core/BlockPos;"))
	private BlockPos microvoxel$findGrassAtFeet(BlockPos below) {
		return TerrainMobRules.ground(level, mob.blockPosition());
	}

	@ModifyExpressionValue(method = {"canUse", "tick"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState microvoxel$grassMaterial(BlockState state) { return OctantGround.soil(state); }

	@WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;setBlock(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)Z"))
	private boolean microvoxel$keepGrazedShape(Level level, BlockPos pos, BlockState replacement, int flags, Operation<Boolean> original) {
		BlockState existing = level.getBlockState(pos);
		BlockState shaped = OctantBlocks.withShapeOf(existing, replacement);
		if (existing.getBlock() instanceof TerrainCarrierBlock && shaped.getBlock() instanceof TerrainCarrierBlock) {
			shaped = shaped.setValue(TerrainCarrierBlock.SNOW, existing.getValue(TerrainCarrierBlock.SNOW));
		}
		return original.call(level, pos, shaped, flags);
	}
}
