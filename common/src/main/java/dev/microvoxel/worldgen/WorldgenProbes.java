package dev.microvoxel.worldgen;

import java.lang.invoke.MethodHandle;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.Probes;
import dev.microvoxel.worldgen.cliff.CliffTalus;
import dev.microvoxel.worldgen.water.WaterCaveConnections;

/** As {@link Probes}, for the audits of what the world is generated with. */
public final class WorldgenProbes {
	@Nullable
	private static final MethodHandle ROCKFALL = Probes.find("dev.microvoxel.debug.CliffRockfallAudit", "record", CliffTalus.Event.class);
	@Nullable
	private static final MethodHandle ROCKFALL_REPORT = Probes.find("dev.microvoxel.debug.CliffRockfallAudit", "report", CliffTalus.Report.class);
	@Nullable
	private static final MethodHandle WATER_PASSAGE = Probes.find("dev.microvoxel.debug.WaterPassageAudit", "record", WaterCaveConnections.Event.class);

	private WorldgenProbes() {
	}

	public static void waterPassage(WaterCaveConnections.Event event) {
		if (WATER_PASSAGE == null) return;
		try { WATER_PASSAGE.invokeExact(event); }
		catch (RuntimeException | Error error) { throw error; }
		catch (Throwable error) { throw new IllegalStateException(error); }
	}

	public static void rockfall(CliffTalus.Event event) {
		if (ROCKFALL == null) return;
		try { ROCKFALL.invokeExact(event); }
		catch (RuntimeException | Error error) { throw error; }
		catch (Throwable error) { throw new IllegalStateException(error); }
	}

	public static boolean rockfallAuditing() { return ROCKFALL_REPORT != null; }
	public static void rockfallReport(CliffTalus.Report report) {
		if (ROCKFALL_REPORT == null) return;
		try { ROCKFALL_REPORT.invokeExact(report); }
		catch (RuntimeException | Error error) { throw error; }
		catch (Throwable error) { throw new IllegalStateException(error); }
	}
}
