package dev.microvoxel.mixin.compat;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

/**
 * Applies the mixins made for another mod only where that mod is, in a version they were made for. Each such mod has
 * a mixin configuration of its own, {@code microvoxel.<mod>.mixins.json}, whose package ends in the mod's ID. In a
 * version that they were not tried with, none of its mixins is applied, and the log says so: the game goes on without
 * what they add, rather than stopping at one of them that no longer fits. Where they are applied, each injection must
 * still find its place, so that one that does not is found at once.
 *
 * <p>This is called before Minecraft is loaded, so it reads the loader's list of mods by reflection, and does not
 * touch any of the mod's other classes.
 */
public final class CompatMixins implements IMixinConfigPlugin {
	private static final Logger LOGGER = LoggerFactory.getLogger("microvoxel");
	private boolean apply;

	@Override
	public void onLoad(String mixinPackage) {
		String mod = mixinPackage.substring(mixinPackage.lastIndexOf('.') + 1);
		if ("sodium05".equals(mod)) {
			apply = checkMod("sodium", "sodium05") || checkMod("embeddium", "embeddium");
			return;
		}
		apply = checkMod(mod, mod);
	}

	private static boolean checkMod(String modId, String versionKey) {
		Optional<Optional<String>> found = version(modId);
		if (found.isEmpty()) {
			// The loader cannot be asked: the mixins only apply where their classes are, as each is @Pseudo.
			LOGGER.warn("Could not ask the mod loader for {}; applying Microvoxel's mixins for it where they fit", modId);
			return true;
		}
		Optional<String> version = found.get();
		TriedVersions tried = TriedVersions.OF.get(versionKey);
		boolean ok = version.isPresent() && (tried == null || tried.holds(version.get()));
		if (ok) {
			LOGGER.info("Microvoxel works with {} {}", modId, version.get());
		} else if (version.isPresent()) {
			LOGGER.warn("Microvoxel was made for {} from {} and below {}, not {}; going on without what it adds there",
					modId, tried.from(), tried.below(), version.get());
		}
		return ok;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return apply;
	}

	/**
	 * The version of the mod of the given ID, or none if it is not there; nothing at all if the loader is neither Fabric
	 * nor NeoForge, or cannot be asked.
	 */
	private static Optional<Optional<String>> version(String mod) {
		ClassLoader loader = CompatMixins.class.getClassLoader();
		try {
			Class<?> fabric = Class.forName("net.fabricmc.loader.api.FabricLoader", false, loader);
			Object instance = fabric.getMethod("getInstance").invoke(null);
			Optional<?> container = (Optional<?>) fabric.getMethod("getModContainer", String.class).invoke(instance, mod);
			if (container.isEmpty()) {
				return Optional.of(Optional.empty());
			}
			Object metadata = Class.forName("net.fabricmc.loader.api.ModContainer", false, loader).getMethod("getMetadata").invoke(container.get());
			Object version = Class.forName("net.fabricmc.loader.api.metadata.ModMetadata", false, loader).getMethod("getVersion").invoke(metadata);
			return Optional.of(Optional.of((String) Class.forName("net.fabricmc.loader.api.Version", false, loader)
					.getMethod("getFriendlyString").invoke(version)));
		} catch (ClassNotFoundException notFabric) {
			// NeoForge, then.
		} catch (ReflectiveOperationException | RuntimeException error) {
			LOGGER.warn("Could not read Fabric's list of mods", error);
			return Optional.empty();
		}
		try {
			Class<?> list = Class.forName("net.neoforged.fml.loading.LoadingModList", false, loader);
			Class<?> info = Class.forName("net.neoforged.neoforgespi.language.IModInfo", false, loader);
			Method id = info.getMethod("getModId"), version = info.getMethod("getVersion");
			for (Object each : (List<?>) list.getMethod("getMods").invoke(list.getMethod("get").invoke(null))) {
				if (mod.equals(id.invoke(each))) {
					return Optional.of(Optional.of(version.invoke(each).toString()));
				}
			}
			return Optional.of(Optional.empty());
		} catch (ClassNotFoundException notNeoForge) {
			// Forge 1.20.1, then.
		} catch (ReflectiveOperationException | RuntimeException error) {
			LOGGER.warn("Could not read NeoForge's list of mods", error);
			return Optional.empty();
		}
		try {
			Class<?> list = Class.forName("net.minecraftforge.fml.loading.LoadingModList", false, loader);
			Class<?> info = Class.forName("net.minecraftforge.forgespi.language.IModInfo", false, loader);
			Method id = info.getMethod("getModId"), version = info.getMethod("getVersion");
			for (Object each : (List<?>) list.getMethod("getMods").invoke(list.getMethod("get").invoke(null))) {
				if (mod.equals(id.invoke(each))) {
					return Optional.of(Optional.of(version.invoke(each).toString()));
				}
			}
			return Optional.of(Optional.empty());
		} catch (ReflectiveOperationException | RuntimeException error) {
			LOGGER.warn("Could not read the mod loader's list of mods", error);
			return Optional.empty();
		}
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
