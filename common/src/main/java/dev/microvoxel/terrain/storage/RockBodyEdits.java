package dev.microvoxel.terrain.storage;

import dev.microvoxel.MinecraftAccess;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.rock.RockBody;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * What becomes of a tilted stone when the world is changed where it lies.
 *
 * <p>A stone is drawn as one piece only while all of it is there. Once a part of it has been dug out, blown up,
 * moved by a piston or replaced, it is one no longer: what is left of it is left as terrain in the quarter
 * cells that it was all along in the world, which can be dug and built on as any other.
 */
public final class RockBodyEdits {
	/** Who is told that a stone is one no longer: the network makes itself this, as it is set up. */
	public interface Watchers {
		void dissolved(ServerLevel level, RockBody body, Collection<ServerPlayer> watching);
	}

	private static Watchers watchers = (level, body, watching) -> { };

	private RockBodyEdits() {
	}

	public static void watchedBy(Watchers to) {
		watchers = to;
	}

	/** To be told of every block of a loaded chunk that has changed, or the shape of it, on the server. */
	public static void changed(ServerLevel level, ChunkAccess chunk, BlockPos pos) {
		RockBody[] bodies = TerrainStorage.bodies(chunk, pos.getY());
		if (bodies.length == 0) {
			return;
		}
		int x = pos.getX(), y = pos.getY(), z = pos.getZ();
		long there = 0;
		boolean looked = false;
		for (RockBody body : bodies) {
			long cells = body.cells(x, y, z);
			if (cells == 0) {
				continue;
			}
			if (!looked) {
				looked = true;
				there = there(chunk, pos);
			}
			if ((there & cells) != cells) {
				dissolve(level, body);
			}
		}
	}

	/** The cells of a block that a stone can be drawn in place of. */
	private static long there(ChunkAccess chunk, BlockPos pos) {
		if (!(chunk.getBlockState(pos).getBlock() instanceof TerrainCarrierBlock)) {
			return 0;
		}
		long mask = TerrainStorage.mask(chunk, pos.getX(), pos.getY(), pos.getZ());
		// The middle of a block that is all stone is left out of it, see RockBody.HEART.
		return (mask == 0 ? QuarterMask.FULL : mask) | RockBody.HEART;
	}

	/** Whether what a chunk has of a stone is all there, as the terrain that the stone is drawn in place of. */
	public static boolean whole(ChunkAccess chunk, RockBody body) {
		ChunkPos at = chunk.getPos();
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int y = Math.max(body.minY(), MinecraftAccess.minY(chunk)); y <= Math.min(body.maxY(), MinecraftAccess.maxYExclusive(chunk) - 1); y++) {
			for (int z = Math.max(body.minZ(), at.getMinBlockZ()); z <= Math.min(body.maxZ(), at.getMaxBlockZ()); z++) {
				for (int x = Math.max(body.minX(), at.getMinBlockX()); x <= Math.min(body.maxX(), at.getMaxBlockX()); x++) {
					long cells = body.cells(x, y, z);
					if (cells != 0 && (there(chunk, pos.set(x, y, z)) & cells) != cells) {
						return false;
					}
				}
			}
		}
		return true;
	}

	/**
	 * Before a chunk is told to a player: has the stones of it that are not all there be terrain. They are those
	 * that something was put into as the world about was generated, which no one was told of.
	 */
	public static void mend(ServerLevel level, LevelChunk chunk) {
		Set<RockBody> broken = null;
		RockBody[] below = null;
		for (int index = 0; index < chunk.getSectionsCount(); index++) {
			RockBody[] bodies = ((TerrainSection) chunk.getSection(index)).microvoxel$bodies();
			if (bodies.length == 0 || bodies == below) {
				continue;
			}
			below = bodies;
			for (RockBody body : bodies) {
				if ((broken == null || !broken.contains(body)) && !whole(chunk, body)) {
					if (broken == null) {
						broken = new LinkedHashSet<>();
					}
					broken.add(body);
				}
			}
		}
		if (broken != null) {
			for (RockBody body : broken) {
				dissolve(level, body);
			}
		}
	}

	/** Has a stone be terrain and no more than that, and tells those who see it. */
	public static void dissolve(ServerLevel level, RockBody body) {
		Set<ServerPlayer> watching = new LinkedHashSet<>();
		for (int chunkX = body.minX() >> 4; chunkX <= body.maxX() >> 4; chunkX++) {
			for (int chunkZ = body.minZ() >> 4; chunkZ <= body.maxZ() >> 4; chunkZ++) {
				LevelChunk chunk = level.getChunkSource().getChunkNow(chunkX, chunkZ);
				if (chunk != null && forget(chunk, body)) {
					watching.addAll(level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false));
				}
			}
		}
		if (!watching.isEmpty()) {
			watchers.dissolved(level, body, watching);
		}
	}

	/** Has the sections of a chunk that a stone reaches into know it no longer. False if none of them did. */
	public static boolean forget(ChunkAccess chunk, RockBody body) {
		boolean known = false;
		for (int sectionY = SectionPos.blockToSectionCoord(body.minY()); sectionY <= SectionPos.blockToSectionCoord(body.maxY()); sectionY++) {
			int index = chunk.getSectionIndexFromSectionY(sectionY);
			if (index >= 0 && index < chunk.getSectionsCount()) {
				known |= TerrainStorage.removeBody(chunk, index, body);
			}
		}
		return known;
	}
}
