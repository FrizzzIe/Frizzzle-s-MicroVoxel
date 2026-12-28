package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.microvoxel.entity.TerrainNavigation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.NodeEvaluator;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(WalkNodeEvaluator.class)
public abstract class WalkNodeEvaluatorMixin extends NodeEvaluator {
	//? if >=1.21 {
	@Inject(method = "getPathTypeFromState", at = @At("HEAD"), cancellable = true)
	//?} else {
	/*@Inject(method = "getBlockPathTypeRaw", at = @At("HEAD"), cancellable = true)
	*///?}
	private static void microvoxel$carrierPathType(BlockGetter level, BlockPos pos, CallbackInfoReturnable<PathType> cir) {
		PathType type = TerrainNavigation.carrierPathType(level, pos);
		if (type != null) cir.setReturnValue(type);
	}

	@Inject(method = "getFloorLevel(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;)D", at = @At("HEAD"), cancellable = true)
	private static void microvoxel$floorLevel(BlockGetter level, BlockPos pos, CallbackInfoReturnable<Double> cir) {
		double y = TerrainNavigation.floorLevel(level, pos);
		if (!Double.isNaN(y)) cir.setReturnValue(y);
	}

	//? if >=1.21 {
	@ModifyReturnValue(method = "isDiagonalValid(Lnet/minecraft/world/level/pathfinder/Node;Lnet/minecraft/world/level/pathfinder/Node;Lnet/minecraft/world/level/pathfinder/Node;)Z", at = @At("RETURN"))
	private boolean microvoxel$diagonalSlope(boolean valid, Node root, @Nullable Node adj1, @Nullable Node adj2) {
		return valid || currentContext != null && TerrainNavigation.canDiagonalStepUp(mob, currentContext.level(), root, adj1, adj2);
	}
	//?} else {
	/*@ModifyReturnValue(method = "isDiagonalValid(Lnet/minecraft/world/level/pathfinder/Node;Lnet/minecraft/world/level/pathfinder/Node;Lnet/minecraft/world/level/pathfinder/Node;Lnet/minecraft/world/level/pathfinder/Node;)Z", at = @At("RETURN"))
	private boolean microvoxel$diagonalSlope(boolean valid, Node root, @Nullable Node adj1, @Nullable Node adj2, @Nullable Node diagonal) {
		return valid || level != null && diagonal != null && !diagonal.closed && diagonal.costMalus >= 0.0F
				&& TerrainNavigation.canDiagonalStepUp(mob, level, root, adj1, adj2);
	}
	*///?}

	@ModifyExpressionValue(method = "getStart", at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;floor(D)I"))
	private int microvoxel$startAboveSurface(int rounded) {
		return TerrainNavigation.nodeY(mob, rounded);
	}
}
