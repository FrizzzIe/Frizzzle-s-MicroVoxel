package dev.microvoxel;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import net.minecraft.resources.ResourceLocation;

/** What the loaders' entry points share; those are in the {@code fabric} and {@code neoforge} projects. */
public final class Microvoxel {
	public static final String MOD_ID = "microvoxel";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	private Microvoxel() {
	}

	public static ResourceLocation id(String path) {
		return ResourceLocation.fromNamespaceAndPath(MOD_ID, path);
	}

	/**
	 * What world generation's random sequences are named by. Their namespace is the mod's name from before it
	 * was renamed, and stays so: the same seed gives the same terrain as it did then.
	 */
	public static ResourceLocation randomId(String path) {
		return ResourceLocation.fromNamespaceAndPath("octant", path);
	}
}
