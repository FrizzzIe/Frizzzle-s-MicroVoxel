package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterSnow;
import dev.microvoxel.terrain.geometry.QuarterVoxelShapes;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.Direction;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Position-dependent plant support and inherited carrier material tags. */
@Mixin(BlockBehaviour.BlockStateBase.class)
public abstract class BlockStateBaseMixin {
	@Shadow
	protected abstract BlockState asState();

	//? if >=1.21.2 {
	/*	@Inject(method = "isSolidRender", at = @At("HEAD"), cancellable = true)
	private void microvoxel$carrierFullCube(CallbackInfoReturnable<Boolean> cir) {
		if (asState().getBlock() instanceof TerrainCarrierBlock) cir.setReturnValue(false);
	}

	*///?} else {
	@WrapMethod(method = "isSolidRender")
	private boolean microvoxel$carrierFullCube(BlockGetter level, BlockPos pos, Operation<Boolean> original) {
		BlockState state = asState();
		if (state.getBlock() instanceof TerrainCarrierBlock && !state.getValue(TerrainCarrierBlock.SNOW)) {
			// The empty item/cache view deliberately has no occlusion shape. Snow is not on the quarter grid.
			return level != EmptyBlockGetter.INSTANCE && state.canOcclude()
					&& TerrainCarrierBlock.mask(level, pos) == QuarterMask.FULL;
		}
		return original.call(level, pos);
	}

	@WrapMethod(method = "getFaceOcclusionShape")
	private VoxelShape microvoxel$fastCarrierFaceOcclusion(BlockGetter level, BlockPos pos, Direction direction, Operation<VoxelShape> original) {
		BlockState state = asState();
		if (!(state.getBlock() instanceof TerrainCarrierBlock)) {
			return original.call(level, pos, direction);
		}
		return dev.microvoxel.terrain.block.TerrainFaceOcclusion.carrierFaceOcclusion(state, level, pos, direction);
	}

	//?}
	/** Inherit material tags, including data-pack/mod animal spawn tags; block identity stays explicit. */
	@ModifyReturnValue(method = "is(Lnet/minecraft/tags/TagKey;)Z", at = @At("RETURN"))
	private boolean microvoxel$materialTags(boolean matches, TagKey<Block> tag) {
		return matches || asState().getBlock() instanceof TerrainCarrierBlock carrier && carrier.base() != null
				&& carrier.base().defaultBlockState().is(tag);
	}

	@ModifyExpressionValue(method = "initCache", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/Block;hasDynamicShape()Z"))
	private boolean microvoxel$dynamicPlants(boolean dynamic) {
		return dynamic || OctantGround.isPlant(asState());
	}

	@WrapMethod(method = "getShape(Lnet/minecraft/world/level/BlockGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/phys/shapes/CollisionContext;)Lnet/minecraft/world/phys/shapes/VoxelShape;")
	private VoxelShape microvoxel$plantOutline(BlockGetter level, BlockPos pos, CollisionContext context, Operation<VoxelShape> original) {
		if (!OctantGround.isPlant(asState()) && !OctantGround.hangs(asState())) return original.call(level, pos, context);
		return OctantGround.outline(asState(), level, pos, () -> original.call(level, pos, context));
	}

	/**
	 * Sodium asks for the offset only of what has a way of finding it, and an azalea or a hanging vine has none: tell
	 * it they do, so they settle into ground and ceilings made of cells under it as they do in vanilla.
	 */
	@ModifyReturnValue(method = "hasOffsetFunction", at = @At("RETURN"))
	private boolean microvoxel$offsetPlants(boolean offset) {
		return offset || OctantGround.isPlant(asState()) || OctantGround.hangs(asState());
	}

	//? if >=1.21.2 {
	/*	@ModifyReturnValue(method = "getOffset", at = @At("RETURN"))
	private Vec3 microvoxel$outlineOffset(Vec3 offset, BlockPos pos) {
		return OctantGround.outlineOffset(asState(), offset);
	}

	*///?} else {
	@ModifyReturnValue(method = "getOffset", at = @At("RETURN"))
	private Vec3 microvoxel$settleOnOctants(Vec3 offset, BlockGetter level, BlockPos pos) {
		return OctantGround.settle(asState(), level, pos, offset);
	}

	//?}
	@ModifyReturnValue(method = "canSurvive", at = @At("RETURN"))
	private boolean microvoxel$surviveOnOctants(boolean survives, LevelReader level, BlockPos pos) {
		return OctantGround.canSurvive(asState(), level, pos, survives);
	}
}
