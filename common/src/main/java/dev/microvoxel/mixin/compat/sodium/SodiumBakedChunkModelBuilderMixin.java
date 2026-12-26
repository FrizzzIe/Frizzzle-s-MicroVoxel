package dev.microvoxel.mixin.compat.sodium;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.microvoxel.client.compat.ShadowSplitBuilder;
import dev.microvoxel.config.DevFlags;
import net.caffeinemc.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps quarter terrain, leaves, and the coarse shapes that only shadows are drawn from, apart, see {@link ShadowSplitBuilder}. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.buffers.BakedChunkModelBuilder", remap = false)
public class SodiumBakedChunkModelBuilderMixin implements ShadowSplitBuilder {
	/** Quarter terrain is as often in a section as not; most of its vertices are of what has a split. */
	@Unique private static final int DETAIL_CAPACITY = 16384, LEAF_CAPACITY = 4096, HALF_LOD_CAPACITY = 4096, PROXY_CAPACITY = 4096;
	@Unique private @Nullable ChunkVertexType microvoxel$vertexType;
	@Unique private boolean microvoxel$splitEnabled;
	@Unique private boolean microvoxel$proxyEnabled;
	@Unique private int microvoxel$sectionIndex;
	@Unique private ChunkMeshBufferBuilder @Nullable [] microvoxel$detail, microvoxel$leafDetail, microvoxel$halfLod;
	@Unique private @Nullable ChunkMeshBufferBuilder microvoxel$proxy, microvoxel$leafProxy, microvoxel$farProxy;
	@Unique private int microvoxel$route;

	@Unique
	private ChunkMeshBufferBuilder microvoxel$createAndStart(int capacity) {
		ChunkMeshBufferBuilder buffer = new ChunkMeshBufferBuilder(microvoxel$vertexType, capacity);
		buffer.start(microvoxel$sectionIndex);
		return buffer;
	}

	@Unique
	private ChunkMeshBufferBuilder microvoxel$ensureDetail(int facing) {
		if (microvoxel$detail == null) {
			microvoxel$detail = new ChunkMeshBufferBuilder[ModelQuadFacing.COUNT];
		}
		ChunkMeshBufferBuilder buffer = microvoxel$detail[facing];
		if (buffer == null) {
			buffer = microvoxel$createAndStart(DETAIL_CAPACITY);
			microvoxel$detail[facing] = buffer;
		}
		return buffer;
	}

	@Unique
	private ChunkMeshBufferBuilder microvoxel$ensureLeafDetail(int facing) {
		if (microvoxel$leafDetail == null) {
			microvoxel$leafDetail = new ChunkMeshBufferBuilder[ModelQuadFacing.COUNT];
		}
		ChunkMeshBufferBuilder buffer = microvoxel$leafDetail[facing];
		if (buffer == null) {
			buffer = microvoxel$createAndStart(LEAF_CAPACITY);
			microvoxel$leafDetail[facing] = buffer;
		}
		return buffer;
	}

	@Unique
	private ChunkMeshBufferBuilder microvoxel$ensureHalfLod(int facing) {
		if (microvoxel$halfLod == null) {
			microvoxel$halfLod = new ChunkMeshBufferBuilder[ModelQuadFacing.COUNT];
		}
		ChunkMeshBufferBuilder buffer = microvoxel$halfLod[facing];
		if (buffer == null) {
			buffer = microvoxel$createAndStart(HALF_LOD_CAPACITY);
			microvoxel$halfLod[facing] = buffer;
		}
		return buffer;
	}

	@Override
	public void microvoxel$split(ChunkVertexType type, boolean proxy) {
		microvoxel$vertexType = type;
		microvoxel$splitEnabled = true;
		microvoxel$proxyEnabled = proxy;
	}

	@Override
	public void microvoxel$route(int route) {
		microvoxel$route = microvoxel$splitEnabled ? route : OWN;
	}

	@Override
	public @Nullable ChunkMeshBufferBuilder microvoxel$detail(int facing) {
		return microvoxel$detail == null ? null : microvoxel$detail[facing];
	}

	@Override
	public @Nullable ChunkMeshBufferBuilder microvoxel$leafDetail(int facing) {
		return microvoxel$leafDetail == null ? null : microvoxel$leafDetail[facing];
	}

	@Override
	public @Nullable ChunkMeshBufferBuilder microvoxel$halfLod(int facing) {
		return microvoxel$halfLod == null ? null : microvoxel$halfLod[facing];
	}

	@Override
	public @Nullable ChunkMeshBufferBuilder microvoxel$proxy() {
		return microvoxel$proxy;
	}

	@Override
	public @Nullable ChunkMeshBufferBuilder microvoxel$leafProxy() {
		return microvoxel$leafProxy;
	}

	@Override
	public @Nullable ChunkMeshBufferBuilder microvoxel$farProxy() {
		return microvoxel$farProxy;
	}

	@Override
	public @Nullable ChunkMeshBufferBuilder microvoxel$ensureProxy() {
		if (!microvoxel$proxyEnabled || microvoxel$vertexType == null) return null;
		if (microvoxel$proxy == null) {
			microvoxel$proxy = microvoxel$createAndStart(PROXY_CAPACITY);
		}
		return microvoxel$proxy;
	}

	@Override
	public @Nullable ChunkMeshBufferBuilder microvoxel$ensureLeafProxy() {
		if (!microvoxel$proxyEnabled || microvoxel$vertexType == null) return null;
		if (microvoxel$leafProxy == null) {
			microvoxel$leafProxy = microvoxel$createAndStart(PROXY_CAPACITY);
		}
		return microvoxel$leafProxy;
	}

	@Override
	public @Nullable ChunkMeshBufferBuilder microvoxel$ensureFarProxy() {
		if (!microvoxel$proxyEnabled || microvoxel$vertexType == null) return null;
		if (microvoxel$farProxy == null) {
			microvoxel$farProxy = microvoxel$createAndStart(PROXY_CAPACITY);
		}
		return microvoxel$farProxy;
	}

	@Override
	public int microvoxel$routeCount(int route) {
		ChunkMeshBufferBuilder[] buffers = switch (route) {
			case LEAVES -> microvoxel$leafDetail;
			case HALF_LOD -> microvoxel$halfLod;
			default -> microvoxel$detail;
		};
		if (buffers == null) return 0;
		int count = 0;
		for (int facing = 0; facing < ModelQuadFacing.COUNT; facing++) {
			ChunkMeshBufferBuilder buffer = buffers[facing];
			if (buffer != null) {
				count += buffer.count();
			}
		}
		return count;
	}

	@Override
	public boolean microvoxel$split() {
		if (!microvoxel$splitEnabled) return false;
		if ((microvoxel$proxy != null && !microvoxel$proxy.isEmpty())
				|| (microvoxel$leafProxy != null && !microvoxel$leafProxy.isEmpty())
				|| (microvoxel$farProxy != null && !microvoxel$farProxy.isEmpty())) {
			return true;
		}
		return microvoxel$hasAny(microvoxel$detail)
				|| microvoxel$hasAny(microvoxel$leafDetail)
				|| microvoxel$hasAny(microvoxel$halfLod);
	}

	@Unique
	private static boolean microvoxel$hasAny(ChunkMeshBufferBuilder @Nullable [] buffers) {
		if (buffers == null) return false;
		for (int facing = 0; facing < ModelQuadFacing.COUNT; facing++) {
			if (buffers[facing] != null && !buffers[facing].isEmpty()) {
				return true;
			}
		}
		return false;
	}

	@ModifyReturnValue(method = "getVertexBuffer", at = @At("RETURN"))
	private ChunkMeshBufferBuilder microvoxel$routeDetail(ChunkMeshBufferBuilder buffer, @Local(argsOnly = true) ModelQuadFacing facing) {
		if (!microvoxel$splitEnabled || microvoxel$vertexType == null) {
			return buffer;
		}
		return switch (microvoxel$route) {
			case DETAIL -> microvoxel$ensureDetail(facing.ordinal());
			case LEAVES -> microvoxel$ensureLeafDetail(facing.ordinal());
			case HALF_LOD -> (DevFlags.ZERO_REBUILD_LOD && DevFlags.DIRECT_MESHER)
					? microvoxel$ensureHalfLod(facing.ordinal())
					: buffer;
			default -> buffer;
		};
	}

	@Inject(method = "begin", at = @At("TAIL"))
	private void microvoxel$begin(CallbackInfo ci, @Local(argsOnly = true) int sectionIndex) {
		microvoxel$sectionIndex = sectionIndex;
		microvoxel$route = OWN;
		microvoxel$startAll(microvoxel$detail, sectionIndex);
		microvoxel$startAll(microvoxel$leafDetail, sectionIndex);
		microvoxel$startAll(microvoxel$halfLod, sectionIndex);
		if (microvoxel$proxy != null) microvoxel$proxy.start(sectionIndex);
		if (microvoxel$leafProxy != null) microvoxel$leafProxy.start(sectionIndex);
		if (microvoxel$farProxy != null) microvoxel$farProxy.start(sectionIndex);
	}

	@Unique
	private static void microvoxel$startAll(ChunkMeshBufferBuilder @Nullable [] buffers, int sectionIndex) {
		if (buffers == null) return;
		for (ChunkMeshBufferBuilder buffer : buffers) {
			if (buffer != null) buffer.start(sectionIndex);
		}
	}

	@Inject(method = "destroy", at = @At("TAIL"))
	private void microvoxel$destroy(CallbackInfo ci) {
		microvoxel$destroyAll(microvoxel$detail);
		microvoxel$destroyAll(microvoxel$leafDetail);
		microvoxel$destroyAll(microvoxel$halfLod);
		microvoxel$detail = null;
		microvoxel$leafDetail = null;
		microvoxel$halfLod = null;
		if (microvoxel$proxy != null) {
			microvoxel$proxy.destroy();
			microvoxel$proxy = null;
		}
		if (microvoxel$leafProxy != null) {
			microvoxel$leafProxy.destroy();
			microvoxel$leafProxy = null;
		}
		if (microvoxel$farProxy != null) {
			microvoxel$farProxy.destroy();
			microvoxel$farProxy = null;
		}
	}

	@Unique
	private static void microvoxel$destroyAll(ChunkMeshBufferBuilder @Nullable [] buffers) {
		if (buffers == null) return;
		for (ChunkMeshBufferBuilder buffer : buffers) {
			if (buffer != null) buffer.destroy();
		}
	}
}
