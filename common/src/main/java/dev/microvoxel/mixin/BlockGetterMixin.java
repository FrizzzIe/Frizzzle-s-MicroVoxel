package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.microvoxel.terrain.block.TerrainPlantPicking;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockGetter.class)
public interface BlockGetterMixin {
	@ModifyReturnValue(method = "clip", at = @At("RETURN"))
	default BlockHitResult microvoxel$pickLoweredPlants(BlockHitResult original, ClipContext context) {
		return TerrainPlantPicking.clip((BlockGetter) this, context, original);
	}
}
