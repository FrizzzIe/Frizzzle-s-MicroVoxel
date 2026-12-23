package dev.microvoxel.mixin.compat.sodium;

import dev.microvoxel.client.compat.SodiumShadowSplit;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Counts a mesh's vertices by its slices only, not by what of them is kept apart, see {@link SodiumShadowSplit}. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.data.BuiltSectionMeshParts", remap = false)
public class SodiumBuiltSectionMeshPartsMixin {
	@Shadow @Final private int[] vertexSegments;

	@Inject(method = "computeVertexCounts", at = @At("HEAD"), cancellable = true)
	private void microvoxel$computeVertexCounts(CallbackInfoReturnable<int[]> cir) {
		if (!SodiumShadowSplit.isSplit(vertexSegments)) return;
		int[] counts = new int[ModelQuadFacing.COUNT];
		for (int i = 0; i < SodiumShadowSplit.splitOffset(); i += 2) {
			if (vertexSegments[i] != 0) counts[vertexSegments[i + 1]] = vertexSegments[i];
		}
		cir.setReturnValue(counts);
	}
}
