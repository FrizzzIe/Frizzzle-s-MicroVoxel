package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.microvoxel.entity.TerrainNavigation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Mixin(GroundPathNavigation.class)
public abstract class GroundPathNavigationMixin extends PathNavigation {
	protected GroundPathNavigationMixin(Mob mob, Level level) { super(mob, level); }

	@ModifyArg(method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;",
			at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/ai/navigation/PathNavigation;createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;"),
			index = 0)
	private BlockPos microvoxel$landOnLowCarrier(BlockPos resolved) {
		return TerrainNavigation.resolveTargetPos(level, resolved);
	}

	@ModifyExpressionValue(method = "getSurfaceY", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;floor(D)I"))
	private int microvoxel$followAboveSurface(int rounded) {
		return TerrainNavigation.nodeY(mob, rounded);
	}
}
