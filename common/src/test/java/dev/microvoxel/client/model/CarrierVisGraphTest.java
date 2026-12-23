package dev.microvoxel.client.model;

import static org.junit.jupiter.api.Assertions.*;

import java.util.BitSet;
import dev.microvoxel.terrain.geometry.QuarterMask;
import net.minecraft.client.renderer.chunk.VisibilitySet;
import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

class CarrierVisGraphTest {
	private static int[] edgeIndices() {
		int[] out = new int[1352];
		int n = 0;
		for (int y = 0; y < 16; y++) {
			for (int z = 0; z < 16; z++) {
				for (int x = 0; x < 16; x++) {
					if (x == 0 || x == 15 || y == 0 || y == 15 || z == 0 || z == 15) {
						out[n++] = x | (z << 4) | (y << 8);
					}
				}
			}
		}
		return out;
	}

	@Test
	void flatSurfaceWithSealedBottomDisconnectsUpFromDownWithoutBlockingHorizontal() {
		BitSet visited = new BitSet(4096);
		byte[] sealed = new byte[4096];
		int count = 0;
		// Continuous carrier ground sheet at y = 8 whose bottom face is 100% solid (open above)
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				sealed[x | (z << 4) | (8 << 8)] = (byte) QuarterMask.FACE_DOWN;
				count++;
			}
		}
		VisibilitySet set = CarrierVisGraph.resolveDirected(visited, 4096, sealed, count, edgeIndices());
		assertFalse(set.visibilityBetween(Direction.UP, Direction.DOWN), "Sealed ground plane must occlude UP<->DOWN");
		assertTrue(set.visibilityBetween(Direction.NORTH, Direction.SOUTH), "Open air above/below must still connect horizontally");
		assertTrue(set.visibilityBetween(Direction.UP, Direction.NORTH), "Upper air reaches UP and NORTH");
		assertTrue(set.visibilityBetween(Direction.DOWN, Direction.NORTH), "Lower cave reaches DOWN and NORTH");
	}

	@Test
	void bottomBoundarySheetSealsDownFromAllOtherFaces() {
		BitSet visited = new BitSet(4096);
		byte[] sealed = new byte[4096];
		int count = 0;
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				sealed[x | (z << 4)] = (byte) QuarterMask.FACE_DOWN;
				count++;
			}
		}
		VisibilitySet set = CarrierVisGraph.resolveDirected(visited, 4096, sealed, count, edgeIndices());
		for (Direction d : Direction.values()) {
			if (d != Direction.DOWN) {
				assertFalse(set.visibilityBetween(Direction.DOWN, d), "DOWN sealed sheet must block DOWN<->" + d);
			}
		}
		assertTrue(set.visibilityBetween(Direction.UP, Direction.EAST));
	}

	@Test
	void singleHoleInSurfaceRestoresVisibility() {
		BitSet visited = new BitSet(4096);
		byte[] sealed = new byte[4096];
		int count = 0;
		for (int z = 0; z < 16; z++) {
			for (int x = 0; x < 16; x++) {
				if (x == 7 && z == 7) continue;
				sealed[x | (z << 4) | (8 << 8)] = (byte) QuarterMask.FACE_DOWN;
				count++;
			}
		}
		VisibilitySet set = CarrierVisGraph.resolveDirected(visited, 4096, sealed, count, edgeIndices());
		assertTrue(set.visibilityBetween(Direction.UP, Direction.DOWN), "One open hole must allow UP<->DOWN");
	}
}
