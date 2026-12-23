package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.microvoxel.worldgen.feature.QuarterTrees;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.TreeFeature;
import net.minecraft.world.level.levelgen.feature.configurations.TreeConfiguration;

/** Has the commonest trees grown round and with limbs, wherever a tree is grown; see {@link QuarterTrees}. */
@Mixin(TreeFeature.class)
public class TreeFeatureMixin {
	@Inject(method = "place(Lnet/minecraft/world/level/levelgen/feature/FeaturePlaceContext;)Z", at = @At("HEAD"), cancellable = true)
	private void microvoxel$roundTree(FeaturePlaceContext<TreeConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
		Boolean grown = QuarterTrees.place(context);
		if (grown != null) {
			cir.setReturnValue(grown);
		}
	}
}
