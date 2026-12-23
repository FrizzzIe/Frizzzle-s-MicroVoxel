package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.microvoxel.worldgen.cave.QuarterDripstone;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.PointedDripstoneFeature;
import net.minecraft.world.level.levelgen.feature.configurations.PointedDripstoneConfiguration;

/** Has a point of dripstone be a small stone finer than blocks, or a few; see {@link QuarterDripstone}. */
@Mixin(PointedDripstoneFeature.class)
public class PointedDripstoneFeatureMixin {
	@Inject(method = "place(Lnet/minecraft/world/level/levelgen/feature/FeaturePlaceContext;)Z", at = @At("HEAD"), cancellable = true)
	private void microvoxel$stones(FeaturePlaceContext<PointedDripstoneConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
		Boolean grown = QuarterDripstone.pointed(context);
		if (grown != null) {
			cir.setReturnValue(grown);
		}
	}
}
