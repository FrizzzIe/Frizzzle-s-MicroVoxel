package dev.microvoxel.mixin;

import java.util.function.Function;

import org.jetbrains.annotations.Nullable;

import org.apache.commons.lang3.mutable.MutableBoolean;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.worldgen.cave.QuarterCarving;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.CarvingMask;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.carver.CarverConfiguration;
import net.minecraft.world.level.levelgen.carver.CarvingContext;
import net.minecraft.world.level.levelgen.carver.WorldCarver;

/** Has carvers treat ground of cells as the ground it is made of, and cut it in quarters. */
@Mixin(WorldCarver.class)
public abstract class WorldCarverMixin implements QuarterCarving.Carver {
	@Shadow
	protected abstract boolean carveBlock(CarvingContext context, CarverConfiguration config, ChunkAccess chunk,
			Function<BlockPos, Holder<Biome>> biomes, CarvingMask carved, BlockPos.MutableBlockPos pos, BlockPos.MutableBlockPos check,
			Aquifer aquifer, MutableBoolean surface);

	@Shadow
	protected abstract boolean canReplaceBlock(CarverConfiguration config, BlockState state);

	@Shadow
	@Nullable
	private BlockState getCarveState(CarvingContext context, CarverConfiguration config, BlockPos pos, Aquifer aquifer) {
		throw new AssertionError();
	}

	/** The tunnels, rooms and canyons are cut as finely as the ground, see {@link QuarterCarving}. */
	@Inject(method = "carveEllipsoid", at = @At("HEAD"), cancellable = true)
	private void microvoxel$carveQuarters(CarvingContext context, CarverConfiguration config, ChunkAccess chunk,
			Function<BlockPos, Holder<Biome>> biomes, Aquifer aquifer, double x, double y, double z, double horizontal, double vertical,
			CarvingMask carved, WorldCarver.CarveSkipChecker skip, CallbackInfoReturnable<Boolean> cir) {
		if (QuarterCarving.applies(this, config)) {
			cir.setReturnValue(QuarterCarving.carve(this, context, config, chunk, biomes, aquifer, x, y, z, horizontal, vertical, carved, skip));
		}
	}

	@Override
	public boolean microvoxel$carveBlock(CarvingContext context, CarverConfiguration config, ChunkAccess chunk,
			Function<BlockPos, Holder<Biome>> biomes, CarvingMask carved, BlockPos.MutableBlockPos pos, BlockPos.MutableBlockPos check,
			Aquifer aquifer, MutableBoolean surface) {
		return carveBlock(context, config, chunk, biomes, carved, pos, check, aquifer, surface);
	}

	@Override
	public boolean microvoxel$canReplace(CarverConfiguration config, BlockState state) {
		return canReplaceBlock(config, state);
	}

	@Override
	@Nullable
	public BlockState microvoxel$carveState(CarvingContext context, CarverConfiguration config, BlockPos pos, Aquifer aquifer) {
		return getCarveState(context, config, pos, aquifer);
	}

	/** A carver that cuts through grass of cells regrows the surface on the dirt it lays bare, as it does for whole blocks. */
	@WrapOperation(method = "carveBlock", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/world/level/block/Block;)Z"))
	private boolean microvoxel$matchBase(BlockState state, Block block, Operation<Boolean> original) {
		return original.call(state, block) || state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.base() == block;
	}
}
