package dev.microvoxel.terrain.block;

import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import dev.microvoxel.terrain.storage.TerrainEdits;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.NetherFeatures;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;

/**
 * Nether ground finer than blocks, which does what its whole blocks do of themselves: nylium dies to netherrack
 * under a block and grows its forest when it is bonemealed, and magma burns what walks on it.
 */
public class NetherTerrainBlock extends TerrainCarrierBlock implements BonemealableBlock {
	public NetherTerrainBlock(Block base) {
		super(base, true);
	}

	private boolean nylium() {
		return base() == Blocks.CRIMSON_NYLIUM || base() == Blocks.WARPED_NYLIUM;
	}

	@Override
	public void stepOn(Level level, BlockPos pos, BlockState state, Entity entity) {
		if (base() == Blocks.MAGMA_BLOCK && !entity.isSteppingCarefully() && entity instanceof LivingEntity) {
			entity.hurt(level.damageSources().hotFloor(), 1.0F);
		}
		super.stepOn(level, pos, state, entity);
	}

	@Override
	public boolean isRandomlyTicking(BlockState state) {
		return nylium() || super.isRandomlyTicking(state);
	}

	@Override
	public void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
		super.randomTick(state, level, pos, random);
		// As vanilla's nylium, only that a block put on it is all there is to see: the netherrack keeps its shape.
		if (nylium() && TerrainFaceOcclusion.solidRender(level.getBlockState(pos.above()), level, pos.above())) {
			TerrainEdits.set(level, pos, OctantBlocks.carrierOf(Blocks.NETHERRACK).holding(state), TerrainStorage.mask(level, pos));
		}
	}

	//? if <1.21 {
	/*@Override
	public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state, boolean isClient) {
		return nylium() && level.getBlockState(pos.above()).isAir();
	}
	*///?} else {
	@Override
	public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state) {
		return nylium() && level.getBlockState(pos.above()).isAir();
	}
	//?}

	@Override
	public boolean isBonemealSuccess(Level level, RandomSource random, BlockPos pos, BlockState state) {
		return true;
	}

	@Override
	public void performBonemeal(ServerLevel level, RandomSource random, BlockPos pos, BlockState state) {
		BlockPos above = pos.above();
		if (base() == Blocks.CRIMSON_NYLIUM) {
			place(NetherFeatures.CRIMSON_FOREST_VEGETATION_BONEMEAL, level, random, above);
		} else if (base() == Blocks.WARPED_NYLIUM) {
			place(NetherFeatures.WARPED_FOREST_VEGETATION_BONEMEAL, level, random, above);
			place(NetherFeatures.NETHER_SPROUTS_BONEMEAL, level, random, above);
			if (random.nextInt(8) == 0) {
				place(NetherFeatures.TWISTING_VINES_BONEMEAL, level, random, above);
			}
		}
	}

	private static void place(ResourceKey<ConfiguredFeature<?, ?>> key, ServerLevel level, RandomSource random, BlockPos pos) {
		//? if >=1.21.2 {
		/*		Registry<ConfiguredFeature<?, ?>> registry = level.registryAccess().lookupOrThrow(Registries.CONFIGURED_FEATURE);
		registry.get(key).ifPresent(feature -> feature.value().place(level, level.getChunkSource().getGenerator(), random, pos));
		*///?} else {
		Registry<ConfiguredFeature<?, ?>> registry = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE);
		registry.getHolder(key).ifPresent(feature -> feature.value().place(level, level.getChunkSource().getGenerator(), random, pos));
		//?}
	}

	//? if >=1.21 {
	@Override
	public Type getType() {
		return Type.NEIGHBOR_SPREADER;
	}
	//?}
}
