package dev.microvoxel.client.compat;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Map;

import dev.microvoxel.client.model.BrickGeometry;
import dev.microvoxel.client.model.BrickSectionData;
import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.client.model.DirectQuad;
import dev.microvoxel.client.model.SectionPlaneMerger;
import dev.microvoxel.client.model.SidecarModelAccess;
import dev.microvoxel.client.model.SidecarModelSet;
import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import dev.microvoxel.terrain.geometry.FineMask;
import dev.microvoxel.terrain.geometry.QuarterGeometry;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.caffeinemc.mods.sodium.client.model.light.data.ArrayLightDataCache;
import net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildBuffers;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.buffers.BakedChunkModelBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.DefaultMaterials;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.Material;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.caffeinemc.mods.sodium.client.world.LevelSlice;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * Sodium 0.8 Section-Native Direct Mesher for {@link TerrainCarrierBlock} with section-level cross-block greedy
 * plane merging ({@link SectionPlaneMerger}).
 *
 * <p>Bypasses {@code BakedQuad}, {@code ModelData}, {@code TerrainModel}, {@code SidecarModelSet.Cache}, and per-quad
 * {@code SmoothLightPipeline} overhead by:
 * <ol>
 *   <li>Caching the 18 x 18 x 18 section + halo geometry directly from SOA {@link TerrainSectionSnapshot}s.</li>
 *   <li>Extracting exposed 1/4 and 1/8 rectangles zero-alloc via {@link QuarterGeometry} and {@link FineMask}.</li>
 *   <li>Bucketing exposed faces by section plane and merging coplanar, same-material, light-compatible microvoxel faces
 *       across adjacent blocks up to one full block ({@code <= 1.0} block span, preserving exact texture-atlas UV
 *       bounds, texel density, and full Iris/shader compatibility).</li>
 *   <li>Computing smooth 4-corner AO + lightmap at most once per (block, plane) in an L1-hot per-plane cache and
 *       interpolating merged vertices directly from each vertex's containing block.</li>
 *   <li>Pushing vertices directly into Sodium's routed {@link ChunkMeshBufferBuilder}s with full Iris shader tags.</li>
 * </ol>
 */
public final class SodiumDirectMesher {
	private static final int HALO = 18;
	private static final int HALO_VOL = HALO * HALO * HALO;
	/** Halo block classification: 0 unknown, 1 full solid vanilla, 2 quarter carrier, 3 fine carrier, 4 open/other. */
	private static final byte KIND_UNKNOWN = 0, KIND_SOLID = 1, KIND_QUARTER = 2, KIND_FINE = 3, KIND_OTHER = 4;
	/** Sides ordered by axis * 2 + positive (matching QuarterGeometry & FineMask). */
	private static final Direction[] SIDES = {
			Direction.WEST, Direction.EAST, Direction.DOWN, Direction.UP, Direction.NORTH, Direction.SOUTH
	};
	private static final ModelQuadFacing[] FACING_BY_DIR = new ModelQuadFacing[6];

	static {
		for (Direction d : Direction.values()) {
			FACING_BY_DIR[d.get3DDataValue()] = ModelQuadFacing.fromDirection(d);
		}
	}

	/** 18 x 18 x 18 lazy section + 1-block halo cache reused per Sodium worker thread. */
	private final byte[] haloKind = new byte[HALO_VOL];
	private final long[] haloMask = new long[HALO_VOL];
	private final BlockState[] haloState = new BlockState[HALO_VOL];

	/** Reused per-block scratch buffers (zero heap allocation per block). */
	private final long[] selfFine = new long[TerrainFine.SIZE];
	private final int[] qCovers = new int[6];
	private final long[] fCovers = new long[6];
	private final float[] from = new float[3], to = new float[3], shift = new float[3];
	private final float[] vxArr = new float[4], vyArr = new float[4], vzArr = new float[4];
	private final float[] vuArr = new float[4], vvArr = new float[4];
	private final float[] vAo = new float[4];
	private final int[] vLight = new int[4];
	private final int[] vBxArr = new int[4], vByArr = new int[4], vBzArr = new int[4];
	private final ChunkVertexEncoder.Vertex[] quad = ChunkVertexEncoder.Vertex.uninitializedQuad();
	private final BlockPos.MutableBlockPos scratchPos = new BlockPos.MutableBlockPos();

	/** Per-block lazy smooth lighting cache (used for immediate unqueued emission and rare non-flush quads). */
	private int lightValidBits; // bits 0..5 = outer valid, bits 6..11 = inner valid
	private final float[] cornerAo = new float[12 * 4];
	private final float[] cornerSl = new float[12 * 4];
	private final float[] cornerBl = new float[12 * 4];
	private final float[] shadeByDir = new float[6];

	/** Per-block light-word cache during plane queuing (bits 0..5 = outer dir3d, bit 6 = self). */
	private int queueLightValid;
	private final int[] queueOutWord = new int[6];
	private int queueInWord;

	/** Per-plane blended 4-corner smooth lighting cache during flush (256 blocks per plane, L1-resident). */
	private final short[] planeCornerStamp = new short[256];
	private final float[] planeCornerAo = new float[256 * 4];
	private final float[] planeCornerSl = new float[256 * 4];
	private final float[] planeCornerBl = new float[256 * 4];
	private final float[] tmpOutAo = new float[4], tmpOutSl = new float[4], tmpOutBl = new float[4];
	private final float[] tmpInAo = new float[4], tmpInSl = new float[4], tmpInBl = new float[4];
	private int activePlaneKey = -1;
	private short activePlaneStamp = 0;

	/** Section-level cross-block greedy mergers (quarter always allocated; fine and half-LOD allocated lazily on demand). */
	private final SectionPlaneMerger quarterMerger = new SectionPlaneMerger(4);
	private @Nullable SectionPlaneMerger fineMerger;
	private @Nullable SectionPlaneMerger halfMerger;
	/** Per-section Tight-AABB Brick DDA builder (active only when -Dmicrovoxel.brickDda=true without Iris). */
	private final BrickSectionData.Builder brickBuilder = new BrickSectionData.Builder();
	private final int[] brickDirLights = new int[6];
	private @Nullable BrickSectionData builtBricks;
	private boolean brickDdaActive;

	/** Section-level interned payload table for (models, mat, route, tintAbgr, surfaceTop, irisId) -> 1-based id. */
	private SidecarModelSet[] entryModels = new SidecarModelSet[64];
	private Material[] entryMat = new Material[64];
	private int[] entryRoute = new int[64];
	private int[] entryTint = new int[64];
	private int[] entrySurfaceTop = new int[64];
	private int[] entryIrisId = new int[64];
	private int[] entryHash = new int[256];
	private int entryCount;

	/** Reused queuing context fields so face extraction callbacks allocate zero closures. */
	private SidecarModelSet curModels;
	private DirectQuad[][] curDirectFaces;
	private byte[] curCrossFlags;
	private Material curMat;
	private BlockState curBaseState;
	private boolean curSurfaceTex;
	private long curSolidMask;
	private int curRoute, curIrisId, curBx, curBy, curBz, curWx, curWy, curWz;
	private int curTint0;
	private int curCachedPayload, curCachedSurfaceTop, curCachedTint;
	private SectionPlaneMerger curMerger;

	private final QuarterGeometry.FaceConsumer quarterQueueConsumer = this::onQuarterQueueFace;
	private final QuarterGeometry.FaceConsumer fineQueueConsumer = this::onFineQueueFace;
	private final QuarterGeometry.FaceConsumer halfQueueConsumer = this::onHalfQueueFace;
	private final SectionPlaneMerger.RectConsumer quarterFlushConsumer = (side, planeCoord, gu, gv, w, h, payload) ->
			emitMergedRect(4, 0.25f, 2, side, planeCoord, gu, gv, w, h, payload);
	private final SectionPlaneMerger.RectConsumer fineFlushConsumer = (side, planeCoord, gu, gv, w, h, payload) ->
			emitMergedRect(8, 0.125f, 3, side, planeCoord, gu, gv, w, h, payload);
	private final SectionPlaneMerger.RectConsumer halfFlushConsumer = (side, planeCoord, gu, gv, w, h, payload) ->
			emitMergedRect(2, 0.5f, 1, side, planeCoord, gu, gv, w, h, payload);

	/** Per-section sprite/material caches to minimize virtual/map lookups. */
	private final Map<TextureAtlasSprite, Boolean> solidSprites = new IdentityHashMap<>();
	private final Map<TextureAtlasSprite, Boolean> cutoutSprites = new IdentityHashMap<>();

	private LevelSlice slice;
	private BlockAndTintGetter blockView;
	private ArrayLightDataCache lightCache;
	private DarkTerrainSlice darkSlice;
	private @Nullable TerrainSectionSnapshot centerSnap;
	private @Nullable DarkTerrain.Section dark;
	private BakedChunkModelBuilder solidBuilder, cutoutBuilder;
	private BlockColors blockColors;
	private boolean smoothLighting;
	private boolean shadersActive;
	private boolean shadowSplitActive;
	private boolean lodSplitActive;
	private boolean splitRoutingActive;
	private @Nullable Object2IntMap<BlockState> irisBlockIds;
	private boolean haloCleared;
	private int originX, originY, originZ;
	private boolean hasBodies;
	private boolean lastBlockFaces;
	private int activeSolidRoute, activeCutoutRoute;

	/** Called at the start of {@code ChunkBuilderMeshingTask.execute}. */
	public void begin(LevelSlice slice, ArrayLightDataCache lightCache, ChunkBuildBuffers buffers,
			int originX, int originY, int originZ, int sectionIndex) {
		this.slice = slice;
		this.blockView = slice;
		this.lightCache = lightCache;
		this.darkSlice = (DarkTerrainSlice) (Object) slice;
		this.centerSnap = darkSlice.microvoxel$relativeSection(0, 0, 0);
		this.dark = darkSlice.microvoxel$darkSection();
		this.solidBuilder = (BakedChunkModelBuilder) buffers.get(DefaultTerrainRenderPasses.SOLID);
		this.cutoutBuilder = (BakedChunkModelBuilder) buffers.get(DefaultTerrainRenderPasses.CUTOUT);
		this.originX = originX;
		this.originY = originY;
		this.originZ = originZ;
		this.haloCleared = false;
		this.hasBodies = centerSnap != null && centerSnap.bodies().length != 0;
		this.lastBlockFaces = false;
		this.solidSprites.clear();
		this.cutoutSprites.clear();
		this.quarterMerger.reset();
		if (this.fineMerger != null) {
			this.fineMerger.reset();
		}
		if (this.halfMerger != null) {
			this.halfMerger.reset();
		}
		this.brickBuilder.reset(sectionIndex);
		this.builtBricks = null;
		this.brickDdaActive = BrickDdaSupport.active();
		clearPayloads();
		if (centerSnap != null && centerSnap.size() > 0) {
			Minecraft mc = Minecraft.getInstance();
			this.blockColors = mc.getBlockColors();
			this.smoothLighting = Minecraft.useAmbientOcclusion();
			this.shadersActive = IrisShadows.shaderPackInUse();
			this.shadowSplitActive = SodiumShadowSplit.wanted();
			this.lodSplitActive = SodiumShadowSplit.lodWanted();
			this.splitRoutingActive = this.shadowSplitActive || this.lodSplitActive;
			this.irisBlockIds = this.shadersActive ? IrisShadows.blockIds() : null;
			for (Direction d : Direction.values()) {
				shadeByDir[d.get3DDataValue()] = blockView.getShade(d, true);
			}
		} else {
			this.shadowSplitActive = false;
			this.lodSplitActive = false;
			this.splitRoutingActive = false;
		}
	}

	/** Whether the most recent {@link #tryEmit} call queued or emitted at least one visible face. */
	public boolean lastBlockHadFaces() {
		return lastBlockFaces;
	}

	/**
	 * Attempts to directly emit (or queue for cross-block section merging) all quads of a {@link TerrainCarrierBlock}.
	 *
	 * @return {@code true} if fully handled directly; {@code false} to fall back to Sodium's {@code BlockRenderer}
	 */
	public boolean tryEmit(BlockState state, BlockPos pos, BlockPos modelOffset, SidecarModelAccess access) {
		this.lastBlockFaces = false;
		TerrainSectionSnapshot center = this.centerSnap;
		if (center == null || center.size() == 0) {
			return false;
		}
		TerrainCarrierBlock carrier = (TerrainCarrierBlock) state.getBlock();
		// Translucent (ice, powder snow) and snow-covered carriers fall back cleanly to BlockRenderer / SnowSheets.
		if (state.getValue(TerrainCarrierBlock.SNOW) || access.microvoxel$translucent(state)) {
			return false;
		}
		SidecarModelSet models = access.microvoxel$models();
		if (!models.directEligible()) {
			return false;
		}
		if (MicrovoxelConfig.view().smoothSnow() && models.isSnowSheet()) {
			return false;
		}
		Material primaryMat = resolveMaterial(carrier, models.baseState());
		if (primaryMat == null) {
			return false;
		}
		int bx = pos.getX() - originX, by = pos.getY() - originY, bz = pos.getZ() - originZ;
		if ((bx | by | bz) < 0 || bx >= 16 || by >= 16 || bz >= 16) {
			return false;
		}

		// Tilted rock bodies draw extra angled rock skins via BlockRenderer -> fall back only on blocks touched by a body.
		if (hasBodies && (dark == null || !dark.edge())) {
			for (RockBody body : center.bodies()) {
				if (body.cells(pos.getX(), pos.getY(), pos.getZ()) != 0L) {
					return false;
				}
			}
		}

		int idx = TerrainSectionSnapshot.index(bx, by, bz);
		long mask = center.mask(idx);
		if (mask == 0L) {
			mask = QuarterMask.FULL;
		}
		boolean wholeDark = false;
		boolean halvedDark = false;
		if (mask != QuarterMask.FULL && dark != null) {
			if (dark.whole(slice, pos)) {
				mask = QuarterMask.FULL;
				wholeDark = true;
			} else if (dark.halved()) {
				mask = QuarterMask.halved(mask);
				halvedDark = true;
			}
		}

		// Check hybrid second material zero-alloc via SOA
		SidecarModelSet second = null;
		Material secondMat = null;
		long secondCells = 0L;
		if (!wholeDark && center.hybridCount() != 0) {
			long hc = center.hybridCells(idx);
			if (hc != 0L) {
				if (halvedDark) {
					hc = QuarterMask.halved(hc);
					if (!TerrainHybrid.fits(mask, hc)) hc = 0L;
				}
				if (hc != 0L) {
					int matId = center.hybridMaterial(idx);
					Block secondBlock = HybridMaterials.block(matId);
					second = secondBlock == null ? null : models.bareSecond(secondBlock);
					long clamped = hc & mask;
					if (second == null || second == models || clamped == 0L || clamped == mask) {
						second = null;
					} else {
						if (!second.directEligible() || (MicrovoxelConfig.view().smoothSnow() && second.isSnowSheet())) {
							return false;
						}
						secondMat = resolveMaterial(null, second.baseState());
						if (secondMat == null) {
							return false;
						}
						secondCells = clamped;
					}
				}
			}
		}

		// Check 1/8 fine geometry zero-alloc via SOA
		boolean isFine = !wholeDark && !halvedDark && center.copyFineLayers(idx, selfFine, 0)
				&& TerrainFine.coarse(selfFine, 0) == mask;

		if (!haloCleared) {
			Arrays.fill(haloKind, KIND_UNKNOWN);
			haloCleared = true;
		}
		// Seed this center cell in halo for immediate reuse by subsequent neighbors in the section loop
		int haloIdx = (bx + 1) + HALO * ((bz + 1) + HALO * (by + 1));
		haloKind[haloIdx] = isFine ? KIND_FINE : KIND_QUARTER;
		haloMask[haloIdx] = mask;
		haloState[haloIdx] = state;

		int irisId = shadersActive && irisBlockIds != null ? irisBlockIds.getOrDefault(state, -1) : -1;
		byte emission = (byte) state.getLightEmission();
		int wx = pos.getX(), wy = pos.getY(), wz = pos.getZ();

		// Route eligible 1/8 fine blocks (fineLeaves, corals) and high-face 1/4 blocks to the Tight-AABB Brick DDA pass.
		if (brickDdaActive && second == null && emission == 0 && primaryMat == DefaultMaterials.SOLID
				&& !wholeDark && !halvedDark
				&& modelOffset.getX() == bx && modelOffset.getY() == by && modelOffset.getZ() == bz
				&& tryEmitBrick(models, mask, isFine, wx, wy, wz, bx, by, bz)) {
			return true;
		}

		// Queue into section-level plane merger when cross-block merging is enabled and offset/emission are standard.
		boolean canQueue = DevFlags.CROSS_BLOCK_MERGE && emission == 0
				&& modelOffset.getX() == bx && modelOffset.getY() == by && modelOffset.getZ() == bz;

		if (canQueue) {
			int route = carrier.leaves() ? ShadowSplitBuilder.LEAVES : ShadowSplitBuilder.DETAIL;
			this.queueLightValid = 0;
			if (isFine) {
				computeFineCovers(models.baseState(), bx, by, bz);
				SectionPlaneMerger fm = this.fineMerger;
				if (fm == null) {
					fm = this.fineMerger = new SectionPlaneMerger(8);
				}
				queueFinePart(fm, models, primaryMat, ~secondCells, route, wx, wy, wz, bx, by, bz, irisId);
				if (second != null) {
					queueFinePart(fm, second, secondMat, secondCells, route, wx, wy, wz, bx, by, bz, irisId);
				}
			} else {
				computeQuarterCovers(models.baseState(), mask, bx, by, bz);
				queueQuarterPart(quarterMerger, models, primaryMat, mask & ~secondCells, mask, route, wx, wy, wz, bx, by, bz, irisId);
				if (second != null) {
					queueQuarterPart(quarterMerger, second, secondMat, secondCells, mask, route, wx, wy, wz, bx, by, bz, irisId);
				}
			}
			if (lodSplitActive && !halvedDark) {
				long halfMask = QuarterMask.halved(mask);
				long halfSecond = 0L;
				if (second != null) {
					long hc = QuarterMask.halved(secondCells);
					if (TerrainHybrid.fits(halfMask, hc)) {
						halfSecond = hc & halfMask;
					}
				}
				computeHalfCovers(models.baseState(), halfMask, bx, by, bz);
				SectionPlaneMerger hm = this.halfMerger;
				if (hm == null) {
					hm = this.halfMerger = new SectionPlaneMerger(2);
				}
				queueHalfPart(hm, models, primaryMat, halfMask & ~halfSecond, halfMask, ShadowSplitBuilder.HALF_LOD, wx, wy, wz, bx, by, bz, irisId);
				if (second != null && halfSecond != 0L) {
					queueHalfPart(hm, second, secondMat, halfSecond, halfMask, ShadowSplitBuilder.HALF_LOD, wx, wy, wz, bx, by, bz, irisId);
				}
			}
			return true;
		}

		// Immediate single-block emission path (emissive blocks, non-standard offset, or crossBlockMerge=false).
		this.lightValidBits = 0;
		float offX = modelOffset.getX(), offY = modelOffset.getY(), offZ = modelOffset.getZ();
		if (isFine) {
			computeFineCovers(models.baseState(), bx, by, bz);
			emitFinePart(models, primaryMat, ~secondCells, wx, wy, wz, offX, offY, offZ, bx, by, bz, irisId, emission);
			if (second != null) {
				emitFinePart(second, secondMat, secondCells, wx, wy, wz, offX, offY, offZ, bx, by, bz, irisId, emission);
			}
		} else {
			computeQuarterCovers(models.baseState(), mask, bx, by, bz);
			emitQuarterPart(models, primaryMat, mask & ~secondCells, mask, wx, wy, wz, offX, offY, offZ, bx, by, bz, irisId, emission);
			if (second != null) {
				emitQuarterPart(second, secondMat, secondCells, mask, wx, wy, wz, offX, offY, offZ, bx, by, bz, irisId, emission);
			}
		}
		if (lodSplitActive && !halvedDark) {
			int prevRoute = carrier.leaves() ? ShadowSplitBuilder.LEAVES : ShadowSplitBuilder.DETAIL;
			long halfMask = QuarterMask.halved(mask);
			long halfSecond = 0L;
			if (second != null) {
				long hc = QuarterMask.halved(secondCells);
				if (TerrainHybrid.fits(halfMask, hc)) {
					halfSecond = hc & halfMask;
				}
			}
			computeHalfCovers(models.baseState(), halfMask, bx, by, bz);
			((ShadowSplitBuilder) solidBuilder).microvoxel$route(ShadowSplitBuilder.HALF_LOD);
			((ShadowSplitBuilder) cutoutBuilder).microvoxel$route(ShadowSplitBuilder.HALF_LOD);
			try {
				emitQuarterPart(models, primaryMat, halfMask & ~halfSecond, halfMask, wx, wy, wz, offX, offY, offZ, bx, by, bz, irisId, emission);
				if (second != null && halfSecond != 0L) {
					emitQuarterPart(second, secondMat, halfSecond, halfMask, wx, wy, wz, offX, offY, offZ, bx, by, bz, irisId, emission);
				}
			} finally {
				((ShadowSplitBuilder) solidBuilder).microvoxel$route(prevRoute);
				((ShadowSplitBuilder) cutoutBuilder).microvoxel$route(prevRoute);
			}
		}
		return true;
	}

	/** Whether the current section accumulated at least one Brick DDA proxy block. */
	public boolean hasBrickData() {
		return !brickBuilder.isEmpty();
	}

	/** Returns and clears the frozen {@link BrickSectionData} produced by {@link #flush()}. */
	public @Nullable BrickSectionData takeBrickData() {
		BrickSectionData data = this.builtBricks;
		this.builtBricks = null;
		return data;
	}

	private boolean tryEmitBrick(SidecarModelSet models, long mask, boolean isFine,
			int wx, int wy, int wz, int bx, int by, int bz) {
		int matId = BrickMaterialPalette.getOrRegister(models);
		if (matId < 0) {
			return false;
		}
		int bounds;
		int exposedHull;
		int replacedFaces;
		if (isFine) {
			computeFineCovers(models.baseState(), bx, by, bz);
			bounds = BrickGeometry.tightFineBounds(selfFine, 0);
			if (bounds == 0) {
				return true;
			}
			if (BrickGeometry.isSolidFineBox(selfFine, 0, bounds)) {
				return false;
			}
			exposedHull = BrickGeometry.exposedFineHullFaces(bounds, fCovers);
			if (exposedHull == 0) {
				return true;
			}
			replacedFaces = BrickGeometry.countExposedFineFaces(selfFine, 0, fCovers);
		} else {
			computeQuarterCovers(models.baseState(), mask, bx, by, bz);
			bounds = BrickGeometry.tightQuarterBounds(mask);
			if (bounds == 0) {
				return true;
			}
			if (BrickGeometry.isSolidQuarterBox(mask, bounds)) {
				return false;
			}
			replacedFaces = BrickGeometry.countExposedQuarterFaces(mask, qCovers, DevFlags.BRICK_DDA_MIN_FACES + 1);
			if (replacedFaces <= DevFlags.BRICK_DDA_MIN_FACES) {
				return false;
			}
			exposedHull = BrickGeometry.exposedQuarterHullFaces(bounds, qCovers);
			if (exposedHull == 0) {
				return true;
			}
		}

		// Pack per-direction outer light/AO and self interior light/AO for the brick header
		for (int dir3d = 0; dir3d < 6; dir3d++) {
			Direction d = Direction.from3DDataValue(dir3d);
			int w = lightCache.get(wx + d.getStepX(), wy + d.getStepY(), wz + d.getStepZ());
			int lm = effectiveLightmap(w);
			float aoVal = smoothLighting && models.useAmbientOcclusion() ? LightDataAccess.unpackAO(w) : 1.0f;
			brickDirLights[dir3d] = BrickSectionData.packLight16((lm >>> 4) & 0xF, (lm >>> 20) & 0xF, aoVal);
		}
		int selfWord = lightCache.get(wx, wy, wz);
		int selfLm = effectiveLightmap(selfWord);
		float selfAo = smoothLighting && models.useAmbientOcclusion() ? LightDataAccess.unpackAO(selfWord) : 1.0f;
		int selfLight16 = BrickSectionData.packLight16((selfLm >>> 4) & 0xF, (selfLm >>> 20) & 0xF, selfAo);

		// Compute biome tint if any face uses tintIndex == 0, and register sprites for Sodium animation ticks
		DirectQuad[][] faces = models.directFaces();
		int tintAbgr = -1;
		boolean needsTint = false;
		for (int dir3d = 0; dir3d < 6; dir3d++) {
			DirectQuad dq = faces[dir3d][0];
			if (dq.tintIndex == 0) {
				needsTint = true;
			}
			if (dq.sprite != null && solidSprites.putIfAbsent(dq.sprite, Boolean.TRUE) == null) {
				solidBuilder.addSprite(dq.sprite);
			}
		}
		if (needsTint) {
			scratchPos.set(wx, wy, wz);
			int rgb = blockColors.getColor(models.baseState(), slice, scratchPos, 0);
			tintAbgr = rgb == -1 ? -1 : (0xFF000000 | ((rgb & 0xFF) << 16) | (rgb & 0xFF00) | ((rgb >>> 16) & 0xFF));
		}

		int brickFlags = BrickSectionData.FLAG_USE_MIPS | BrickSectionData.FLAG_SHADE;
		if (isFine) {
			brickBuilder.addFineBrick(bx, by, bz, mask, selfFine, 0, bounds, exposedHull, matId, brickFlags, tintAbgr,
					brickDirLights, selfLight16);
		} else {
			brickBuilder.addQuarterBrick(bx, by, bz, mask, bounds, exposedHull, matId, brickFlags, tintAbgr,
					brickDirLights, selfLight16);
		}
		BrickDdaSupport.recordBrickEmitted(isFine, replacedFaces, Integer.bitCount(exposedHull));
		this.lastBlockFaces = true;
		return true;
	}

	/** Flushes all section-level merged quarter, fine, and half-LOD faces into Sodium's chunk buffers. */
	public void flush() {
		this.builtBricks = brickBuilder.build();
		boolean hasQ = !quarterMerger.isEmpty();
		boolean hasF = fineMerger != null && !fineMerger.isEmpty();
		boolean hasH = halfMerger != null && !halfMerger.isEmpty();
		if (!hasQ && !hasF && !hasH) {
			clearPayloads();
			return;
		}
		this.activePlaneKey = -1;
		this.activeSolidRoute = ShadowSplitBuilder.OWN;
		this.activeCutoutRoute = ShadowSplitBuilder.OWN;
		try {
			if (hasQ) {
				quarterMerger.flush(quarterFlushConsumer);
			}
			if (hasF) {
				fineMerger.flush(fineFlushConsumer);
			}
			if (hasH) {
				halfMerger.flush(halfFlushConsumer);
			}
		} finally {
			if (splitRoutingActive) {
				if (activeSolidRoute != ShadowSplitBuilder.OWN) {
					((ShadowSplitBuilder) solidBuilder).microvoxel$route(ShadowSplitBuilder.OWN);
				}
				if (activeCutoutRoute != ShadowSplitBuilder.OWN) {
					((ShadowSplitBuilder) cutoutBuilder).microvoxel$route(ShadowSplitBuilder.OWN);
				}
			}
			clearPayloads();
		}
	}

	private void queueQuarterPart(SectionPlaneMerger merger, SidecarModelSet models, Material mat, long part, long solid,
			int route, int wx, int wy, int wz, int bx, int by, int bz, int irisId) {
		this.curMerger = merger;
		this.curModels = models;
		this.curDirectFaces = models.directFaces();
		this.curCrossFlags = models.directCrossMerge();
		this.curMat = mat;
		this.curBaseState = models.baseState();
		this.curSurfaceTex = models.surfaceTexture();
		this.curSolidMask = solid;
		this.curRoute = route;
		this.curIrisId = irisId;
		this.curBx = bx;
		this.curBy = by;
		this.curBz = bz;
		this.curWx = wx;
		this.curWy = wy;
		this.curWz = wz;
		this.curTint0 = Integer.MIN_VALUE;
		this.curCachedPayload = 0;
		this.curCachedSurfaceTop = -1;
		this.curCachedTint = Integer.MIN_VALUE;
		QuarterGeometry.forEachFace(part, solid, qCovers, quarterQueueConsumer);
	}

	private void queueFinePart(SectionPlaneMerger merger, SidecarModelSet models, Material mat, long part,
			int route, int wx, int wy, int wz, int bx, int by, int bz, int irisId) {
		this.curMerger = merger;
		this.curModels = models;
		this.curDirectFaces = models.directFaces();
		this.curCrossFlags = models.directCrossMerge();
		this.curMat = mat;
		this.curBaseState = models.baseState();
		this.curSurfaceTex = models.surfaceTexture();
		this.curRoute = route;
		this.curIrisId = irisId;
		this.curBx = bx;
		this.curBy = by;
		this.curBz = bz;
		this.curWx = wx;
		this.curWy = wy;
		this.curWz = wz;
		this.curTint0 = Integer.MIN_VALUE;
		this.curCachedPayload = 0;
		this.curCachedSurfaceTop = -1;
		this.curCachedTint = Integer.MIN_VALUE;
		FineMask.forEachFace(selfFine, 0, part, fCovers, fineQueueConsumer);
	}

	private void queueHalfPart(SectionPlaneMerger merger, SidecarModelSet models, Material mat, long part, long solid,
			int route, int wx, int wy, int wz, int bx, int by, int bz, int irisId) {
		this.curMerger = merger;
		this.curModels = models;
		this.curDirectFaces = models.directFaces();
		this.curCrossFlags = models.directCrossMerge();
		this.curMat = mat;
		this.curBaseState = models.baseState();
		this.curSurfaceTex = models.surfaceTexture();
		this.curSolidMask = solid;
		this.curRoute = route;
		this.curIrisId = irisId;
		this.curBx = bx;
		this.curBy = by;
		this.curBz = bz;
		this.curWx = wx;
		this.curWy = wy;
		this.curWz = wz;
		this.curTint0 = Integer.MIN_VALUE;
		this.curCachedPayload = 0;
		this.curCachedSurfaceTop = -1;
		this.curCachedTint = Integer.MIN_VALUE;
		QuarterGeometry.forEachFace(part, solid, qCovers, halfQueueConsumer);
	}

	private void onHalfQueueFace(int axis, boolean positive, int plane, int u, int v, int width, int height) {
		int side = axis * 2 + (positive ? 1 : 0);
		Direction dir = SIDES[side];
		int dir3d = dir.get3DDataValue();
		DirectQuad[] quads = curDirectFaces[dir3d];
		if (quads.length == 0) {
			return;
		}
		int surfaceTop = (axis != 1 && curSurfaceTex)
				? (SidecarModelSet.surfaceTopQuarter(curSolidMask, axis, positive, plane, u, v, width, height) >> 1) : 0;
		queueFaceInternal(side, dir, dir3d, quads, plane >> 1, u >> 1, v >> 1, width >> 1, height >> 1, 2, 0.5f, surfaceTop);
	}

	private void onQuarterQueueFace(int axis, boolean positive, int plane, int u, int v, int width, int height) {
		int side = axis * 2 + (positive ? 1 : 0);
		Direction dir = SIDES[side];
		int dir3d = dir.get3DDataValue();
		DirectQuad[] quads = curDirectFaces[dir3d];
		if (quads.length == 0) {
			return;
		}
		int surfaceTop = (axis != 1 && curSurfaceTex)
				? SidecarModelSet.surfaceTopQuarter(curSolidMask, axis, positive, plane, u, v, width, height) : 0;
		queueFaceInternal(side, dir, dir3d, quads, plane, u, v, width, height, 4, 0.25f, surfaceTop);
	}

	private void onFineQueueFace(int axis, boolean positive, int plane, int u, int v, int width, int height) {
		int side = axis * 2 + (positive ? 1 : 0);
		Direction dir = SIDES[side];
		int dir3d = dir.get3DDataValue();
		DirectQuad[] quads = curDirectFaces[dir3d];
		if (quads.length == 0) {
			return;
		}
		int surfaceTop = (axis != 1 && curSurfaceTex)
				? SidecarModelSet.surfaceTopFine(selfFine, 0, axis, positive, plane, u, v, width, height) : 0;
		queueFaceInternal(side, dir, dir3d, quads, plane, u, v, width, height, 8, 0.125f, surfaceTop);
	}

	private void queueFaceInternal(int side, Direction dir, int dir3d, DirectQuad[] quads,
			int plane, int u, int v, int width, int height, int cellsPerBlock, float step, int surfaceTop) {
		int tint = -1;
		for (int qi = 0; qi < quads.length; qi++) {
			if (quads[qi].tintIndex == 0) {
				if (curTint0 == Integer.MIN_VALUE) {
					scratchPos.set(curWx, curWy, curWz);
					int rgb = blockColors.getColor(curBaseState, slice, scratchPos, 0);
					curTint0 = rgb == -1 ? -1 : (0xFF000000 | ((rgb & 0xFF) << 16) | (rgb & 0xFF00) | ((rgb >>> 16) & 0xFF));
				}
				tint = curTint0;
				break;
			}
		}

		int payload;
		if (curCachedPayload != 0 && surfaceTop == curCachedSurfaceTop && tint == curCachedTint) {
			payload = curCachedPayload;
		} else {
			payload = internPayload(curModels, curMat, curRoute, tint, surfaceTop, curIrisId);
			curCachedPayload = payload;
			curCachedSurfaceTop = surfaceTop;
			curCachedTint = tint;
		}

		boolean positive = (side & 1) == 1;
		boolean outer = plane == (positive ? cellsPerBlock : 0);
		float localPlanePos = plane * step;
		float insetDepth = positive ? (1.0f - localPlanePos) : localPlanePos;
		int lightKey = computeQueueLightKey(dir, dir3d, outer, insetDepth);

		int axis = side >> 1;
		int blkAxis = axis == 0 ? curBx : (axis == 1 ? curBy : curBz);
		int blkU = axis == 0 ? curBy : curBx;
		int blkV = axis == 2 ? curBy : curBz;
		curMerger.add(side, blkAxis, plane, blkU, blkV, u, v, width, height, payload, lightKey, curCrossFlags[dir3d]);
		this.lastBlockFaces = true;
	}

	private int computeQueueLightKey(Direction dir, int dir3d, boolean outer, float insetDepth) {
		int outWord;
		int bit = 1 << dir3d;
		if ((queueLightValid & bit) != 0) {
			outWord = queueOutWord[dir3d];
		} else {
			outWord = lightCache.get(curWx + dir.getStepX(), curWy + dir.getStepY(), curWz + dir.getStepZ());
			queueOutWord[dir3d] = outWord;
			queueLightValid |= bit;
		}
		if (!smoothLighting) {
			int word;
			if (outer) {
				word = outWord;
			} else {
				word = cachedQueueInWord();
			}
			int lm = effectiveLightmap(word);
			return SectionPlaneMerger.packLightKey((lm >>> 20) & 0xF, (lm >>> 4) & 0xF, false, true);
		}
		int outLm = effectiveLightmap(outWord);
		float outAo = LightDataAccess.unpackAO(outWord);
		if (outer) {
			return SectionPlaneMerger.packLightKey((outLm >>> 20) & 0xF, (outLm >>> 4) & 0xF, outAo < 0.8f, false);
		}
		int inWord = cachedQueueInWord();
		int inLm = effectiveLightmap(inWord);
		float inAo = LightDataAccess.unpackAO(inWord);
		float wOut = 1.0f - insetDepth;
		int sl = Math.round((((outLm >>> 20) & 0xF) * wOut) + (((inLm >>> 20) & 0xF) * insetDepth));
		int bl = Math.round((((outLm >>> 4) & 0xF) * wOut) + (((inLm >>> 4) & 0xF) * insetDepth));
		boolean occludedAo = (outAo * wOut + inAo * insetDepth) < 0.8f;
		return SectionPlaneMerger.packLightKey(sl, bl, occludedAo, false);
	}

	private int cachedQueueInWord() {
		if ((queueLightValid & 64) != 0) {
			return queueInWord;
		}
		int w = lightCache.get(curWx, curWy, curWz);
		queueInWord = w;
		queueLightValid |= 64;
		return w;
	}

	private int internPayload(SidecarModelSet models, Material mat, int route, int tint, int surfaceTop, int irisId) {
		int mask = entryHash.length - 1;
		int h = hashPayload(models, mat, route, tint, surfaceTop, irisId);
		int slot = h & mask;
		while (true) {
			int id = entryHash[slot];
			if (id == 0) {
				break;
			}
			int e = id - 1;
			if (entryModels[e] == models && entryMat[e] == mat && entryRoute[e] == route
					&& entryTint[e] == tint && entrySurfaceTop[e] == surfaceTop && entryIrisId[e] == irisId) {
				return id;
			}
			slot = (slot + 1) & mask;
		}
		int idx = entryCount;
		if (idx == entryModels.length) {
			int nextCap = idx << 1;
			entryModels = Arrays.copyOf(entryModels, nextCap);
			entryMat = Arrays.copyOf(entryMat, nextCap);
			entryRoute = Arrays.copyOf(entryRoute, nextCap);
			entryTint = Arrays.copyOf(entryTint, nextCap);
			entrySurfaceTop = Arrays.copyOf(entrySurfaceTop, nextCap);
			entryIrisId = Arrays.copyOf(entryIrisId, nextCap);
		}
		entryModels[idx] = models;
		entryMat[idx] = mat;
		entryRoute[idx] = route;
		entryTint[idx] = tint;
		entrySurfaceTop[idx] = surfaceTop;
		entryIrisId[idx] = irisId;
		entryCount = idx + 1;
		int id = idx + 1;
		if (entryCount * 2 >= entryHash.length) {
			rehashPayloads();
		} else {
			entryHash[slot] = id;
		}
		return id;
	}

	private void rehashPayloads() {
		int newLen = entryHash.length << 1;
		int[] table = new int[newLen];
		int mask = newLen - 1;
		for (int i = 0; i < entryCount; i++) {
			int slot = hashPayload(entryModels[i], entryMat[i], entryRoute[i], entryTint[i], entrySurfaceTop[i], entryIrisId[i]) & mask;
			while (table[slot] != 0) {
				slot = (slot + 1) & mask;
			}
			table[slot] = i + 1;
		}
		entryHash = table;
	}

	private static int hashPayload(SidecarModelSet models, Material mat, int route, int tint, int surfaceTop, int irisId) {
		int h = System.identityHashCode(models) * 31
				+ System.identityHashCode(mat) * 17
				+ route * 131
				+ tint * 0x9E3779B9
				+ surfaceTop * 7919
				+ irisId * 1000003;
		return h ^ (h >>> 16);
	}

	private void clearPayloads() {
		if (entryCount > 0) {
			Arrays.fill(entryModels, 0, entryCount, null);
			Arrays.fill(entryMat, 0, entryCount, null);
			Arrays.fill(entryHash, 0);
			entryCount = 0;
		}
		curModels = null;
		curDirectFaces = null;
		curCrossFlags = null;
		curMat = null;
		curBaseState = null;
		curMerger = null;
	}

	private void emitMergedRect(int cellsPerBlock, float step, int shiftBits,
			int side, int planeCoord, int gu, int gv, int w, int h, int payload) {
		int e = payload - 1;
		SidecarModelSet models = entryModels[e];
		Direction direction = SIDES[side];
		int dir3d = direction.get3DDataValue();
		DirectQuad[] quads = models.directFaces()[dir3d];
		if (quads.length == 0) {
			return;
		}

		int axis = side >> 1;
		boolean positive = (side & 1) == 1;
		int uAxis = axis == 0 ? 1 : 0;
		int vAxis = axis == 2 ? 1 : 2;
		int blkAxis = positive ? ((planeCoord - 1) >> shiftBits) : (planeCoord >> shiftBits);
		int localPlane = planeCoord - (blkAxis << shiftBits);
		float localPlanePos = localPlane * step;
		float localFromAxis = localPlanePos - (positive ? step : 0.0f);
		float localToAxis = localFromAxis + step;
		float shiftAxis = localPlanePos - (positive ? 1.0f : 0.0f);
		float planeInsetDepth = positive ? (1.0f - localPlanePos) : localPlanePos;

		int planeKey = (cellsPerBlock << 12) | (side << 8) | planeCoord;
		if (planeKey != activePlaneKey) {
			activePlaneKey = planeKey;
			if (++activePlaneStamp == Short.MAX_VALUE) {
				Arrays.fill(planeCornerStamp, (short) 0);
				activePlaneStamp = 1;
			}
		}

		int buMin = gu >> shiftBits;
		int buMax = (gu + w - 1) >> shiftBits;
		int bvMin = gv >> shiftBits;
		int bvMax = (gv + h - 1) >> shiftBits;
		boolean crossU = buMin != buMax;
		boolean crossV = bvMin != bvMax;
		float wULow = gu * step;
		float wUHigh = (gu + w) * step;
		float wVLow = gv * step;
		float wVHigh = (gv + h) * step;

		Material mat = entryMat[e];
		int route = entryRoute[e];
		int tintAbgr = entryTint[e];
		int surfaceTop = entrySurfaceTop[e];
		int irisId = entryIrisId[e];
		boolean ao = smoothLighting && models.useAmbientOcclusion();

		BakedChunkModelBuilder builder;
		Map<TextureAtlasSprite, Boolean> spriteSet;
		if (mat == DefaultMaterials.SOLID) {
			builder = solidBuilder;
			spriteSet = solidSprites;
			if (splitRoutingActive && activeSolidRoute != route) {
				((ShadowSplitBuilder) builder).microvoxel$route(route);
				activeSolidRoute = route;
			}
		} else {
			builder = cutoutBuilder;
			spriteSet = cutoutSprites;
			if (splitRoutingActive && activeCutoutRoute != route) {
				((ShadowSplitBuilder) builder).microvoxel$route(route);
				activeCutoutRoute = route;
			}
		}
		ChunkMeshBufferBuilder target = builder.getVertexBuffer(FACING_BY_DIR[dir3d]);

		shift[0] = shift[1] = shift[2] = 0.0f;
		shift[axis] = shiftAxis;
		if (surfaceTop > 0) {
			shift[1] = surfaceTop * step - 1.0f;
		}

		for (int qi = 0; qi < quads.length; qi++) {
			DirectQuad dq = quads[qi];
			float qPlaneLocal = dq.plane + shiftAxis;
			float depth = positive ? localToAxis - qPlaneLocal : qPlaneLocal - localFromAxis;
			if (depth < -DirectQuad.EPSILON || depth >= step - DirectQuad.EPSILON) {
				continue;
			}

			int fAxis = dq.firstAxis, sAxis = dq.secondAxis;
			boolean fIsU = (fAxis == uAxis);
			boolean fCross = fIsU ? crossU : crossV;
			boolean sCross = fIsU ? crossV : crossU;
			float wFLow = fIsU ? wULow : wVLow;
			float wFHigh = fIsU ? wUHigh : wVHigh;
			float wSLow = fIsU ? wVLow : wULow;
			float wSHigh = fIsU ? wVHigh : wUHigh;
			float fShift = fCross ? 0.0f : shift[fAxis];
			float sShift = sCross ? 0.0f : shift[sAxis];

			float uvFLow, uvFHigh, offF;
			if (fCross) {
				uvFLow = 0.0f;
				uvFHigh = wFHigh - wFLow;
				offF = wFLow;
			} else {
				offF = fIsU ? buMin : bvMin;
				uvFLow = Math.max(dq.firstMin + fShift, wFLow - offF);
				uvFHigh = Math.min(dq.firstMax + fShift, wFHigh - offF);
			}

			float uvSLow, uvSHigh, offS;
			if (sCross) {
				uvSLow = 0.0f;
				uvSHigh = wSHigh - wSLow;
				offS = wSLow;
			} else {
				offS = fIsU ? bvMin : buMin;
				uvSLow = Math.max(dq.secondMin + sShift, wSLow - offS);
				uvSHigh = Math.min(dq.secondMax + sShift, wSHigh - offS);
			}
			if (uvFHigh - uvFLow < DirectQuad.EPSILON || uvSHigh - uvSLow < DirectQuad.EPSILON) {
				continue;
			}
			if (dq.hasTightAlpha && !dq.intersectsAlphaBounds(fShift, sShift, uvFLow, uvFHigh, uvSLow, uvSHigh)) {
				continue;
			}

			float secPlanePos = blkAxis + qPlaneLocal;
			float fOrigin = dq.firstOrigin + fShift;
			float sOrigin = dq.secondOrigin + sShift;
			for (int vi = 0; vi < 4; vi++) {
				float fpUv = Math.clamp(dq.vertexFirst(vi) + fShift, uvFLow, uvFHigh);
				float spUv = Math.clamp(dq.vertexSecond(vi) + sShift, uvSLow, uvSHigh);
				float alongF = (fpUv - fOrigin) * dq.invFirstEdge;
				float alongS = (spUv - sOrigin) * dq.invSecondEdge;
				vuArr[vi] = dq.uOrigin + alongF * dq.duFirst + alongS * dq.duSecond;
				vvArr[vi] = dq.vOrigin + alongF * dq.dvFirst + alongS * dq.dvSecond;

				float pf = fpUv + offF;
				float ps = spUv + offS;
				float px = 0.0f, py = 0.0f, pz = 0.0f;
				if (axis == 0) px = secPlanePos; else if (axis == 1) py = secPlanePos; else pz = secPlanePos;
				if (fAxis == 0) px = pf; else if (fAxis == 1) py = pf; else pz = pf;
				if (sAxis == 0) px = ps; else if (sAxis == 1) py = ps; else pz = ps;
				vxArr[vi] = px;
				vyArr[vi] = py;
				vzArr[vi] = pz;
			}

			// Skip sliced overlay quads that land strictly inside an interior transparent hole of the sprite
			if (dq.hasInteriorHoles && !dq.intersectsAlphaGrid(vuArr, vvArr)) {
				continue;
			}

			int abgr;
			if (dq.tintIndex == 0) {
				abgr = tintAbgr;
			} else if (dq.tintIndex < 0) {
				abgr = -1;
			} else {
				// Non-zero tintIndex is never cross-block merged, so (buMin, bvMin) is the sole owning block.
				int bwx = originX + (axis == 0 ? blkAxis : buMin);
				int bwy = originY + (axis == 1 ? blkAxis : (axis == 0 ? buMin : bvMin));
				int bwz = originZ + (axis == 2 ? blkAxis : bvMin);
				scratchPos.set(bwx, bwy, bwz);
				int rgb = blockColors.getColor(models.baseState(), slice, scratchPos, dq.tintIndex);
				abgr = rgb == -1 ? -1 : (0xFF000000 | ((rgb & 0xFF) << 16) | (rgb & 0xFF00) | ((rgb >>> 16) & 0xFF));
			}

			if (dq.sprite != null && spriteSet.putIfAbsent(dq.sprite, Boolean.TRUE) == null) {
				builder.addSprite(dq.sprite);
			}

			float shadeMul = dq.shade ? shadeByDir[dir3d] : 1.0f;
			int minBlockLight = dq.lightEmission << 4;
			float dqInsetDepth = positive ? (1.0f - qPlaneLocal) : qPlaneLocal;

			if (!ao) {
				int bwx = originX + (axis == 0 ? blkAxis : buMin);
				int bwy = originY + (axis == 1 ? blkAxis : (axis == 0 ? buMin : bvMin));
				int bwz = originZ + (axis == 2 ? blkAxis : bvMin);
				computeFlatVertexLighting(direction, dqInsetDepth, shadeMul, minBlockLight, bwx, bwy, bwz);
				if (shadersActive) {
					fillMergedVertexBlocks(axis, uAxis, vAxis, blkAxis, buMin, buMax, bvMin, bvMax, crossU, crossV);
				}
			} else if (Math.abs(dqInsetDepth - planeInsetDepth) <= 1.0e-4f) {
				computeMergedSmoothLighting(direction, axis, uAxis, vAxis, blkAxis, buMin, buMax, bvMin, bvMax,
						crossU, crossV, planeInsetDepth, shadeMul, minBlockLight);
			} else {
				// Rare non-flush custom quad (never cross-merged): evaluate with exact block-local coordinates.
				int bx = axis == 0 ? blkAxis : buMin;
				int by = axis == 1 ? blkAxis : (axis == 0 ? buMin : bvMin);
				int bz = axis == 2 ? blkAxis : bvMin;
				this.lightValidBits = 0;
				computeSmoothVertexLightingAtBlock(direction, dir3d, uAxis, vAxis, dqInsetDepth, shadeMul, minBlockLight,
						originX + bx, originY + by, originZ + bz, bx, by, bz);
				if (shadersActive) {
					for (int vi = 0; vi < 4; vi++) {
						vBxArr[vi] = bx;
						vByArr[vi] = by;
						vBzArr[vi] = bz;
					}
				}
			}

			boolean flip = (vAo[0] + vAo[2]) < (vAo[1] + vAo[3]);
			int start = flip ? 1 : 0;
			for (int ci = 0; ci < 4; ci++) {
				int vi = (start + ci) & 3;
				ChunkVertexEncoder.Vertex vert = quad[ci];
				vert.x = vxArr[vi];
				vert.y = vyArr[vi];
				vert.z = vzArr[vi];
				vert.color = abgr;
				vert.ao = vAo[vi];
				vert.u = vuArr[vi];
				vert.v = vvArr[vi];
				vert.light = vLight[vi];
				if (shadersActive) {
					IrisShadows.tagTerrain(vert, (byte) 0, (byte) 0, irisId, vBxArr[vi], vByArr[vi], vBzArr[vi]);
				}
			}
			target.push(quad, mat);
		}
	}

	private void fillMergedVertexBlocks(int axis, int uAxis, int vAxis, int blkAxis,
			int buMin, int buMax, int bvMin, int bvMax, boolean crossU, boolean crossV) {
		if (!crossU && !crossV) {
			int bx = axis == 0 ? blkAxis : buMin;
			int by = axis == 1 ? blkAxis : (axis == 0 ? buMin : bvMin);
			int bz = axis == 2 ? blkAxis : bvMin;
			for (int vi = 0; vi < 4; vi++) {
				vBxArr[vi] = bx;
				vByArr[vi] = by;
				vBzArr[vi] = bz;
			}
			return;
		}
		for (int vi = 0; vi < 4; vi++) {
			float uPos = uAxis == 0 ? vxArr[vi] : (uAxis == 1 ? vyArr[vi] : vzArr[vi]);
			float vPos = vAxis == 0 ? vxArr[vi] : (vAxis == 1 ? vyArr[vi] : vzArr[vi]);
			int vbu = (!crossU || uPos < buMax) ? buMin : buMax;
			int vbv = (!crossV || vPos < bvMax) ? bvMin : bvMax;
			vBxArr[vi] = axis == 0 ? blkAxis : vbu;
			vByArr[vi] = axis == 1 ? blkAxis : (axis == 0 ? vbu : vbv);
			vBzArr[vi] = axis == 2 ? blkAxis : vbv;
		}
	}

	private void computeMergedSmoothLighting(Direction dir, int axis, int uAxis, int vAxis, int blkAxis,
			int buMin, int buMax, int bvMin, int bvMax, boolean crossU, boolean crossV,
			float insetDepth, float shadeMul, int minBlockLight) {
		if (!crossU && !crossV) {
			int slot = (buMin << 4) | bvMin;
			ensurePlaneBlockCorners(slot, dir, axis, uAxis, vAxis, blkAxis, buMin, bvMin, insetDepth);
			int base = slot << 2;
			float ao00 = planeCornerAo[base], ao10 = planeCornerAo[base + 1], ao01 = planeCornerAo[base + 2], ao11 = planeCornerAo[base + 3];
			float sl00 = planeCornerSl[base], sl10 = planeCornerSl[base + 1], sl01 = planeCornerSl[base + 2], sl11 = planeCornerSl[base + 3];
			float bl00 = planeCornerBl[base], bl10 = planeCornerBl[base + 1], bl01 = planeCornerBl[base + 2], bl11 = planeCornerBl[base + 3];
			int bx = axis == 0 ? blkAxis : buMin;
			int by = axis == 1 ? blkAxis : (axis == 0 ? buMin : bvMin);
			int bz = axis == 2 ? blkAxis : bvMin;
			for (int vi = 0; vi < 4; vi++) {
				float u = (uAxis == 0 ? vxArr[vi] : (uAxis == 1 ? vyArr[vi] : vzArr[vi])) - buMin;
				float v = (vAxis == 0 ? vxArr[vi] : (vAxis == 1 ? vyArr[vi] : vzArr[vi])) - bvMin;
				float iu = 1.0f - u, iv = 1.0f - v;
				float w00 = iu * iv, w10 = u * iv, w01 = iu * v, w11 = u * v;
				vAo[vi] = (ao00 * w00 + ao10 * w10 + ao01 * w01 + ao11 * w11) * shadeMul;
				int sl = Math.clamp(Math.round(sl00 * w00 + sl10 * w10 + sl01 * w01 + sl11 * w11), 0, 240);
				int bl = Math.max(Math.clamp(Math.round(bl00 * w00 + bl10 * w10 + bl01 * w01 + bl11 * w11), 0, 240), minBlockLight);
				vLight[vi] = (sl << 16) | bl;
				vBxArr[vi] = bx;
				vByArr[vi] = by;
				vBzArr[vi] = bz;
			}
			return;
		}
		for (int vi = 0; vi < 4; vi++) {
			float uPos = uAxis == 0 ? vxArr[vi] : (uAxis == 1 ? vyArr[vi] : vzArr[vi]);
			float vPos = vAxis == 0 ? vxArr[vi] : (vAxis == 1 ? vyArr[vi] : vzArr[vi]);
			int vbu = (!crossU || uPos < buMax) ? buMin : buMax;
			int vbv = (!crossV || vPos < bvMax) ? bvMin : bvMax;
			int slot = (vbu << 4) | vbv;
			ensurePlaneBlockCorners(slot, dir, axis, uAxis, vAxis, blkAxis, vbu, vbv, insetDepth);
			int base = slot << 2;
			float u = uPos - vbu;
			float v = vPos - vbv;
			float iu = 1.0f - u, iv = 1.0f - v;
			float w00 = iu * iv, w10 = u * iv, w01 = iu * v, w11 = u * v;
			float aoVal = planeCornerAo[base] * w00 + planeCornerAo[base + 1] * w10
					+ planeCornerAo[base + 2] * w01 + planeCornerAo[base + 3] * w11;
			float slVal = planeCornerSl[base] * w00 + planeCornerSl[base + 1] * w10
					+ planeCornerSl[base + 2] * w01 + planeCornerSl[base + 3] * w11;
			float blVal = planeCornerBl[base] * w00 + planeCornerBl[base + 1] * w10
					+ planeCornerBl[base + 2] * w01 + planeCornerBl[base + 3] * w11;
			vAo[vi] = aoVal * shadeMul;
			int sl = Math.clamp(Math.round(slVal), 0, 240);
			int bl = Math.max(Math.clamp(Math.round(blVal), 0, 240), minBlockLight);
			vLight[vi] = (sl << 16) | bl;
			vBxArr[vi] = axis == 0 ? blkAxis : vbu;
			vByArr[vi] = axis == 1 ? blkAxis : (axis == 0 ? vbu : vbv);
			vBzArr[vi] = axis == 2 ? blkAxis : vbv;
		}
	}

	/** Lazily computes and caches blended 4-corner smooth AO/lightmap ONCE per (block, section plane). */
	private void ensurePlaneBlockCorners(int slot, Direction dir, int axis, int uAxis, int vAxis,
			int blkAxis, int bu, int bv, float insetDepth) {
		if (planeCornerStamp[slot] == activePlaneStamp) {
			return;
		}
		planeCornerStamp[slot] = activePlaneStamp;
		int wx = originX + (axis == 0 ? blkAxis : bu);
		int wy = originY + (axis == 1 ? blkAxis : (axis == 0 ? bu : bv));
		int wz = originZ + (axis == 2 ? blkAxis : bv);
		int base = slot << 2;

		if (insetDepth <= 0.001f) {
			computeFaceCornersInto(dir, uAxis, vAxis, false, wx, wy, wz, planeCornerAo, planeCornerSl, planeCornerBl, base);
		} else {
			computeFaceCornersInto(dir, uAxis, vAxis, false, wx, wy, wz, tmpOutAo, tmpOutSl, tmpOutBl, 0);
			computeFaceCornersInto(dir, uAxis, vAxis, true, wx, wy, wz, tmpInAo, tmpInSl, tmpInBl, 0);
			float wOut = 1.0f - insetDepth;
			for (int c = 0; c < 4; c++) {
				planeCornerAo[base + c] = tmpOutAo[c] * wOut + tmpInAo[c] * insetDepth;
				planeCornerSl[base + c] = tmpOutSl[c] * wOut + tmpInSl[c] * insetDepth;
				planeCornerBl[base + c] = tmpOutBl[c] * wOut + tmpInBl[c] * insetDepth;
			}
		}
	}

	private void computeFaceCornersInto(Direction dir, int uAxis, int vAxis, boolean inner, int wx, int wy, int wz,
			float[] dstAo, float[] dstSl, float[] dstBl, int base) {
		int cx = inner ? wx : wx + dir.getStepX();
		int cy = inner ? wy : wy + dir.getStepY();
		int cz = inner ? wz : wz + dir.getStepZ();

		int ux = uAxis == 0 ? 1 : 0, uy = uAxis == 1 ? 1 : 0, uz = uAxis == 2 ? 1 : 0;
		int vx = vAxis == 0 ? 1 : 0, vy = vAxis == 1 ? 1 : 0, vz = vAxis == 2 ? 1 : 0;

		int cW = lightCache.get(cx, cy, cz);
		int cLm = effectiveLightmap(cW);
		float cAo = LightDataAccess.unpackAO(cW);

		int u0W = lightCache.get(cx - ux, cy - uy, cz - uz);
		int u1W = lightCache.get(cx + ux, cy + uy, cz + uz);
		int v0W = lightCache.get(cx - vx, cy - vy, cz - vz);
		int v1W = lightCache.get(cx + vx, cy + vy, cz + vz);

		boolean u0Op = LightDataAccess.unpackOP(u0W), u1Op = LightDataAccess.unpackOP(u1W);
		boolean v0Op = LightDataAccess.unpackOP(v0W), v1Op = LightDataAccess.unpackOP(v1W);

		fillCornerInto(dstAo, dstSl, dstBl, base, cLm, cAo, u0W, v0W, u0Op, v0Op, cx - ux - vx, cy - uy - vy, cz - uz - vz);
		fillCornerInto(dstAo, dstSl, dstBl, base + 1, cLm, cAo, u1W, v0W, u1Op, v0Op, cx + ux - vx, cy + uy - vy, cz + uz - vz);
		fillCornerInto(dstAo, dstSl, dstBl, base + 2, cLm, cAo, u0W, v1W, u0Op, v1Op, cx - ux + vx, cy - uy + vy, cz - uz + vz);
		fillCornerInto(dstAo, dstSl, dstBl, base + 3, cLm, cAo, u1W, v1W, u1Op, v1Op, cx + ux + vx, cy + uy + vy, cz + uz + vz);
	}

	private void fillCornerInto(float[] dstAo, float[] dstSl, float[] dstBl, int slot,
			int cLm, float cAo, int e1W, int e2W, boolean op1, boolean op2, int dx, int dy, int dz) {
		float ao1 = LightDataAccess.unpackAO(e1W);
		float ao2 = LightDataAccess.unpackAO(e2W);
		int lm1 = effectiveLightmap(e1W);
		int lm2 = effectiveLightmap(e2W);
		float aoD;
		int lmD;
		if (op1 && op2) {
			aoD = ao1;
			lmD = lm1;
		} else {
			int dW = lightCache.get(dx, dy, dz);
			aoD = LightDataAccess.unpackAO(dW);
			lmD = effectiveLightmap(dW);
		}
		dstAo[slot] = (cAo + ao1 + ao2 + aoD) * 0.25f;
		// Match Minecraft/Sodium corner brightness blending (zero-light opaque neighbors fall back to center light)
		int b1 = lm1 == 0 ? cLm : lm1;
		int b2 = lm2 == 0 ? cLm : lm2;
		int bd = lmD == 0 ? cLm : lmD;
		int cSl = (cLm >>> 16) & 0xFF, cBl = cLm & 0xFF;
		dstSl[slot] = (cSl + ((b1 >>> 16) & 0xFF) + ((b2 >>> 16) & 0xFF) + ((bd >>> 16) & 0xFF)) * 0.25f;
		dstBl[slot] = (cBl + (b1 & 0xFF) + (b2 & 0xFF) + (bd & 0xFF)) * 0.25f;
	}

	@Nullable
	private static Material resolveMaterial(@Nullable TerrainCarrierBlock carrier, BlockState baseState) {
		if (carrier != null && carrier.leaves()) {
			return DefaultMaterials.SOLID;
		}
		Material mat = DefaultMaterials.forBlockState(baseState);
		if (mat == DefaultMaterials.SOLID || mat == DefaultMaterials.CUTOUT || mat == DefaultMaterials.CUTOUT_MIPPED) {
			return mat;
		}
		return null;
	}

	private void computeQuarterCovers(BlockState selfBase, long mask, int bx, int by, int bz) {
		if (!DevFlags.FACE_CULLING) {
			Arrays.fill(qCovers, 0);
			return;
		}
		for (int face = 0; face < 6; face++) {
			int axis = face >> 1;
			boolean positive = (face & 1) == 1;
			int touching = QuarterMask.boundary(mask, axis, positive);
			if (touching == 0) {
				qCovers[face] = 0;
				continue;
			}
			Direction dir = SIDES[face];
			int nx = bx + dir.getStepX(), ny = by + dir.getStepY(), nz = bz + dir.getStepZ();
			int nHalo = (nx + 1) + HALO * ((nz + 1) + HALO * (ny + 1));
			byte kind = haloKind[nHalo];
			if (kind == KIND_UNKNOWN) {
				kind = populateHalo(nx, ny, nz, nHalo);
			}
			int covered = 0;
			if (kind != KIND_OTHER) {
				BlockState nbrState = haloState[nHalo];
				if (TerrainFaceOcclusion.occludes(selfBase, nbrState)) {
					if (kind == KIND_SOLID) {
						covered = 0xFFFF;
					} else if (kind == KIND_QUARTER) {
						covered = QuarterMask.boundary(haloMask[nHalo], axis, !positive);
					} else if (kind == KIND_FINE) {
						TerrainSectionSnapshot nSnap = snapshotAt(nx, ny, nz);
						long fb = nSnap != null ? nSnap.fineBoundary(TerrainSectionSnapshot.index(nx, ny, nz), axis, !positive) : 0L;
						covered = FineMask.down(fb);
					}
				}
			} else {
				// Non-solid non-carrier block that still occludes via ice/snow rule (e.g. !canOcclude() matching ice/snow)
				BlockState nbrState = haloState[nHalo];
				if (TerrainFaceOcclusion.occludes(selfBase, nbrState) && !nbrState.canOcclude()) {
					covered = 0xFFFF;
				}
			}
			qCovers[face] = covered & touching;
		}
	}

	private void computeHalfCovers(BlockState selfBase, long halfMask, int bx, int by, int bz) {
		if (!DevFlags.FACE_CULLING) {
			Arrays.fill(qCovers, 0);
			return;
		}
		for (int face = 0; face < 6; face++) {
			int axis = face >> 1;
			boolean positive = (face & 1) == 1;
			int touching = QuarterMask.boundary(halfMask, axis, positive);
			if (touching == 0) {
				qCovers[face] = 0;
				continue;
			}
			Direction dir = SIDES[face];
			int nx = bx + dir.getStepX(), ny = by + dir.getStepY(), nz = bz + dir.getStepZ();
			int nHalo = (nx + 1) + HALO * ((nz + 1) + HALO * (ny + 1));
			byte kind = haloKind[nHalo];
			if (kind == KIND_UNKNOWN) {
				kind = populateHalo(nx, ny, nz, nHalo);
			}
			int covered = 0;
			if (kind != KIND_OTHER) {
				BlockState nbrState = haloState[nHalo];
				if (TerrainFaceOcclusion.occludes(selfBase, nbrState)) {
					if (kind == KIND_SOLID) {
						covered = 0xFFFF;
					} else if (kind == KIND_QUARTER) {
						boolean inCenter = (nx | ny | nz) >= 0 && nx < 16 && ny < 16 && nz < 16;
						long nMask = inCenter ? QuarterMask.halved(haloMask[nHalo]) : haloMask[nHalo];
						covered = QuarterMask.boundary(nMask, axis, !positive);
					} else if (kind == KIND_FINE) {
						boolean inCenter = (nx | ny | nz) >= 0 && nx < 16 && ny < 16 && nz < 16;
						if (inCenter) {
							covered = QuarterMask.boundary(QuarterMask.halved(haloMask[nHalo]), axis, !positive);
						} else {
							TerrainSectionSnapshot nSnap = snapshotAt(nx, ny, nz);
							long fb = nSnap != null ? nSnap.fineBoundary(TerrainSectionSnapshot.index(nx, ny, nz), axis, !positive) : 0L;
							covered = FineMask.down(fb);
						}
					}
				}
			} else {
				BlockState nbrState = haloState[nHalo];
				if (TerrainFaceOcclusion.occludes(selfBase, nbrState) && !nbrState.canOcclude()) {
					covered = 0xFFFF;
				}
			}
			qCovers[face] = alignHalfCover(covered & touching);
		}
	}

	/** Keeps only 2x2-aligned half-cells fully covered by a neighbor so halved faces stay strictly 2x2-aligned and crack-free at seams. */
	private static int alignHalfCover(int cover) {
		int out = 0;
		if ((cover & 0x0033) == 0x0033) out |= 0x0033;
		if ((cover & 0x00CC) == 0x00CC) out |= 0x00CC;
		if ((cover & 0x3300) == 0x3300) out |= 0x3300;
		if ((cover & 0xCC00) == 0xCC00) out |= 0xCC00;
		return out;
	}

	private void computeFineCovers(BlockState selfBase, int bx, int by, int bz) {
		if (!DevFlags.FACE_CULLING) {
			Arrays.fill(fCovers, 0L);
			return;
		}
		for (int face = 0; face < 6; face++) {
			int axis = face >> 1;
			boolean positive = (face & 1) == 1;
			long touching = FineMask.boundary(selfFine, 0, axis, positive);
			if (touching == 0L) {
				fCovers[face] = 0L;
				continue;
			}
			Direction dir = SIDES[face];
			int nx = bx + dir.getStepX(), ny = by + dir.getStepY(), nz = bz + dir.getStepZ();
			int nHalo = (nx + 1) + HALO * ((nz + 1) + HALO * (ny + 1));
			byte kind = haloKind[nHalo];
			if (kind == KIND_UNKNOWN) {
				kind = populateHalo(nx, ny, nz, nHalo);
			}
			long covered = 0L;
			if (kind != KIND_OTHER) {
				BlockState nbrState = haloState[nHalo];
				if (TerrainFaceOcclusion.occludes(selfBase, nbrState)) {
					if (kind == KIND_SOLID) {
						covered = -1L;
					} else if (kind == KIND_QUARTER) {
						covered = FineMask.up(QuarterMask.boundary(haloMask[nHalo], axis, !positive));
					} else if (kind == KIND_FINE) {
						TerrainSectionSnapshot nSnap = snapshotAt(nx, ny, nz);
						covered = nSnap != null ? nSnap.fineBoundary(TerrainSectionSnapshot.index(nx, ny, nz), axis, !positive) : 0L;
					}
				}
			} else {
				BlockState nbrState = haloState[nHalo];
				if (TerrainFaceOcclusion.occludes(selfBase, nbrState) && !nbrState.canOcclude()) {
					covered = -1L;
				}
			}
			fCovers[face] = covered & touching;
		}
	}

	private byte populateHalo(int bx, int by, int bz, int haloIdx) {
		int wx = originX + bx, wy = originY + by, wz = originZ + bz;
		scratchPos.set(wx, wy, wz);
		BlockState st = blockView.getBlockState(scratchPos);
		haloState[haloIdx] = st;
		if (st.getBlock() instanceof TerrainCarrierBlock) {
			TerrainSectionSnapshot snap = snapshotAt(bx, by, bz);
			int idx = TerrainSectionSnapshot.index(bx, by, bz);
			long m = snap == null ? 0L : snap.mask(idx);
			if (m == 0L) m = QuarterMask.FULL;
			boolean inCenter = (bx | by | bz) >= 0 && bx < 16 && by < 16 && bz < 16;
			boolean fine = false;
			if (inCenter && m != QuarterMask.FULL && dark != null) {
				scratchPos.set(wx, wy, wz);
				if (dark.whole(slice, scratchPos)) {
					m = QuarterMask.FULL;
				} else if (dark.halved()) {
					m = QuarterMask.halved(m);
				} else {
					fine = snap != null && snap.hasFine(idx);
				}
			} else {
				fine = snap != null && snap.hasFine(idx);
			}
			haloMask[haloIdx] = m;
			byte k = fine ? KIND_FINE : KIND_QUARTER;
			haloKind[haloIdx] = k;
			return k;
		}
		scratchPos.set(wx, wy, wz);
		byte k = TerrainFaceOcclusion.solidRender(st, slice, scratchPos) ? KIND_SOLID : KIND_OTHER;
		haloKind[haloIdx] = k;
		return k;
	}

	@Nullable
	private TerrainSectionSnapshot snapshotAt(int bx, int by, int bz) {
		return darkSlice.microvoxel$relativeSection(bx >> 4, by >> 4, bz >> 4);
	}

	private void emitQuarterPart(SidecarModelSet models, Material mat, long part, long solid,
			int wx, int wy, int wz, float offX, float offY, float offZ, int bx, int by, int bz, int irisId, byte emission) {
		DirectQuad[][] directFaces = models.directFaces();
		boolean surfaceTex = models.surfaceTexture();
		boolean ao = smoothLighting && models.useAmbientOcclusion();
		BlockState baseState = models.baseState();
		BakedChunkModelBuilder builder = mat == DefaultMaterials.SOLID ? solidBuilder : cutoutBuilder;
		Map<TextureAtlasSprite, Boolean> spriteSet = mat == DefaultMaterials.SOLID ? solidSprites : cutoutSprites;

		int[] tintCache = { Integer.MIN_VALUE };

		QuarterGeometry.forEachFace(part, solid, qCovers, (axis, positive, plane, u, v, width, height) -> {
			int surfaceTop = (axis != 1 && surfaceTex)
					? SidecarModelSet.surfaceTopQuarter(solid, axis, positive, plane, u, v, width, height) : -1;
			emitRect(directFaces, surfaceTop, ao, baseState, builder, spriteSet, mat, tintCache,
					axis, positive, plane, u, v, width, height, 0.25f,
					wx, wy, wz, offX, offY, offZ, bx, by, bz, irisId, emission);
		});
	}

	private void emitFinePart(SidecarModelSet models, Material mat, long part,
			int wx, int wy, int wz, float offX, float offY, float offZ, int bx, int by, int bz, int irisId, byte emission) {
		DirectQuad[][] directFaces = models.directFaces();
		boolean surfaceTex = models.surfaceTexture();
		boolean ao = smoothLighting && models.useAmbientOcclusion();
		BlockState baseState = models.baseState();
		BakedChunkModelBuilder builder = mat == DefaultMaterials.SOLID ? solidBuilder : cutoutBuilder;
		Map<TextureAtlasSprite, Boolean> spriteSet = mat == DefaultMaterials.SOLID ? solidSprites : cutoutSprites;

		int[] tintCache = { Integer.MIN_VALUE };

		FineMask.forEachFace(selfFine, 0, part, fCovers, (axis, positive, plane, u, v, width, height) -> {
			int surfaceTop = (axis != 1 && surfaceTex)
					? SidecarModelSet.surfaceTopFine(selfFine, 0, axis, positive, plane, u, v, width, height) : -1;
			emitRect(directFaces, surfaceTop, ao, baseState, builder, spriteSet, mat, tintCache,
					axis, positive, plane, u, v, width, height, 0.125f,
					wx, wy, wz, offX, offY, offZ, bx, by, bz, irisId, emission);
		});
	}

	private void emitRect(DirectQuad[][] directFaces, int surfaceTop, boolean ao, BlockState baseState,
			BakedChunkModelBuilder builder, Map<TextureAtlasSprite, Boolean> spriteSet, Material mat, int[] tintCache,
			int axis, boolean positive, int planeIdx, int u, int v, int width, int height, float step,
			int wx, int wy, int wz, float offX, float offY, float offZ, int bx, int by, int bz, int irisId, byte emission) {
		Direction direction = SIDES[axis * 2 + (positive ? 1 : 0)];
		int dir3d = direction.get3DDataValue();
		DirectQuad[] quads = directFaces[dir3d];
		if (quads.length == 0) return;

		int across = axis == 0 ? 1 : 0;
		int along = axis == 2 ? 1 : 2;
		float at = planeIdx * step;
		from[axis] = at - (positive ? step : 0.0f);
		to[axis] = from[axis] + step;
		from[across] = u * step;
		to[across] = (u + width) * step;
		from[along] = v * step;
		to[along] = (v + height) * step;
		shift[0] = shift[1] = shift[2] = 0.0f;
		shift[axis] = at - (positive ? 1.0f : 0.0f);
		if (surfaceTop >= 0) {
			shift[1] = surfaceTop * step - 1.0f;
		}

		ChunkMeshBufferBuilder target = builder.getVertexBuffer(FACING_BY_DIR[dir3d]);
		for (int qi = 0; qi < quads.length; qi++) {
			DirectQuad dq = quads[qi];
			float qPlane = dq.plane + shift[axis];
			float depth = positive ? to[axis] - qPlane : qPlane - from[axis];
			if (depth < -DirectQuad.EPSILON || depth >= step - DirectQuad.EPSILON) {
				continue;
			}
			int fAxis = dq.firstAxis, sAxis = dq.secondAxis;
			float fShift = shift[fAxis], sShift = shift[sAxis];
			float fLow = Math.max(dq.firstMin + fShift, from[fAxis]);
			float fHigh = Math.min(dq.firstMax + fShift, to[fAxis]);
			float sLow = Math.max(dq.secondMin + sShift, from[sAxis]);
			float sHigh = Math.min(dq.secondMax + sShift, to[sAxis]);
			if (fHigh - fLow < DirectQuad.EPSILON || sHigh - sLow < DirectQuad.EPSILON) {
				continue;
			}
			if (dq.hasTightAlpha && !dq.intersectsAlphaBounds(fShift, sShift, fLow, fHigh, sLow, sHigh)) {
				continue;
			}

			// Compute 4 vertex positions (block-local) and exact clipped UVs
			float fOrigin = dq.firstOrigin + fShift;
			float sOrigin = dq.secondOrigin + sShift;
			for (int vi = 0; vi < 4; vi++) {
				float fp = Math.clamp(dq.vertexFirst(vi) + fShift, fLow, fHigh);
				float sp = Math.clamp(dq.vertexSecond(vi) + sShift, sLow, sHigh);
				float alongF = (fp - fOrigin) * dq.invFirstEdge;
				float alongS = (sp - sOrigin) * dq.invSecondEdge;
				vuArr[vi] = dq.uOrigin + alongF * dq.duFirst + alongS * dq.duSecond;
				vvArr[vi] = dq.vOrigin + alongF * dq.dvFirst + alongS * dq.dvSecond;
				float px = 0, py = 0, pz = 0;
				if (axis == 0) px = qPlane; else if (axis == 1) py = qPlane; else pz = qPlane;
				if (fAxis == 0) px = fp; else if (fAxis == 1) py = fp; else pz = fp;
				if (sAxis == 0) px = sp; else if (sAxis == 1) py = sp; else pz = sp;
				vxArr[vi] = px;
				vyArr[vi] = py;
				vzArr[vi] = pz;
			}

			if (dq.hasInteriorHoles && !dq.intersectsAlphaGrid(vuArr, vvArr)) {
				continue;
			}

			int abgr = -1;
			if (dq.tintIndex >= 0) {
				abgr = resolveTintAbgr(baseState, dq.tintIndex, tintCache, wx, wy, wz);
			}
			if (dq.sprite != null && spriteSet.putIfAbsent(dq.sprite, Boolean.TRUE) == null) {
				builder.addSprite(dq.sprite);
			}

			float shadeMul = dq.shade ? shadeByDir[dir3d] : 1.0f;
			int minBlockLight = Math.max(dq.lightEmission, emission) << 4;
			float insetDepth = positive ? (1.0f - qPlane) : qPlane;
			if (ao) {
				computeSmoothVertexLighting(direction, dir3d, across, along, insetDepth, shadeMul, minBlockLight, wx, wy, wz);
			} else {
				computeFlatVertexLighting(direction, insetDepth, shadeMul, minBlockLight, wx, wy, wz);
			}

			boolean flip = (vAo[0] + vAo[2]) < (vAo[1] + vAo[3]);
			int start = flip ? 1 : 0;
			for (int ci = 0; ci < 4; ci++) {
				int vi = (start + ci) & 3;
				ChunkVertexEncoder.Vertex vert = quad[ci];
				vert.x = vxArr[vi] + offX;
				vert.y = vyArr[vi] + offY;
				vert.z = vzArr[vi] + offZ;
				vert.color = abgr;
				vert.ao = vAo[vi];
				vert.u = vuArr[vi];
				vert.v = vvArr[vi];
				vert.light = vLight[vi];
				if (shadersActive) {
					IrisShadows.tagTerrain(vert, emission, (byte) 0, irisId, bx, by, bz);
				}
			}
			target.push(quad, mat);
			this.lastBlockFaces = true;
		}
	}

	private int resolveTintAbgr(BlockState baseState, int tintIndex, int[] tintCache, int wx, int wy, int wz) {
		if (tintIndex == 0 && tintCache[0] != Integer.MIN_VALUE) {
			return tintCache[0];
		}
		scratchPos.set(wx, wy, wz);
		int rgb = blockColors.getColor(baseState, slice, scratchPos, tintIndex);
		int abgr = rgb == -1 ? -1 : (0xFF000000 | ((rgb & 0xFF) << 16) | (rgb & 0xFF00) | ((rgb >>> 16) & 0xFF));
		if (tintIndex == 0) {
			tintCache[0] = abgr;
		}
		return abgr;
	}

	private void computeFlatVertexLighting(Direction dir, float insetDepth, float shadeMul, int minBlockLight, int wx, int wy, int wz) {
		int word = insetDepth < 0.001f
				? lightCache.get(wx + dir.getStepX(), wy + dir.getStepY(), wz + dir.getStepZ())
				: lightCache.get(wx, wy, wz);
		int lm = LightDataAccess.unpackEM(word) ? LightTexture.FULL_BRIGHT : LightDataAccess.getLightmap(word);
		if (minBlockLight > 0) {
			int bl = Math.max(lm & 0xFF, minBlockLight);
			lm = (lm & 0xFF0000) | bl;
		}
		for (int i = 0; i < 4; i++) {
			vAo[i] = shadeMul;
			vLight[i] = lm;
		}
	}

	private void computeSmoothVertexLighting(Direction dir, int dir3d, int uAxis, int vAxis,
			float insetDepth, float shadeMul, int minBlockLight, int wx, int wy, int wz) {
		computeSmoothVertexLightingAtBlock(dir, dir3d, uAxis, vAxis, insetDepth, shadeMul, minBlockLight, wx, wy, wz, 0, 0, 0);
	}

	private void computeSmoothVertexLightingAtBlock(Direction dir, int dir3d, int uAxis, int vAxis,
			float insetDepth, float shadeMul, int minBlockLight, int wx, int wy, int wz, int baseX, int baseY, int baseZ) {
		ensureFaceCorners(dir, dir3d, uAxis, vAxis, false, wx, wy, wz);
		int outBase = dir3d << 2;
		boolean interior = insetDepth > 0.001f;
		int inBase = 0;
		if (interior) {
			ensureFaceCorners(dir, dir3d, uAxis, vAxis, true, wx, wy, wz);
			inBase = (dir3d + 6) << 2;
		}
		float wOut = 1.0f - insetDepth;
		for (int vi = 0; vi < 4; vi++) {
			float u = (uAxis == 0 ? vxArr[vi] - baseX : (uAxis == 1 ? vyArr[vi] - baseY : vzArr[vi] - baseZ));
			float v = (vAxis == 0 ? vxArr[vi] - baseX : (vAxis == 1 ? vyArr[vi] - baseY : vzArr[vi] - baseZ));
			float iu = 1.0f - u, iv = 1.0f - v;
			float w00 = iu * iv, w10 = u * iv, w01 = iu * v, w11 = u * v;

			float aoVal = cornerAo[outBase] * w00 + cornerAo[outBase + 1] * w10 + cornerAo[outBase + 2] * w01 + cornerAo[outBase + 3] * w11;
			float slVal = cornerSl[outBase] * w00 + cornerSl[outBase + 1] * w10 + cornerSl[outBase + 2] * w01 + cornerSl[outBase + 3] * w11;
			float blVal = cornerBl[outBase] * w00 + cornerBl[outBase + 1] * w10 + cornerBl[outBase + 2] * w01 + cornerBl[outBase + 3] * w11;

			if (interior) {
				float inAo = cornerAo[inBase] * w00 + cornerAo[inBase + 1] * w10 + cornerAo[inBase + 2] * w01 + cornerAo[inBase + 3] * w11;
				float inSl = cornerSl[inBase] * w00 + cornerSl[inBase + 1] * w10 + cornerSl[inBase + 2] * w01 + cornerSl[inBase + 3] * w11;
				float inBl = cornerBl[inBase] * w00 + cornerBl[inBase + 1] * w10 + cornerBl[inBase + 2] * w01 + cornerBl[inBase + 3] * w11;
				aoVal = aoVal * wOut + inAo * insetDepth;
				slVal = slVal * wOut + inSl * insetDepth;
				blVal = blVal * wOut + inBl * insetDepth;
			}
			vAo[vi] = aoVal * shadeMul;
			int sl = Math.clamp(Math.round(slVal), 0, 240);
			int bl = Math.max(Math.clamp(Math.round(blVal), 0, 240), minBlockLight);
			vLight[vi] = (sl << 16) | bl;
		}
	}

	/** Lazily computes the 4 face corners (00, 10, 01, 11 in ascending uAxis/vAxis order) ONCE per (block, dir, plane). */
	private void ensureFaceCorners(Direction dir, int dir3d, int uAxis, int vAxis, boolean inner, int wx, int wy, int wz) {
		int bit = 1 << (inner ? dir3d + 6 : dir3d);
		if ((lightValidBits & bit) != 0) return;
		lightValidBits |= bit;
		int base = (inner ? dir3d + 6 : dir3d) << 2;
		computeFaceCornersInto(dir, uAxis, vAxis, inner, wx, wy, wz, cornerAo, cornerSl, cornerBl, base);
	}

	private static int effectiveLightmap(int word) {
		return LightDataAccess.unpackEM(word) ? LightTexture.FULL_BRIGHT : LightDataAccess.getLightmap(word);
	}
}
