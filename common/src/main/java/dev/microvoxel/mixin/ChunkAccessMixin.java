package dev.microvoxel.mixin;

import dev.microvoxel.terrain.storage.TerrainRecoveryState;
import dev.microvoxel.worldgen.cliff.CliffFaces;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(ChunkAccess.class)
public class ChunkAccessMixin implements TerrainRecoveryState, CliffFaces {
	@Unique private volatile boolean microvoxel$needsRecovery;
	/** Written while the chunk's terrain is shaped and read once that is done, each by one thread. */
	@Unique private volatile LongSet microvoxel$cliffFaces;
	@Override public boolean microvoxel$needsRecovery() { return microvoxel$needsRecovery; }
	@Override public void microvoxel$needsRecovery(boolean missing) { microvoxel$needsRecovery = missing; }

	@Override public void microvoxel$cliffFace(int x, int y, int z) {
		LongSet faces = microvoxel$cliffFaces;
		if (faces == null) microvoxel$cliffFaces = faces = new LongOpenHashSet();
		faces.add(BlockPos.asLong(x, y, z));
	}

	@Override public boolean microvoxel$isCliffFace(int x, int y, int z) {
		LongSet faces = microvoxel$cliffFaces;
		return faces != null && faces.contains(BlockPos.asLong(x, y, z));
	}

	@Override public LongSet microvoxel$cliffFaces() {
		return microvoxel$cliffFaces;
	}
}
