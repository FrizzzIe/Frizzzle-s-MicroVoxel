package dev.microvoxel.debug;

import java.util.Map;
import java.util.TreeMap;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.worldgen.cave.SqueezeCaves;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

/**
 * Development aid, enabled with {@code -Dmicrovoxel.squeeze.test=<tiles>}: plans the surface squeezes of that many tiles
 * each way about the spawn, logs why tiles have none and where those that do begin, generates the first passages
 * and checks that a crawling body fits along them, and stops the server.
 */
public final class SqueezeProbe {
	private SqueezeProbe() {
	}

	public static void run(MinecraftServer server, int tiles) {
		var level = server.overworld();
		var generator = (NoiseBasedChunkGenerator) level.getChunkSource().getGenerator();
		Map<String, Integer> reasons = new TreeMap<>();
		SqueezeCaves.audit = why -> { synchronized (reasons) { reasons.merge(why, 1, Integer::sum); } };
		long start = System.nanoTime();
		int found = 0;
		var plans = new java.util.ArrayList<dev.microvoxel.worldgen.cave.SqueezePassage.Plan>();
		var spawn = level.getSharedSpawnPos();
		var caves = SqueezeCaves.of(generator);
		for (int tx = -tiles; tx < tiles; tx++) for (int tz = -tiles; tz < tiles; tz++) {
			int x = spawn.getX() + tx * 64 + 32, z = spawn.getZ() + tz * 64 + 32;
			var plan = caves.nearest(level.getChunkSource().randomState(), level, level.getSeed(), level.getSeaLevel(), x, z, 0);
			if (plan.isPresent()) {
				found++;
				var p = plan.get();
				plans.add(p);
				Microvoxel.LOGGER.info("[squeeze] entrance {} {} {} cave {} {} {} length {}", (int) p.entrance().x(), (int) p.entrance().y(),
						(int) p.entrance().z(), (int) p.cave().x(), (int) p.cave().y(), (int) p.cave().z(), (int) p.length());
			}
		}
		Microvoxel.LOGGER.info("[squeeze] seed={} tiles={} found={} in {} ms", level.getSeed(), 4 * tiles * tiles, found, (System.nanoTime() - start) / 1000000);
		reasons.forEach((why, n) -> Microvoxel.LOGGER.info("[squeeze] {} x{}", why, n));
		// In the finished world: how much of each passage is open where the body goes, and what is in its way.
		var pos = new net.minecraft.core.BlockPos.MutableBlockPos();
		for (var p : plans.subList(0, Math.min(12, plans.size()))) {
			int open = 0, total = 0;
			Map<String, Integer> blocked = new TreeMap<>();
			for (var s : p.sections()) {
				var f = s.floor();
				// A crawling body over what grazing cuts leave of the floor.
				var box = new net.minecraft.world.phys.AABB(f.x() - .3, f.y() + .22, f.z() - .3, f.x() + .3, f.y() + .22 + .6, f.z() + .3);
				total++;
				if (level.noCollision(box)) open++;
				else for (var shape : level.getBlockCollisions(null, box)) {
					pos.set((int) Math.floor(shape.min(net.minecraft.core.Direction.Axis.X) + 1e-4), (int) Math.floor(shape.min(net.minecraft.core.Direction.Axis.Y) + 1e-4), (int) Math.floor(shape.min(net.minecraft.core.Direction.Axis.Z) + 1e-4));
					blocked.merge(level.getBlockState(pos).getBlock().toString(), 1, Integer::sum);
					break;
				}
			}
			var e = p.entrance();
			Microvoxel.LOGGER.info("[squeeze] at {} {} {}: {}/{} open over the floor, blocked {}", (int) e.x(), (int) e.y(), (int) e.z(), open, total, blocked);
		}
		SqueezeCaves.audit = null;
		server.halt(false);
	}
}
