package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import dev.microvoxel.terrain.block.HybridMaterials;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.FrozenSection;
import dev.microvoxel.terrain.storage.SurfaceSourceSection;
import dev.microvoxel.terrain.storage.SurfaceSources;
import dev.microvoxel.terrain.storage.TerrainFine;
import dev.microvoxel.terrain.storage.TerrainHybrid;
import dev.microvoxel.terrain.storage.TerrainSectionSnapshot;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;

@Mixin(LevelChunkSection.class)
public class LevelChunkSectionMixin implements TerrainSection, FrozenSection, SurfaceSourceSection {
	@Unique private volatile SurfaceSources.Snapshot microvoxel$surfaceSource;
	@Override public SurfaceSources.Snapshot microvoxel$surfaceSource() { return microvoxel$surfaceSource; }
	@Override public void microvoxel$surfaceSource(SurfaceSources.Snapshot source) { microvoxel$surfaceSource = source; }

	@Unique private volatile byte[] microvoxel$frozenOriginals;

	@Override
	public byte[] microvoxel$frozenOriginals() { return microvoxel$frozenOriginals; }

	@Override
	public synchronized void microvoxel$rememberFrozen(int index, byte material) {
		byte[] source = microvoxel$frozenOriginals;
		if (source == null) source = new byte[4096];
		if (source[index] == 0) source[index] = material;
		microvoxel$frozenOriginals = source;
	}

	@Override
	public void microvoxel$loadFrozen(byte[] originals) { microvoxel$frozenOriginals = originals; }

	@Unique private volatile TerrainSectionSnapshot microvoxel$geometry = TerrainSectionSnapshot.EMPTY;
	/** Only there while a batch is writing. It is taken away after the geometry it made has been published. */
	@Unique private volatile TerrainSectionSnapshot.Builder microvoxel$writer;
	@Unique private int microvoxel$batchDepth;
	/** Non-null during single-thread exclusive worldgen batches to bypass per-block monitor synchronization. */
	@Unique private volatile Thread microvoxel$exclusiveOwner;

	@Override
	public TerrainSectionSnapshot microvoxel$snapshot() {
		TerrainSectionSnapshot.Builder w = microvoxel$writer;
		if (w == null) {
			return microvoxel$geometry;
		}
		if (microvoxel$exclusiveOwner == Thread.currentThread()) {
			return w.build();
		}
		synchronized (this) {
			return microvoxel$writer == null ? microvoxel$geometry : microvoxel$writer.build();
		}
	}

	@Override
	public long microvoxel$mask(int index) {
		TerrainSectionSnapshot.Builder w = microvoxel$writer;
		if (w == null) {
			return microvoxel$geometry.mask(index);
		}
		if (microvoxel$exclusiveOwner == Thread.currentThread()) {
			return w.mask(index);
		}
		synchronized (this) {
			return microvoxel$writer == null ? microvoxel$geometry.mask(index) : microvoxel$writer.mask(index);
		}
	}

	@Override
	public void microvoxel$setMask(int index, long mask) {
		if (microvoxel$exclusiveOwner == Thread.currentThread()) {
			microvoxel$setMaskUnlocked(index, mask);
			return;
		}
		synchronized (this) {
			microvoxel$setMaskUnlocked(index, mask);
		}
	}

	@Unique
	private void microvoxel$setMaskUnlocked(int index, long mask) {
		if (microvoxel$batchDepth == 0) {
			microvoxel$geometry = microvoxel$geometry.with(index, mask);
		} else {
			if (microvoxel$writer == null) {
				if (microvoxel$geometry.mask(index) == mask) {
					return;
				}
				microvoxel$writer = TerrainSectionSnapshot.Builder.acquire(microvoxel$geometry);
			}
			microvoxel$writer.set(index, mask);
		}
	}

	@Override
	public RockBody[] microvoxel$bodies() {
		TerrainSectionSnapshot.Builder w = microvoxel$writer;
		if (w == null) {
			return microvoxel$geometry.bodies();
		}
		if (microvoxel$exclusiveOwner == Thread.currentThread()) {
			return w.bodies();
		}
		synchronized (this) {
			return microvoxel$writer == null ? microvoxel$geometry.bodies() : microvoxel$writer.bodies();
		}
	}

	@Override
	public void microvoxel$setBodies(RockBody[] bodies) {
		if (microvoxel$exclusiveOwner == Thread.currentThread()) {
			microvoxel$setBodiesUnlocked(bodies);
			return;
		}
		synchronized (this) {
			microvoxel$setBodiesUnlocked(bodies);
		}
	}

	@Unique
	private void microvoxel$setBodiesUnlocked(RockBody[] bodies) {
		if (microvoxel$batchDepth == 0) {
			microvoxel$geometry = microvoxel$geometry.withBodies(bodies);
		} else {
			if (microvoxel$writer == null) {
				microvoxel$writer = TerrainSectionSnapshot.Builder.acquire(microvoxel$geometry);
			}
			microvoxel$writer.bodies(bodies);
		}
	}

	@Override
	public TerrainHybrid microvoxel$hybrid(int index) {
		TerrainSectionSnapshot.Builder w = microvoxel$writer;
		if (w == null) {
			return microvoxel$geometry.hybrid(index);
		}
		if (microvoxel$exclusiveOwner == Thread.currentThread()) {
			return w.hybrid(index);
		}
		synchronized (this) {
			return microvoxel$writer == null ? microvoxel$geometry.hybrid(index) : microvoxel$writer.hybrid(index);
		}
	}

	@Override
	public void microvoxel$setHybrid(int index, TerrainHybrid hybrid) {
		if (microvoxel$exclusiveOwner == Thread.currentThread()) {
			microvoxel$setHybridUnlocked(index, hybrid);
			return;
		}
		synchronized (this) {
			microvoxel$setHybridUnlocked(index, hybrid);
		}
	}

	@Unique
	private void microvoxel$setHybridUnlocked(int index, TerrainHybrid hybrid) {
		if (microvoxel$batchDepth == 0) {
			microvoxel$geometry = microvoxel$geometry.withHybrid(index, hybrid);
		} else {
			if (microvoxel$writer == null) {
				if (java.util.Objects.equals(microvoxel$geometry.hybrid(index), hybrid)) {
					return;
				}
				microvoxel$writer = TerrainSectionSnapshot.Builder.acquire(microvoxel$geometry);
			}
			microvoxel$writer.hybrid(index, hybrid);
		}
	}

	@Override
	public TerrainFine microvoxel$fine(int index) {
		TerrainSectionSnapshot.Builder w = microvoxel$writer;
		if (w == null) {
			return microvoxel$geometry.fine(index);
		}
		if (microvoxel$exclusiveOwner == Thread.currentThread()) {
			return w.fine(index);
		}
		synchronized (this) {
			return microvoxel$writer == null ? microvoxel$geometry.fine(index) : microvoxel$writer.fine(index);
		}
	}

	@Override
	public void microvoxel$setFine(int index, TerrainFine fine) {
		if (microvoxel$exclusiveOwner == Thread.currentThread()) {
			microvoxel$setFineUnlocked(index, fine);
			return;
		}
		synchronized (this) {
			microvoxel$setFineUnlocked(index, fine);
		}
	}

	@Unique
	private void microvoxel$setFineUnlocked(int index, TerrainFine fine) {
		if (microvoxel$batchDepth == 0) {
			microvoxel$geometry = microvoxel$geometry.withFine(index, fine);
		} else {
			if (microvoxel$writer == null) {
				if (java.util.Objects.equals(microvoxel$geometry.fine(index), fine)) {
					return;
				}
				microvoxel$writer = TerrainSectionSnapshot.Builder.acquire(microvoxel$geometry);
			}
			microvoxel$writer.fine(index, fine);
		}
	}

	@Override
	public synchronized void microvoxel$replace(TerrainSectionSnapshot snapshot) {
		if (microvoxel$batchDepth != 0) {
			throw new IllegalStateException("Replacing geometry during a terrain batch");
		}
		microvoxel$geometry = snapshot;
	}

	@Override
	public synchronized void microvoxel$beginBatch() {
		microvoxel$batchDepth++;
	}

	@Override
	public synchronized void microvoxel$endBatch() {
		if (microvoxel$batchDepth <= 0) {
			throw new IllegalStateException("Unbalanced terrain batch");
		}
		if (--microvoxel$batchDepth == 0 && microvoxel$writer != null) {
			TerrainSectionSnapshot.Builder w = microvoxel$writer;
			microvoxel$geometry = w.build();
			microvoxel$writer = null;
			w.release();
		}
	}

	@Override
	public synchronized void microvoxel$beginExclusiveBatch() {
		Thread self = Thread.currentThread();
		if (microvoxel$batchDepth == 0) {
			microvoxel$exclusiveOwner = self;
		}
		microvoxel$batchDepth++;
	}

	@Override
	public void microvoxel$endExclusiveBatch() {
		Thread self = Thread.currentThread();
		if (microvoxel$exclusiveOwner == self) {
			// Hold the section monitor when finalizing, clearing the writer, and releasing the pooled builder so
			// concurrent neighbor-chunk WorldGenRegion readers never race against a recycled Builder instance.
			synchronized (this) {
				if (microvoxel$batchDepth <= 0) {
					throw new IllegalStateException("Unbalanced exclusive terrain batch");
				}
				if (--microvoxel$batchDepth == 0) {
					TerrainSectionSnapshot.Builder w = microvoxel$writer;
					if (w != null) {
						microvoxel$geometry = w.build();
						microvoxel$writer = null;
						w.release();
					}
					microvoxel$exclusiveOwner = null;
				}
			}
			return;
		}
		microvoxel$endBatch();
	}

	@ModifyReturnValue(method = "setBlockState(IIILnet/minecraft/world/level/block/state/BlockState;Z)Lnet/minecraft/world/level/block/state/BlockState;", at = @At("RETURN"))
	private BlockState microvoxel$removeGeometry(BlockState old, int x, int y, int z, BlockState state, boolean lock) {
		if (old == state || (microvoxel$geometry == TerrainSectionSnapshot.EMPTY && microvoxel$writer == null)) {
			return old;
		}
		if (!(state.getBlock() instanceof TerrainCarrierBlock carrier)) {
			if (old != null && old.getBlock() instanceof TerrainCarrierBlock
					&& (microvoxel$geometry.size() != 0 || microvoxel$writer != null)) {
				microvoxel$setMask(TerrainSectionSnapshot.index(x, y, z), 0);
			}
		} else if (old != null && old.getBlock() instanceof TerrainCarrierBlock
				&& (microvoxel$geometry.hybridCount() != 0 || microvoxel$geometry.fineCount() != 0 || microvoxel$writer != null)) {
			// A block that has become of another material keeps a second one only if the two can be one block.
			int index = TerrainSectionSnapshot.index(x, y, z);
			TerrainHybrid hybrid = microvoxel$hybrid(index);
			if (hybrid != null && !HybridMaterials.pairs(carrier.base(), hybrid.material())) {
				microvoxel$setHybrid(index, null);
			}
			// Preserve 1/8 fine geometry across carrier material changes (coral, leaves, squeeze/water caves, crevices)
			// as long as the fine shape remains consistent with the block's 1/4 mask.
			TerrainFine fine = microvoxel$fine(index);
			if (fine != null && !fine.fits(microvoxel$mask(index))) {
				microvoxel$setFine(index, null);
			}
		}
		return old;
	}
}
