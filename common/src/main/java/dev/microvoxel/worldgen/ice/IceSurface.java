package dev.microvoxel.worldgen.ice;

import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** A continuous quadratic B-spline of the whole glacier, including the empty space around its steps. */
final class IceSurface {
	static final double LEVEL = 0.46;
	private static final double[][] WEIGHTS = new double[4][3];
	static {
		for (int q = 0; q < 4; q++) {
			double offset = q * 0.25 - 0.375;
			WEIGHTS[q][0] = 0.5 * (0.5 - offset) * (0.5 - offset);
			WEIGHTS[q][1] = 0.75 - offset * offset;
			WEIGHTS[q][2] = 0.5 * (0.5 + offset) * (0.5 + offset);
		}
	}
	private final int width, area, layers, bottom;
	private final byte[] materials;

	IceSurface(BlockState[] original, int width, int bottom) {
		this.width = width;
		this.area = width * width;
		this.layers = original.length / area;
		this.bottom = bottom;
		materials = new byte[original.length];
		for (int i = 0; i < original.length; i++) {
			Block block = original[i].getBlock();
			materials[i] = (byte) (block == Blocks.PACKED_ICE ? 1 : block == Blocks.BLUE_ICE ? 2 : block == Blocks.SNOW_BLOCK ? 3 : 0);
		}
	}

	/** Positive weights and shared block-center nodes make adjacent blocks evaluate one surface. */
	double density(int index, int qx, int qy, int qz) {
		double value = 0;
		for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 1; dy++) {
			double weight = WEIGHTS[qz][dz + 1] * WEIGHTS[qy][dy + 1];
			int row = index + width * dz + area * dy;
			for (int dx = -1; dx <= 1; dx++) if (materials[row + dx] != 0) value += weight * WEIGHTS[qx][dx + 1];
		}
		return value;
	}

	int neighbors(int index) {
		int count = 0;
		for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
			if (materials[index + dx + width * dz + area * dy] != 0) count++;
		}
		return count;
	}

	/** Highest crossing at each quarter column, so cracks and wind ribs do not restart at each block top. */
	double top(int column, int qx, int qz, int[] tops) {
		int highest = bottom;
		for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) highest = Math.max(highest, tops[column + dx + width * dz]);
		double above = 0;
		for (int y = Math.min(layers - 2, highest - bottom + 1); y >= 1; y--) for (int qy = 3; qy >= 0; qy--) {
			double value = density(column + y * area, qx, qy, qz);
			if (value >= LEVEL) return bottom + y + qy * 0.25 + 0.125 + 0.25 * (value - LEVEL) / (value - above);
			above = value;
		}
		return bottom;
	}

	Block palette(int index) {
		double[] weights = new double[4];
		for (int dz = -1; dz <= 1; dz++) for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
			int material = materials[index + dx + width * dz + area * dy];
			weights[material] += (dx == 0 ? 0.75 : 0.125) * (dy == 0 ? 0.75 : 0.125) * (dz == 0 ? 0.75 : 0.125);
		}
		int material = weights[3] > Math.max(weights[1], weights[2]) ? 3 : weights[2] > weights[1] ? 2 : 1;
		return material == 3 ? Blocks.SNOW_BLOCK : material == 2 ? Blocks.BLUE_ICE : Blocks.PACKED_ICE;
	}
}
