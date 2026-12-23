package dev.microvoxel.mixin;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;

import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.worldgen.CompiledCellDensity;
import dev.microvoxel.worldgen.CornerSliceCache;
import dev.microvoxel.worldgen.surface.ErodedDensity;
import dev.microvoxel.worldgen.MemoizingVisitor;
import dev.microvoxel.worldgen.OctantFill;
import dev.microvoxel.worldgen.OctantNoiseChunk;
import dev.microvoxel.worldgen.PreliminarySurfaceAccess;
import dev.microvoxel.worldgen.PreliminarySurfaceCache;
import dev.microvoxel.worldgen.TerrainRecovery;
import dev.microvoxel.worldgen.cliff.CliffDensity;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.microvoxel.Microvoxel;
import it.unimi.dsi.fastutil.longs.Long2IntMap;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.Redirect;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ColumnPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;

@Mixin(NoiseChunk.class)
public class NoiseChunkMixin implements OctantNoiseChunk {
	@Unique
	@Nullable
	private OctantFill microvoxel$fill;
	@Unique
	@Nullable
	private OctantFill.Pending microvoxel$pendingFill;
	@Unique
	@Nullable
	private ErodedDensity.Field microvoxel$erosion;

	// Before the router is wrapped, which is the first time anything is.
	@Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/NoiseRouter;"))
	private void microvoxel$createErosion(CallbackInfo info, @Local(argsOnly = true) RandomState random, @Local(argsOnly = true) NoiseSettings noise,
			@Local(argsOnly = true) NoiseGeneratorSettings settings) {
		this.microvoxel$oreVeinsEnabled = settings.oreVeinsEnabled();
		// The gullies are worn into the overworld's ground, not into terrain such as the nether's.
		if (OctantBlocks.isTerrain(settings.defaultBlock().getBlock())) {
			long seed = random.getOrCreateRandomFactory(Microvoxel.randomId("macro_erosion")).fromHashOf("gullies").nextLong();
			microvoxel$erosion = ErodedDensity.field(random, seed, noise.minY(), noise.height(), settings.seaLevel());
		}
		if (this.blender == Blender.empty() && microvoxel$isBeardifierEmpty(this.beardifier)) {
			NoiseSettings full = settings.noiseSettings();
			CornerSliceCache cache = ((PreliminarySurfaceAccess) (Object) random).microvoxel$cornerSliceCache(
					full.minY(), full.height(), this.cellWidth, this.cellHeight,
					this.microvoxel$erosion != null, settings.seaLevel(), TerrainRecovery.settings());
			if (cache.supportsBitmask()) {
				this.microvoxel$cornerCache = cache;
				this.microvoxel$interpIds = new int[16];
				Arrays.fill(this.microvoxel$interpIds, -1);
			}
		}
	}

	@ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/NoiseRouter;"))
	private NoiseRouter microvoxel$captureVeinToggle(NoiseRouter router) {
		DensityFunction vt = router.veinToggle();
		if (vt instanceof NoiseInterpolatorAccessor acc) {
			this.microvoxel$veinToggle = acc;
		}
		return router;
	}

	@Shadow @Final private Map<DensityFunction, DensityFunction> wrapped;
	@Shadow @Final private List<NoiseChunk.NoiseInterpolator> interpolators;
	//? if >=1.21.9 {
	/*@Shadow @Final private Long2IntMap preliminarySurfaceLevelCache;
	@Shadow @Final private DensityFunction preliminarySurfaceLevel;
	*///?} else {
	@Shadow @Final private NoiseSettings noiseSettings;
	@Shadow @Final private Long2IntMap preliminarySurfaceLevel;
	@Shadow @Final private DensityFunction initialDensityNoJaggedness;
	//?}
	@Shadow @Final private Blender blender;
	@Shadow @Final private DensityFunctions.BeardifierOrMarker beardifier;
	@Shadow @Final int cellCountXZ;
	@Shadow @Final public int cellCountY;
	@Shadow @Final int cellNoiseMinY;
	@Shadow @Final int cellWidth;
	@Shadow @Final int cellHeight;
	@Shadow @Final private int firstCellX;
	@Shadow @Final private int firstCellZ;
	@Shadow private int cellStartBlockX;
	@Shadow int cellStartBlockY;
	@Shadow private int cellStartBlockZ;
	@Shadow int inCellX;
	@Shadow int inCellY;
	@Shadow int inCellZ;
	@Shadow long interpolationCounter;
	@Shadow long arrayInterpolationCounter;
	@Shadow @Final private DensityFunction.ContextProvider sliceFillingContextProvider;
	@Shadow
	private DensityFunction wrapNew(DensityFunction function) {
		throw new AssertionError();
	}

	@Unique
	@Nullable
	private MemoizingVisitor microvoxel$visitor;
	@Unique
	@Nullable
	private PreliminarySurfaceCache microvoxel$sharedPreliminary;
	@Unique
	@Nullable
	private CornerSliceCache microvoxel$cornerCache;
	@Unique
	private int @Nullable [] microvoxel$interpIds;
	@Unique
	@Nullable
	private NoiseInterpolatorAccessor microvoxel$veinToggle;
	@Unique
	private boolean microvoxel$oreVeinsEnabled;
	@Unique
	@Nullable
	private DensityFunction microvoxel$finalNoiseFiller;
	@Unique
	private boolean microvoxel$compiledFinalChecked;
	@Unique
	@Nullable
	private CompiledCellDensity microvoxel$compiledFinal;
	@Unique
	@Nullable
	private ChunkAccess microvoxel$chunk;

	@Unique
	private MemoizingVisitor microvoxel$visitor() {
		MemoizingVisitor visitor = this.microvoxel$visitor;
		if (visitor == null) {
			visitor = new MemoizingVisitor(this::microvoxel$wrapDirect, this::microvoxel$onMapped);
			this.microvoxel$visitor = visitor;
		}
		return visitor;
	}

	@Unique
	private void microvoxel$onMapped(DensityFunction key, DensityFunction mapped) {
		CornerSliceCache cache = this.microvoxel$cornerCache;
		if (cache == null || !(mapped instanceof NoiseChunk.NoiseInterpolator)) {
			return;
		}
		List<NoiseChunk.NoiseInterpolator> list = this.interpolators;
		int idx = -1;
		for (int i = list.size() - 1; i >= 0; i--) {
			if (list.get(i) == mapped) {
				idx = i;
				break;
			}
		}
		if (idx < 0) {
			return;
		}
		int[] ids = this.microvoxel$interpIds;
		if (idx >= ids.length) {
			int oldLen = ids.length;
			ids = Arrays.copyOf(ids, Math.max(oldLen * 2, idx + 1));
			Arrays.fill(ids, oldLen, ids.length, -1);
			this.microvoxel$interpIds = ids;
		}
		if (ids[idx] < 0) {
			ids[idx] = cache.internInterpolator(key);
		}
	}

	@Unique
	private DensityFunction microvoxel$wrapDirect(DensityFunction function) {
		if (function instanceof DensityFunctions.BeardifierOrMarker && microvoxel$isBeardifierEmpty(this.beardifier)) {
			return DensityFunctions.zero();
		}
		if (function instanceof DensityFunctions.TwoArgumentSimpleFunction two
				&& two.type() == DensityFunctions.TwoArgumentSimpleFunction.Type.ADD) {
			DensityFunction a1 = two.argument1();
			DensityFunction a2 = two.argument2();
			if (a1.minValue() == 0.0 && a1.maxValue() == 0.0) {
				return a2;
			}
			if (a2.minValue() == 0.0 && a2.maxValue() == 0.0) {
				return a1;
			}
		}
		function = ErodedDensity.interpolated(function, this.microvoxel$erosion);
		DensityFunction cached = this.wrapped.get(function);
		if (cached == null) {
			cached = this.wrapNew(function);
			this.wrapped.put(function, cached);
		}
		return cached;
	}

	@Unique
	private static boolean microvoxel$isBeardifierEmpty(DensityFunctions.BeardifierOrMarker beardifier) {
		if (beardifier instanceof Enum<?>) {
			return true;
		}
		if (beardifier instanceof Beardifier b) {
			BeardifierAccessor accessor = (BeardifierAccessor) b;
			//? if >=1.21.9 {
			/*return accessor.microvoxel$pieces().isEmpty() && accessor.microvoxel$junctions().isEmpty();
			*///?} else {
			return !accessor.microvoxel$pieces().hasNext() && !accessor.microvoxel$junctions().hasNext();
			//?}
		}
		return false;
	}

	@Redirect(method = "<init>", at = @At(value = "NEW", target = "()Ljava/util/HashMap;", ordinal = 0))
	private HashMap<?, ?> microvoxel$initWrappedMap() {
		return new HashMap<>(1024);
	}

	@Unique
	private Long2IntMap microvoxel$preliminaryMap() {
		//? if >=1.21.9 {
		/*return this.preliminarySurfaceLevelCache;
		*///?} else {
		return this.preliminarySurfaceLevel;
		//?}
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void microvoxel$initSharedCaches(CallbackInfo info, @Local(argsOnly = true) RandomState random, @Local(argsOnly = true) NoiseSettings noise) {
		microvoxel$preliminaryMap().defaultReturnValue(Integer.MIN_VALUE);
		if (this.blender == Blender.empty() && microvoxel$isBeardifierEmpty(this.beardifier)) {
			this.microvoxel$sharedPreliminary = ((PreliminarySurfaceAccess) (Object) random).microvoxel$preliminaryCache(
					noise.minY(),
					noise.height(),
					this.cellHeight,
					this.microvoxel$erosion != null,
					TerrainRecovery.settings());
		}
	}

	@ModifyArg(
		method = "<init>",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/NoiseRouter;"),
		index = 0
	)
	private DensityFunction.Visitor microvoxel$memoizeRouterMap(DensityFunction.Visitor original) {
		return microvoxel$visitor();
	}

	@ModifyArg(
		method = "<init>",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/DensityFunction;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/DensityFunction;"),
		index = 0
	)
	private DensityFunction.Visitor microvoxel$memoizeFinalMap(DensityFunction.Visitor original) {
		return microvoxel$visitor();
	}

	@ModifyArg(
		method = "cachedClimateSampler",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/DensityFunction;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/DensityFunction;"),
		index = 0
	)
	private DensityFunction.Visitor microvoxel$memoizeClimateMap(DensityFunction.Visitor original) {
		return microvoxel$visitor();
	}

	/**
	 * @author Microvoxel
	 * @reason Direct HashMap lookup without this::wrapNew lambda or CallbackInfoReturnable allocation
	 */
	@Overwrite
	public DensityFunction wrap(DensityFunction function) {
		return microvoxel$wrapDirect(function);
	}

	/**
	 * @author Microvoxel
	 * @reason Share preliminary surface lookups across chunks and avoid Long2IntFunction lambda allocation
	 */
	@Overwrite
	public int preliminarySurfaceLevel(int x, int z) {
		int qx = QuartPos.toBlock(QuartPos.fromBlock(x));
		int qz = QuartPos.toBlock(QuartPos.fromBlock(z));
		long key = ColumnPos.asLong(qx, qz);
		Long2IntMap localMap = microvoxel$preliminaryMap();
		int local = localMap.get(key);
		if (local != Integer.MIN_VALUE) {
			return local;
		}
		PreliminarySurfaceCache shared = this.microvoxel$sharedPreliminary;
		if (shared != null) {
			int cached = shared.get(key);
			if (cached != PreliminarySurfaceCache.MISS) {
				localMap.put(key, cached);
				return cached;
			}
		}
		int computed = microvoxel$computePreliminary(qx, qz);
		if (shared != null) {
			shared.put(key, computed);
		}
		localMap.put(key, computed);
		return computed;
	}

	/**
	 * @author Microvoxel
	 * @reason Reuse mutable FunctionContext across vertical scan
	 */
	@Overwrite
	private int computePreliminarySurfaceLevel(long pos) {
		return microvoxel$computePreliminary(ColumnPos.getX(pos), ColumnPos.getZ(pos));
	}

	@Unique
	private int microvoxel$computePreliminary(int x, int z) {
		//? if >=1.21.9 {
		/*return net.minecraft.util.Mth.floor(this.preliminarySurfaceLevel.compute(new DensityFunction.SinglePointContext(x, 0, z)));
		*///?} else {
		int minY = this.noiseSettings.minY();
		int maxY = minY + this.noiseSettings.height();
		CliffDensity.MutableBlockContext ctx = new CliffDensity.MutableBlockContext();
		DensityFunction density = this.initialDensityNoJaggedness;
		int step = this.cellHeight;
		for (int y = maxY; y >= minY; y -= step) {
			if (density.compute(ctx.set(x, y, z)) > 0.390625) {
				return y;
			}
		}
		return Integer.MAX_VALUE;
		//?}
	}

	/**
	 * @author Microvoxel
	 * @reason Indexed loop avoids ArrayList.forEach and Consumer lambda allocations
	 */
	@Overwrite
	public void updateForY(int blockY, double qy) {
		this.inCellY = blockY - this.cellStartBlockY;
		List<NoiseChunk.NoiseInterpolator> list = this.interpolators;
		for (int i = 0, n = list.size(); i < n; i++) {
			((NoiseInterpolatorAccessor) (Object) list.get(i)).microvoxel$updateForY(qy);
		}
	}

	/**
	 * @author Microvoxel
	 * @reason Indexed loop avoids ArrayList.forEach and Consumer lambda allocations
	 */
	@Overwrite
	public void updateForX(int blockX, double qx) {
		this.inCellX = blockX - this.cellStartBlockX;
		List<NoiseChunk.NoiseInterpolator> list = this.interpolators;
		for (int i = 0, n = list.size(); i < n; i++) {
			((NoiseInterpolatorAccessor) (Object) list.get(i)).microvoxel$updateForX(qx);
		}
	}

	/**
	 * @author Microvoxel
	 * @reason Indexed loop avoids ArrayList.forEach and Consumer lambda allocations
	 */
	@Overwrite
	public void updateForZ(int blockZ, double qz) {
		this.inCellZ = blockZ - this.cellStartBlockZ;
		this.interpolationCounter++;
		List<NoiseChunk.NoiseInterpolator> list = this.interpolators;
		for (int i = 0, n = list.size(); i < n; i++) {
			((NoiseInterpolatorAccessor) (Object) list.get(i)).microvoxel$updateForZ(qz);
		}
	}

	/**
	 * @author Microvoxel
	 * @reason Reuse cached interpolator corner slices across adjacent chunks and passage column samplers
	 */
	@Overwrite
	private void fillSlice(boolean isSlice0, int startX) {
		this.cellStartBlockX = startX * this.cellWidth;
		this.inCellX = 0;
		CornerSliceCache cache = this.microvoxel$cornerCache;
		int[] ids = this.microvoxel$interpIds;
		List<NoiseChunk.NoiseInterpolator> list = this.interpolators;
		int interpCount = list.size();
		int bitOff = cache != null ? this.cellNoiseMinY - cache.worldMinCellY() : -1;
		int len = this.cellCountY + 1;
		boolean useCache = cache != null && ids != null && bitOff >= 0 && bitOff + len <= cache.worldSlots();
		int wx = this.cellStartBlockX;
		for (int z = 0; z < this.cellCountXZ + 1; z++) {
			int cellZ = this.firstCellZ + z;
			int wz = cellZ * this.cellWidth;
			this.cellStartBlockZ = wz;
			this.inCellZ = 0;
			this.arrayInterpolationCounter++;
			for (int i = 0; i < interpCount; i++) {
				NoiseChunk.NoiseInterpolator interp = list.get(i);
				NoiseInterpolatorAccessor acc = (NoiseInterpolatorAccessor) (Object) interp;
				double[] slice = (isSlice0 ? acc.microvoxel$slice0() : acc.microvoxel$slice1())[z];
				int id = useCache && i < ids.length ? ids[i] : -1;
				if (id >= 0 && cache.get(id, wx, wz, bitOff, len, slice)) {
					continue;
				}
				interp.fillArray(slice, this.sliceFillingContextProvider);
				if (id >= 0) {
					cache.put(id, wx, wz, bitOff, len, slice);
				}
			}
		}
		this.arrayInterpolationCounter++;
	}

	/**
	 * @author Microvoxel
	 * @reason Indexed loop avoids ArrayList.forEach and Consumer lambda allocations
	 */
	@Overwrite
	public void swapSlices() {
		List<NoiseChunk.NoiseInterpolator> list = this.interpolators;
		for (int i = 0, n = list.size(); i < n; i++) {
			((NoiseInterpolatorAccessor) (Object) list.get(i)).microvoxel$swapSlices();
		}
	}

	// The preliminary surface is found from this, and is to be where the moved ground is.
//? if >=1.21.9 {
/*	@ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;preliminarySurfaceLevel()Lnet/minecraft/world/level/levelgen/DensityFunction;"))
	private DensityFunction microvoxel$erodeSurface(DensityFunction initial) {
		return ErodedDensity.surfaceHeight(initial, microvoxel$erosion);
	}

*///?} else {
	@ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;initialDensityWithoutJaggedness()Lnet/minecraft/world/level/levelgen/DensityFunction;"))
	private DensityFunction microvoxel$erodeSurface(DensityFunction initial) {
		return ErodedDensity.moved(initial, microvoxel$erosion);
	}

//?}

	// The only DensityFunction.mapAll in the constructor is the one wrapping the final density.
	@ModifyExpressionValue(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/DensityFunction;mapAll(Lnet/minecraft/world/level/levelgen/DensityFunction$Visitor;)Lnet/minecraft/world/level/levelgen/DensityFunction;"))
	private DensityFunction microvoxel$createFill(DensityFunction finalDensity, @Local(argsOnly = true) NoiseGeneratorSettings settings,
			@Local(argsOnly = true) RandomState random) {
		if (finalDensity instanceof NoiseChunk.CacheAllInCell cache) {
			this.microvoxel$finalNoiseFiller = cache.noiseFiller;
		}
		long seed = random.getOrCreateRandomFactory(Microvoxel.randomId("cliff_geology")).fromHashOf("provinces").nextLong();
		microvoxel$pendingFill = OctantFill.defer((NoiseChunk) (Object) this, finalDensity, settings.defaultBlock(), seed,
				microvoxel$isBeardifierEmpty(this.beardifier));
		return finalDensity;
	}

	@Shadow
	@Final
	private List<NoiseChunk.CacheAllInCell> cellCaches;

	@Unique
	private boolean microvoxel$skipCaches;

	@WrapOperation(
		method = "selectCellYZ",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/DensityFunction;fillArray([DLnet/minecraft/world/level/levelgen/DensityFunction$ContextProvider;)V")
	)
	private void microvoxel$maybeSkipCellCaches(
			DensityFunction filler,
			double[] values,
			DensityFunction.ContextProvider context,
			Operation<Void> original) {
		if (!microvoxel$skipCaches || cellCaches.size() != 1) {
			original.call(filler, values, context);
		}
	}

	@Override
	public void microvoxel$selectInterpolators(int cellY, int cellZ) {
		microvoxel$skipCaches = true;
		try {
			((NoiseChunk) (Object) this).selectCellYZ(cellY, cellZ);
		} finally {
			microvoxel$skipCaches = false;
		}
	}

	@Override
	public void microvoxel$setChunk(@Nullable ChunkAccess chunk) {
		this.microvoxel$chunk = chunk;
		if (chunk != null && this.microvoxel$erosion != null && this.cellCountXZ > 1) {
			this.microvoxel$erosion.prefetchChunk(this.firstCellX * this.cellWidth, this.firstCellZ * this.cellWidth,
					this.cellCountXZ, this.cellWidth);
		}
	}

	@Override
	@Nullable
	public ChunkAccess microvoxel$chunk() {
		return this.microvoxel$chunk;
	}

	@Override
	public OctantFill microvoxel$fill() {
		if (microvoxel$pendingFill != null) {
			microvoxel$fill = microvoxel$pendingFill.create();
			microvoxel$pendingFill = null;
		}
		return microvoxel$fill;
	}

	@Override
	public boolean microvoxel$isSolidRockCell(int cellY, int cellZ) {
		if (!this.microvoxel$compiledFinalChecked) {
			this.microvoxel$compiledFinalChecked = true;
			if (this.microvoxel$finalNoiseFiller != null && microvoxel$isBeardifierEmpty(this.beardifier)) {
				this.microvoxel$compiledFinal = CompiledCellDensity.compile(this.microvoxel$finalNoiseFiller);
			}
		}
		CompiledCellDensity comp = this.microvoxel$compiledFinal;
		if (comp == null) {
			return false;
		}
		comp.loadSlice(cellY, cellZ);
		if (!comp.isStrictlyPositiveUnitCell()) {
			return false;
		}
		if (this.microvoxel$oreVeinsEnabled) {
			NoiseInterpolatorAccessor vt = this.microvoxel$veinToggle;
			if (vt == null) {
				return false;
			}
			double[][] s0 = vt.microvoxel$slice0();
			double[][] s1 = vt.microvoxel$slice1();
			double[] s0z0 = s0[cellZ], s0z1 = s0[cellZ + 1];
			double[] s1z0 = s1[cellZ], s1z1 = s1[cellZ + 1];
			// OreVeinifier triggers only when |veinToggle| >= 0.4; convex hull of 8 corners bounds the cell.
			if (Math.abs(s0z0[cellY]) >= 0.4 || Math.abs(s1z0[cellY]) >= 0.4
					|| Math.abs(s0z0[cellY + 1]) >= 0.4 || Math.abs(s1z0[cellY + 1]) >= 0.4
					|| Math.abs(s0z1[cellY]) >= 0.4 || Math.abs(s1z1[cellY]) >= 0.4
					|| Math.abs(s0z1[cellY + 1]) >= 0.4 || Math.abs(s1z1[cellY + 1]) >= 0.4) {
				return false;
			}
		}
		return true;
	}
}
