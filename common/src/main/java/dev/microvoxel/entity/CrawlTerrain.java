package dev.microvoxel.entity;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Ski-style fixed samples, with a local quadratic surface to retain quarter-cell relief and curvature. */
public final class CrawlTerrain {
	private static final double RADIUS = 1.125, SPACING = 0.125, STEP = 0.55;
	public record Fit(boolean valid, double height, double gradX, double gradZ, double curveX, double curveXZ, double curveZ) {
		public static final Fit NONE = new Fit(false, 0, 0, 0, 0, 0, 0);
		public double heightAt(double dx, double dz) { return height + gradX * dx + gradZ * dz + curveX * dx * dx + curveXZ * dx * dz + curveZ * dz * dz; }
		public float pitch(float yaw) {
			double angle = Math.toRadians(yaw);
			return PostureMath.slope(-Math.sin(angle) * gradX + Math.cos(angle) * gradZ, 0, 1);
		}
	}

	@FunctionalInterface public interface Heights {
		double at(double x, double y, double z, double up, double down);
	}

	private CrawlTerrain() { }

	public static Fit fit(Player player) {
		double x = player.getX(), y = player.getY(), z = player.getZ();
		int fromX = from(x), fromZ = from(z), width = to(x) - fromX + 1, depth = to(z) - fromZ + 1;
		List<List<AABB>> columns = new ArrayList<>(width * depth);
		for (int i = 0; i < width * depth; i++) columns.add(new ArrayList<>());
		// Read position-owned geometry through actual collision queries, once for the whole neighbourhood.
		AABB area = new AABB(x - RADIUS, y - 2, z - RADIUS, x + RADIUS, y + 2, z + RADIUS);
		for (VoxelShape shape : player.level().getBlockCollisions(player, area)) for (AABB box : shape.toAabbs()) {
			int firstX = Math.max(0, (int) Math.floor(box.minX / SPACING - 0.5) + 1 - fromX);
			int lastX = Math.min(width - 1, (int) Math.ceil(box.maxX / SPACING - 0.5) - 1 - fromX);
			int firstZ = Math.max(0, (int) Math.floor(box.minZ / SPACING - 0.5) + 1 - fromZ);
			int lastZ = Math.min(depth - 1, (int) Math.ceil(box.maxZ / SPACING - 0.5) - 1 - fromZ);
			for (int i = firstX; i <= lastX; i++) for (int j = firstZ; j <= lastZ; j++) columns.get(i * depth + j).add(box);
		}
		return fit((sx, sy, sz, up, down) -> height(columns.get(((int) Math.floor(sx / SPACING) - fromX) * depth
				+ (int) Math.floor(sz / SPACING) - fromZ), sx, sy, sz, up, down), x, y, z);
	}

	private static int from(double coordinate) { return (int) Math.floor((coordinate - RADIUS) / SPACING - 0.5) + 1; }
	private static int to(double coordinate) { return (int) Math.floor((coordinate + RADIUS) / SPACING - 0.5); }

	/** Nearest exposed support with room for the torso; walls and low ceilings are not a slope. */
	static double height(List<AABB> surfaces, double x, double y, double z, double up, double down) {
		double best = Double.NaN, distance = Double.POSITIVE_INFINITY;
		for (AABB box : surfaces) {
			if (x <= box.minX || x >= box.maxX || z <= box.minZ || z >= box.maxZ) continue;
			double top = box.maxY;
			if (top > y + up || top < y - down || Math.abs(top - y) >= distance) continue;
			boolean covered = false;
			for (AABB above : surfaces) {
				if (x > above.minX && x < above.maxX && z > above.minZ && z < above.maxZ
						&& above.minY < top + 0.4 - 1.0E-6 && above.maxY > top + 1.0E-6) { covered = true; break; }
			}
			if (!covered) { best = top; distance = Math.abs(top - y); }
		}
		return best;
	}

	/** Two samples across each quarter cell; smooth compact weights preserve continuity at the support boundary. */
	public static Fit fit(Heights ground, double x, double y, double z) {
		int fromX = from(x), toX = to(x), fromZ = from(z), toZ = to(z);
		int width = toX - fromX + 1, depth = toZ - fromZ + 1;
		double[] heights = new double[width * depth];
		Arrays.fill(heights, Double.NaN);
		boolean[] visited = new boolean[heights.length];
		int[] reached = new int[heights.length];
		int count = 0;
		int nearX = (int) Math.floor(x / SPACING - 0.5) - fromX, nearZ = (int) Math.floor(z / SPACING - 0.5) - fromZ;
		for (int corner = 0; corner < 4; corner++) {
			int i = nearX + (corner & 1), j = nearZ + (corner >> 1), index = i * depth + j;
			double height = ground.at((fromX + i + 0.5) * SPACING, y, (fromZ + j + 0.5) * SPACING, STEP, 1.25);
			if (Double.isFinite(height)) { visited[index] = true; heights[index] = height; reached[count++] = index; }
		}
		for (int next = 0; next < count; next++) {
			int i = reached[next] / depth, j = reached[next] % depth;
			for (int side = 0; side < 4; side++) {
				int ni = i + (side == 0 ? 1 : side == 1 ? -1 : 0), nj = j + (side == 2 ? 1 : side == 3 ? -1 : 0);
				if (ni < 0 || ni >= width || nj < 0 || nj >= depth) continue;
				int index = ni * depth + nj;
				if (visited[index]) continue;
				double sx = (fromX + ni + 0.5) * SPACING, sz = (fromZ + nj + 0.5) * SPACING;
				if ((sx - x) * (sx - x) + (sz - z) * (sz - z) >= RADIUS * RADIUS) continue;
				double height = ground.at(sx, heights[reached[next]], sz, STEP, STEP);
				// A failed search from one neighbour can still be reached from another height.
				if (Double.isFinite(height)) { visited[index] = true; heights[index] = height; reached[count++] = index; }
			}
		}
		double[][] normal = new double[6][7];
		for (int next = 0; next < count; next++) {
			double dx = (fromX + reached[next] / depth + 0.5) * SPACING - x, dz = (fromZ + reached[next] % depth + 0.5) * SPACING - z;
			double r = Math.min(1, Math.hypot(dx, dz) / RADIUS), near = 1 - r;
			double weight = near * near * near * near * (1 + 4 * r);
			double h = heights[reached[next]] - y;
			// Normalize coordinates before solving so the quadratic terms remain well conditioned.
			double u = dx / RADIUS, v = dz / RADIUS;
			double[] basis = { 1, u, v, u * u, u * v, v * v };
			for (int row = 0; row < 6; row++) {
				for (int column = 0; column < 6; column++) normal[row][column] += weight * basis[row] * basis[column];
				normal[row][6] += weight * basis[row] * h;
			}
		}
		if (count < 8) return Fit.NONE;
		double[] curve = solve(normal, 6);
		// Narrow support can determine a tangent but not all curvature terms.
		if (curve == null) curve = solve(normal, 3);
		if (curve == null) return Fit.NONE;
		return new Fit(true, y + curve[0], curve[1] / RADIUS, curve[2] / RADIUS,
				curve[3] / (RADIUS * RADIUS), curve[4] / (RADIUS * RADIUS), curve[5] / (RADIUS * RADIUS));
	}

	private static double[] solve(double[][] normal, int size) {
		double[][] matrix = new double[size][size + 1];
		for (int row = 0; row < size; row++) {
			System.arraycopy(normal[row], 0, matrix[row], 0, size);
			matrix[row][size] = normal[row][6];
		}
		for (int column = 0; column < size; column++) {
			int pivot = column;
			for (int row = column + 1; row < size; row++) if (Math.abs(matrix[row][column]) > Math.abs(matrix[pivot][column])) pivot = row;
			if (Math.abs(matrix[pivot][column]) < normal[0][0] * 1.0E-6) return null;
			double[] swap = matrix[column]; matrix[column] = matrix[pivot]; matrix[pivot] = swap;
			double divisor = matrix[column][column];
			for (int j = column; j <= size; j++) matrix[column][j] /= divisor;
			for (int row = 0; row < size; row++) if (row != column) {
				double factor = matrix[row][column];
				for (int j = column; j <= size; j++) matrix[row][j] -= factor * matrix[column][j];
			}
		}
		double[] result = new double[6];
		for (int row = 0; row < size; row++) result[row] = matrix[row][size];
		return result;
	}
}
