package dev.microvoxel.worldgen.water;

import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.worldgen.FloatingTerrain;
import net.minecraft.core.Direction;

/** Samples the solid/open boundary in three dimensions, including cliff faces and overhangs. */
final class StreamsSurface {
	private StreamsSurface() { }

	static int index(int x, int y, int z) {
		return x + 1 + 3 * (z + 1) + 9 * (y + 1);
	}

	static int half(long quarters) {
		int result = 0;
		for (int y = 0; y < 2; y++) for (int z = 0; z < 2; z++) for (int x = 0; x < 2; x++) {
			int count = 0;
			for (int dy = 0; dy < 2; dy++) for (int dz = 0; dz < 2; dz++) for (int dx = 0; dx < 2; dx++)
				if (QuarterMask.occupied(quarters, 2 * x + dx, 2 * y + dy, 2 * z + dz)) count++;
			if (count >= 4) result |= 1 << (x | y << 1 | z << 2);
		}
		return result;
	}

	static long quarters(int half) {
		long result = 0;
		for (int y = 0; y < 4; y++) for (int z = 0; z < 4; z++) for (int x = 0; x < 4; x++)
			if ((half & 1 << (x / 2 | (y / 2) << 1 | (z / 2) << 2)) != 0) result |= 1L << QuarterMask.index(x, y, z);
		return result;
	}

	/** Retain components touching a final solid neighbour; corners alone cannot support a sediment fragment. */
	static long connected(long[] stencil) {
		long source = stencil[index(0, 0, 0)], held = 0;
		for (Direction side : Direction.values())
			held = FloatingTerrain.joined(source, held | (source & FloatingTerrain.touching(
					stencil[index(side.getStepX(), side.getStepY(), side.getStepZ())], side)));
		return held;
	}

	/** Filter actual subcell occupancy, rather than treating every carrier as a full solid cube. */
	static long mask(long[] solid, int resolution, double width) {
		long source = solid[index(0, 0, 0)], result = 0;
		if (resolution == 2) return half(mask(solid, 4, width)) & half(source);
		double threshold = 0.5 + Math.clamp(width, 0, 1) / 16;
		for (int y = 0; y < resolution; y++) for (int z = 0; z < resolution; z++) for (int x = 0; x < resolution; x++) {
			if (!QuarterMask.occupied(source, x, y, z)) continue;
			double px = (x + 0.5) / 4 - 0.5, py = (y + 0.5) / 4 - 0.5, pz = (z + 0.5) / 4 - 0.5;
			int dx = px < 0 ? -1 : 1, dy = py < 0 ? -1 : 1, dz = pz < 0 ? -1 : 1;
			double ax = Math.abs(px), ay = Math.abs(py), az = Math.abs(pz), occupancy = 0;
			for (int corner = 0; corner < 8; corner++) {
				long neighbor = solid[index((corner & 1) == 0 ? 0 : dx, (corner & 2) == 0 ? 0 : dy, (corner & 4) == 0 ? 0 : dz)];
				if (QuarterMask.occupied(neighbor, x, y, z)) occupancy += ((corner & 1) == 0 ? 1 - ax : ax)
						* ((corner & 2) == 0 ? 1 - ay : ay) * ((corner & 4) == 0 ? 1 - az : az);
			}
			if (occupancy > threshold) result |= 1L << QuarterMask.index(x, y, z);
		}
		return result;
	}
}
