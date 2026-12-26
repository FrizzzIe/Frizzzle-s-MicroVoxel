package dev.microvoxel.client.compat;

import dev.microvoxel.terrain.block.TerrainFaceOcclusion;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import dev.microvoxel.client.model.DarkTerrain;
import dev.microvoxel.client.model.ShadowProxy;
import dev.microvoxel.config.DevFlags;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.ViewSettings;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainStorage;
import it.unimi.dsi.fastutil.objects.Object2IntMap;
import net.caffeinemc.mods.sodium.client.gl.device.MultiDrawBatch;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.LocalSectionIndex;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.buffers.BakedChunkModelBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.data.BuiltSectionMeshParts;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import net.caffeinemc.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import net.caffeinemc.mods.sodium.client.render.chunk.terrain.material.DefaultMaterials;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import net.caffeinemc.mods.sodium.client.util.NativeBuffer;
import net.caffeinemc.mods.sodium.client.util.UInt32;
import net.caffeinemc.mods.sodium.client.util.iterator.ByteIterator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Pointer;

/**
 * Has Sodium keep the quarter terrain of the solid and cutout passes of a section apart from the rest, and with
 * it a coarse shape of it, {@link ShadowProxy}, that only the shadow map is drawn from. Leaves, whose needles are
 * of eighth cells and far more faces than anything else, are kept apart again with a coarse shape of their own.
 * In every slice of a section's mesh the leaves come first, then the rest of the quarter terrain, then the rest;
 * after all slices come the coarse shape of leaves and then that of the rest. What is seen is drawn without the
 * trailing coarse shapes; the shadow map is drawn without the leaves but from their coarse shape, and without
 * the quarter terrain but where it is near the camera. A section with none of it is drawn as Sodium draws it.
 */
/**
 * Contiguous tier-grouped Sodium mesh splitter, zero-rebuild VBO multi-tier LOD, and 3-tier strictly-inscribed shadow proxy.
 *
 * <p>VBO layout for every split section is grouped by contiguous tier (eliminating per-slice draw-call
 * fragmentation and enabling zero-rebuild main-view L1 (1/4) -> L2 (1/2) LOD switching):
 * <pre>
 *   [ REST (7 slices) | DETAIL (7 slices) | LEAVES (7 slices) | HALF_LOD (7 slices) | HALF_PROXY | LEAF_PROXY | FAR_PROXY ]
 * </pre>
 * <ul>
 *   <li>Main pass near ({@code SEEN}, {@code < halfDistance}): draws visible slices of REST, DETAIL, LEAVES (&le; 6 MDI commands).</li>
 *   <li>Main pass far ({@code SEEN_HALF}, {@code >= halfDistance}): draws visible slices of REST, HALF_LOD (&le; 4 MDI commands, 0 section rebuilds).</li>
 *   <li>Near shadow ({@code < simpleShadows}): draws REST+DETAIL in ONE contiguous command + LEAF_PROXY.</li>
 *   <li>Mid shadow ({@code simpleShadows..farShadow}): draws REST + (HALF_PROXY+LEAF_PROXY) in 1–2 commands.</li>
 *   <li>Far shadow ({@code >= farShadow}): draws REST + (LEAF_PROXY+FAR_PROXY) with aggressive 16-cell merging.</li>
 * </ul>
 */
public final class SodiumShadowSplit {
	/** Of a mesh's vertex segments, where the tier metadata begins (after Sodium's 7 (count, facing) pairs). */
	private static final int SPLIT = ModelQuadFacing.COUNT * 2;
	/** Per-tier slice counts: rest[7], detail[7], leaves[7], halfLod[7], followed by halfProxy, leafProxy, farProxy. */
	private static final int TIER_SLICES = TieredLodLayout.TIER_SLICES;
	private static final int OFF_REST = TieredLodLayout.OFF_REST;
	private static final int OFF_DETAIL = TieredLodLayout.OFF_DETAIL;
	private static final int OFF_LEAVES = TieredLodLayout.OFF_LEAVES;
	private static final int OFF_HALF_LOD = TieredLodLayout.OFF_HALF_LOD;
	private static final int OFF_HALF_PROXY = TieredLodLayout.OFF_HALF_PROXY;
	private static final int OFF_LEAF_PROXY = TieredLodLayout.OFF_LEAF_PROXY;
	private static final int OFF_FAR_PROXY = TieredLodLayout.OFF_FAR_PROXY;
	private static final int LENGTH = TieredLodLayout.LENGTH;
	/** Aggressive merge span for distant shadow proxy (>= farShadow chunks away). */
	private static final int FAR_SPAN = 16;
	/** Of the eight quarters of a half block, how many of leaves have it be in their coarse shape. */
	private static final int LEAF_CELL = 4;
	/** How the slices of a section with a split are drawn. */
	private static final int SEEN = TieredLodLayout.SEEN, NEAR_SHADOW = TieredLodLayout.NEAR_SHADOW,
			MID_SHADOW = TieredLodLayout.MID_SHADOW, FAR_SHADOW = TieredLodLayout.FAR_SHADOW,
			SEEN_HALF = TieredLodLayout.SEEN_HALF;
	/** Render-thread scratch buffers for planned MDI commands (max 7 per section). */
	private static final long[] CMD_STARTS = new long[8];
	private static final long[] CMD_LENS = new long[8];

	private SodiumShadowSplit() {}

	/** Whether the meshes that are made now are to have a coarse shape, which is only drawn into a shadow map. */
	public static boolean wanted() {
		return MicrovoxelConfig.view().simpleShadows() > 0 && IrisShadows.shaderPackInUse();
	}

	/** Whether the meshes that are made now are to pack a zero-rebuild 1/2-resolution main-view LOD tier in the VBO. */
	public static boolean lodWanted() {
		return DevFlags.ZERO_REBUILD_LOD && DevFlags.DIRECT_MESHER
				&& MicrovoxelConfig.view().fullDetailPercent() < ViewSettings.MAX_FULL_DETAIL_PERCENT;
	}

	/** Current half-resolution LOD switch distance in chunks based on configured percentage and render distance. */
	static int currentHalfDistance() {
		if (!lodWanted()) return 0;
		Minecraft minecraft = Minecraft.getInstance();
		int renderDistance = minecraft != null && minecraft.options != null
				? minecraft.options.getEffectiveRenderDistance()
				: 12;
		return MicrovoxelConfig.view().halfDistanceChunks(renderDistance);
	}

	/** Whether any split tier (shadow proxy or zero-rebuild half-LOD) requires camera-move batch invalidation. */
	public static boolean needsCameraInvalidation() {
		return wanted() || lodWanted();
	}

	/** Distance in chunks at which shadows step down from mid-range half proxy (span 4) to far proxy (span 16). */
	public static int farShadowDistance(int near) {
		return Math.max(near + 3, 5);
	}

	/** Cached nearest-center opaque texel per TextureAtlasSprite instance (auto-bounded across resource reloads). */
	private static final ConcurrentHashMap<TextureAtlasSprite, Integer> OPAQUE_TEXEL_CACHE = new ConcurrentHashMap<>(256);

	/** What is made along with the meshes of a section, by one thread. */
	public static final class Build {
		private static final int AROUND = 18;
		private final ShadowProxy proxy = new ShadowProxy(), leafProxy = new ShadowProxy();
		private final Map<BlockState, Integer> kinds = new IdentityHashMap<>();
		private final List<BlockState> states = new ArrayList<>();
		/** Of the blocks of the section and those around it: 0 not yet known, 1 solid, 2 quarter terrain, 3 neither. */
		private final byte[] around = new byte[AROUND * AROUND * AROUND];
		private final long[] masks = new long[AROUND * AROUND * AROUND];
		private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
		private final ChunkVertexEncoder.Vertex[] quad = ChunkVertexEncoder.Vertex.uninitializedQuad();
		private boolean on, lodOn, hasTerrain;
		private int route, before;
		private int originX, originY, originZ;

		/** Called as a section's meshes are begun. */
		public void begin(BakedChunkModelBuilder solid, BakedChunkModelBuilder cutout) {
			DarkTerrain.zeroRebuildHalfLod(DevFlags.ZERO_REBUILD_LOD && DevFlags.DIRECT_MESHER);
			on = wanted();
			lodOn = lodWanted();
			hasTerrain = false;
			route = ShadowSplitBuilder.OWN;
			proxy.clear();
			leafProxy.clear();
			kinds.clear();
			states.clear();
			((ShadowSplitBuilder) solid).microvoxel$route(ShadowSplitBuilder.OWN);
			((ShadowSplitBuilder) cutout).microvoxel$route(ShadowSplitBuilder.OWN);
		}

		/** Called before a block's model is put in the meshes; quarter terrain is put apart, and leaves apart again. */
		public void beforeBlock(BlockState state, BakedChunkModelBuilder solid, BakedChunkModelBuilder cutout) {
			if ((!on && !lodOn) || !(state.getBlock() instanceof TerrainCarrierBlock carrier)) {
				route = ShadowSplitBuilder.OWN;
				return;
			}
			ShadowSplitBuilder solidSplit = (ShadowSplitBuilder) solid, cutoutSplit = (ShadowSplitBuilder) cutout;
			route = carrier.leaves() ? ShadowSplitBuilder.LEAVES : ShadowSplitBuilder.DETAIL;
			solidSplit.microvoxel$route(route);
			cutoutSplit.microvoxel$route(route);
			before = on ? solidSplit.microvoxel$routeCount(route) + cutoutSplit.microvoxel$routeCount(route) : 0;
		}

		/**
		 * Routes a carrier block falling back to Sodium's {@code BlockRenderer} back to {@link ShadowSplitBuilder#OWN}
		 * when zero-rebuild half-LOD is active so fallback snow/rock bodies remain visible beyond {@code halfDistance}.
		 */
		public void fallbackToOwn(BakedChunkModelBuilder solid, BakedChunkModelBuilder cutout) {
			if (lodOn && route != ShadowSplitBuilder.OWN) {
				route = ShadowSplitBuilder.OWN;
				((ShadowSplitBuilder) solid).microvoxel$route(ShadowSplitBuilder.OWN);
				((ShadowSplitBuilder) cutout).microvoxel$route(ShadowSplitBuilder.OWN);
			}
		}

		/** Called after a block's model is put in the meshes. */
		public void afterBlock(BlockState state, BlockPos pos, BlockGetter level, BakedChunkModelBuilder solid, BakedChunkModelBuilder cutout) {
			afterBlock(state, pos, level, solid, cutout, false);
		}

		/** Called after a block's model is put in the meshes, with {@code forceEmitted} when deferred direct meshing queued faces. */
		public void afterBlock(BlockState state, BlockPos pos, BlockGetter level, BakedChunkModelBuilder solid, BakedChunkModelBuilder cutout,
				boolean forceEmitted) {
			if (route == ShadowSplitBuilder.OWN) return;
			int blockRoute = route;
			route = ShadowSplitBuilder.OWN;
			ShadowSplitBuilder solidSplit = (ShadowSplitBuilder) solid, cutoutSplit = (ShadowSplitBuilder) cutout;
			solidSplit.microvoxel$route(ShadowSplitBuilder.OWN);
			cutoutSplit.microvoxel$route(ShadowSplitBuilder.OWN);
			if (!on) return;
			// What is translucent was not put apart, and is drawn into the shadow map as it is.
			if (!forceEmitted && solidSplit.microvoxel$routeCount(blockRoute) + cutoutSplit.microvoxel$routeCount(blockRoute) == before) return;
			if (!hasTerrain) {
				hasTerrain = true;
				originX = pos.getX() & ~15;
				originY = pos.getY() & ~15;
				originZ = pos.getZ() & ~15;
				Arrays.fill(around, (byte) 0);
			}
			Integer kind = kinds.get(state);
			if (kind == null) {
				kind = states.size();
				kinds.put(state, kind);
				states.add(state);
			}
			int bx = pos.getX() & 15, by = pos.getY() & 15, bz = pos.getZ() & 15;
			long mask = TerrainCarrierBlock.mask(level, pos);
			// For fine (1/8) non-leaf terrain, ShadowProxy must receive strictly inscribed 1/4 cells so it never
			// protrudes beyond the real 1/8 surface and casts phantom self-shadows.
			long proxyMask = mask;
			if (blockRoute != ShadowSplitBuilder.LEAVES) {
				TerrainFine fine = TerrainStorage.fine(level, pos);
				if (fine != null && fine.fits(mask)) {
					proxyMask = fine.inscribedCoarse();
				}
			}
			int index = (bx + 1) + AROUND * ((bz + 1) + AROUND * (by + 1));
			around[index] = 2;
			masks[index] = proxyMask;
			if (blockRoute == ShadowSplitBuilder.LEAVES) {
				leafProxy.add(bx, by, bz, mask, kind, LEAF_CELL);
			} else if (proxyMask != 0L) {
				proxy.add(bx, by, bz, proxyMask, kind);
			}
		}

		/** Called once all blocks are in the meshes: puts the coarse shapes in their own buffers of the solid pass. */
		public void finish(BlockGetter level, BakedChunkModelBuilder solid) {
			if (!on || proxy.isEmpty() && leafProxy.isEmpty()) return;
			int count = states.size();
			float[] us = new float[count], vs = new float[count];
			int[] ids = new int[count];
			Minecraft minecraft = Minecraft.getInstance();
			Object2IntMap<BlockState> blockIds = IrisShadows.blockIds();
			for (int kind = 0; kind < count; kind++) {
				BlockState state = states.get(kind);
				//? if >=1.21.5 {
/*TextureAtlasSprite sprite = minecraft.getModelManager().getBlockModelShaper().getBlockModel(state).particleIcon();
*///?} else {
TextureAtlasSprite sprite = minecraft.getModelManager().getBlockModelShaper().getBlockModel(state).getParticleIcon();
//?}

				// One texel within the sprite, so that no edge of it is sampled across the face, and one that is
				// opaque, as that of leaves in the middle may not be, and a shader pack would have it cast nothing.
				int packed = cachedOpaque(sprite);
				us[kind] = sprite.getU(((packed >>> 16) + 0.5F) / sprite.contents().width());
				vs[kind] = sprite.getV(((packed & 0xFFFF) + 0.5F) / sprite.contents().height());
				ids[kind] = blockIds == null ? -1 : blockIds.getOrDefault(state, -1);
			}
			ShadowSplitBuilder split = (ShadowSplitBuilder) solid;
			if (!proxy.isEmpty()) {
				ChunkMeshBufferBuilder halfBuf = split.microvoxel$ensureProxy();
				mesh(level, proxy, ShadowProxy.MAX_SPAN, us, vs, ids, halfBuf);
				// Only emit a separate far-shadow proxy (span 16) when the mid proxy is substantial enough to benefit.
				if (halfBuf != null && halfBuf.count() >= 128) {
					mesh(level, proxy, FAR_SPAN, us, vs, ids, split.microvoxel$ensureFarProxy());
				}
			}
			if (!leafProxy.isEmpty()) {
				mesh(level, leafProxy, ShadowProxy.MAX_SPAN, us, vs, ids, split.microvoxel$ensureLeafProxy());
			}
		}

		private static int cachedOpaque(TextureAtlasSprite sprite) {
			Integer cached = OPAQUE_TEXEL_CACHE.get(sprite);
			if (cached != null) return cached;
			int computed = opaque(sprite);
			if (OPAQUE_TEXEL_CACHE.size() > 4096) {
				OPAQUE_TEXEL_CACHE.clear();
			}
			OPAQUE_TEXEL_CACHE.put(sprite, computed);
			return computed;
		}

		/** The texel of a sprite nearest its middle that is not transparent, packed as {@code x << 16 | y}. */
		private static int opaque(TextureAtlasSprite sprite) {
			int width = sprite.contents().width(), height = sprite.contents().height();
			int middleX = width / 2, middleY = height / 2;
			if (!sprite.contents().isTransparent(0, middleX, middleY)) {
				return middleX << 16 | middleY;
			}
			int bestX = middleX, bestY = middleY;
			int nearest = Integer.MAX_VALUE;
			for (int y = 0; y < height; y++) {
				for (int x = 0; x < width; x++) {
					int distance = (x - middleX) * (x - middleX) + (y - middleY) * (y - middleY);
					if (distance < nearest && !sprite.contents().isTransparent(0, x, y)) {
						nearest = distance;
						bestX = x;
						bestY = y;
					}
				}
			}
			return bestX << 16 | bestY;
		}

		private void mesh(BlockGetter level, ShadowProxy shape, int maxSpan, float[] us, float[] vs, int[] ids, ChunkMeshBufferBuilder target) {
			if (shape.isEmpty() || target == null) return;
			shape.mesh((x, y, z) -> solid(level, x, y, z), maxSpan, (kind, axis, positive, corners) -> {
				float u = us[kind], v = vs[kind];
				int id = ids[kind];
				for (int corner = 0; corner < 4; corner++) {
					ChunkVertexEncoder.Vertex vertex = quad[corner];
					float vx = corners[corner * 3];
					float vy = corners[corner * 3 + 1];
					float vz = corners[corner * 3 + 2];
					vertex.x = vx;
					vertex.y = vy;
					vertex.z = vz;
					vertex.color = -1;
					vertex.ao = 1;
					vertex.u = u;
					vertex.v = v;
					vertex.light = LightTexture.FULL_BRIGHT;
					IrisShadows.tag(vertex, id, (int) Math.min(vx, 15), (int) Math.min(vy, 15), (int) Math.min(vz, 15));
				}
				target.push(quad, DefaultMaterials.SOLID);
			});
		}

		/** Whether a cell, of the section or around it, is wholly solid other than by the coarse shape. */
		private boolean solid(BlockGetter level, int x, int y, int z) {
			int bx = x >> 1, by = y >> 1, bz = z >> 1;
			int index = (bx + 1) + AROUND * ((bz + 1) + AROUND * (by + 1));
			byte kind = around[index];
			if (kind == 0) {
				at.set(originX + bx, originY + by, originZ + bz);
				BlockState state = level.getBlockState(at);
				if (state.getBlock() instanceof TerrainCarrierBlock) {
					long m = TerrainCarrierBlock.mask(level, at);
					TerrainFine fine = TerrainStorage.fine(level, at);
					masks[index] = fine != null && fine.fits(m) ? fine.inscribedCoarse() : m;
					kind = 2;
				} else {
					kind = TerrainFaceOcclusion.solidRender(state, level, at) ? (byte) 1 : 3;
				}
				around[index] = kind;
			}
			if (kind != 2) return kind == 1;
			long quarters = ShadowProxy.quarters((x & 1) + 2 * (z & 1) + 4 * (y & 1));
			return (masks[index] & quarters) == quarters;
		}
	}

	/**
	 * {@code ChunkBuildBuffers.createMesh} emitting contiguous tier blocks:
	 * {@code [ REST(7) | DETAIL(7) | LEAVES(7) | HALF_PROXY | LEAF_PROXY | FAR_PROXY ]}.
	 */
	public static BuiltSectionMeshParts createMesh(BakedChunkModelBuilder builder, ChunkVertexType type, int visibleSlices) {
		ShadowSplitBuilder split = (ShadowSplitBuilder) builder;
		int[] order = new int[TIER_SLICES];
		int idx = 0;
		order[idx++] = ModelQuadFacing.UNASSIGNED.ordinal();
		for (int step = 0; step < 2; step++) {
			for (ModelQuadFacing facing : ModelQuadFacing.VALUES) {
				if (facing != ModelQuadFacing.UNASSIGNED && (visibleSlices >> facing.ordinal() & 1) != step) {
					order[idx++] = facing.ordinal();
				}
			}
		}

		int total = 0;
		int[] segments = new int[SPLIT + LENGTH];
		for (int s = 0; s < TIER_SLICES; s++) {
			int facing = order[s];
			int rest = builder.getVertexBuffer(ModelQuadFacing.VALUES[facing]).count();
			ChunkMeshBufferBuilder detailBuf = split.microvoxel$detail(facing);
			ChunkMeshBufferBuilder leafBuf = split.microvoxel$leafDetail(facing);
			ChunkMeshBufferBuilder halfLodBuf = split.microvoxel$halfLod(facing);
			int detail = detailBuf == null ? 0 : detailBuf.count();
			int leaves = leafBuf == null ? 0 : leafBuf.count();
			int halfLod = halfLodBuf == null ? 0 : halfLodBuf.count();
			int sliceTotal = rest + detail + leaves + halfLod;
			segments[s * 2] = sliceTotal;
			segments[s * 2 + 1] = facing;
			segments[SPLIT + OFF_REST + s] = rest;
			segments[SPLIT + OFF_DETAIL + s] = detail;
			segments[SPLIT + OFF_LEAVES + s] = leaves;
			segments[SPLIT + OFF_HALF_LOD + s] = halfLod;
			total += sliceTotal;
		}
		ChunkMeshBufferBuilder halfProxy = split.microvoxel$proxy();
		ChunkMeshBufferBuilder leafProxy = split.microvoxel$leafProxy();
		ChunkMeshBufferBuilder farProxy = split.microvoxel$farProxy();
		int halfProxyCount = halfProxy == null ? 0 : halfProxy.count();
		int leafProxyCount = leafProxy == null ? 0 : leafProxy.count();
		int farProxyCount = farProxy == null ? 0 : farProxy.count();
		// Discard far proxy if it did not shrink mid proxy by at least 15% (saves VRAM & falls back cleanly to halfProxy).
		if (farProxyCount > 0 && farProxyCount * 100 >= halfProxyCount * 85) {
			farProxyCount = 0;
		}
		int proxyTotal = halfProxyCount + leafProxyCount + farProxyCount;
		total += proxyTotal;
		if (total == 0) return null;
		// Account for trailing proxies in UNASSIGNED (slot 0) so total vertex counts match and sliceMask is non-zero
		// even when a section's solid pass carries only shadow proxies for cutout leaves.
		segments[0] += proxyTotal;

		segments[SPLIT + OFF_HALF_PROXY] = halfProxyCount;
		segments[SPLIT + OFF_LEAF_PROXY] = leafProxyCount;
		segments[SPLIT + OFF_FAR_PROXY] = farProxyCount;

		NativeBuffer merged = new NativeBuffer(total * type.getVertexFormat().getStride());
		ByteBuffer into = merged.getDirectBuffer();
		// Tier 0: REST (contiguous across all 7 slices)
		for (int s = 0; s < TIER_SLICES; s++) {
			if (segments[SPLIT + OFF_REST + s] > 0) {
				into.put(builder.getVertexBuffer(ModelQuadFacing.VALUES[order[s]]).slice());
			}
		}
		// Tier 1: DETAIL (contiguous across all 7 slices)
		for (int s = 0; s < TIER_SLICES; s++) {
			if (segments[SPLIT + OFF_DETAIL + s] > 0) {
				into.put(split.microvoxel$detail(order[s]).slice());
			}
		}
		// Tier 2: LEAVES (contiguous across all 7 slices)
		for (int s = 0; s < TIER_SLICES; s++) {
			if (segments[SPLIT + OFF_LEAVES + s] > 0) {
				into.put(split.microvoxel$leafDetail(order[s]).slice());
			}
		}
		// Tier 3: HALF_LOD (contiguous 1/2-res main-view LOD across all 7 slices)
		for (int s = 0; s < TIER_SLICES; s++) {
			if (segments[SPLIT + OFF_HALF_LOD + s] > 0) {
				into.put(split.microvoxel$halfLod(order[s]).slice());
			}
		}
		// Tier 4-6: Proxies ordered [HALF_PROXY | LEAF_PROXY | FAR_PROXY] so BOTH mid and far shadows coalesce into 1 draw!
		if (halfProxyCount > 0) into.put(halfProxy.slice());
		if (leafProxyCount > 0) into.put(leafProxy.slice());
		if (farProxyCount > 0) into.put(farProxy.slice());
		return new BuiltSectionMeshParts(merged, segments);
	}

	/** Whether a mesh's vertex segments are of {@link #createMesh}, with those of the split after them. */
	public static boolean isSplit(int[] segments) {
		return segments.length >= SPLIT + LENGTH;
	}

	/** Where in a mesh's vertex segments the split begins. */
	public static int splitOffset() {
		return SPLIT;
	}

	/** How long the split of a mesh is. */
	public static int splitLength() {
		return LENGTH;
	}

	/**
	 * {@code DefaultChunkRenderer.fillCommandBuffer} for a region with any split (solid/cutout passes).
	 * Switches seamlessly between main view, near shadow, mid shadow (span 4), and far shadow (span 16) with
	 * zero section rebuilds and minimal coalesced MDI draw calls.
	 */
	public static void fillCommandBuffer(MultiDrawBatch batch, RenderRegion region, SectionRenderDataStorage storage,
			ChunkRenderList list, CameraTransform camera, boolean faceCulling) {
		batch.isFilled = true;
		ByteIterator iterator = list.sectionsWithGeometryIterator(false);
		if (iterator == null) return;
		ShadowSplitStorage splits = (ShadowSplitStorage) storage;
		int[] split = splits.microvoxel$split();
		boolean shadows = IrisShadows.renderingShadows();
		int near = MicrovoxelConfig.view().simpleShadows();
		int farShadow = farShadowDistance(near);
		int halfDist = currentHalfDistance();
		int cameraX = camera.intX >> 4, cameraY = camera.intY >> 4, cameraZ = camera.intZ >> 4;
		while (iterator.hasNext()) {
			int section = iterator.nextByteAsInt();
			long data = storage.getDataPointer(section);
			int chunkX = region.getChunkX() + LocalSectionIndex.unpackX(section);
			int chunkY = region.getChunkY() + LocalSectionIndex.unpackY(section);
			int chunkZ = region.getChunkZ() + LocalSectionIndex.unpackZ(section);
			int slices = faceCulling ? DefaultChunkRenderer.getVisibleFaces(camera.intX, camera.intY, camera.intZ, chunkX, chunkY, chunkZ) : ModelQuadFacing.ALL;
			slices &= SectionRenderDataUnsafe.getSliceMask(data);
			if (slices == 0) continue;
			boolean has = split != null && splits.microvoxel$has(section);
			int drawn = SEEN;
			if (shadows || halfDist > 0) {
				int dist = Math.max(Math.abs(chunkX - cameraX), Math.max(Math.abs(chunkY - cameraY), Math.abs(chunkZ - cameraZ)));
				if (shadows) {
					if (near > 0 && dist >= farShadow) {
						drawn = FAR_SHADOW;
					} else if (near > 0 && dist >= near) {
						drawn = MID_SHADOW;
					} else {
						drawn = NEAR_SHADOW;
					}
				} else if (dist >= halfDist) {
					drawn = SEEN_HALF;
				}
			}
			if (!has) {
				addUnsplitDrawCommands(batch, data, slices);
			} else {
				addTieredDrawCommands(batch, data, slices, faceCulling, split, section * LENGTH, drawn);
			}
		}
	}

	private static void addUnsplitDrawCommands(MultiDrawBatch batch, long data, int mask) {
		long elementPointer = SectionRenderDataUnsafe.getBaseElement(data) << 2;
		long facingList = SectionRenderDataUnsafe.getFacingList(data);
		long vertex = SectionRenderDataUnsafe.getBaseVertex(data);
		long start = 0, length = 0;
		int size = batch.size;
		for (int slice = 0; slice < TIER_SLICES; slice++) {
			long count = SectionRenderDataUnsafe.getVertexCount(data, slice);
			if (count == 0) continue;
			int facing = (int) (facingList >>> slice * 8 & 0xFF);
			if ((mask >>> facing & 1) != 0) {
				if (length > 0 && start + length == vertex) {
					length += count;
				} else {
					size = add(batch, size, start, length, elementPointer);
					start = vertex;
					length = count;
				}
			}
			vertex += count;
		}
		batch.size = add(batch, size, start, length, elementPointer);
	}

	private static void addTieredDrawCommands(MultiDrawBatch batch, long data, int mask, boolean faceCulling,
			int[] split, int at, int drawn) {
		long elementPointer = SectionRenderDataUnsafe.getBaseElement(data) << 2;
		long facingList = SectionRenderDataUnsafe.getFacingList(data);
		long baseVertex = SectionRenderDataUnsafe.getBaseVertex(data);
		int count = TieredLodLayout.planCommands(split, at, baseVertex, facingList, mask, faceCulling, drawn, CMD_STARTS, CMD_LENS);
		int size = batch.size;
		for (int i = 0; i < count; i++) {
			size = add(batch, size, CMD_STARTS[i], CMD_LENS[i], elementPointer);
		}
		batch.size = size;
	}

	private static int add(MultiDrawBatch batch, int size, long baseVertex, long vertices, long elementPointer) {
		if (vertices == 0) return size;
		MemoryUtil.memPutInt(batch.pElementCount + ((long) size << 2), UInt32.uncheckedDowncast((vertices >> 2) * 6));
		MemoryUtil.memPutInt(batch.pBaseVertex + ((long) size << 2), UInt32.uncheckedDowncast(baseVertex));
		MemoryUtil.memPutAddress(batch.pElementPointer + ((long) size << Pointer.POINTER_SHIFT), elementPointer);
		return size + 1;
	}

	/** Whether a region of render lists is near enough to the camera that its shadow or half-LOD tier may change. */
	public static boolean nearCamera(RenderRegion region, int cameraX, int cameraY, int cameraZ) {
		int radius = 0;
		if (wanted()) {
			radius = Math.max(radius, farShadowDistance(MicrovoxelConfig.view().simpleShadows()) + 1);
		}
		if (lodWanted()) {
			radius = Math.max(radius, currentHalfDistance() + 2);
		}
		if (radius == 0) return false;
		return cameraX >= region.getChunkX() - radius && cameraX < region.getChunkX() + RenderRegion.REGION_WIDTH + radius
				&& cameraY >= region.getChunkY() - radius && cameraY < region.getChunkY() + RenderRegion.REGION_HEIGHT + radius
				&& cameraZ >= region.getChunkZ() - radius && cameraZ < region.getChunkZ() + RenderRegion.REGION_LENGTH + radius;
	}
}
