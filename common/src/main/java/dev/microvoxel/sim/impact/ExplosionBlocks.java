package dev.microvoxel.sim.impact;

import java.util.List;
import net.minecraft.core.BlockPos;

/** Whole blocks broken by an explosion, retained until the terrain impact is processed. */
public interface ExplosionBlocks {
	List<BlockPos> microvoxel$explodedBlocks();
}
