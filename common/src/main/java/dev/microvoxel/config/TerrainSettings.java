package dev.microvoxel.config;

import java.util.Properties;

/**
 * The settings of the terrain: what is generated goes by them, and terrain that is generated after they change goes by
 * what they have become. They are kept by {@link MicrovoxelConfig}.
 *
 * @param enabled     whether terrain is refined at all; {@code -Dmicrovoxel.disable=true} generates vanilla
 *                    terrain, to compare against
 * @param superSmooth whether level ground lies at whatever step is nearest, where otherwise it is made whole
 *                    and the steps between are only kept along a whole-block step. It is not a matter of how
 *                    fine the steps are: level ground can then be a quarter of a block high.
 * @param stepWidth   how wide, in blocks, the strip of steps along a whole-block step is unless terrain is
 *                    super-smooth. Slopes that rise at least a block over twice this width are not affected.
 * @param snow        whether snow is laid on terrain finer than blocks; vanilla's sheets hang over them otherwise
 * @param tellus      whether Tellus's terrain is refined
 * @param cliffs      whether steep faces follow broad geological provinces with beds, slabs and columns, see
 *                    {@link dev.microvoxel.worldgen.cliff.CliffRelief}. Without it and {@code erosion}, mountains are
 *                    only smoothed.
 * @param caves       whether caves are refined however deep they are, and their floors and roofs made uneven,
 *                    see {@link dev.microvoxel.worldgen.cave.CaveRelief}. Otherwise terrain is whole blocks from a
 *                    little under the surface down.
 * @param trees       whether the trees of the overworld grow with round trunks and limbs, see
 *                    {@link dev.microvoxel.worldgen.feature.QuarterTrees}
 * @param corals      whether the corals of a reef grow as colonies finer than blocks, see
 *                    {@link dev.microvoxel.worldgen.feature.QuarterCorals}
 * @param dripstone   whether the dripstone of a cave is stones finer than blocks, that hang and stand and are
 *                    grown into pillars, see {@link dev.microvoxel.worldgen.cave.QuarterDripstone}
 * @param stoneSeas   whether some slopes are covered with great tilted blocks of rock heaped on each other, see
 *                    {@link dev.microvoxel.worldgen.surface.StoneSeas} (currently shelved/disabled by default)
 * @param biomeDetails whether biome-specific surfaces and shoreline deposits are generated
 * @param hybrids     whether, where two kinds of ground meet, a block can be partly of the one and partly of the
 *                    other, see {@link dev.microvoxel.worldgen.surface.HybridBoundaries}
 * @param erosion     whether mountain slopes are cut into branching ridges and gullies, see
 *                    {@link dev.microvoxel.worldgen.surface.MacroErosion}
 * @param fineCorals  whether the colonies of a reef, but for mounds, are grown of eighth cells, and drawn so, where they are grown
 *                    as their chunk is; they are still quarter cells to stand on. Requires corals
 * @param nether      whether the floors, roofs and walls of the nether are refined, with lava in the blocks at
 *                    its shores, see {@link dev.microvoxel.worldgen.nether.NetherTerrain}
 * @param fineLeaves  whether the leaves of the trees that grow with round trunks are of quarter cells too, in clumps about
 *                    their limbs and twigs, see {@link dev.microvoxel.worldgen.feature.QuarterTrees}. Requires trees
 * @param deepSnow    whether snow that has not been skied on is deep, so that skis sink into it and leave a trench, see
 *                    {@link dev.microvoxel.terrain.snow.DeepSnow}. It is the snow there is already, of any world.
 */
public record TerrainSettings(boolean enabled, boolean superSmooth, double stepWidth, boolean snow, boolean tellus,
		boolean cliffs, boolean caves, boolean trees, boolean corals, boolean dripstone, boolean stoneSeas, boolean biomeDetails,
		boolean hybrids, boolean erosion, boolean fineCorals, boolean nether, boolean fineLeaves, boolean deepSnow) {
	public static final TerrainSettings DEFAULT = new TerrainSettings(true, false, 1, true, true, true, true, true, true, true, false, true, true, false, true, true, false, true);

	/** @param overriding what has {@code microvoxel.<name>} for the settings that are not to be the file's */
	public static TerrainSettings read(Properties file, Properties overriding) {
		String disable = overriding.getProperty("microvoxel.disable");
		double stepWidth = DEFAULT.stepWidth;
		String width = SettingsFile.value(file, overriding, "stepWidth");
		try {
			if (width != null && Double.parseDouble(width) >= 0 && Double.isFinite(Double.parseDouble(width))) {
				stepWidth = Double.parseDouble(width);
			}
		} catch (NumberFormatException notANumber) {
			// The default, as for a width that is not one.
		}
		return new TerrainSettings(
				disable != null ? !Boolean.parseBoolean(disable) : flag(file, overriding, "enabled", DEFAULT.enabled),
				flag(file, overriding, "superSmooth", DEFAULT.superSmooth), stepWidth,
				flag(file, overriding, "snow", DEFAULT.snow), flag(file, overriding, "tellus", DEFAULT.tellus),
				flag(file, overriding, "cliffs", DEFAULT.cliffs),
				flag(file, overriding, "caves", DEFAULT.caves),
				flag(file, overriding, "trees", DEFAULT.trees), flag(file, overriding, "corals", DEFAULT.corals),
				flag(file, overriding, "dripstone", DEFAULT.dripstone),
				// Shelved by default: ignore legacy stoneSeas=true from config files; allow -Dmicrovoxel.stoneSeas=true for dev.
				flag(new Properties(), overriding, "stoneSeas", DEFAULT.stoneSeas),
				flag(file, overriding, "biomeDetails", DEFAULT.biomeDetails), flag(file, overriding, "hybrids", DEFAULT.hybrids),
				flag(file, overriding, "erosion", DEFAULT.erosion), flag(file, overriding, "fineCorals", DEFAULT.fineCorals),
				flag(file, overriding, "nether", DEFAULT.nether), flag(file, overriding, "fineLeaves", DEFAULT.fineLeaves),
				flag(file, overriding, "deepSnow", DEFAULT.deepSnow));
	}

	/** The settings as {@link #read} reads them. */
	public Properties write() {
		Properties file = new Properties();
		file.setProperty("enabled", Boolean.toString(enabled));
		file.setProperty("superSmooth", Boolean.toString(superSmooth));
		file.setProperty("stepWidth", Double.toString(stepWidth));
		file.setProperty("snow", Boolean.toString(snow));
		file.setProperty("tellus", Boolean.toString(tellus));
		file.setProperty("cliffs", Boolean.toString(cliffs));
		file.setProperty("caves", Boolean.toString(caves));
		file.setProperty("trees", Boolean.toString(trees));
		file.setProperty("corals", Boolean.toString(corals));
		file.setProperty("dripstone", Boolean.toString(dripstone));
		file.setProperty("biomeDetails", Boolean.toString(biomeDetails));
		file.setProperty("hybrids", Boolean.toString(hybrids));
		file.setProperty("erosion", Boolean.toString(erosion));
		file.setProperty("fineCorals", Boolean.toString(fineCorals));
		file.setProperty("nether", Boolean.toString(nether));
		file.setProperty("fineLeaves", Boolean.toString(fineLeaves));
		file.setProperty("deepSnow", Boolean.toString(deepSnow));
		return file;
	}

	/** A setting that is on by default is only off for {@code false}, and one that is off only on for {@code true}. */
	private static boolean flag(Properties file, Properties overriding, String name, boolean otherwise) {
		String value = SettingsFile.value(file, overriding, name);
		return value == null ? otherwise : otherwise ? !value.trim().equalsIgnoreCase("false") : value.trim().equalsIgnoreCase("true");
	}
}
