package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Arrays;
import java.util.List;
import net.minecraft.util.CubicSpline;
import net.minecraft.util.ToFloatFunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Memoizes immutable {@link CubicSpline.Multipoint#hashCode()} and replaces stream-heavy {@code mapAll}/{@code findIntervalStart}. */
@Mixin(CubicSpline.Multipoint.class)
public abstract class CubicSplineMultipointMixin {
	@Shadow
	@Final
	private ToFloatFunction<?> coordinate;

	@Shadow
	@Final
	private float[] locations;

	@Shadow
	@Final
	private List<CubicSpline<?, ?>> values;

	@Shadow
	@Final
	private float[] derivatives;

	@Shadow
	private static <C, I extends ToFloatFunction<C>> CubicSpline.Multipoint<C, I> create(
			I coordinate, float[] locations, List<CubicSpline<C, I>> values, float[] derivatives) {
		throw new AssertionError();
	}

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

	/**
	 * @author Microvoxel
	 * @reason Binary search without IntPredicate lambda allocation or Integer boxing
	 */
	@Overwrite
	private static int findIntervalStart(float[] locations, float point) {
		int low = 0;
		int len = locations.length;
		while (len > 0) {
			int half = len >>> 1;
			int mid = low + half;
			if (point < locations[mid]) {
				len = half;
			} else {
				low = mid + 1;
				len -= half + 1;
			}
		}
		return low - 1;
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	@WrapMethod(method = "mapAll")
	private CubicSpline<?, ?> microvoxel$mapAll(
			CubicSpline.CoordinateVisitor visitor,
			Operation<CubicSpline<?, ?>> original) {
		ToFloatFunction mappedCoord = (ToFloatFunction) visitor.visit(this.coordinate);
		List<CubicSpline<?, ?>> vals = this.values;
		int n = vals.size();
		CubicSpline<?, ?>[] arr = null;
		for (int i = 0; i < n; i++) {
			CubicSpline s = vals.get(i);
			CubicSpline m = s.mapAll(visitor);
			if (arr != null) {
				arr[i] = m;
			} else if (m != s) {
				arr = new CubicSpline<?, ?>[n];
				for (int j = 0; j < i; j++) {
					arr[j] = vals.get(j);
				}
				arr[i] = m;
			}
		}
		List mappedVals = arr == null ? vals : Arrays.asList(arr);
		return create(mappedCoord, this.locations, mappedVals, this.derivatives);
	}
}
