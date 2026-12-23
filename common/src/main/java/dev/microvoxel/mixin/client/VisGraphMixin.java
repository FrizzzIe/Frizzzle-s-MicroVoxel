package dev.microvoxel.mixin.client;

import java.util.BitSet;
import dev.microvoxel.client.model.CarrierVisGraph;
import net.minecraft.client.renderer.chunk.VisGraph;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Enables directed airtight face occlusion culling for terrain carriers in both vanilla and Sodium builds. */
@Mixin(VisGraph.class)
public class VisGraphMixin implements CarrierVisGraph {
	@Shadow @Final private BitSet bitSet;
	@Shadow @Final private static int[] INDEX_OF_EDGES;
	@Shadow private int empty;

	@Unique private byte @Nullable [] microvoxel$sealed;
	@Unique private int microvoxel$sealedCount;

	@Unique
	private static int microvoxel$index(BlockPos pos) {
		return (pos.getX() & 15) | ((pos.getZ() & 15) << 4) | ((pos.getY() & 15) << 8);
	}

	@Inject(method = "setOpaque", at = @At("HEAD"), cancellable = true)
	private void microvoxel$dedupeOpaque(BlockPos pos, CallbackInfo ci) {
		if (bitSet.get(microvoxel$index(pos))) {
			ci.cancel();
		}
	}

	@Override
	public void microvoxel$sealFaces(BlockPos pos, int faceBits) {
		int bits = faceBits & 0x3F;
		if (bits == 0) {
			return;
		}
		int idx = microvoxel$index(pos);
		if (bitSet.get(idx)) {
			return;
		}
		// If at least 5 of 6 outer faces are completely solid, no pair of distinct faces can ever connect through it.
		if (Integer.bitCount(bits) >= 5) {
			bitSet.set(idx, true);
			empty--;
			return;
		}
		if (microvoxel$sealed == null) {
			microvoxel$sealed = new byte[4096];
		}
		if (microvoxel$sealed[idx] == 0) {
			microvoxel$sealedCount++;
		}
		microvoxel$sealed[idx] |= (byte) bits;
	}

	@Inject(method = "resolve", at = @At("HEAD"), cancellable = true)
	private void microvoxel$resolveDirected(CallbackInfoReturnable<VisibilitySet> cir) {
		if (microvoxel$sealed != null) {
			cir.setReturnValue(CarrierVisGraph.resolveDirected(bitSet, empty, microvoxel$sealed, microvoxel$sealedCount, INDEX_OF_EDGES));
		}
	}
}
