package dev.microvoxel.sim.rockfall;

import java.util.List;
import java.util.UUID;

import dev.microvoxel.sim.rockfall.RockfallSimulation.Cell;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Track;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

/** A fall as those near see it: stones of one material, each along its track, from {@code startTick} on. */
public record Rockfall(UUID id, ResourceLocation dimension, BlockPos origin, long startTick, Block material, List<Track> tracks) {
	public Rockfall {
		if (tracks.isEmpty() || tracks.size() > RockfallSimulation.MAX_STONES) throw new IllegalArgumentException("Invalid rockfall batch size");
		if (id == null || dimension == null || origin == null || material == null || material == Blocks.AIR) throw new IllegalArgumentException("Invalid rockfall header");
		origin = origin.immutable(); tracks = List.copyOf(tracks);
		for (Track track : tracks) { checked(track.source()); checked(track.target()); }
	}

	/** A cell of a fall is no further than 256 cells from its origin, each way, which is what a byte holds. */
	public static void checked(Cell cell) {
		if (cell.x() < 0 || cell.y() < 0 || cell.z() < 0 || cell.x() > 255 || cell.y() > 255 || cell.z() > 255) throw new IllegalArgumentException("Invalid rockfall cell");
	}
}
