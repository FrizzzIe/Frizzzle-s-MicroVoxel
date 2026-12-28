//? if <1.21 {
/*package dev.microvoxel.mixin;

import dev.microvoxel.terrain.block.TerrainPlantPicking;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(Level.class)
public abstract class BlockGetterMixin implements LevelAccessor {
	@Override
	public BlockHitResult clip(ClipContext context) {
		return TerrainPlantPicking.clip(this, context, TerrainPlantPicking.vanillaClip(this, context));
	}
}
*///?} else {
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
//?}
