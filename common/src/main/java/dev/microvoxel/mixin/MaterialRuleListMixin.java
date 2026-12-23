//? if <1.21.2 {
package dev.microvoxel.mixin;

import java.util.List;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.material.MaterialRuleList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Replaces per-block {@code ImmutableList.iterator()} allocation in {@link MaterialRuleList#calculate}
 * with an indexed loop over a cached array.
 */
@Mixin(MaterialRuleList.class)
public class MaterialRuleListMixin {
	@Shadow
	@Final
	private List<NoiseChunk.BlockStateFiller> materialRuleList;

	@Unique
	private NoiseChunk.BlockStateFiller[] microvoxel$fillers;

	@Inject(method = "<init>", at = @At("TAIL"))
	private void microvoxel$cacheArray(CallbackInfo ci) {
		this.microvoxel$fillers = this.materialRuleList.toArray(NoiseChunk.BlockStateFiller[]::new);
	}

	/**
	 * @author Microvoxel
	 * @reason Avoid per-block iterator allocation on every sample in chunk generation
	 */
	@Overwrite
	public BlockState calculate(DensityFunction.FunctionContext context) {
		NoiseChunk.BlockStateFiller[] fillers = this.microvoxel$fillers;
		for (int i = 0; i < fillers.length; i++) {
			BlockState state = fillers[i].calculate(context);
			if (state != null) {
				return state;
			}
		}
		return null;
	}
}
//?}
