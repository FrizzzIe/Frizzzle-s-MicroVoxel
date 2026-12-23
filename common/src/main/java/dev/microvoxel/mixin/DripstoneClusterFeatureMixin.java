package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.microvoxel.worldgen.cave.QuarterDripstone;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.DripstoneClusterFeature;
import net.minecraft.world.level.levelgen.feature.configurations.DripstoneClusterConfiguration;

/** Has the clusters of a dripstone cave be of stones finer than blocks; see {@link QuarterDripstone}. */
@Mixin(DripstoneClusterFeature.class)
public class DripstoneClusterFeatureMixin {
	@Inject(method = "place(Lnet/minecraft/world/level/levelgen/feature/FeaturePlaceContext;)Z", at = @At("HEAD"), cancellable = true)
	private void microvoxel$stones(FeaturePlaceContext<DripstoneClusterConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
		Boolean grown = QuarterDripstone.cluster(context);
		if (grown != null) {
			cir.setReturnValue(grown);
		}
	}
}
