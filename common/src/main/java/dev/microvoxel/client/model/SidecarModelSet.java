package dev.microvoxel.client.model;

import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReferenceArray;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.RemovalNotification;
import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.block.OctantGround;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.FineMask;
import dev.microvoxel.terrain.geometry.QuarterGeometry;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.geometry.QuarterSnow;
import dev.microvoxel.terrain.geometry.TerrainTemplate;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
//? if <1.21.5 {
import net.minecraft.client.resources.model.BakedModel;
//?}
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Blocks;

/** Arbitrary quarter models, bounded by bytes for an entire resource reload rather than by shape count. */
public final class SidecarModelSet {
	private record Key(SidecarModelSet source, long mask, long neighborsLow, int neighborsHigh, int snowFloor) {
	}

	/** A block of two materials: this one's and the second's, whose cells are a part of the mask. */
	private record HybridKey(SidecarModelSet source, SidecarModelSet second, long mask, long cells, long neighborsLow, int neighborsHigh,
			int snowFloor) {
	}

	/**
	 * A block that looks finer than its cells, the material of those of its quarter cells that are of a second
	 * one, and what of each of its sides the neighbour there covers, in eighths.
	 */
	private record FineKey(SidecarModelSet source, TerrainFine fine, SidecarModelSet second, long cells, long west, long east, long down, long up,
			long north, long south) {
	}

	/** A block of snow drawn as the surface fitted through it and the snow about it, see {@link SnowSheets}. */
	private record SnowKey(SidecarModelSet source, SidecarModelSet second, long cells, long mask, long neighborsLow, int neighborsHigh,
			SnowSheets.Window window) {
	}

	/** A terrain rectangle's cut is independent of its enclosing mask and all other faces. */
	private record FaceKey(SidecarModelSet source, int rectangle) {
	}

	private record FaceQuads(List<BakedQuad> culled, List<BakedQuad> unculled) {
		private int estimatedBytes() {
			int bytes = 512;
			for (BakedQuad quad : culled) bytes += 160 + QuadAccess.vertices(quad).length * 4;
			for (BakedQuad quad : unculled) bytes += 160 + QuadAccess.vertices(quad).length * 4;
			return bytes;
		}
	}

	/** One cache per bake session; resource reload releases all old models and sprite references together. */
	public static final class Cache {
		private static final int RECENT = 1 << 14;
		/**
		 * The models asked for of late, each where its key hashes to, to be found without a lock, an allocation
		 * or the bookkeeping of the bounded cache. It holds nothing that cache has let go, so the bound is kept.
		 */
		private final AtomicReferenceArray<Recent> recent = new AtomicReferenceArray<>(RECENT);
		// Models and reusable rectangle cuts share the original budget. Shared vertices are charged again in
		// each model, conservatively bounding retention even after the face entry itself is evicted.
		private final com.google.common.cache.Cache<Object, Object> entries = CacheBuilder.newBuilder()
				.maximumWeight(32L << 20).weigher((Object key, Object value) -> value instanceof TerrainModel model
						? model.estimatedBytes() : ((FaceQuads) value).estimatedBytes())
				.removalListener((RemovalNotification<Object, Object> removed) -> forget(removed.getKey(), removed.getValue()))
				.concurrencyLevel(8).build();
		/**
		 * The blocks that look finer than their cells, coral and the needles of pines, kept apart so that they do not have
		 * the others let go. Each is cut and baked as it is, as there are too many rectangles of eighths to keep.
		 */
		private final com.google.common.cache.Cache<FineKey, TerrainModel> fine = CacheBuilder.newBuilder()
				.maximumWeight(32L << 20).weigher((FineKey key, TerrainModel model) -> model.estimatedBytes()).concurrencyLevel(8).build();
		/** The model set of each material without snow, which a block of another can have as its second. */
		private final Map<Block, SidecarModelSet> bare = new ConcurrentHashMap<>();
		/** The model set of each material with snow cover, used when a full ground block is fitted as snow. */
		private final Map<Block, SidecarModelSet> snowed = new ConcurrentHashMap<>();
		/** Per-reload alpha coverage bounds for cutout/translucent sprites, computed once per sprite. */
		private final Map<TextureAtlasSprite, SpriteAlphaBounds> spriteAlpha = new ConcurrentHashMap<>();

		SpriteAlphaBounds spriteAlpha(@org.jetbrains.annotations.Nullable TextureAtlasSprite sprite) {
			if (sprite == null) return SpriteAlphaBounds.FULL;
			return spriteAlpha.computeIfAbsent(sprite, SpriteAlphaBounds::of);
		}

		/** The model set of a material without snow, once it has been baked. */
		public SidecarModelSet bare(Block block) {
			return bare.get(block);
		}

		/** The model set of a material with snow cover, once it has been baked. */
		public SidecarModelSet snowed(Block block) {
			return snowed.get(block);
		}

		private void forget(Object removedKey, Object value) {
			if (removedKey instanceof Key key) {
				int slot = slot(key.source, key.mask, key.neighborsLow, key.neighborsHigh, key.snowFloor);
				Recent held = recent.get(slot);
				if (held != null && held.model == value) recent.compareAndSet(slot, held, null);
			} else if (removedKey instanceof FaceKey key) {
				key.source.recentFaces.compareAndSet(key.rectangle, (FaceQuads) value, null);
			}
		}

		private static int slot(SidecarModelSet source, long mask, long low, int high, int floor) {
			long hash = mask * 0x9E3779B97F4A7C15L ^ low * 0xC2B2AE3D27D4EB4FL ^ ((long) high << 16 | floor) * 0x165667B19E3779F9L ^ source.salt;
			hash ^= hash >>> 33;
			hash *= 0xff51afd7ed558ccdL;
			return (int) (hash ^ hash >>> 33) & RECENT - 1;
		}
	}

	/** What a slot of the recent models holds: it does not change, so it is safe to read as it is being put. */
	private record Recent(SidecarModelSet source, long mask, long neighborsLow, int neighborsHigh, int snowFloor, TerrainModel model) {
	}

	/** The sides of a block in the order of the neighbours in a key: by axis, the negative side first. */
	private static final Direction[] SIDES = { Direction.WEST, Direction.EAST, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH };

	private final Cache cache;
	// Each direction has four planes and 10 x 10 rectangles. Direct slots avoid hashes and collisions;
	// eviction still clears the slot, so it retains only cuts admitted by the shared byte budget.
	private final AtomicReferenceArray<FaceQuads> recentFaces = new AtomicReferenceArray<>(6 * 4 * 100);
	/** Tells the models of one material from those of another where they are looked for by hash. */
	private final long salt = System.identityHashCode(this) * 0x9E3779B97F4A7C15L;
	private final BakedModel base;
	private final BlockState baseState;
	private final boolean surfaceTexture;
	private final List<QuadFace>[] faces;
	private final List<BakedQuad> loose = new ArrayList<>();
	private final List<QuadFace>[] snow;
	/** Whether blocks of this are snow that may be drawn as a fitted surface, as far as is known before tags are. */
	private final boolean snowSheet;
	/** Lazily pre-extracted axis-aligned quad descriptors per Direction (3D index 0..5) for SodiumDirectMesher. */
	private volatile DirectQuad[][] directFaces;
	/** Per-direction cross-block merge axis mask ({@link SectionPlaneMerger#ALLOW_U} / {@code ALLOW_V}). */
	private byte[] directCrossMerge;

	/** Whether blocks of this are such snow: slab and crust are told by tags, which are bound after models are baked. */
	private boolean snowSheet() {
		return snowSheet || SnowSheets.snow(baseState.getBlock());
	}

	/** Whether this model set can be emitted directly without BakedQuad allocation (no snow overlay, no loose quads). */
	public boolean directEligible() {
		return snow == null && loose.isEmpty();
	}

	public boolean surfaceTexture() {
		return surfaceTexture;
	}

	public boolean isSnowSheet() {
		return snowSheet();
	}

	public boolean useAmbientOcclusion() {
		return base.useAmbientOcclusion();
	}

	public SidecarModelSet bareSecond(Block block) {
		return cache.bare.get(block);
	}

	/** Pre-extracted axis-aligned quad descriptors indexed by {@link Direction#get3DDataValue()}. */
	public DirectQuad[][] directFaces() {
		DirectQuad[][] cached = directFaces;
		if (cached != null) return cached;
		DirectQuad[][] built = new DirectQuad[6][];
		for (int d = 0; d < 6; d++) {
			List<QuadFace> list = faces[d];
			DirectQuad[] arr = new DirectQuad[list.size()];
			for (int i = 0; i < list.size(); i++) {
				arr[i] = new DirectQuad(list.get(i));
			}
			built[d] = arr;
		}
		// Write cross-merge flags before volatile publication of directFaces so readers observe both safely.
		directCrossMerge = computeCrossMergeFlags(built, surfaceTexture);
		directFaces = built;
		return built;
	}

	/** Per-direction cross-block merge flags ({@link SectionPlaneMerger#ALLOW_U} / {@code ALLOW_V}) by 3D direction index. */
	public byte[] directCrossMerge() {
		if (directFaces == null) {
			directFaces();
		}
		return directCrossMerge;
	}

	static byte[] computeCrossMergeFlags(DirectQuad[][] built, boolean surfaceTexture) {
		byte[] flags = new byte[6];
		DirectQuad[] upQuads = built[Direction.UP.get3DDataValue()];
		TextureAtlasSprite upSprite = upQuads.length > 0 ? upQuads[0].sprite : null;
		for (int dir3d = 0; dir3d < 6; dir3d++) {
			DirectQuad[] qs = built[dir3d];
			if (qs.length == 0) {
				continue;
			}
			Direction dir = Direction.from3DDataValue(dir3d);
			int axis = dir.getAxis().ordinal();
			boolean positive = dir.getAxisDirection() == Direction.AxisDirection.POSITIVE;
			float expectedPlane = positive ? 1.0f : 0.0f;
			int uAxis = axis == 0 ? 1 : 0;
			int vAxis = axis == 2 ? 1 : 2;
			boolean allowU = true;
			boolean allowV = true;
			for (int i = 0; i < qs.length; i++) {
				DirectQuad dq = qs[i];
				if (Math.abs(dq.plane - expectedPlane) > DirectQuad.EPSILON
						|| !dq.origFirstFull || !dq.origSecondFull
						|| dq.hasInteriorHoles
						|| dq.tintIndex > 0
						|| dq.lightEmission > 0) {
					allowU = false;
					allowV = false;
					break;
				}
				boolean firstTrimmed = dq.alphaFirstMin > DirectQuad.EPSILON || dq.alphaFirstMax < 1.0f - DirectQuad.EPSILON;
				boolean secondTrimmed = dq.alphaSecondMin > DirectQuad.EPSILON || dq.alphaSecondMax < 1.0f - DirectQuad.EPSILON;
				if (firstTrimmed) {
					if (dq.firstAxis == uAxis) allowU = false;
					if (dq.firstAxis == vAxis) allowV = false;
				}
				if (secondTrimmed) {
					if (dq.secondAxis == uAxis) allowU = false;
					if (dq.secondAxis == vAxis) allowV = false;
				}
			}
			if ((allowU || allowV) && axis != 1) {
				// Lock vertical cross-block merging on side faces whose sprite differs from the top (grass, sandstone, logs, nylium).
				boolean lockY = surfaceTexture || upSprite == null || qs[0].sprite == null || qs[0].sprite != upSprite;
				if (lockY) {
					if (axis == 0) allowU = false;
					else allowV = false;
				}
			}
			flags[dir3d] = (byte) ((allowU ? SectionPlaneMerger.ALLOW_U : 0) | (allowV ? SectionPlaneMerger.ALLOW_V : 0));
		}
		return flags;
	}

	//? if >=1.21.5 {
/*public SidecarModelSet(Cache cache, net.minecraft.client.renderer.block.model.BlockStateModel base, BlockState baseState, net.minecraft.client.renderer.block.model.BlockStateModel snow, BlockState snowState) {
		this(cache, BakedModel.wrap(base), baseState, snow == null ? null : BakedModel.wrap(snow), snowState);
	}
*///?}

	public SidecarModelSet(Cache cache, BakedModel base, BlockState baseState, BakedModel snow, BlockState snowState) {
		this.cache = cache;
		this.base = base;
		this.baseState = baseState;
		// Grass edges belong immediately below the surface. Rock grain belongs at its world height:
		// moving its texture up to every quarter-step repeats the same strip four times per block.
		this.surfaceTexture = baseState.is(Blocks.GRASS_BLOCK) || baseState.is(Blocks.PODZOL) || baseState.is(Blocks.MYCELIUM);
		boolean pruneAlpha = allowsAlphaPruning(baseState);
		this.faces = sort(base, baseState, loose, cache, pruneAlpha);
		this.snow = snow == null ? null : sort(snow, snowState, null, cache, false);
		// With a layer of snow on it or not: snow on snow is the same snow, and the surface is drawn in place of both.
		this.snowSheet = SnowSheets.snow(baseState.getBlock());
		if (snow == null) {
			cache.bare.putIfAbsent(baseState.getBlock(), this);
		} else {
			cache.snowed.putIfAbsent(baseState.getBlock(), this);
		}
	}

	/**
	 * Only cutout/translucent non-leaf blocks discard alpha == 0 fragments on the GPU.
	 * Solid blocks and forced-solid leaf carriers draw alpha == 0 texels opaquely and must never be alpha-pruned.
	 */
	@SuppressWarnings("deprecation")
	private static boolean allowsAlphaPruning(BlockState state) {
		if (state.getBlock() instanceof LeavesBlock) {
			return false;
		}
		//? if >=1.21.6 {
		/*return net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(state) != net.minecraft.client.renderer.chunk.ChunkSectionLayer.SOLID;
		*///?} else {
		return net.minecraft.client.renderer.ItemBlockRenderTypes.getChunkRenderType(state) != net.minecraft.client.renderer.RenderType.solid();
		//?}
	}

	@SuppressWarnings("unchecked")
	private static List<QuadFace>[] sort(BakedModel model, BlockState state, List<BakedQuad> loose, Cache cache, boolean pruneAlpha) {
		List<QuadFace>[] faces = new List[6];
		for (int i = 0; i < 6; i++) faces[i] = new ArrayList<>();
		for (int i = 0; i <= 6; i++) {
			for (BakedQuad quad : model.getQuads(state, i == 6 ? null : Direction.from3DDataValue(i), RandomSource.create(42))) {
				SpriteAlphaBounds alpha = pruneAlpha && cache != null ? cache.spriteAlpha(QuadAccess.sprite(quad)) : SpriteAlphaBounds.FULL;
				if (alpha.empty) continue;
				QuadFace face = QuadFace.of(quad, alpha);
				if (face != null) {
					if (!face.empty()) faces[QuadAccess.direction(quad).get3DDataValue()].add(face);
				} else if (loose != null) {
					loose.add(quad);
				}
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
		SidecarModelSet second = null;
		long cells = 0;
		TerrainHybrid hybrid = TerrainStorage.hybrid(level, pos);
		if (hybrid != null) {
			Block material = HybridMaterials.block(hybrid.material());
			second = material == null ? null : cache.bare.get(material);
			cells = hybrid.cells() & mask;
			if (second == this || cells == 0 || cells == mask) {
				second = null;
			}
		}
		if (snow == null) {
			TerrainFine fine = TerrainStorage.fine(level, pos);
			if (fine != null && fine.fits(mask)) {
				return fine(level, pos, fine, second, second == null ? 0 : cells);
			}
		}
		Cover cover = cover(level, pos, mask);
		low = cover.low();
		high = cover.high();
		if (MicrovoxelConfig.view().smoothSnow()) {
			long secondCells = second == null ? 0L : cells;
			long snowMask = snow != null ? mask : (snowSheet() ? mask & ~secondCells : 0L) | (second != null && second.snowSheet() ? secondCells : 0L);
			if (snowMask != 0) {
				BakedModel sheet = snowSheet(level, pos, mask, snowMask, low, high, second, secondCells);
				if (sheet != null) return sheet;
			}
		}
		int belowTop = snow == null ? 0 : OctantGround.snowSupport(level, pos.below());
		return second == null ? modelNormalized(mask, low, high, belowTop) : hybrid(second, mask, cells, low, high, belowTop);
	}

	/** Which quarters of each face of a block's cells the blocks beside it hide: faces 0 to 3 in low, 4 and 5 in high. */
	private record Cover(long low, int high) {
	}

	private Cover cover(BlockAndTintGetter level, BlockPos pos, long mask) {
		long low = 0;
		int high = 0;
		if (DevFlags.FACE_CULLING) {
			BlockPos.MutableBlockPos neighborPos = null;
			for (int axis = 0; axis < 3; axis++) {
				for (int side = 0; side < 2; side++) {
					int touching = QuarterMask.boundary(mask, axis, side == 1);
					// A neighbour cannot hide a face where this shape never reaches the block boundary.
					if (touching == 0) continue;
					if (neighborPos == null) neighborPos = new BlockPos.MutableBlockPos();
					neighborPos.setWithOffset(pos, SIDES[axis * 2 + side]);
					BlockState neighbor = level.getBlockState(neighborPos);
					int covered = 0;
					if (dev.microvoxel.terrain.block.TerrainFaceOcclusion.occludes(baseState, neighbor)) {
						if (neighbor.getBlock() instanceof TerrainCarrierBlock) {
							// Of one that looks finer, only the quarters that it fills all of where it is drawn.
							TerrainFine fine = TerrainStorage.fine(level, neighborPos);
							covered = fine != null ? FineMask.down(FineMask.boundary(fine, axis, side == 0))
									: QuarterMask.boundary(TerrainCarrierBlock.mask(level, neighborPos), axis, side == 0);
						} else if (TerrainFaceOcclusion.solidRender(neighbor, level, neighborPos) || !neighbor.canOcclude()) {
							covered = 0xFFFF;
						}
					}
					covered &= touching;
					int face = axis * 2 + side;
					if (face < 4) low |= (long) covered << (face * 16);
					else high |= covered << ((face - 4) * 16);
				}
			}
		}
		return new Cover(low, high);
	}

	/**
	 * A block of the game's own snow, which is what a block of snow terrain that its cells fill all of is kept as,
	 * drawn as its part of the fitted surface: or null where that leaves it as the game draws it.
	 */
	@org.jetbrains.annotations.Nullable
	public BakedModel fullSnow(BlockAndTintGetter level, BlockPos pos) {
		if (!(snowSheet() || snow != null) || !TerrainModel.isTerrainBuild(level) || !MicrovoxelConfig.view().smoothSnow()) {
			return null;
		}
		Cover cover = cover(level, pos, QuarterMask.FULL);
		return snowSheet(level, pos, QuarterMask.FULL, QuarterMask.FULL, cover.low(), cover.high(), null, 0);
	}

	/**
	 * A block of snow drawn as the fitted surface, or null if nothing of it is drawn otherwise for that: as when it is
	 * under more snow and shut in on its sides.
	 */
	private BakedModel snowSheet(BlockAndTintGetter level, BlockPos pos, long mask, long snowMask, long low, int high,
			SidecarModelSet second, long cells) {
		BlockPos above = pos.above();
		BlockState over = level.getBlockState(above);
		long cover = over.getBlock() instanceof TerrainCarrierBlock ? TerrainCarrierBlock.mask(level, above)
				: TerrainFaceOcclusion.solidRender(over, level, above) ? -1L : 0;
		// Cells with nothing over them, or sides that are not hidden, are what the surface may be drawn for.
		boolean open = (mask & ~(mask >>> 16 | (cover & 0xFFFFL) << 48)) != 0;
		for (int face = 0; face < 6 && !open; face++) {
			if (face == 2 || face == 3) continue;
			int touching = QuarterMask.boundary(mask, face >> 1, (face & 1) == 1);
			int covered = face < 4 ? (int) (low >>> (face * 16)) & 0xFFFF : high >>> ((face - 4) * 16) & 0xFFFF;
			open = (touching & ~covered) != 0;
		}
		if (!open) return null;
		SnowSheets.Window window = SnowSheets.window(level, pos, mask, snowMask);
		if (window == null) return null;
		SnowKey key = new SnowKey(this, second, cells, mask, low, high, window);
		try {
			return (TerrainModel) cache.entries.get(key, () -> bakeSheet(mask, low, high, second, cells, window.tops(), window.dips()));
		} catch (ExecutionException error) {
			throw new IllegalStateException("Could not build an Microvoxel snow model", error.getCause());
		}
	}

	@SuppressWarnings("unchecked")
	private TerrainModel bakeSheet(long mask, long neighborsLow, int neighborsHigh, SidecarModelSet second, long cells,
			float[] tops, @org.jetbrains.annotations.Nullable byte[] dips) {
		int[] neighbors = new int[6];
		for (int i = 0; i < 6; i++) neighbors[i] = i < 4 ? (int) (neighborsLow >>> (i * 16)) & 0xFFFF : neighborsHigh >>> ((i - 4) * 16) & 0xFFFF;
		List<BakedQuad>[] culled = new List[6];
		for (int i = 0; i < 6; i++) culled[i] = new ArrayList<>();
		List<BakedQuad> unculled = new ArrayList<>();
		int[] cell = new int[3];
		QuarterGeometry.forEachFace(mask & ~cells, mask, neighbors, (axis, positive, plane, u, v, width, height) -> {
			int across = axis == 0 ? 1 : 0, along = axis == 2 ? 1 : 2;
			cell[axis] = positive ? plane - 1 : plane;
			boolean whole = true;
			for (int a = u; a < u + width && whole; a++) {
				for (int b = v; b < v + height && whole; b++) {
					cell[across] = a;
					cell[along] = b;
					whole = !SnowSheets.dropped(tops, axis, positive, cell[0], cell[1], cell[2]);
				}
			}
			if (whole) {
				addFace(terrainFace(mask, axis, positive, plane, u, v, width, height), axis, positive, culled, unculled);
				return;
			}
			// Only the cells of the rectangle that the surface is not drawn in place of.
			for (int a = u; a < u + width; a++) {
				for (int b = v; b < v + height; b++) {
					cell[across] = a;
					cell[along] = b;
					if (!SnowSheets.dropped(tops, axis, positive, cell[0], cell[1], cell[2])) {
						addFace(terrainFace(mask, axis, positive, plane, a, b, 1, 1), axis, positive, culled, unculled);
					}
				}
			}
		});
		if (second != null) {
			int material = HybridMaterials.id(second.baseState.getBlock());
			QuarterGeometry.forEachFace(cells, mask, neighbors, (axis, positive, plane, u, v, width, height) -> {
				int across = axis == 0 ? 1 : 0, along = axis == 2 ? 1 : 2;
				cell[axis] = positive ? plane - 1 : plane;
				boolean whole = true;
				for (int a = u; a < u + width && whole; a++) {
					for (int b = v; b < v + height && whole; b++) {
						cell[across] = a;
						cell[along] = b;
						whole = !SnowSheets.dropped(tops, axis, positive, cell[0], cell[1], cell[2]);
					}
				}
				if (whole) {
					addHybridFace(second.terrainFace(mask, axis, positive, plane, u, v, width, height), axis, positive, material, culled, unculled);
					return;
				}
				for (int a = u; a < u + width; a++) {
					for (int b = v; b < v + height; b++) {
						cell[across] = a;
						cell[along] = b;
						if (!SnowSheets.dropped(tops, axis, positive, cell[0], cell[1], cell[2])) {
							addHybridFace(second.terrainFace(mask, axis, positive, plane, a, b, 1, 1), axis, positive, material, culled, unculled);
						}
					}
				}
			});
		}
		List<QuadFace>[] surfaceFaces;
		if (snowSheet()) {
			surfaceFaces = faces;
		} else if (snow == null && second != null && second.snowSheet()) {
			surfaceFaces = second.faces;
		} else {
			SidecarModelSet snowBlock = cache.bare(Blocks.SNOW_BLOCK);
			surfaceFaces = snowBlock != null ? snowBlock.faces : faces;
		}
		SnowSheets.append(tops, dips, surfaceFaces, unculled);
		TerrainModel.Quads quads = TerrainModel.Quads.of(culled, unculled);
		TerrainModel model = new TerrainModel(base, () -> quads);
		model.quads();
		return model;
	}

	private static void addFace(FaceQuads part, int axis, boolean positive, List<BakedQuad>[] culled, List<BakedQuad> unculled) {
		List<BakedQuad> side = culled[SIDES[axis * 2 + (positive ? 1 : 0)].get3DDataValue()];
		for (int i = 0; i < part.culled.size(); i++) side.add(part.culled.get(i));
		for (int i = 0; i < part.unculled.size(); i++) unculled.add(part.unculled.get(i));
	}

	private static void addHybridFace(FaceQuads part, int axis, boolean positive, int material, List<BakedQuad>[] culled, List<BakedQuad> unculled) {
		List<BakedQuad> side = culled[SIDES[axis * 2 + (positive ? 1 : 0)].get3DDataValue()];
		for (int i = 0; i < part.culled.size(); i++) side.add(HybridTint.of(part.culled.get(i), material));
		for (int i = 0; i < part.unculled.size(); i++) unculled.add(HybridTint.of(part.unculled.get(i), material));
	}

	/** A block that looks finer than its cells, which are those of the eighths it has, so that nothing else is told of it. */
	private BakedModel fine(BlockAndTintGetter level, BlockPos pos, TerrainFine fine, SidecarModelSet second, long cells) {
		long[] covers = new long[6];
		if (DevFlags.FACE_CULLING) {
			BlockPos.MutableBlockPos neighborPos = new BlockPos.MutableBlockPos();
			for (int face = 0; face < 6; face++) {
				int axis = face >> 1;
				boolean positive = (face & 1) == 1;
				long touching = FineMask.boundary(fine, axis, positive);
				if (touching == 0) continue;
				neighborPos.setWithOffset(pos, SIDES[face]);
				BlockState neighbor = level.getBlockState(neighborPos);
				long covered = 0;
				if (dev.microvoxel.terrain.block.TerrainFaceOcclusion.occludes(baseState, neighbor)) {
					if (neighbor.getBlock() instanceof TerrainCarrierBlock) {
						TerrainFine other = TerrainStorage.fine(level, neighborPos);
						covered = other != null ? FineMask.boundary(other, axis, !positive)
								: FineMask.up(QuarterMask.boundary(TerrainCarrierBlock.mask(level, neighborPos), axis, !positive));
					} else if (TerrainFaceOcclusion.solidRender(neighbor, level, neighborPos) || !neighbor.canOcclude()) {
						covered = -1L;
					}
				}
				covers[face] = covered & touching;
			}
		}
		FineKey key = new FineKey(this, fine, second, cells, covers[0], covers[1], covers[2], covers[3], covers[4], covers[5]);
		try {
			return cache.fine.get(key, () -> bakeFine(fine, covers, second, cells));
		} catch (ExecutionException error) {
			throw new IllegalStateException("Could not build an Microvoxel fine model", error.getCause());
		}
	}

	/**
	 * @param second the material of the quarter cells given, or null for a block all of this one
	 * @param cells  those that are of the second material, which no face is drawn between
	 */
	@SuppressWarnings("unchecked")
	private TerrainModel bakeFine(TerrainFine fine, long[] covers, SidecarModelSet second, long cells) {
		List<BakedQuad>[] culled = new List[6];
		for (int i = 0; i < 6; i++) culled[i] = new ArrayList<>();
		List<BakedQuad> unculled = new ArrayList<>();
		appendFine(fine, ~cells, covers, culled, unculled);
		if (second != null) {
			// Tinted as the second material is, which the block's colours are told by the tint.
			int material = HybridMaterials.id(second.baseState.getBlock());
			List<BakedQuad>[] secondCulled = new List[6];
			for (int i = 0; i < 6; i++) secondCulled[i] = new ArrayList<>();
			List<BakedQuad> secondUnculled = new ArrayList<>();
			second.appendFine(fine, cells, covers, secondCulled, secondUnculled);
			for (int i = 0; i < 6; i++) {
				for (BakedQuad quad : secondCulled[i]) culled[i].add(HybridTint.of(quad, material));
			}
			for (BakedQuad quad : secondUnculled) unculled.add(HybridTint.of(quad, material));
		}
		long mask = fine.coarse();
		for (BakedQuad quad : loose) {
			int[] vertices = QuadAccess.vertices(quad);
			float x = 0, y = 0, z = 0;
			for (int vertex = 0; vertex < 4; vertex++) {
				x += QuadFace.position(vertices, vertex, 0) * 0.25F;
				y += QuadFace.position(vertices, vertex, 1) * 0.25F;
				z += QuadFace.position(vertices, vertex, 2) * 0.25F;
			}
			if (QuarterMask.occupiedOrEmpty(mask, (int) Math.floor(x * 4), (int) Math.floor(y * 4), (int) Math.floor(z * 4))) unculled.add(quad);
		}
		TerrainModel.Quads quads = TerrainModel.Quads.of(culled, unculled);
		TerrainModel model = new TerrainModel(base, () -> quads);
		model.quads();
		return model;
	}

	/** The faces of this material of those of the eighth cells that are in some of the quarter cells. */
	private void appendFine(TerrainFine fine, long part, long[] covers, List<BakedQuad>[] culled, List<BakedQuad> unculled) {
		float[] from = new float[3], to = new float[3], shift = new float[3];
		FineMask.forEachFace(fine, part, covers, (axis, positive, plane, u, v, width, height) -> {
			Direction direction = SIDES[axis * 2 + (positive ? 1 : 0)];
			int across = axis == 0 ? 1 : 0, along = axis == 2 ? 1 : 2;
			float step = 1F / TerrainFine.SIZE, at = plane * step;
			shift[0] = shift[1] = shift[2] = 0;
			from[axis] = at - (positive ? step : 0);
			to[axis] = from[axis] + step;
			from[across] = u * step; to[across] = (u + width) * step;
			from[along] = v * step; to[along] = (v + height) * step;
			shift[axis] = at - (positive ? 1 : 0);
			if (axis != 1 && surfaceTexture) {
				shift[1] = surfaceTopFine(fine, axis, positive, plane, u, v, width, height) * step - 1.0F;
			}
			append(faces, direction, shift, from, to, step, culled[direction.get3DDataValue()], unculled);
		});
	}

	/** A block of this material, but for the cells of the second. Rare enough not to be looked for without a lock. */
	private BakedModel hybrid(SidecarModelSet second, long mask, long cells, long low, int high, int belowTop) {
		int floor = snow == null ? 0 : QuarterSnow.floor(mask, belowTop);
		HybridKey key = new HybridKey(this, second, mask, cells, low, high, floor);
		try {
			return (TerrainModel) cache.entries.get(key, () -> bake(mask, low, high, floor, second, cells));
		} catch (ExecutionException error) {
			throw new IllegalStateException("Could not build an Microvoxel hybrid model", error.getCause());
		}
	}

	public BakedModel model(long mask, long low, int high) {
		return model(mask, low, high, 0xFFFF);
	}

	public BakedModel model(long mask, long low, int high, int belowTop) {
		// Neighbour cells outside our boundary change no quad, and must not split the cached model.
		low = QuarterMask.coveredLow(mask, low);
		high = QuarterMask.coveredHigh(mask, high);
		return modelNormalized(mask, low, high, belowTop);
	}

	/** Coverage from a world query was intersected already, as public model queries are above. */
	private BakedModel modelNormalized(long mask, long low, int high, int belowTop) {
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
			model = (TerrainModel) cache.entries.get(key, () -> bake(key));
		} catch (ExecutionException error) {
			throw new IllegalStateException("Could not build an Microvoxel quarter model", error.getCause());
		}
		cache.recent.set(slot, new Recent(this, mask, low, high, floor, model));
		if (cache.entries.getIfPresent(key) != model) {
			// It was let go as it was being put, and the removal may have looked at the slot before it was there.
			cache.forget(key, model);
		}
		return model;
	}

	private TerrainModel bake(Key key) {
		return bake(key.mask, key.neighborsLow, key.neighborsHigh, key.snowFloor, null, 0);
	}

	/**
	 * @param second the material of the cells given, or null for a block all of this one
	 * @param cells  those of the mask that are of the second material, which no face is drawn between
	 */
	@SuppressWarnings("unchecked")
	private TerrainModel bake(long mask, long neighborsLow, int neighborsHigh, int snowFloor, SidecarModelSet second, long cells) {
		int[] neighbors = new int[6];
		for (int i = 0; i < 6; i++) neighbors[i] = i < 4 ? (int) (neighborsLow >>> (i * 16)) & 0xFFFF : neighborsHigh >>> ((i - 4) * 16) & 0xFFFF;
		List<BakedQuad>[] culled = new List[6];
		for (int i = 0; i < 6; i++) culled[i] = new ArrayList<>();
		List<BakedQuad> unculled = new ArrayList<>();
		boolean snowHeightField = snow != null && QuarterMask.isHeightField(mask);
		QuarterGeometry.forEachFace(mask & ~cells, mask, neighbors, (axis, positive, plane, u, v, width, height) -> {
			Direction direction = SIDES[axis * 2 + (positive ? 1 : 0)];
			if (snowHeightField && direction == Direction.UP) {
				// A merged heightfield top lies under the snow. Interior overhang faces still need terrain.
				return;
			}
			FaceQuads part = terrainFace(mask, axis, positive, plane, u, v, width, height);
			for (int i = 0; i < part.culled.size(); i++) culled[direction.get3DDataValue()].add(part.culled.get(i));
			for (int i = 0; i < part.unculled.size(); i++) unculled.add(part.unculled.get(i));
		});
		if (second != null) {
			// Tinted as the second material is, which the block's colours are told by the tint.
			int material = HybridMaterials.id(second.baseState.getBlock());
			QuarterGeometry.forEachFace(cells, mask, neighbors, (axis, positive, plane, u, v, width, height) -> {
				Direction direction = SIDES[axis * 2 + (positive ? 1 : 0)];
				if (snowHeightField && direction == Direction.UP) {
					return;
				}
				FaceQuads part = second.terrainFace(mask, axis, positive, plane, u, v, width, height);
				for (int i = 0; i < part.culled.size(); i++) culled[direction.get3DDataValue()].add(HybridTint.of(part.culled.get(i), material));
				for (int i = 0; i < part.unculled.size(); i++) unculled.add(HybridTint.of(part.unculled.get(i), material));
			});
		}
		for (BakedQuad quad : loose) {
			int[] vertices = QuadAccess.vertices(quad);
			float x = 0, y = 0, z = 0;
			for (int vertex = 0; vertex < 4; vertex++) {
				x += QuadFace.position(vertices, vertex, 0) * 0.25F;
				y += QuadFace.position(vertices, vertex, 1) * 0.25F;
				z += QuadFace.position(vertices, vertex, 2) * 0.25F;
			}
			if (QuarterMask.occupiedOrEmpty(mask, (int) Math.floor(x * 4), (int) Math.floor(y * 4), (int) Math.floor(z * 4))) unculled.add(quad);
		}
		if (snow != null) appendSnow(mask, snowFloor, culled, unculled);
		TerrainModel.Quads quads = TerrainModel.Quads.of(culled, unculled);
		TerrainModel model = new TerrainModel(base, () -> quads);
		model.quads();
		return model;
	}

	private FaceQuads terrainFace(long solid, int axis, boolean positive, int plane, int u, int v, int width, int height) {
		if (axis != 1 && surfaceTexture) {
			int yEnd = axis == 0 ? u + width : v + height;
			int capY = surfaceTopQuarter(solid, axis, positive, plane, u, v, width, height);
			if (capY > yEnd) {
				return bakeFace(new QuarterGeometry.Face(axis, positive, plane, u, v, width, height), capY);
			}
		}
		return terrainFace(axis, positive, plane, u, v, width, height);
	}

	private FaceQuads terrainFace(int axis, boolean positive, int plane, int u, int v, int width, int height) {
		int first = u * (9 - u) / 2 + width - 1, second = v * (9 - v) / 2 + height - 1;
		int rectangle = ((axis * 2 + (positive ? 1 : 0)) * 4 + plane - (positive ? 1 : 0)) * 100 + first * 10 + second;
		FaceQuads held = recentFaces.get(rectangle);
		if (held != null) return held;
		FaceKey key = new FaceKey(this, rectangle);
		FaceQuads result;
		try {
			result = (FaceQuads) cache.entries.get(key, () -> bakeFace(new QuarterGeometry.Face(axis, positive, plane, u, v, width, height), -1));
		} catch (ExecutionException error) {
			throw new IllegalStateException("Could not cut an Microvoxel terrain face", error.getCause());
		}
		recentFaces.set(rectangle, result);
		if (cache.entries.getIfPresent(key) != result) cache.forget(key, result);
		return result;
	}

	private FaceQuads bakeFace(QuarterGeometry.Face face, int surfaceTop) {
		int axis = face.axis(), u = axis == 0 ? 1 : 0, v = axis == 2 ? 1 : 2;
		Direction direction = SIDES[axis * 2 + (face.positive() ? 1 : 0)];
		float[] from = new float[3], to = new float[3], shift = new float[3];
		float plane = face.plane() * 0.25F;
		from[axis] = plane - (face.positive() ? 0.25F : 0);
		to[axis] = from[axis] + 0.25F;
		from[u] = face.u() * 0.25F; to[u] = (face.u() + face.width()) * 0.25F;
		from[v] = face.v() * 0.25F; to[v] = (face.v() + face.height()) * 0.25F;
		shift[axis] = plane - (face.positive() ? 1 : 0);
		if (axis != 1 && surfaceTexture) {
			shift[1] = surfaceTop >= 0 ? surfaceTop * 0.25F - 1.0F : to[1] - 1.0F;
		}
		List<BakedQuad> culled = new ArrayList<>(), unculled = new ArrayList<>();
		append(faces, direction, shift, from, to, 0.25F, culled, unculled);
		return new FaceQuads(List.copyOf(culled), List.copyOf(unculled));
	}

	/**
	 * Returns the vertical quarter coordinate (1..4) of the true grass/surface top above a side face rectangle.
	 * When every column along the rectangle's top edge is capped by solid cells of the same block, advancing past
	 * them keeps the grass fringe at the real surface and exposes pure dirt below (allowing overlay quads to cull).
	 */
	public static int surfaceTopQuarter(long solid, int axis, boolean positive, int plane, int u, int v, int width, int height) {
		int cellAxis = positive ? plane - 1 : plane;
		int yEnd;
		int strip;
		if (axis == 0) {
			yEnd = u + width;
			if (yEnd >= 4) return 4;
			strip = (0x1111 >>> ((4 - height) << 2)) << (cellAxis + (v << 2));
		} else {
			yEnd = v + height;
			if (yEnd >= 4) return 4;
			strip = (((1 << width) - 1) << u) << (cellAxis << 2);
		}
		int capY = yEnd;
		while (capY < 4 && (((int) (solid >>> (capY << 4))) & strip) == strip) {
			capY++;
		}
		return capY;
	}

	/** Returns the vertical eighth coordinate (1..8) of the true surface top above a fine side face rectangle. */
	public static int surfaceTopFine(long[] layers, int offset, int axis, boolean positive, int plane, int u, int v, int width, int height) {
		int cellAxis = positive ? plane - 1 : plane;
		int yEnd;
		long strip;
		if (axis == 0) {
			yEnd = u + width;
			if (yEnd >= 8) return 8;
			strip = (0x0101_0101_0101_0101L >>> ((8 - height) << 3)) << (cellAxis + (v << 3));
		} else {
			yEnd = v + height;
			if (yEnd >= 8) return 8;
			strip = (((1L << width) - 1L) << u) << (cellAxis << 3);
		}
		int capY = yEnd;
		while (capY < 8 && (layers[offset + capY] & strip) == strip) {
			capY++;
		}
		return capY;
	}

	/** Returns the vertical eighth coordinate (1..8) of the true surface top above a {@link TerrainFine} side face rectangle. */
	public static int surfaceTopFine(TerrainFine fine, int axis, boolean positive, int plane, int u, int v, int width, int height) {
		int cellAxis = positive ? plane - 1 : plane;
		int yEnd;
		long strip;
		if (axis == 0) {
			yEnd = u + width;
			if (yEnd >= 8) return 8;
			strip = (0x0101_0101_0101_0101L >>> ((8 - height) << 3)) << (cellAxis + (v << 3));
		} else {
			yEnd = v + height;
			if (yEnd >= 8) return 8;
			strip = (((1L << width) - 1L) << u) << (cellAxis << 3);
		}
		int capY = yEnd;
		while (capY < 8 && (fine.layer(capY) & strip) == strip) {
			capY++;
		}
		return capY;
	}

	private void appendSnow(long mask, int floor, List<BakedQuad>[] culled, List<BakedQuad> unculled) {
		float[] step = {0.25F, 0.125F, 0.25F}, from = new float[3], to = new float[3], shift = new float[3];
		for (int level = 0; level <= 4; level++) {
			int cells = level == 0 ? floor : QuarterSnow.footprint(mask, level);
			if (cells == 0) continue;
			byte[] footprint = new byte[16];
			for (int cell = 0; cell < 16; cell++) footprint[cell] = (byte) (cells >> cell & 1);
			for (TerrainTemplate.Face face : new TerrainTemplate(4, footprint).faces()) {
				Direction direction = SIDES[face.axis() * 2 + (face.positive() ? 1 : 0)];
				if (direction == Direction.DOWN) continue;
				int axis = face.axis(), u = axis == 0 ? 1 : 0, v = axis == 2 ? 1 : 2;
				shift[0] = shift[1] = shift[2] = 0;
				float plane = face.plane() * step[axis];
				from[axis] = plane - (face.positive() ? step[axis] : 0); to[axis] = from[axis] + step[axis];
				from[u] = face.u() * step[u]; to[u] = (face.u() + face.width()) * step[u];
				from[v] = face.v() * step[v]; to[v] = (face.v() + face.height()) * step[v];
				from[1] += level * 0.25F; to[1] += level * 0.25F;
				shift[1] = level * 0.25F;
				if (axis != 1) shift[axis] = plane - (face.positive() ? 1 : 0);
				append(snow, direction, shift, from, to, step[axis], culled[direction.get3DDataValue()], unculled);
			}
		}
	}

	private static void append(List<QuadFace>[] source, Direction direction, float[] shift, float[] from, float[] to,
			float depthLimit, List<BakedQuad> culled, List<BakedQuad> unculled) {
		int axis = direction.getAxis().ordinal();
		boolean positive = direction.getAxisDirection() == Direction.AxisDirection.POSITIVE;
		for (QuadFace face : source[direction.get3DDataValue()]) {
			float plane = face.plane() + shift[axis], depth = positive ? to[axis] - plane : plane - from[axis];
			if (depth < -QuadFace.EPSILON || depth >= depthLimit - QuadFace.EPSILON) continue;
			BakedQuad quad = face.cut(shift, from, to);
			if (quad != null) {
				boolean boundary = depth < QuadFace.EPSILON && (Math.abs(plane) < QuadFace.EPSILON || Math.abs(plane - 1) < QuadFace.EPSILON);
				(boundary ? culled : unculled).add(quad);
			}
		}
	}
}
