package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import dev.microvoxel.worldgen.nether.NetherTerrain;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.BasaltColumnsFeature;
import net.minecraft.world.level.levelgen.feature.GlowstoneFeature;
import net.minecraft.world.level.levelgen.feature.HugeFungusFeature;
import net.minecraft.world.level.levelgen.feature.ReplaceBlobsFeature;
import net.minecraft.world.level.levelgen.feature.SpringFeature;
import net.minecraft.world.level.levelgen.feature.TwistingVinesFeature;
import net.minecraft.world.level.levelgen.feature.WeepingVinesFeature;

/**
 * The nether's features look for the ground they go on or into by what block it is, which its quarter cells are
 * not; they are taken for that block. What they put in place of them keeps their shape, see
 * {@link NetherTerrain#replacing}.
 */
@Mixin({ ReplaceBlobsFeature.class, HugeFungusFeature.class, WeepingVinesFeature.class, TwistingVinesFeature.class, GlowstoneFeature.class,
		BasaltColumnsFeature.class, SpringFeature.class })
public class NetherFeaturesMixin {
	@WrapOperation(method = "*", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/world/level/block/Block;)Z"),
			require = 0)
	private static boolean microvoxel$matchBase(BlockState state, Block block, Operation<Boolean> original) {
		return original.call(state, block) || NetherTerrain.is(state, block);
	}

	@WrapOperation(method = "*", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/block/state/BlockState;is(Lnet/minecraft/core/HolderSet;)Z"),
			require = 0)
	private static boolean microvoxel$matchBases(BlockState state, HolderSet<Block> blocks, Operation<Boolean> original) {
		return original.call(state, blocks) || NetherTerrain.is(state, blocks);
	}
}
