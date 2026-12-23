package dev.microvoxel.client;

import java.lang.invoke.MethodHandle;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.Probes;
import net.minecraft.client.Minecraft;

/** As {@link Probes}, for the probes that run in the client. */
public final class ClientProbes {
	@Nullable
	private static final MethodHandle CLIENT_TICK = Probes.find("dev.microvoxel.client.debug.ScreenshotProbe", "onClientTick", Minecraft.class);

	private ClientProbes() {
	}

	/** To be called by the loader at the end of each client tick. */
	public static void clientTick(Minecraft minecraft) {
		if (CLIENT_TICK != null) {
			try {
				CLIENT_TICK.invokeExact(minecraft);
			} catch (RuntimeException | Error error) {
				throw error;
			} catch (Throwable error) {
				throw new IllegalStateException(error);
			}
		}
	}
}
