package dev.microvoxel.client.model;

import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReferenceArray;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Compare every vertex and render attribute against the first-round baker with the current assets. */
public final class SidecarBakeProbe {
	private record Fixture(long mask, long low, int high, int below) {}
	private static final Direction[] SIDES = Direction.values();

	private SidecarBakeProbe() {}

	public static void check(Minecraft minecraft) {
		Random random = new Random(2026101202);
		var referenceCache = new ReferenceSidecarModelSet.Cache();
		BakedModel snow = minecraft.getBlockRenderer().getBlockModel(Blocks.SNOW.defaultBlockState());
		int models = 0, clips = 0;
		for (var block : OctantBlocks.carriers()) {
			for (boolean snowy : new boolean[] {false, true}) {
				BlockState state = block.state(false).setValue(TerrainCarrierBlock.SNOW, snowy);
				SidecarModelSet actual = ((SidecarModelAccess) minecraft.getBlockRenderer().getBlockModel(state)).microvoxel$models();
				var expected = new ReferenceSidecarModelSet(referenceCache, actual.base(), actual.baseState(),
						snowy ? snow : null, snowy ? Blocks.SNOW.defaultBlockState() : null);
				for (int sample = 0; sample < 16; sample++) {
					long mask = sample == 0 ? 0 : sample == 1 ? -1L : sample == 2 ? Long.MIN_VALUE
							: sample == 3 ? QuarterMask.fromCorners(0, 4, 0, 4) : random.nextLong();
					for (int variant = 0; variant < 4; variant++) {
						long low = variant == 0 ? 0 : variant == 1 ? -1L : random.nextLong();
						int high = variant == 0 ? 0 : variant == 1 ? -1 : random.nextInt();
						int below = variant < 2 ? 0xFFFF : random.nextInt() & 0xFFFF;
						compare(expected.model(mask, low, high, below), actual.model(mask, low, high, below), state);
						models++;
					}
				}
				for (int side = 0; side <= 6; side++) {
					for (BakedQuad quad : actual.base().getQuads(actual.baseState(), side == 6 ? null : SIDES[side], RandomSource.create(42))) {
						QuadFace face = QuadFace.of(quad);
						if (face == null) continue;
						ReferenceQuadFace reference = ReferenceQuadFace.of(quad);
						int[] original = quad.getVertices().clone();
						for (int sample = 0; sample < 24; sample++) {
							float[] shift = new float[3], from = new float[3], to = new float[3];
							for (int axis = 0; axis < 3; axis++) {
								shift[axis] = random.nextFloat() - 0.5F;
								from[axis] = random.nextFloat() - 0.25F;
								to[axis] = from[axis] + random.nextFloat();
							}
							compare(reference.cut(shift, from, to), face.cut(shift, from, to));
							clips++;
						}
						if (!Arrays.equals(original, quad.getVertices())) throw new AssertionError("Cut mutated a source quad");
					}
				}
			}
		}
		var stone = OctantBlocks.carrierOf(Blocks.STONE).state(false);
		var template = ((SidecarModelAccess) minecraft.getBlockRenderer().getBlockModel(stone)).microvoxel$models();
		var cache = new SidecarModelSet.Cache();
		var actual = new SidecarModelSet(cache, template.base(), template.baseState(), null, null);
		var expected = new ReferenceSidecarModelSet(new ReferenceSidecarModelSet.Cache(), template.base(), template.baseState(), null, null);
		int rectangles = 0;
		for (int axis = 0; axis < 3; axis++) for (int side = 0; side < 2; side++) for (int coordinate = 0; coordinate < 4; coordinate++) {
			for (int u = 0; u < 4; u++) for (int v = 0; v < 4; v++) {
				for (int width = 1; u + width <= 4; width++) for (int height = 1; v + height <= 4; height++) {
					long plane = 0;
					for (int du = u; du < u + width; du++) for (int dv = v; dv < v + height; dv++) {
						plane |= 1L << QuarterMask.planeIndex(axis, coordinate, du, dv);
					}
					// Both sides have different keys even when a plane encloses the same occupied cells.
					long low = side == 0 ? 0 : -1L; int high = side == 0 ? 0 : -1;
					compare(expected.model(plane, low, high), actual.model(plane, low, high), stone);
					rectangles++;
				}
			}
		}
		long mask = QuarterMask.fromCorners(0, 4, 0, 4);
		var open = actual.model(mask, 0, 0).getQuads(stone, null, RandomSource.create(42));
		var hidden = actual.model(mask, -1L, -1).getQuads(stone, null, RandomSource.create(42));
		if (open.isEmpty() || open.size() != hidden.size()) throw new AssertionError("Interior reference is unsuitable");
		for (int i = 0; i < open.size(); i++) if (open.get(i) != hidden.get(i)) throw new AssertionError("Interior quad was baked again");
		for (int sample = 0; sample < 6000; sample++) {
			long volume = random.nextLong(), low = random.nextLong(); int high = random.nextInt();
			BakedModel model = actual.model(volume, low, high);
			if (sample % 113 == 0) compare(expected.model(volume, low, high), model, stone);
		}
		int retained = checkBudget(cache, actual);
		Fixture[] fixtures = new Fixture[64];
		BakedModel[] references = new BakedModel[fixtures.length];
		for (int i = 0; i < fixtures.length; i++) {
			Fixture fixture = fixtures[i] = new Fixture(random.nextLong(), random.nextLong(), random.nextInt(), 0xFFFF);
			references[i] = expected.model(fixture.mask, fixture.low, fixture.high, fixture.below);
		}
		CompletableFuture<?>[] workers = new CompletableFuture<?>[8];
		for (int worker = 0; worker < workers.length; worker++) {
			int offset = worker;
			workers[worker] = CompletableFuture.runAsync(() -> {
				for (int query = 0; query < 512; query++) {
					int index = (query * 17 + offset) % fixtures.length;
					Fixture fixture = fixtures[index];
					compare(references[index], actual.model(fixture.mask, fixture.low, fixture.high, fixture.below), stone);
				}
			});
		}
		CompletableFuture.allOf(workers).join();
		checkBudget(cache, actual);
		Microvoxel.LOGGER.info("[sidecar-bake-probe] PASS modelComparisons={} rectangleComparisons={} clipComparisons={} sharedInteriorQuads={} evictionQueries=6000 retainedEntries={} budgetMiB=32 parallelQueries=4096",
				models, rectangles, clips, open.size(), retained);
	}

	private static void compare(BakedModel expected, BakedModel actual, BlockState state) {
		for (int side = 0; side <= 6; side++) {
			Direction direction = side == 6 ? null : SIDES[side];
			List<BakedQuad> before = expected.getQuads(state, direction, RandomSource.create(42));
			List<BakedQuad> after = actual.getQuads(state, direction, RandomSource.create(42));
			if (before.size() != after.size()) throw new AssertionError("Model quad count changed: " + state + " / " + direction);
			for (int quad = 0; quad < before.size(); quad++) compare(before.get(quad), after.get(quad));
		}
	}

	private static void compare(BakedQuad expected, BakedQuad actual) {
		if (expected == null || actual == null) {
			if (expected != actual) throw new AssertionError("Clip acceptance changed");
			return;
		}
		if (!Arrays.equals(expected.getVertices(), actual.getVertices()) || expected.getSprite() != actual.getSprite()
				|| expected.getDirection() != actual.getDirection() || expected.getTintIndex() != actual.getTintIndex()
				|| expected.isShade() != actual.isShade()) throw new AssertionError("Quad vertices, UV or render attributes changed");
	}

	private static int checkBudget(SidecarModelSet.Cache cache, SidecarModelSet source) {
		try {
			Field field = SidecarModelSet.Cache.class.getDeclaredField("entries"); field.setAccessible(true);
			var entries = (com.google.common.cache.Cache<?, ?>) field.get(cache);
			entries.cleanUp();
			long bytes = 0; int models = 0, faces = 0;
			var live = Collections.newSetFromMap(new IdentityHashMap<>());
			for (Object value : entries.asMap().values()) {
				live.add(value);
				if (value instanceof TerrainModel model) { bytes += model.estimatedBytes(); models++; }
				else {
					var weight = value.getClass().getDeclaredMethod("estimatedBytes"); weight.setAccessible(true);
					bytes += (int) weight.invoke(value); faces++;
				}
			}
			if (bytes > 32L << 20 || models == 0 || faces == 0 || models >= 6000) throw new AssertionError("Model/face cache budget or eviction failed");
			field = SidecarModelSet.Cache.class.getDeclaredField("recent"); field.setAccessible(true);
			var recent = (AtomicReferenceArray<?>) field.get(cache);
			for (int slot = 0; slot < recent.length(); slot++) {
				Object held = recent.get(slot);
				if (held == null) continue;
				field = held.getClass().getDeclaredField("model"); field.setAccessible(true);
				if (!live.contains(field.get(held))) throw new AssertionError("Recent slot retained an evicted model");
			}
			field = SidecarModelSet.class.getDeclaredField("recentFaces"); field.setAccessible(true);
			recent = (AtomicReferenceArray<?>) field.get(source);
			for (int slot = 0; slot < recent.length(); slot++) {
				Object held = recent.get(slot);
				if (held != null && !live.contains(held)) throw new AssertionError("Direct slot retained an evicted face");
			}
			return models + faces;
		} catch (ReflectiveOperationException error) { throw new AssertionError("Cannot audit the shared cache", error); }
	}
}
