package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.microvoxel.worldgen.cave.QuarterDripstone;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.LargeDripstoneFeature;
import net.minecraft.world.level.levelgen.feature.configurations.LargeDripstoneConfiguration;

/** Has the great cones of a dripstone cave be stones finer than blocks, with others about them; see {@link QuarterDripstone}. */
@Mixin(LargeDripstoneFeature.class)
public class LargeDripstoneFeatureMixin {
	@Inject(method = "place(Lnet/minecraft/world/level/levelgen/feature/FeaturePlaceContext;)Z", at = @At("HEAD"), cancellable = true)
	private void microvoxel$stones(FeaturePlaceContext<LargeDripstoneConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
		Boolean grown = QuarterDripstone.large(context);
		if (grown != null) {
			cir.setReturnValue(grown);
		}
	}
}
