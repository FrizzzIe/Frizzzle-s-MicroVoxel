package dev.microvoxel.worldgen;

import it.unimi.dsi.fastutil.objects.Reference2ObjectOpenHashMap;
import java.util.function.BiConsumer;
import java.util.function.UnaryOperator;
import net.minecraft.world.level.levelgen.DensityFunction;
import org.jetbrains.annotations.Nullable;

/**
 * Identity-memoizing {@link DensityFunction.Visitor} that prevents redundant bottom-up traversals across
 * shared subtrees in {@code NoiseRouter} DAGs.
 */
public final class MemoizingVisitor implements DensityFunction.Visitor {
	private final UnaryOperator<DensityFunction> delegate;
	@Nullable
	private final BiConsumer<DensityFunction, DensityFunction> onMapped;
	private final Reference2ObjectOpenHashMap<DensityFunction, DensityFunction> mapped = new Reference2ObjectOpenHashMap<>(512);

	public MemoizingVisitor(UnaryOperator<DensityFunction> delegate) {
		this(delegate, null);
	}

	public MemoizingVisitor(UnaryOperator<DensityFunction> delegate,
			@Nullable BiConsumer<DensityFunction, DensityFunction> onMapped) {
		this.delegate = delegate;
		this.onMapped = onMapped;
	}

	@Override
	public DensityFunction apply(DensityFunction function) {
		return delegate.apply(function);
	}

	public DensityFunction get(DensityFunction key) {
		return mapped.get(key);
	}

	public void put(DensityFunction key, DensityFunction value) {
		mapped.put(key, value);
		if (onMapped != null) {
			onMapped.accept(key, value);
		}
	}
}
