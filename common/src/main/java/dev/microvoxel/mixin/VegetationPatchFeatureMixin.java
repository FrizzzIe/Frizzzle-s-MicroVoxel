package dev.microvoxel.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.microvoxel.worldgen.cave.QuarterLush;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.VegetationPatchFeature;
import net.minecraft.world.level.levelgen.feature.configurations.VegetationPatchConfiguration;

/** Has the moss and the clay of a lush cave lie on ground made of cells; see {@link QuarterLush}. */
@Mixin(VegetationPatchFeature.class)
public class VegetationPatchFeatureMixin {
	@Inject(method = "place(Lnet/minecraft/world/level/levelgen/feature/FeaturePlaceContext;)Z", at = @At("HEAD"), cancellable = true)
	private void microvoxel$patch(FeaturePlaceContext<VegetationPatchConfiguration> context, CallbackInfoReturnable<Boolean> cir) {
		Boolean laid = QuarterLush.patch((VegetationPatchFeature) (Object) this, context);
		if (laid != null) {
			cir.setReturnValue(laid);
		}
	}
}
