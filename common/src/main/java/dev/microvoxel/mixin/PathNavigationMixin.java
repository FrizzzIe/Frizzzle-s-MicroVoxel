package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.microvoxel.entity.TerrainNavigation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PathNavigation.class)
public abstract class PathNavigationMixin {
	@Shadow @Final protected Mob mob;
	@Shadow @Final protected Level level;
	@Shadow @Nullable protected Path path;

	@Inject(method = "getGroundY", at = @At("HEAD"), cancellable = true)
	private void microvoxel$footprintGroundY(Vec3 target, CallbackInfoReturnable<Double> cir) {
		double y = TerrainNavigation.targetGroundY(mob, level, target);
		if (!Double.isNaN(y)) {
			cir.setReturnValue(y);
		}
	}

	@ModifyExpressionValue(method = "followThePath", at = @At(value = "INVOKE", target = "Ljava/lang/Math;abs(D)D", ordinal = 1))
	private double microvoxel$waypointVerticalDistance(double dy) {
		return path == null ? dy : TerrainNavigation.waypointVerticalDistance(mob, level, path.getNextNodePos(), dy);
	}

	@ModifyReturnValue(method = "isStableDestination", at = @At("RETURN"))
	private boolean microvoxel$carrierDestination(boolean stable, BlockPos pos) {
		return stable || TerrainNavigation.isStableDestination(level, pos);
	}
}
