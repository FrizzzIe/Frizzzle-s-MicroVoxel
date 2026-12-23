package dev.microvoxel.mixin;

import dev.microvoxel.worldgen.MemoizingVisitor;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import org.spongepowered.asm.mixin.Mixin;

/** Memoizes {@code mapAll} traversals across {@code NoiseChunk}'s {@code MarkerOrMarked} wrappers. */
@Mixin(targets = {
	"net.minecraft.world.level.levelgen.NoiseChunk$NoiseInterpolator",
	"net.minecraft.world.level.levelgen.NoiseChunk$FlatCache",
	"net.minecraft.world.level.levelgen.NoiseChunk$Cache2D",
	"net.minecraft.world.level.levelgen.NoiseChunk$CacheOnce",
	"net.minecraft.world.level.levelgen.NoiseChunk$CacheAllInCell"
})
public abstract class NoiseChunkMarkerMixin implements DensityFunctions.MarkerOrMarked {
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
