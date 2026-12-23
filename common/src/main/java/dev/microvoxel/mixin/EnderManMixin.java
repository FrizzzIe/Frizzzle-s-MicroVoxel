package dev.microvoxel.mixin;

import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import net.minecraft.world.entity.monster.EnderMan;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(EnderMan.class)
public class EnderManMixin {
	/** An enderman stores only a state, so carry ordinary material rather than an orphan geometry carrier. */
	@ModifyVariable(method = "setCarriedBlock", at = @At("HEAD"), argsOnly = true)
	private BlockState microvoxel$carryMaterial(BlockState state) {
		return state != null && state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base().defaultBlockState() : state;
	}
}
