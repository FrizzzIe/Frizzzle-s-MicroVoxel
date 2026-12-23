package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import java.util.Arrays;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;
import net.minecraft.util.CubicSpline;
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
	private List<CubicSpline<?, ?>> values;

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

	@WrapOperation(
		method = "mapAll",
		at = @At(value = "INVOKE", target = "Ljava/util/List;stream()Ljava/util/stream/Stream;")
	)
	private Stream<?> microvoxel$skipStream(List<?> instance, Operation<Stream<?>> original) {
		return null;
	}

	@WrapOperation(
		method = "mapAll",
		at = @At(value = "INVOKE", target = "Ljava/util/stream/Stream;map(Ljava/util/function/Function;)Ljava/util/stream/Stream;")
	)
	private Stream<?> microvoxel$skipMap(Stream<?> instance, Function<?, ?> mapper, Operation<Stream<?>> original) {
		return null;
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	@WrapOperation(
		method = "mapAll",
		at = @At(value = "INVOKE", target = "Ljava/util/stream/Stream;toList()Ljava/util/List;")
	)
	private List<CubicSpline<?, ?>> microvoxel$mapValues(
			Stream<?> instance,
			Operation<List<CubicSpline<?, ?>>> original,
			@Local(argsOnly = true) CubicSpline.CoordinateVisitor visitor) {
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
		return arr == null ? vals : Arrays.asList(arr);
	}
}
