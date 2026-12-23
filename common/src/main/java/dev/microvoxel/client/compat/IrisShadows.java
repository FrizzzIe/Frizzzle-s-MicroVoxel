package dev.microvoxel.client.compat;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import dev.microvoxel.Microvoxel;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.minecraft.world.level.block.state.BlockState;

/** What Microvoxel asks of Iris, which it is not built against: whether shadows are drawn, and how blocks are told. */
public final class IrisShadows {
	private static final Object API;
	private static final MethodHandle SHADER_PACK_IN_USE, RENDERING_SHADOWS, BLOCK_IDS, SET_DATA, IGNORE_MID_BLOCK;
	private static final Object SETTINGS;

	static {
		Object api = null, settings = null;
		MethodHandle inUse = null, shadows = null, ids = null, data = null, midBlock = null;
		try {
			MethodHandles.Lookup lookup = MethodHandles.publicLookup();
			Class<?> apiClass = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
			api = apiClass.getMethod("getInstance").invoke(null);
			inUse = lookup.findVirtual(apiClass, "isShaderPackInUse", MethodType.methodType(boolean.class))
					.asType(MethodType.methodType(boolean.class, Object.class));
			shadows = lookup.findVirtual(apiClass, "isRenderingShadowPass", MethodType.methodType(boolean.class))
					.asType(MethodType.methodType(boolean.class, Object.class));
			Class<?> settingsClass = Class.forName("net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings");
			settings = settingsClass.getField("INSTANCE").get(null);
			ids = lookup.findVirtual(settingsClass, "getBlockStateIds", MethodType.methodType(Object2IntMap.class))
					.asType(MethodType.methodType(Object2IntMap.class, Object.class));
			Class<?> vertex = Class.forName("net.irisshaders.iris.vertices.sodium.terrain.ChunkVertexExtension");
			data = lookup.findVirtual(vertex, "iris$setData", MethodType.methodType(void.class,
					byte.class, byte.class, int.class, int.class, int.class, int.class))
					.asType(MethodType.methodType(void.class, Object.class, byte.class, byte.class, int.class, int.class, int.class, int.class));
			midBlock = lookup.findVirtual(vertex, "iris$ignoresMidBlock", MethodType.methodType(void.class, boolean.class))
					.asType(MethodType.methodType(void.class, Object.class, boolean.class));
		} catch (ClassNotFoundException absent) {
			api = null;
		} catch (ReflectiveOperationException | RuntimeException | LinkageError changed) {
			Microvoxel.LOGGER.warn("Iris is not as Microvoxel knows it; quarter terrain casts its full shadow", changed);
			api = null;
		}
		API = api;
		SETTINGS = settings;
		SHADER_PACK_IN_USE = api == null ? null : inUse;
		RENDERING_SHADOWS = api == null ? null : shadows;
		BLOCK_IDS = api == null ? null : ids;
		SET_DATA = api == null ? null : data;
		IGNORE_MID_BLOCK = api == null ? null : midBlock;
	}

	private IrisShadows() {}

	/** Whether a shader pack is drawing, which is when there is a shadow map at all. */
	public static boolean shaderPackInUse() {
		if (API == null) return false;
		try {
			return (boolean) SHADER_PACK_IN_USE.invokeExact(API);
		} catch (Throwable failed) {
			return false;
		}
	}

	public static boolean renderingShadows() {
		if (API == null) return false;
		try {
			return (boolean) RENDERING_SHADOWS.invokeExact(API);
		} catch (Throwable failed) {
			return false;
		}
	}

	/** The shader pack's block-state ID map for one-shot batch lookups, or null if unavailable. */
	@SuppressWarnings("unchecked")
	public static Object2IntMap<BlockState> blockIds() {
		if (API == null) return null;
		try {
			return (Object2IntMap<BlockState>) BLOCK_IDS.invokeExact(SETTINGS);
		} catch (Throwable failed) {
			return null;
		}
	}

	/** The id the shader pack has for the state, or -1. */
	public static int blockId(BlockState state) {
		Object2IntMap<BlockState> ids = blockIds();
		return ids == null ? -1 : ids.getOrDefault(state, -1);
	}

	/** Tells the shader pack what block a vertex that Microvoxel makes itself is of, as Iris does for its own. */
	public static void tag(Object vertex, int blockId, int x, int y, int z) {
		if (API == null) return;
		try {
			SET_DATA.invokeExact(vertex, (byte) 0, (byte) 0, blockId, x, y, z);
			IGNORE_MID_BLOCK.invokeExact(vertex, true);
		} catch (Throwable failed) {
			// The vertex is drawn as if of no block in particular.
		}
	}

	/** Tags a direct-meshed terrain vertex with emission, block ID and local coordinates, keeping mid-block active for shaders. */
	public static void tagTerrain(Object vertex, byte emission, byte renderType, int blockId, int x, int y, int z) {
		if (API == null) return;
		try {
			SET_DATA.invokeExact(vertex, emission, renderType, blockId, x, y, z);
			IGNORE_MID_BLOCK.invokeExact(vertex, false);
		} catch (Throwable failed) {
			// Graceful fallback if Iris vertex extension changes.
		}
	}
}
