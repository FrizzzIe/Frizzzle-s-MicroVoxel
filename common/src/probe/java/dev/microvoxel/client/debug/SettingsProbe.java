package dev.microvoxel.client.debug;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.client.MicrovoxelConfigScreen;
import dev.microvoxel.config.MicrovoxelConfig;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;

/**
 * Development aid, enabled with {@code -Dmicrovoxel.settings.test=true}: opens the settings screen from the title
 * screen, saves a screenshot of it, turns every setting but the first off if it is on and on if it is off,
 * saves another, saves and closes the screen and quits the game. What the settings are then is to be found in their file.
 */
final class SettingsProbe {
	private static final boolean ENABLED = Boolean.getBoolean("microvoxel.settings.test");
	private static final int WAIT_TICKS = 40;
	private static int ticks;

	private SettingsProbe() {
	}

	static void tick(Minecraft minecraft) {
		if (!ENABLED || minecraft.getOverlay() != null) {
			return;
		}
		if (minecraft.screen instanceof TitleScreen title && ticks == 0) {
			Microvoxel.LOGGER.info("[settings] opening with {}", MicrovoxelConfig.terrain());
			minecraft.setScreen(new MicrovoxelConfigScreen(title));
		} else if (minecraft.screen instanceof MicrovoxelConfigScreen screen) {
			ticks++;
			if (ticks == WAIT_TICKS) {
				grab(minecraft, "microvoxel-settings-0.png");
			} else if (ticks == WAIT_TICKS + 5) {
				screen.flipTestOptions();
			} else if (ticks == WAIT_TICKS * 2) {
				grab(minecraft, "microvoxel-settings-1.png");
			} else if (ticks == WAIT_TICKS * 2 + 5) {
				screen.saveAndClose();
				Microvoxel.LOGGER.info("[settings] closed with {}", MicrovoxelConfig.terrain());
			}
		} else if (ticks >= WAIT_TICKS * 2 + 5 && ++ticks > WAIT_TICKS * 3) {
			minecraft.stop();
		}
	}

	private static void grab(Minecraft minecraft, String name) {
		Screenshot.grab(minecraft.gameDirectory, name, minecraft.getMainRenderTarget(), message -> Microvoxel.LOGGER.info("[settings] {}", message.getString()));
	}
}
