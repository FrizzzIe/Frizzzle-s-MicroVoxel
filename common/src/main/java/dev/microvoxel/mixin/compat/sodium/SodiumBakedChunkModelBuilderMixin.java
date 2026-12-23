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
	@Unique private ChunkMeshBufferBuilder @Nullable [] microvoxel$detail, microvoxel$leafDetail, microvoxel$halfLod;
	@Unique private @Nullable ChunkMeshBufferBuilder microvoxel$proxy, microvoxel$leafProxy, microvoxel$farProxy;
	@Unique private int microvoxel$route;

	@Unique
	private static ChunkMeshBufferBuilder[] microvoxel$buffers(ChunkVertexType type, int capacity) {
		ChunkMeshBufferBuilder[] buffers = new ChunkMeshBufferBuilder[ModelQuadFacing.COUNT];
		for (int facing = 0; facing < ModelQuadFacing.COUNT; facing++) {
			buffers[facing] = new ChunkMeshBufferBuilder(type, capacity);
		}
		return buffers;
	}

	@Override
	public void microvoxel$split(ChunkVertexType type, boolean proxy) {
		microvoxel$detail = microvoxel$buffers(type, DETAIL_CAPACITY);
		microvoxel$leafDetail = microvoxel$buffers(type, LEAF_CAPACITY);
		if (DevFlags.ZERO_REBUILD_LOD && DevFlags.DIRECT_MESHER) {
			microvoxel$halfLod = microvoxel$buffers(type, HALF_LOD_CAPACITY);
		}
		if (proxy) {
			microvoxel$proxy = new ChunkMeshBufferBuilder(type, PROXY_CAPACITY);
			microvoxel$leafProxy = new ChunkMeshBufferBuilder(type, PROXY_CAPACITY);
			microvoxel$farProxy = new ChunkMeshBufferBuilder(type, PROXY_CAPACITY);
		}
	}

	@Override
	public void microvoxel$route(int route) {
		microvoxel$route = microvoxel$detail == null ? OWN : route;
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
	public int microvoxel$routeCount(int route) {
		ChunkMeshBufferBuilder[] buffers = switch (route) {
			case LEAVES -> microvoxel$leafDetail;
			case HALF_LOD -> microvoxel$halfLod;
			default -> microvoxel$detail;
		};
		if (buffers == null) return 0;
		int count = 0;
		for (int facing = 0; facing < ModelQuadFacing.COUNT; facing++) {
			count += buffers[facing].count();
		}
		return count;
	}

	@Override
	public boolean microvoxel$split() {
		if (microvoxel$detail == null) return false;
		if (microvoxel$proxy != null && (!microvoxel$proxy.isEmpty() || !microvoxel$leafProxy.isEmpty() || !microvoxel$farProxy.isEmpty())) {
			return true;
		}
		for (int facing = 0; facing < ModelQuadFacing.COUNT; facing++) {
			if (!microvoxel$detail[facing].isEmpty() || !microvoxel$leafDetail[facing].isEmpty()
					|| (microvoxel$halfLod != null && !microvoxel$halfLod[facing].isEmpty())) {
				return true;
			}
		}
		return false;
	}

	@ModifyReturnValue(method = "getVertexBuffer", at = @At("RETURN"))
	private ChunkMeshBufferBuilder microvoxel$routeDetail(ChunkMeshBufferBuilder buffer, @Local(argsOnly = true) ModelQuadFacing facing) {
		return switch (microvoxel$route) {
			case DETAIL -> microvoxel$detail[facing.ordinal()];
			case LEAVES -> microvoxel$leafDetail[facing.ordinal()];
			case HALF_LOD -> microvoxel$halfLod != null ? microvoxel$halfLod[facing.ordinal()] : buffer;
			default -> buffer;
		};
	}

	@Inject(method = "begin", at = @At("TAIL"))
	private void microvoxel$begin(CallbackInfo ci, @Local(argsOnly = true) int sectionIndex) {
		microvoxel$route = OWN;
		if (microvoxel$detail != null) {
			for (ChunkMeshBufferBuilder buffer : microvoxel$detail) buffer.start(sectionIndex);
			for (ChunkMeshBufferBuilder buffer : microvoxel$leafDetail) buffer.start(sectionIndex);
		}
		if (microvoxel$halfLod != null) {
			for (ChunkMeshBufferBuilder buffer : microvoxel$halfLod) buffer.start(sectionIndex);
		}
		if (microvoxel$proxy != null) {
			microvoxel$proxy.start(sectionIndex);
			microvoxel$leafProxy.start(sectionIndex);
			microvoxel$farProxy.start(sectionIndex);
		}
	}

	@Inject(method = "destroy", at = @At("TAIL"))
	private void microvoxel$destroy(CallbackInfo ci) {
		if (microvoxel$detail != null) {
			for (ChunkMeshBufferBuilder buffer : microvoxel$detail) buffer.destroy();
			for (ChunkMeshBufferBuilder buffer : microvoxel$leafDetail) buffer.destroy();
		}
		if (microvoxel$halfLod != null) {
			for (ChunkMeshBufferBuilder buffer : microvoxel$halfLod) buffer.destroy();
		}
		if (microvoxel$proxy != null) {
			microvoxel$proxy.destroy();
			microvoxel$leafProxy.destroy();
			microvoxel$farProxy.destroy();
		}
	}
}
