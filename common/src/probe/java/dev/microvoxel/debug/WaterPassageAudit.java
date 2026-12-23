package dev.microvoxel.debug;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.worldgen.water.WaterCaveConnections;

/** Opt-in record of natural carving, excluded from distributed packages. */
public final class WaterPassageAudit {
	private static final List<WaterCaveConnections.Event> EVENTS = new CopyOnWriteArrayList<>();
	private WaterPassageAudit() { }
	public static List<WaterCaveConnections.Event> events() { return List.copyOf(EVENTS); }
	public static void record(WaterCaveConnections.Event event) {
		if (!Boolean.getBoolean("microvoxel.waterPassages.test")) return;
		EVENTS.add(event);
		var p=event.plan();
		Microvoxel.LOGGER.info("[water-passages] carved chunk={} from={} to={} removedEighths={} length={} verticalRange={}",
				event.chunk().getPos(),p.from().center(),p.to().center(),event.removedEighths(),p.length(),p.maxY()-p.minY());
	}
}
