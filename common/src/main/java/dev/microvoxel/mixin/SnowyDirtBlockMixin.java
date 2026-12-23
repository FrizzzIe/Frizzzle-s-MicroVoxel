package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.SnowyDirtBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Grass and the like under cells whose snow lies on it. */
@Mixin(SnowyDirtBlock.class)
public class SnowyDirtBlockMixin {
	@ModifyReturnValue(method = "updateShape", at = @At("RETURN"))
	//? if >=1.21.2 {
/*private BlockState microvoxel$snowFromCarrier(BlockState updated, BlockState state, net.minecraft.world.level.LevelReader level,
			net.minecraft.world.level.ScheduledTickAccess ticks, BlockPos pos, Direction direction, BlockPos neighborPos, BlockState neighbor, net.minecraft.util.RandomSource random) {
*///?} else {
private BlockState microvoxel$snowFromCarrier(BlockState updated, BlockState state, Direction direction,
			BlockState neighbor, LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
//?}
		if (direction == Direction.UP && neighbor.getBlock() instanceof TerrainCarrierBlock
				&& neighbor.getValue(TerrainCarrierBlock.SNOW) && OctantGround.exposesBelow(neighbor, level, neighborPos)) {
			return updated.setValue(SnowyDirtBlock.SNOWY, true);
		}
		return updated;
	}
}
