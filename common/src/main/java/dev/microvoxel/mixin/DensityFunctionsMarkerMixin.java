package dev.microvoxel.mixin;

import dev.microvoxel.worldgen.MemoizingVisitor;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Memoizes {@link DensityFunctions.Marker#hashCode()} and shared {@code mapAll} traversals. */
@Mixin(DensityFunctions.Marker.class)
public abstract class DensityFunctionsMarkerMixin implements DensityFunctions.MarkerOrMarked {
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

	@Override
	public DensityFunction mapAll(DensityFunction.Visitor visitor) {
		if (visitor instanceof MemoizingVisitor memo) {
			DensityFunction key = (DensityFunction) (Object) this;
			DensityFunction cached = memo.get(key);
			if (cached != null) {
				return cached;
			}
			DensityFunction mapped = visitor.apply(new DensityFunctions.Marker(this.type(), this.wrapped().mapAll(visitor)));
			memo.put(key, mapped);
			return mapped;
		}
		return visitor.apply(new DensityFunctions.Marker(this.type(), this.wrapped().mapAll(visitor)));
	}
}
