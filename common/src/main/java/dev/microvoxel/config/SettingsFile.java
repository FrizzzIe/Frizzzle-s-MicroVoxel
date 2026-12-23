package dev.microvoxel.config;

import java.util.Properties;

/** How a setting is looked up: on the command line, as {@code -Dmicrovoxel.<name>}, and otherwise in the file. */
final class SettingsFile {
	private SettingsFile() {
	}

	static String value(Properties file, Properties overriding, String name) {
		String override = overriding.getProperty("microvoxel." + name);
		return override != null ? override : file.getProperty(name);
	}
}
