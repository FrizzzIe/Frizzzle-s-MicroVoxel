package dev.microvoxel.sim.rockfall;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Bounded, deterministic quarter-cell simulation. The worker owns this grid; it never reads a world. */
public final class RockfallSimulation {
	public static final int MAX_STONES = 8192, MAX_POINTS = 256;
	private static final double RELEASE_SECONDS = 8, FLIGHT_SECONDS = 8;
	private static final double DT = 1.0 / 120, HALF = 0.125, EPS = 0.00001;

	public record Cell(int x, int y, int z) {
		public Point center(float time) { return new Point(x * .25f + .125f, y * .25f + .125f, z * .25f + .125f, time); }
	}
	public record Point(float x, float y, float z, float time) {
		public Point {
			if (!Float.isFinite(x) || !Float.isFinite(y) || !Float.isFinite(z) || !Float.isFinite(time)
					|| x < 0 || y < 0 || z < 0 || x > 64 || y > 64 || z > 64 || time < 0 || time > 20) {
				throw new IllegalArgumentException("Invalid rockfall keyframe");
			}
		}
	}
	public record Track(Cell source, Cell target, List<Point> points) {
		public Track {
			points = List.copyOf(points);
			if (points.size() < 2 || points.size() > MAX_POINTS) throw new IllegalArgumentException("Invalid trajectory size");
			float previous = -1;
			for (Point point : points) {
				if (point.time <= previous) throw new IllegalArgumentException("Unordered trajectory");
				previous = point.time;
			}
			if (source == null || target == null) throw new IllegalArgumentException("Missing trajectory cells");
		}
		public float end() { return points.get(points.size() - 1).time; }
		public Point at(float time) {
			Point a = points.get(0);
			for (int i = 1; i < points.size(); i++) {
				Point b = points.get(i);
				if (time <= b.time) {
					float f = Math.max(0, Math.min(1, (time - a.time) / (b.time - a.time)));
					return new Point(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f, a.z + (b.z - a.z) * f, Math.max(0, time));
				}
				a = b;
			}
			return a;
		}
	}

	public static final class Grid {
		public final int width, height, depth;
		private final long[] masks;
		private final boolean[] writable;
		public Grid(int width, int height, int depth, long[] masks, boolean[] writable) {
			if (width < 1 || height < 1 || depth < 1 || width > 64 || height > 64 || depth > 64
					|| masks.length != width * height * depth || writable.length != masks.length) throw new IllegalArgumentException("Invalid rockfall grid");
			this.width = width; this.height = height; this.depth = depth;
			this.masks = masks.clone(); this.writable = writable.clone();
		}
		private int index(Cell cell) { return (cell.y >> 2) * width * depth + (cell.z >> 2) * width + (cell.x >> 2); }
		private long bit(Cell cell) { return 1L << ((cell.x & 3) + (cell.z & 3) * 4 + (cell.y & 3) * 16); }
		public boolean inside(Cell cell) { return cell.x >= 0 && cell.y >= 0 && cell.z >= 0 && cell.x < width * 4 && cell.y < height * 4 && cell.z < depth * 4; }
		public boolean occupied(Cell cell) { return !inside(cell) || (masks[index(cell)] & bit(cell)) != 0; }
		public boolean canDeposit(Cell cell) {
			return inside(cell) && cell.y > 0 && writable[index(cell)] && !occupied(cell) && occupied(new Cell(cell.x, cell.y - 1, cell.z));
		}
		public void set(Cell cell, boolean solid) {
			if (!inside(cell)) throw new IllegalArgumentException("Cell outside simulation");
			int index = index(cell); long bit = bit(cell);
			masks[index] = solid ? masks[index] | bit : masks[index] & ~bit;
		}
		public boolean collides(double x, double y, double z) {
			for (int cy = floor((y - HALF + EPS) * 4); cy <= floor((y + HALF - EPS) * 4); cy++) {
				for (int cz = floor((z - HALF + EPS) * 4); cz <= floor((z + HALF - EPS) * 4); cz++) {
					for (int cx = floor((x - HALF + EPS) * 4); cx <= floor((x + HALF - EPS) * 4); cx++) {
						if (occupied(new Cell(cx, cy, cz))) return true;
					}
				}
			}
			return false;
		}
	}

	private static final class Stone {
		final Cell source;
		final List<Point> points = new ArrayList<>();
		final double launch;
		double x, y, z, vx, vy, vz;
		Cell target;
		int groundHits;
		Stone(Cell source, double launch, double nx, double nz, boolean top, Random random) {
			this.source = source; this.launch = launch;
			Point p = source.center(0); x = p.x; y = p.y; z = p.z;
			vx = nx * (1.1 + random.nextDouble() * .8) - nz * (random.nextDouble() - .5) * .65;
			vz = nz * (1.1 + random.nextDouble() * .8) + nx * (random.nextDouble() - .5) * .65;
			vy = (top ? .8 : .3) + random.nextDouble() * .6;
			points.add(p);
			if (launch > 0) points.add(new Point(p.x, p.y, p.z, (float) launch));
		}
		void sample(double time) {
			float t = (float) time;
			if (t > points.get(points.size() - 1).time) points.add(new Point((float) x, (float) y, (float) z, t));
		}
	}

	private RockfallSimulation() { }

	/** Gravity, swept axis collisions, low restitution and friction; settled stones support later stones. */
	public static List<Track> simulate(Grid grid, List<Cell> sources, int nx, int nz, long seed) {
		if (sources.isEmpty() || sources.size() > MAX_STONES || nx < -1 || nx > 1 || nz < -1 || nz > 1 || Math.abs(nx) + Math.abs(nz) > 1
				|| sources.stream().distinct().count() != sources.size()) throw new IllegalArgumentException("Invalid rockfall sources");
		Random random = new Random(seed);
		List<Stone> stones = new ArrayList<>();
		double interval = Math.min(.05, RELEASE_SECONDS / Math.max(1, sources.size() - 1));
		boolean top = nx == 0 && nz == 0;
		double centerX = sources.stream().mapToInt(Cell::x).average().orElse(0), centerZ = sources.stream().mapToInt(Cell::z).average().orElse(0);
		for (int i = 0; i < sources.size(); i++) {
			if (!grid.occupied(sources.get(i)) || !grid.inside(sources.get(i))) throw new IllegalArgumentException("Missing source stone");
			Cell source = sources.get(i);
			double outwardX = nx, outwardZ = nz;
			if (top) {
				// A top surface has no horizontal normal: scatter away from the captured patch's centre.
				double dx = source.x - centerX, dz = source.z - centerZ, distance = Math.hypot(dx, dz);
				if (distance < .01) { double angle = random.nextDouble() * Math.PI * 2; outwardX = Math.cos(angle); outwardZ = Math.sin(angle); }
				else { outwardX = dx / distance; outwardZ = dz / distance; }
			}
			stones.add(new Stone(source, i * interval, outwardX, outwardZ, top, random));
		}
		// The authoritative cut happens once at launch. Waiting stones remain visible on the GPU,
		// but cannot act as terrain supports after their cells have been detached.
		for (Cell source : sources) grid.set(source, false);
		int remaining = stones.size();
		for (int step = 1; remaining > 0 && step <= (RELEASE_SECONDS + FLIGHT_SECONDS + 1) / DT; step++) {
			double time = step * DT;
			for (Stone stone : stones) {
				if (stone.target != null || time <= stone.launch) continue;
				// Another grain can settle beneath a moving grain between substeps. Resolve that new
				// overlap before sweeping, otherwise a body starting inside a collider cannot move out.
				for (int lift = 0; grid.collides(stone.x, stone.y, stone.z) && lift < 24; lift++) {
					stone.y += .0625; stone.vy = Math.max(stone.vy, .3);
				}
				stone.vy -= 18 * DT;
				double speed = Math.sqrt(stone.vx * stone.vx + stone.vy * stone.vy + stone.vz * stone.vz);
				boolean impact = move(grid, stone, 0, stone.vx * DT);
				impact |= move(grid, stone, 2, stone.vz * DT);
				boolean floorHit = move(grid, stone, 1, stone.vy * DT);
				if (floorHit) {
					stone.groundHits++;
					stone.vx *= .65; stone.vz *= .65;
				}
				if (floorHit && stone.groundHits >= 2 && Math.hypot(stone.vx, stone.vz) < .75) {
					Cell target = restingCell(grid, stone);
					if (target != null) {
						stone.sample(time);
						Point p = target.center(0); stone.x = p.x; stone.y = p.y; stone.z = p.z;
						stone.target = target; grid.set(target, true); remaining--;
						// Finish on a server tick, with a short continuous alignment into the terrain grid.
						stone.sample(Math.ceil((time + .12) * 20) / 20);
						continue;
					}
				}
				if (step % 6 == 0 || (impact || floorHit) && speed > .8) stone.sample(time);
				if (stone.points.size() > MAX_POINTS || time - stone.launch > FLIGHT_SECONDS) throw new IllegalStateException("No safe rockfall landing: source=" + stone.source
						+ " position=" + stone.x + "," + stone.y + "," + stone.z + " points=" + stone.points.size() + " overlapping=" + grid.collides(stone.x, stone.y, stone.z));
			}
		}
		if (remaining > 0) throw new IllegalStateException("Rockfall did not settle");
		return stones.stream().map(s -> new Track(s.source, s.target, s.points)).toList();
	}

	private static boolean move(Grid grid, Stone s, int axis, double amount) {
		// Sweeping at less than a quarter-cell prevents fast falls from tunnelling through thin ground.
		int substeps = Math.max(1, (int) Math.ceil(Math.abs(amount) / .06));
		for (int i = 0; i < substeps; i++) {
			double delta = amount / substeps;
			double x = s.x + (axis == 0 ? delta : 0), y = s.y + (axis == 1 ? delta : 0), z = s.z + (axis == 2 ? delta : 0);
			if (grid.collides(x, y, z)) {
				double low = 0, high = 1;
				for (int j = 0; j < 12; j++) {
					double mid = (low + high) * .5;
					if (grid.collides(s.x + (axis == 0 ? delta * mid : 0), s.y + (axis == 1 ? delta * mid : 0), s.z + (axis == 2 ? delta * mid : 0))) high = mid; else low = mid;
				}
				if (axis == 0) { s.x += delta * low; s.vx *= -.2; }
				if (axis == 1) { s.y += delta * low; s.vy = delta < 0 ? Math.abs(s.vy) * .24 : -Math.abs(s.vy) * .24; }
				if (axis == 2) { s.z += delta * low; s.vz *= -.2; }
				return axis != 1 || delta < 0;
			}
			s.x = x; s.y = y; s.z = z;
		}
		return false;
	}

	private static Cell restingCell(Grid grid, Stone stone) {
		int x = floor(stone.x * 4), y = (int) Math.round((stone.y - HALF) * 4), z = floor(stone.z * 4);
		Cell best = null; double distance = .45 * .45;
		for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
			Cell cell = new Cell(x + dx, y, z + dz);
			if (!grid.canDeposit(cell)) continue;
			Point center = cell.center(0);
			if (grid.collides(center.x, center.y, center.z)) continue;
			double d = Math.pow(center.x - stone.x, 2) + Math.pow(center.y - stone.y, 2) + Math.pow(center.z - stone.z, 2);
			if (d < distance) { distance = d; best = cell; }
		}
		return best;
	}

	private static int floor(double value) { return (int) Math.floor(value); }
}
