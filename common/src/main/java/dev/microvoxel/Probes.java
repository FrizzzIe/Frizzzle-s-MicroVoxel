package dev.microvoxel;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import org.jetbrains.annotations.Nullable;

import net.minecraft.server.MinecraftServer;

/**
 * Where the loaders call the development probes, which are compiled from {@code common/src/probe} for the
 * development runs and are not in the jar: without them these do nothing.
 */
public final class Probes {
	@Nullable
	private static final MethodHandle SERVER_STARTED = find("dev.microvoxel.debug.WorldgenProbe", "onServerStarted", MinecraftServer.class);

	private Probes() {
	}

	/** Whether the development probe classes are present on the classpath (dev runs, not release jars). */
	public static boolean active() {
		return SERVER_STARTED != null;
	}

	/** To be called by the loader once a server has started. */
	public static void serverStarted(MinecraftServer server) {
		if (SERVER_STARTED != null) {
			try {
				SERVER_STARTED.invokeExact(server);
			} catch (RuntimeException | Error error) {
				throw error;
			} catch (Throwable error) {
				throw new IllegalStateException(error);
			}
		}
	}

	/** A probe's static entry point taking one argument, or null where the probes are absent. */
	@Nullable
	public static MethodHandle find(String owner, String method, Class<?> argument) {
		try {
			return MethodHandles.publicLookup().findStatic(Class.forName(owner, false, Probes.class.getClassLoader()), method,
					MethodType.methodType(void.class, argument));
		} catch (ClassNotFoundException absent) {
			return null;
		} catch (ReflectiveOperationException error) {
			throw new IllegalStateException("Incompatible probe " + owner, error);
		}
	}
}
