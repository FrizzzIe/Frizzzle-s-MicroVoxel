package dev.microvoxel.mixin;

import dev.microvoxel.worldgen.MemoizingVisitor;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Memoizes {@link DensityFunctions.HolderHolder#hashCode()} and shared {@code mapAll} traversals. */
@Mixin(DensityFunctions.HolderHolder.class)
public abstract class DensityFunctionsHolderMixin {
	@Unique
	private int microvoxel$hash;

	@Inject(method = "hashCode", at = @At("HEAD"), cancellable = true)
	private void microvoxel$getHash(CallbackInfoReturnable<Integer> cir) {
		int h = this.microvoxel$hash;
		if (h != 0) {
			cir.setReturnValue(h);
		}
	}

	@Inject(method = "hashCode", at = @At("RETURN"))
	private void microvoxel$putHash(CallbackInfoReturnable<Integer> cir) {
		int h = cir.getReturnValueI();
		if (h != 0) {
			this.microvoxel$hash = h;
		}
	}

	@Inject(method = "mapAll", at = @At("HEAD"), cancellable = true)
	private void microvoxel$getMapped(DensityFunction.Visitor visitor, CallbackInfoReturnable<DensityFunction> cir) {
		if (visitor instanceof MemoizingVisitor memo) {
			DensityFunction cached = memo.get((DensityFunction) (Object) this);
			if (cached != null) {
				cir.setReturnValue(cached);
			}
		}
	}

	@Inject(method = "mapAll", at = @At("RETURN"))
	private void microvoxel$putMapped(DensityFunction.Visitor visitor, CallbackInfoReturnable<DensityFunction> cir) {
		if (visitor instanceof MemoizingVisitor memo) {
			DensityFunction mapped = cir.getReturnValue();
			if (mapped != null) {
				memo.put((DensityFunction) (Object) this, mapped);
			}
		}
	}
}
