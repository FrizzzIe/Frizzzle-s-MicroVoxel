package dev.microvoxel.mixin.compat.sodium;

import dev.microvoxel.client.compat.ShadowSplitStorage;
import dev.microvoxel.client.compat.SodiumShadowSplit;
import net.caffeinemc.mods.sodium.client.gl.arena.GlBufferSegment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps how much of each slice of a section is leaves, quarter terrain and coarse shapes, see {@link SodiumShadowSplit}. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage", remap = false)
public class SodiumSectionRenderDataStorageMixin implements ShadowSplitStorage {
	@Unique private static final int SECTIONS = 256;
	@Unique private int[] microvoxel$split;
	@Unique private final boolean[] microvoxel$has = new boolean[SECTIONS];
	@Unique private int microvoxel$sections;

	@Override
	public boolean microvoxel$any() {
		return microvoxel$sections > 0;
	}

	@Override
	public int[] microvoxel$split() {
		return microvoxel$split;
	}

	@Override
	public boolean microvoxel$has(int section) {
		return microvoxel$has[section];
	}

	@Inject(method = "setVertexData", at = @At("TAIL"))
	private void microvoxel$keep(int section, GlBufferSegment allocation, int[] segments, CallbackInfo ci) {
		if (!SodiumShadowSplit.isSplit(segments)) {
			microvoxel$forget(section);
			return;
		}
		int offset = SodiumShadowSplit.splitOffset(), length = SodiumShadowSplit.splitLength();
		if (microvoxel$split == null) {
			microvoxel$split = new int[SECTIONS * length];
		}
		System.arraycopy(segments, offset, microvoxel$split, section * length, length);
		if (!microvoxel$has[section]) {
			microvoxel$has[section] = true;
			microvoxel$sections++;
		}
	}

	@Inject(method = "removeData(IZZ)V", at = @At("TAIL"))
	private void microvoxel$remove(int section, boolean vertices, boolean indices, CallbackInfo ci) {
		if (vertices) {
			microvoxel$forget(section);
		}
	}

	@Unique
	private void microvoxel$forget(int section) {
		if (microvoxel$has[section]) {
			microvoxel$has[section] = false;
			microvoxel$sections--;
		}
	}
}
