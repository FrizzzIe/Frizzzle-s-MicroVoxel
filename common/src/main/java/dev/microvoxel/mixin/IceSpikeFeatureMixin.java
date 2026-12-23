package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.microvoxel.worldgen.feature.QuarterIceSpikes;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.IceSpikeFeature;
import net.minecraft.world.level.levelgen.feature.configurations.NoneFeatureConfiguration;

/** Has the spikes of the ice spikes grown finer than blocks; see {@link QuarterIceSpikes}. */
@Mixin(IceSpikeFeature.class)
public class IceSpikeFeatureMixin {
	@Inject(method = "place(Lnet/minecraft/world/level/levelgen/feature/FeaturePlaceContext;)Z", at = @At("HEAD"), cancellable = true)
	private void microvoxel$fineSpike(FeaturePlaceContext<NoneFeatureConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
		Boolean grown = QuarterIceSpikes.place(context);
		if (grown != null) {
			cir.setReturnValue(grown);
		}
	}
}
