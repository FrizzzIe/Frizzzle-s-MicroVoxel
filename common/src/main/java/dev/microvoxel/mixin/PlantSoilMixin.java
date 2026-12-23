package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.microvoxel.terrain.block.OctantGround;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.MushroomBlock;
import net.minecraft.world.level.block.SeaPickleBlock;
import net.minecraft.world.level.block.SmallDripleafBlock;
import net.minecraft.world.level.block.SugarCaneBlock;
import net.minecraft.world.level.block.WaterlilyBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Preserve vanilla material, water and light rules; geometry support is checked separately. */
//? if >=1.21.5 {
/*@Mixin({net.minecraft.world.level.block.VegetationBlock.class, MushroomBlock.class, SeaPickleBlock.class, SmallDripleafBlock.class, SugarCaneBlock.class})
*///?} else {
@Mixin({BushBlock.class, MushroomBlock.class, SeaPickleBlock.class, SmallDripleafBlock.class, SugarCaneBlock.class})
//?}
public class PlantSoilMixin {
	@ModifyExpressionValue(method = "canSurvive", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/LevelReader;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState microvoxel$originalSoil(BlockState state, BlockState plant, LevelReader level, BlockPos pos) {
		return plant.getBlock() instanceof WaterlilyBlock ? state : OctantGround.soil(state, plant);
	}
}
