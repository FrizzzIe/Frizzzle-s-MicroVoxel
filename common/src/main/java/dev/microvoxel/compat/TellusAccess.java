package dev.microvoxel.compat;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

import dev.microvoxel.worldgen.surface.OctantHeightSampler;
import net.minecraft.world.level.ChunkPos;

/** Optional Tellus API bridge. No Tellus classes are linked when the mod is absent. */
final class TellusAccess {
	private final Object generator;
	private final Object settings;
	private final Object elevation;
	private final Object demSelection;
	private final Method sampleElevation;
	private final Method scaleElevation;
	private final Method sampleIntegerHeight;
	private final Method oceanZoom;
	private final Method samplePreloaded;
	private final Map<?, ?> decorationContexts;
	private final double worldScale;
	private final double verticalScale;
	private final double terrestrialScale;
	private final double oceanicScale;
	private final int heightOffset;
	private final boolean increasedHeight;
	private final boolean automaticHeight;

	TellusAccess(Object generator) throws ReflectiveOperationException {
		this.generator = generator;
		Class<?> type = generator.getClass();
		settings = type.getMethod("settings").invoke(generator);
		Class<?> settingType = settings.getClass();
		elevation = field(type, "ELEVATION_SOURCE").get(null);
		demSelection = settingType.getMethod("demSelection").invoke(settings);
		worldScale = number("worldScale").doubleValue();
		verticalScale = number("effectiveVerticalWorldScale").doubleValue();
		terrestrialScale = number("effectiveTerrestrialHeightScale").doubleValue();
		oceanicScale = number("effectiveOceanicHeightScale").doubleValue();
		heightOffset = number("effectiveHeightOffset").intValue();
		increasedHeight = (boolean) settingType.getMethod("experimentalIncreaseHeight").invoke(settings);
		automaticHeight = (boolean) settingType.getMethod("automaticHeightScaling").invoke(settings);
		sampleElevation = elevation.getClass().getMethod("samplePreviewElevationMetersLocalOnly",
				double.class, double.class, double.class, boolean.class, demSelection.getClass(), double.class);
		Class<?> transform = Class.forName("com.yucareux.tellus.worldgen.TerrainHeightTransform", false, type.getClassLoader());
		scaleElevation = transform.getMethod("scaledElevationBlocks", double.class, double.class, double.class,
				double.class, double.class, boolean.class, boolean.class);
		sampleIntegerHeight = method(type, "sampleSurfaceHeightLocalOnly", int.class, int.class);
		oceanZoom = method(type, "useOceanZoomLocalOnly", double.class, double.class, double.class);
		samplePreloaded = method(type, "samplePreloadedTerrain", int.class, int.class, double.class);
		decorationContexts = (Map<?, ?>) field(type, "chunkDecorationContexts").get(generator);
	}

	private Number number(String name) throws ReflectiveOperationException {
		return (Number) settings.getClass().getMethod(name).invoke(settings);
	}

	Surface surface(ChunkPos pos) throws ReflectiveOperationException {
		Object context = decorationContexts.get(pos.toLong());
		if (context == null) {
			return null;
		}
		return new Surface((int[]) read(context, "terrainSurfaces"), (boolean[]) read(context, "waterFlags"),
				(int[]) read(context, "coverClasses"));
	}

	Surface refinement(Object refinement) throws ReflectiveOperationException {
		Object context = read(refinement, "context");
		return new Surface((int[]) read(refinement, "terrainSurfaces"), (boolean[]) read(refinement, "waterFlags"),
				(int[]) read(context, "coverClasses"));
	}

	/** Returns NaN on a cache miss. This path never requests a network tile. */
	double scaled(double x, double z) throws ReflectiveOperationException {
		boolean ocean = (boolean) oceanZoom.invoke(generator, x, z, worldScale);
		double meters = (double) sampleElevation.invoke(elevation, x, z, worldScale, ocean, demSelection, worldScale);
		return Double.isFinite(meters)
				? (double) scaleElevation.invoke(null, meters, z, verticalScale, terrestrialScale, oceanicScale, increasedHeight, automaticHeight)
				: Double.NaN;
	}

	double boundary(double scaled, int resolvedSurface) {
		return OctantHeightSampler.boundary(scaled, heightOffset, resolvedSurface);
	}

	/** Integer-only preload packages remain usable when the original DEM tiles are unavailable. */
	double fallback(double x, double z) throws ReflectiveOperationException {
		int minX = (int) Math.floor(x), minZ = (int) Math.floor(z);
		double a = knownInteger(minX, minZ), b = knownInteger(minX + 1, minZ);
		double c = knownInteger(minX, minZ + 1), d = knownInteger(minX + 1, minZ + 1);
		if (!Double.isFinite(a) || !Double.isFinite(b) || !Double.isFinite(c) || !Double.isFinite(d)) {
			return Double.NaN;
		}
		double dx = x - minX, dz = z - minZ;
		return (a * (1 - dx) + b * dx) * (1 - dz) + (c * (1 - dx) + d * dx) * dz + 0.5;
	}

	private double knownInteger(int x, int z) throws ReflectiveOperationException {
		Object preloaded = samplePreloaded.invoke(generator, x, z, worldScale);
		if (preloaded != null) {
			return ((Number) read(preloaded, "terrainHeight")).doubleValue();
		}
		if (!Double.isFinite(scaled(x, z))) {
			return Double.NaN;
		}
		return ((Number) sampleIntegerHeight.invoke(generator, x, z)).doubleValue();
	}

	private static Object read(Object object, String name) throws ReflectiveOperationException {
		return method(object.getClass(), name).invoke(object);
	}

	private static Field field(Class<?> type, String name) throws ReflectiveOperationException {
		Field field = type.getDeclaredField(name);
		field.setAccessible(true);
		return field;
	}

	private static Method method(Class<?> type, String name, Class<?>... parameters) throws ReflectiveOperationException {
		Method method = type.getDeclaredMethod(name, parameters);
		method.setAccessible(true);
		return method;
	}

	record Surface(int[] heights, boolean[] water, int[] cover) {
	}
}
