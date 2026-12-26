package dev.microvoxel.api;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.BiPredicate;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * What other mods may ask of Microvoxel. Compile against the {@code microvoxel-api} jar alone; at run time the
 * classes are those of the installed mod, so check that it is loaded before touching any of them.
 */
public final class MicrovoxelApi {
	/** Raised whenever something here changes in a way that breaks a mod compiled against an earlier version. */
	public static final int VERSION = 1;

	/** Registers a Microvoxel terrain carrier block for an external mod's base block. */
	@FunctionalInterface
	public interface CarrierRegistrar {
		Block register(ResourceLocation id, Block base, @Nullable Block drop);
	}

	@SuppressWarnings("unchecked")
	private static final BiPredicate<BlockState, BlockPos>[] EMPTY_PREDICATES = new BiPredicate[0];

	private static volatile MicrovoxelTerrain terrain;
	private static volatile MicrovoxelSnow snow;
	private static volatile CarrierRegistrar carrierRegistrar;
	private static volatile BiPredicate<BlockState, BlockPos>[] customModelPredicates = EMPTY_PREDICATES;

	private MicrovoxelApi() {
	}

	/**
	 * The terrain of quarter-block cells.
	 *
	 * @throws IllegalStateException before Microvoxel has been initialised
	 */
	public static MicrovoxelTerrain terrain() {
		MicrovoxelTerrain terrain = MicrovoxelApi.terrain;
		if (terrain == null) throw new IllegalStateException("Microvoxel has not been initialised yet");
		return terrain;
	}

	/**
	 * Deep snow, which skis sink into: see {@link MicrovoxelSnow}. Added after the first version, so check for this
	 * method before calling it if an older Microvoxel may be installed.
	 *
	 * @throws IllegalStateException before Microvoxel has been initialised
	 */
	public static MicrovoxelSnow snow() {
		MicrovoxelSnow snow = MicrovoxelApi.snow;
		if (snow == null) throw new IllegalStateException("Microvoxel has not been initialised yet");
		return snow;
	}

	/** Only for Microvoxel itself, which hands over what the API is answered by while it initialises. */
	public static void provide(MicrovoxelTerrain terrain) {
		if (MicrovoxelApi.terrain != null) throw new IllegalStateException("Microvoxel's API has already been provided");
		MicrovoxelApi.terrain = terrain;
	}

	/** Only for Microvoxel itself, as {@link #provide(MicrovoxelTerrain)}. */
	public static void provide(MicrovoxelSnow snow) {
		if (MicrovoxelApi.snow != null) throw new IllegalStateException("Microvoxel's snow has already been provided");
		MicrovoxelApi.snow = snow;
	}

	/** Only for Microvoxel itself: wires external carrier block registration. */
	public static void provideCarrierRegistrar(CarrierRegistrar registrar) {
		Objects.requireNonNull(registrar, "registrar");
		MicrovoxelApi.carrierRegistrar = registrar;
	}

	/**
	 * Registers (or returns an existing) Microvoxel terrain carrier for {@code base} at {@code id}, optionally
	 * dropping/picking as {@code drop} (or {@code base} when {@code drop} is null). Returns {@code null} if
	 * Microvoxel's carrier registrar has not been wired yet.
	 */
	@Nullable
	public static Block registerCarrier(ResourceLocation id, Block base, @Nullable Block drop) {
		CarrierRegistrar registrar = MicrovoxelApi.carrierRegistrar;
		if (registrar == null) {
			return null;
		}
		return registrar.register(id, base, drop);
	}

	/**
	 * Registers a client-side predicate identifying carrier blocks that require standard {@code BakedModel}
	 * rendering (e.g., custom dynamic overlays) instead of Sodium direct meshing.
	 */
	public static synchronized void registerCustomModelPredicate(BiPredicate<BlockState, BlockPos> predicate) {
		Objects.requireNonNull(predicate, "predicate");
		BiPredicate<BlockState, BlockPos>[] current = customModelPredicates;
		for (BiPredicate<BlockState, BlockPos> existing : current) {
			if (existing == predicate) {
				return;
			}
		}
		BiPredicate<BlockState, BlockPos>[] next = Arrays.copyOf(current, current.length + 1);
		next[current.length] = predicate;
		customModelPredicates = next;
	}

	/**
	 * Whether a carrier block with {@code baseState} at {@code pos} must bypass direct meshing and render through
	 * the standard {@code BakedModel} path. Fast-paths to {@code false} with zero allocation when no predicates are
	 * registered.
	 */
	public static boolean needsCustomModel(BlockState baseState, BlockPos pos) {
		BiPredicate<BlockState, BlockPos>[] predicates = customModelPredicates;
		if (predicates.length == 0) {
			return false;
		}
		for (BiPredicate<BlockState, BlockPos> predicate : predicates) {
			if (predicate.test(baseState, pos)) {
				return true;
			}
		}
		return false;
	}
}
