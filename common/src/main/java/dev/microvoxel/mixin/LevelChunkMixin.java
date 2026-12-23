package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.microvoxel.terrain.storage.RockBodyEdits;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

/** Has a tilted stone be one no longer when a block that it is in is changed, by whatever changes it. */
@Mixin(LevelChunk.class)
public class LevelChunkMixin {
	@Inject(method = "setBlockState", at = @At("RETURN"))
	private void microvoxel$stoneChanged(BlockPos pos, BlockState state,
//? if >=1.21.5 {
/*int moved,
*///?} else {
boolean moved,
//?}
CallbackInfoReturnable<BlockState> cir) {
		LevelChunk chunk = (LevelChunk) (Object) this;
		if (cir.getReturnValue() != null && chunk.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()) {
			RockBodyEdits.changed(level, chunk, pos);
		}
	}
}
