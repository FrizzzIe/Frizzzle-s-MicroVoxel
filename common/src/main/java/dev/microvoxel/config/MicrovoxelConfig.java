package dev.microvoxel.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import dev.microvoxel.Microvoxel;

/**
 * Where the mod's settings are kept: those of the {@link TerrainSettings terrain} and of how it is
 * {@link ViewSettings drawn}, both in {@code microvoxel.properties} in the game's directory of configuration. They are
 * those of the settings screen, and can be changed while the game runs. Any of them that is given on the command
 * line, as {@code -Dmicrovoxel.<name>=<value>}, is used in the file's place when the game starts. What is only to be
 * had from the command line is in {@link DevFlags}.
 */
public final class MicrovoxelConfig {
	private static final String FILE = "microvoxel.properties";
	private static volatile TerrainSettings terrain = TerrainSettings.read(new Properties(), System.getProperties());
	private static volatile ViewSettings view = ViewSettings.read(new Properties(), System.getProperties());
	private static Path directory;

	private MicrovoxelConfig() {
	}

	public static TerrainSettings terrain() {
		return terrain;
	}

	public static ViewSettings view() {
		return view;
	}

	/** Reads the settings' file, or makes it if there is none. To be called by the loader as the mod starts. */
	public static void load(Path configDirectory) {
		directory = configDirectory;
		Properties file = new Properties();
		Path path = configDirectory.resolve(FILE);
		if (Files.isRegularFile(path)) {
			try (Reader reader = Files.newBufferedReader(path)) {
				file.load(reader);
			} catch (IOException | IllegalArgumentException error) {
				Microvoxel.LOGGER.error("Could not read {}; using the default settings", path, error);
			}
		} else {
			save(TerrainSettings.DEFAULT, ViewSettings.DEFAULT);
		}
		terrain = TerrainSettings.read(file, System.getProperties());
		view = ViewSettings.read(file, System.getProperties());
	}

	/** Has terrain that is generated from now on go by other settings, and keeps them. */
	public static void set(TerrainSettings changed) {
		terrain = changed;
		save(changed, view);
	}

	/** Has terrain be drawn otherwise from now on, and keeps how. */
	public static void set(ViewSettings changed) {
		view = changed;
		save(terrain, changed);
	}

	private static void save(TerrainSettings terrain, ViewSettings view) {
		if (directory == null) {
			return;
		}
		Path path = directory.resolve(FILE);
		try {
			Files.createDirectories(directory);
			try (Writer writer = Files.newBufferedWriter(path)) {
				Properties file = terrain.write();
				file.putAll(view.write());
				file.store(writer, "Frizzzle's MicroVoxel. Except for lodEdge, fullDetailPercent, simpleShadows and smoothSnow, changes only affect terrain generated afterwards.");
			}
		} catch (IOException error) {
			Microvoxel.LOGGER.error("Could not write {}", path, error);
		}
	}
}
