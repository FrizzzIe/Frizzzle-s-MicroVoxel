package dev.microvoxel.client.compat;

import net.caffeinemc.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import org.jetbrains.annotations.Nullable;

/**
 * What a Sodium model builder of the solid or cutout pass has besides its own buffers: the quarter terrain it is
 * handed while {@link #microvoxel$route} is on, apart, the leaves among it apart again, and the coarse shapes that
 * only shadows are drawn from.
 */
public interface ShadowSplitBuilder {
	/** Where what the builder is handed goes: to its own buffers, to quarter terrain, to leaves, or to 1/2-res LOD. */
	int OWN = 0, DETAIL = 1, LEAVES = 2, HALF_LOD = 3;

	/** Makes the buffers for the quarter terrain, optional half-LOD tier, and for the coarse shapes if {@code proxy}. */
	void microvoxel$split(ChunkVertexType type, boolean proxy);

	/** One of {@link #OWN}, {@link #DETAIL}, {@link #LEAVES}, and {@link #HALF_LOD}. */
	void microvoxel$route(int route);

	/** The buffer of quarter terrain of the facing, by its ordinal; none if there is no split. */
	@Nullable ChunkMeshBufferBuilder microvoxel$detail(int facing);

	/** The buffer of leaves of the facing, by its ordinal; none if there is no split. */
	@Nullable ChunkMeshBufferBuilder microvoxel$leafDetail(int facing);

	/** The buffer of 1/2-resolution main-view LOD geometry of the facing, by its ordinal; none if there is no split. */
	@Nullable ChunkMeshBufferBuilder microvoxel$halfLod(int facing);

	/** The buffer of the coarse shape, of all facings; none if it has none. */
	@Nullable ChunkMeshBufferBuilder microvoxel$proxy();

	/** The buffer of the coarse shape of leaves, of all facings; none if it has none. */
	@Nullable ChunkMeshBufferBuilder microvoxel$leafProxy();

	/** The buffer of the aggressive far-shadow coarse shape (MAX_SPAN = 16), of all facings; none if it has none. */
	@Nullable ChunkMeshBufferBuilder microvoxel$farProxy();

	/** Lazily allocates and starts the coarse shadow proxy buffer for the current section, if proxies are enabled. */
	@Nullable ChunkMeshBufferBuilder microvoxel$ensureProxy();

	/** Lazily allocates and starts the leaf shadow proxy buffer for the current section, if proxies are enabled. */
	@Nullable ChunkMeshBufferBuilder microvoxel$ensureLeafProxy();

	/** Lazily allocates and starts the far-shadow proxy buffer for the current section, if proxies are enabled. */
	@Nullable ChunkMeshBufferBuilder microvoxel$ensureFarProxy();

	/** The vertices so far in the buffers of {@code route} ({@link #DETAIL} or {@link #LEAVES}), of all facings. */
	int microvoxel$routeCount(int route);

	/** Whether there is anything apart, of quarter terrain, leaves or the coarse shapes. */
	boolean microvoxel$split();
}
