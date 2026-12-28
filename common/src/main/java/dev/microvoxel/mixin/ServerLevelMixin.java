package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.CliffSnow;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.storage.TerrainNavigationUpdates;
import dev.microvoxel.terrain.storage.TerrainReads;
import java.util.ArrayList;
import java.util.Set;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
//? if >=1.21 {
import net.minecraft.world.level.pathfinder.PathTypeCache;
//?}

/** The snow that falls while the game runs. */
@Mixin(ServerLevel.class)
public class ServerLevelMixin implements TerrainNavigationUpdates {
	//? if >=1.21 {
	@Shadow @Final private PathTypeCache pathTypesByPosCache;
	//?}
	@Shadow @Final private Set<Mob> navigatingMobs;
	@Shadow private volatile boolean isUpdatingNavigations;

	@Override
	public void microvoxel$invalidateTerrainPaths(BlockPos pos) {
		//? if >=1.21 {
		pathTypesByPosCache.invalidate(pos);
		pathTypesByPosCache.invalidate(pos.above());
		//?}
		if (navigatingMobs.isEmpty() || isUpdatingNavigations) return;
		ArrayList<PathNavigation> paths = new ArrayList<>();
		for (Mob mob : navigatingMobs) if (mob.getNavigation().shouldRecomputePath(pos)) paths.add(mob.getNavigation());
		try {
			isUpdatingNavigations = true;
			for (PathNavigation path : paths) path.recomputePath();
		} finally {
			isUpdatingNavigations = false;
		}
	}

	//? if >=1.21 {
	@Inject(method = "sendBlockUpdated", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/pathfinder/PathTypeCache;invalidate(Lnet/minecraft/core/BlockPos;)V", shift = At.Shift.AFTER))
	private void microvoxel$invalidateCarrierAbove(BlockPos pos, BlockState oldState, BlockState newState, int flags, CallbackInfo ci) {
		BlockPos above = pos.above();
		if (TerrainReads.blockState((ServerLevel) (Object) this, above).getBlock() instanceof TerrainCarrierBlock) {
			pathTypesByPosCache.invalidate(above);
		}
	}
	//?}

	//? if >=1.21 {
	@WrapOperation(method = "tickPrecipitation", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
	//?} else {
	/*@WrapOperation(method = "tickChunk", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
	*///?}
	private boolean microvoxel$snowOnOctants(ServerLevel level, BlockPos pos, BlockState state, Operation<Boolean> original) {
		if (state == Blocks.SNOW.defaultBlockState() && CliffSnow.rejectsLayer(level, pos)) return false;
		if (state == Blocks.SNOW.defaultBlockState() && OctantGround.snow(level, pos, Block.UPDATE_ALL)) {
			return true;
		}
		return original.call(level, pos, state);
	}
}
