package dev.microvoxel.client.model;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReferenceArray;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.RemovalNotification;
import dev.microvoxel.config.DevFlags;
import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterSnow;
import dev.microvoxel.terrain.geometry.TerrainTemplate;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;

/** First-round reference retained for differential development probes.
 * Arbitrary quarter models, bounded by bytes for an entire resource reload rather than by shape count. */
public final class ReferenceSidecarModelSet {
	private record Key(ReferenceSidecarModelSet source, long mask, long neighborsLow, int neighborsHigh, int snowFloor) {
	}

	/** One cache per bake session; resource reload releases all old models and sprite references together. */
	public static final class Cache {
		private static final int RECENT = 1 << 14;
		/**
		 * The models asked for of late, each where its key hashes to, to be found without a lock, an allocation
		 * or the bookkeeping of the bounded cache. It holds nothing that cache has let go, so the bound is kept.
		 */
		private final AtomicReferenceArray<Recent> recent = new AtomicReferenceArray<>(RECENT);
		private final com.google.common.cache.Cache<Key, TerrainModel> models = CacheBuilder.newBuilder()
				.maximumWeight(32L << 20).weigher((Key key, TerrainModel model) -> model.estimatedBytes())
				.removalListener((RemovalNotification<Key, TerrainModel> removed) -> forget(removed.getKey(), removed.getValue()))
				.concurrencyLevel(8).build();

		private void forget(Key key, TerrainModel model) {
			int slot = slot(key.source, key.mask, key.neighborsLow, key.neighborsHigh, key.snowFloor);
			Recent held = recent.get(slot);
			if (held != null && held.model == model) {
				recent.compareAndSet(slot, held, null);
			}
		}

		private static int slot(ReferenceSidecarModelSet source, long mask, long low, int high, int floor) {
			long hash = mask * 0x9E3779B97F4A7C15L ^ low * 0xC2B2AE3D27D4EB4FL ^ ((long) high << 16 | floor) * 0x165667B19E3779F9L ^ source.salt;
			hash ^= hash >>> 33;
			hash *= 0xff51afd7ed558ccdL;
			return (int) (hash ^ hash >>> 33) & RECENT - 1;
		}
	}

	/** What a slot of the recent models holds: it does not change, so it is safe to read as it is being put. */
	private record Recent(ReferenceSidecarModelSet source, long mask, long neighborsLow, int neighborsHigh, int snowFloor, TerrainModel model) {
	}

	/** The sides of a block in the order of the neighbours in a key: by axis, the negative side first. */
	private static final Direction[] SIDES = { Direction.WEST, Direction.EAST, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH };

	private final Cache cache;
	/** Tells the models of one material from those of another where they are looked for by hash. */
	private final long salt = System.identityHashCode(this) * 0x9E3779B97F4A7C15L;
	private final BakedModel base;
	private final BlockState baseState;
	private final boolean surfaceTexture;
	private final List<ReferenceQuadFace>[] faces;
	private final List<BakedQuad> loose = new ArrayList<>();
	private final List<ReferenceQuadFace>[] snow;

	public ReferenceSidecarModelSet(Cache cache, BakedModel base, BlockState baseState, BakedModel snow, BlockState snowState) {
		this.cache = cache;
		this.base = base;
		this.baseState = baseState;
		// Grass edges belong immediately below the surface. Rock grain belongs at its world height:
		// moving its texture up to every quarter-step repeats the same strip four times per block.
		this.surfaceTexture = baseState.is(Blocks.GRASS_BLOCK) || baseState.is(Blocks.PODZOL) || baseState.is(Blocks.MYCELIUM);
		this.faces = sort(base, baseState, loose);
		this.snow = snow == null ? null : sort(snow, snowState, null);
	}

	@SuppressWarnings("unchecked")
	private static List<ReferenceQuadFace>[] sort(BakedModel model, BlockState state, List<BakedQuad> loose) {
		List<ReferenceQuadFace>[] faces = new List[6];
		for (int i = 0; i < 6; i++) faces[i] = new ArrayList<>();
		for (int i = 0; i <= 6; i++) {
			for (BakedQuad quad : model.getQuads(state, i == 6 ? null : Direction.from3DDataValue(i), RandomSource.create(42))) {
				ReferenceQuadFace face = ReferenceQuadFace.of(quad);
				if (face != null) faces[quad.getDirection().get3DDataValue()].add(face);
				else if (loose != null) loose.add(quad);
			}
		}
		for (int i = 0; i < 6; i++) faces[i] = List.copyOf(faces[i]);
		return faces;
	}

	public BakedModel base() {
		return base;
	}

	/** The original block state whose properties the base model expects, including its snow variant. */
	public BlockState baseState() {
		return baseState;
	}

	public BakedModel at(BlockAndTintGetter level, BlockPos pos) {
		if (!TerrainModel.isTerrainBuild(level)) {
			return base;
		}
		long mask = TerrainCarrierBlock.mask(level, pos), low = 0;
		int high = 0;
		if (snow == null) {
			// The cells that are the solid of a tilted stone are drawn as the stone, see RockSkins, which they are
			// all within. The blocks beside them go on hiding their faces by them all the same.
			long stone = TerrainStorage.bodyCells(level, pos);
			if (stone != 0 && (mask &= ~stone) == 0) {
				return model(0, 0, 0, 0);
			}
		}
		if (DevFlags.FACE_CULLING) {
			BlockPos.MutableBlockPos neighborPos = new BlockPos.MutableBlockPos();
			for (int axis = 0; axis < 3; axis++) {
				for (int side = 0; side < 2; side++) {
					neighborPos.setWithOffset(pos, SIDES[axis * 2 + side]);
					BlockState neighbor = level.getBlockState(neighborPos);
					int covered = 0;
					if (neighbor.canOcclude()) {
						if (neighbor.getBlock() instanceof TerrainCarrierBlock) {
							covered = QuarterMask.boundary(TerrainCarrierBlock.mask(level, neighborPos), axis, side == 0);
						} else if (neighbor.isSolidRender(level, neighborPos)) {
							covered = 0xFFFF;
						}
					}
					int face = axis * 2 + side;
					if (face < 4) low |= (long) covered << (face * 16);
					else high |= covered << ((face - 4) * 16);
				}
			}
		}
		return model(mask, low, high, snow == null ? 0 : OctantGround.snowSupport(level, pos.below()));
	}

	public BakedModel model(long mask, long low, int high) {
		return model(mask, low, high, 0xFFFF);
	}

	public BakedModel model(long mask, long low, int high, int belowTop) {
		// Neighbour cells outside our boundary change no quad, and must not split the cached model.
		low = QuarterMask.coveredLow(mask, low);
		high = QuarterMask.coveredHigh(mask, high);
		int floor = snow == null ? 0 : QuarterSnow.floor(mask, belowTop);
		int slot = Cache.slot(this, mask, low, high, floor);
		Recent held = cache.recent.get(slot);
		if (held != null && held.source == this && held.mask == mask && held.neighborsLow == low && held.neighborsHigh == high
				&& held.snowFloor == floor) {
			return held.model;
		}
		Key key = new Key(this, mask, low, high, floor);
		TerrainModel model;
		try {
			model = cache.models.get(key, () -> bake(key));
		} catch (ExecutionException error) {
			throw new IllegalStateException("Could not build an Microvoxel quarter model", error.getCause());
		}
		cache.recent.set(slot, new Recent(this, mask, low, high, floor, model));
		if (cache.models.getIfPresent(key) != model) {
			// It was let go as it was being put, and the removal may have looked at the slot before it was there.
			cache.forget(key, model);
		}
		return model;
	}

	@SuppressWarnings("unchecked")
	private TerrainModel bake(Key key) {
		int[] neighbors = new int[6];
		for (int i = 0; i < 6; i++) neighbors[i] = i < 4 ? (int) (key.neighborsLow >>> (i * 16)) & 0xFFFF : key.neighborsHigh >>> ((i - 4) * 16) & 0xFFFF;
		List<BakedQuad>[] culled = new List[6];
		for (int i = 0; i < 6; i++) culled[i] = new ArrayList<>();
		List<BakedQuad> unculled = new ArrayList<>();
		for (ReferenceQuarterGeometry.Face face : ReferenceQuarterGeometry.faces(key.mask, neighbors)) {
			Direction direction = Direction.fromAxisAndDirection(Direction.Axis.values()[face.axis()],
					face.positive() ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
			if (snow != null && direction == Direction.UP) {
				// A merged heightfield top lies under the snow. Interior overhang faces still need terrain.
				if (QuarterMask.isHeightField(key.mask)) continue;
			}
			int axis = face.axis(), u = axis == 0 ? 1 : 0, v = axis == 2 ? 1 : 2;
			float[] from = new float[3], to = new float[3];
			float plane = face.plane() * 0.25F;
			from[axis] = plane - (face.positive() ? 0.25F : 0);
			to[axis] = from[axis] + 0.25F;
			from[u] = face.u() * 0.25F; to[u] = (face.u() + face.width()) * 0.25F;
			from[v] = face.v() * 0.25F; to[v] = (face.v() + face.height()) * 0.25F;
			float[] shift = new float[3];
			shift[axis] = plane - (face.positive() ? 1 : 0);
			if (axis != 1 && surfaceTexture) shift[1] = to[1] - 1;
			append(faces, direction, shift, from, to, 0.25F, culled, unculled);
		}
		for (BakedQuad quad : loose) {
			int[] vertices = quad.getVertices();
			float[] center = new float[3];
			for (int vertex = 0; vertex < 4; vertex++) for (int axis = 0; axis < 3; axis++) center[axis] += ReferenceQuadFace.position(vertices, vertex, axis) * 0.25F;
			if (QuarterMask.occupiedOrEmpty(key.mask, (int) Math.floor(center[0] * 4), (int) Math.floor(center[1] * 4), (int) Math.floor(center[2] * 4))) unculled.add(quad);
		}
		if (snow != null) appendSnow(key.mask, key.snowFloor, culled, unculled);
		TerrainModel.Quads quads = TerrainModel.Quads.of(culled, unculled);
		TerrainModel model = new TerrainModel(base, () -> quads);
		model.quads();
		return model;
	}

	private void appendSnow(long mask, int floor, List<BakedQuad>[] culled, List<BakedQuad> unculled) {
		for (int level = 0; level <= 4; level++) {
			int cells = level == 0 ? floor : QuarterSnow.footprint(mask, level);
			if (cells == 0) continue;
			byte[] footprint = new byte[16];
			for (int cell = 0; cell < 16; cell++) footprint[cell] = (byte) (cells >> cell & 1);
			for (TerrainTemplate.Face face : new TerrainTemplate(4, footprint).faces()) {
				Direction direction = Direction.fromAxisAndDirection(Direction.Axis.values()[face.axis()],
						face.positive() ? Direction.AxisDirection.POSITIVE : Direction.AxisDirection.NEGATIVE);
				if (direction == Direction.DOWN) continue;
				int axis = face.axis(), u = axis == 0 ? 1 : 0, v = axis == 2 ? 1 : 2;
				float[] step = {0.25F, 0.125F, 0.25F}, from = new float[3], to = new float[3], shift = new float[3];
				float plane = face.plane() * step[axis];
				from[axis] = plane - (face.positive() ? step[axis] : 0); to[axis] = from[axis] + step[axis];
				from[u] = face.u() * step[u]; to[u] = (face.u() + face.width()) * step[u];
				from[v] = face.v() * step[v]; to[v] = (face.v() + face.height()) * step[v];
				from[1] += level * 0.25F; to[1] += level * 0.25F;
				shift[1] = level * 0.25F;
				if (axis != 1) shift[axis] = plane - (face.positive() ? 1 : 0);
				append(snow, direction, shift, from, to, step[axis], culled, unculled);
			}
		}
	}

	private static void append(List<ReferenceQuadFace>[] source, Direction direction, float[] shift, float[] from, float[] to,
			float depthLimit, List<BakedQuad>[] culled, List<BakedQuad> unculled) {
		int axis = direction.getAxis().ordinal();
		boolean positive = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE;
		for (ReferenceQuadFace face : source[direction.get3DDataValue()]) {
			float plane = face.plane() + shift[axis], depth = positive ? to[axis] - plane : plane - from[axis];
			if (depth < -ReferenceQuadFace.EPSILON || depth >= depthLimit - ReferenceQuadFace.EPSILON) continue;
			BakedQuad quad = face.cut(shift, from, to);
			if (quad != null) {
				boolean boundary = depth < ReferenceQuadFace.EPSILON && (Math.abs(plane) < ReferenceQuadFace.EPSILON || Math.abs(plane - 1) < ReferenceQuadFace.EPSILON);
				(boundary ? culled[direction.get3DDataValue()] : unculled).add(quad);
			}
		}
	}
}
