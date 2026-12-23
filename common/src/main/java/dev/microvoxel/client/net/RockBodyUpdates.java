package dev.microvoxel.client.net;

import dev.microvoxel.net.RockDissolvePayload;
import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.terrain.storage.RockBodyEdits;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.LevelChunk;

/** What the client is told of tilted stones apart from the chunks they come with. */
public final class RockBodyUpdates {
	private RockBodyUpdates() {
	}

	/** A stone is one no longer: what is left of it is drawn as the terrain that it is in the world. */
	public static void receive(ClientLevel level, RockDissolvePayload payload) {
		if (!Minecraft.getInstance().isSameThread()) {
			throw new IllegalStateException("Terrain updates need the client main thread");
		}
		if (!level.dimension().location().equals(payload.dimension())) {
			// Told of the world that was just left.
			return;
		}
		RockBody body = payload.body();
		for (int chunkX = body.minX() >> 4; chunkX <= body.maxX() >> 4; chunkX++) {
			for (int chunkZ = body.minZ() >> 4; chunkZ <= body.maxZ() >> 4; chunkZ++) {
				LevelChunk chunk = level.getChunkSource().getChunk(chunkX, chunkZ, false);
				if (chunk == null || !RockBodyEdits.forget(chunk, body)) {
					continue;
				}
				for (int sectionY = SectionPos.blockToSectionCoord(body.minY()); sectionY <= SectionPos.blockToSectionCoord(body.maxY()); sectionY++) {
					level.setSectionDirtyWithNeighbors(chunkX, sectionY, chunkZ);
				}
			}
		}
	}
}
