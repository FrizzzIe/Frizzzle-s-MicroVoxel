package dev.microvoxel.fabric;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

import dev.microvoxel.client.MicrovoxelConfigScreen;

/** Gives Mod Menu the settings screen, if it is there to ask: nothing else loads this class. */
public class MicrovoxelModMenu implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return MicrovoxelConfigScreen::new;
	}
}
