package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.microvoxel.worldgen.feature.QuarterCorals;
import net.minecraft.world.level.levelgen.feature.CoralFeature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** Has the corals of a reef grown as colonies finer than blocks, whichever of vanilla's it was to be; see {@link QuarterCorals}. */
@Mixin(CoralFeature.class)
public class CoralFeatureMixin {
	@Inject(method = "place(Lnet/minecraft/world/level/levelgen/feature/FeaturePlaceContext;)Z", at = @At("HEAD"), cancellable = true)
	private void microvoxel$colony(FeaturePlaceContext<NoneFeatureConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
		Boolean grown = QuarterCorals.place(context);
		if (grown != null) {
			cir.setReturnValue(grown);
		}
	}
}
