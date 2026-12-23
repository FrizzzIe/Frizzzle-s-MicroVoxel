package dev.microvoxel.terrain.storage;

import net.minecraft.world.level.Level;

/** A wrapped level whose geometry must be read without requesting chunks. */
public interface TerrainLevelView {
	Level microvoxel$level();
}
