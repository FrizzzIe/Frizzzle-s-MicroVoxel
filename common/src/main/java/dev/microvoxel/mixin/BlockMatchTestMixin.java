package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import dev.microvoxel.worldgen.nether.NetherTerrain;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockMatchTest;

/** The nether's ores are in netherrack, which they ask for by identity: they are in its quarter cells as well. */
@Mixin(BlockMatchTest.class)
public class BlockMatchTestMixin {
	@Shadow
	@Final
	private Block block;

	@ModifyReturnValue(method = "test", at = @At("RETURN"))
	private boolean microvoxel$matchBase(boolean matches, BlockState state, RandomSource random) {
		return matches || NetherTerrain.is(state, block);
	}
}
