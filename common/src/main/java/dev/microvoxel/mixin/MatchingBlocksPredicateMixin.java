package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import net.minecraft.core.HolderSet;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/** Features that look for a list of blocks find the carriers of those blocks as well. */
@Mixin(targets = "net.minecraft.world.level.levelgen.blockpredicates.MatchingBlocksPredicate")
public class MatchingBlocksPredicateMixin {
	@Shadow
	@Final
	private HolderSet<Block> blocks;

	@ModifyReturnValue(method = "test(Lnet/minecraft/world/level/block/state/BlockState;)Z", at = @At("RETURN"))
	private boolean microvoxel$matchBase(boolean matches, BlockState state) {
		return matches || state.getBlock() instanceof TerrainCarrierBlock carrier && carrier.base().defaultBlockState().is(blocks);
	}
}
