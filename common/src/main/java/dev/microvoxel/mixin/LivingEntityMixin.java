package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.microvoxel.terrain.block.TerrainPowderSnow;
import dev.microvoxel.entity.PlayerPosture;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntity.class)
public class LivingEntityMixin {
	//? if <1.21.5 {
	@WrapOperation(method = "handleRelativeFrictionAndCalculateMovement", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/world/level/block/Block;)Z"))
	private boolean microvoxel$climbOutOfPowder(BlockState state, Block block, Operation<Boolean> original) {
		return block == Blocks.POWDER_SNOW && TerrainPowderSnow.is(state) || original.call(state, block);
	}

	//?}

	@ModifyConstant(method = "aiStep", constant = @Constant(doubleValue = 0.003), require = 3)
	private double microvoxel$preserveSmallSwimComponents(double threshold) {
		// World-axis dead zones bend a body-relative direction when only one component is small.
		return (Object) this instanceof Player player && PlayerPosture.of(player).diving() ? 0 : threshold;
	}

	@Inject(method = "jumpFromGround", at = @At("HEAD"), cancellable = true)
	private void microvoxel$stayProne(CallbackInfo ci) {
		if ((Object) this instanceof Player player && PlayerPosture.of(player).crawling()) ci.cancel();
	}
	@Inject(method = "onClimbable", at = @At("RETURN"), cancellable = true)
	private void microvoxel$noClimbWhileDiving(CallbackInfoReturnable<Boolean> cir) {
		if ((Object) this instanceof Player player && PlayerPosture.of(player).diving()) {
			cir.setReturnValue(false);
		}
	}

	//? if >=1.21.11 {
 /*@ModifyExpressionValue(method = "jumpOutOfFluid", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isFree(DDD)Z"))
 *///?} else if >=1.21.2 {
 /*@org.spongepowered.asm.mixin.injection.Group(name = "microvoxel$fluidWallHop", min = 1, max = 1)
 @ModifyExpressionValue(method = "travelInFluid(Lnet/minecraft/world/phys/Vec3;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isFree(DDD)Z"), require = 0)
	*///?} else {
	@ModifyExpressionValue(method = "travel", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isFree(DDD)Z"))
	//?}
	private boolean microvoxel$noWorldUpWallHop(boolean free) {
		return free && !((Object) this instanceof Player player && PlayerPosture.of(player).diving());
	}
 // NeoForge adds the fluid state parameter and keeps a forwarding vanilla overload.
 // Both handlers share a group so exactly one real implementation must be patched.
 //? if >=1.21.2 && <1.21.11 {
 /*@org.spongepowered.asm.mixin.injection.Group(name = "microvoxel$fluidWallHop", min = 1, max = 1)
 @ModifyExpressionValue(method = "travelInFluid(Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/level/material/FluidState;)V", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isFree(DDD)Z"), require = 0, remap = false)
 private boolean microvoxel$noNeoForgeWallHop(boolean free) {
  return free && !((Object) this instanceof Player player && PlayerPosture.of(player).diving());
 }
 *///?}

}
