package dev.microvoxel.worldgen.cave;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.TerrainSettings;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;

/** {@code /microvoxel squeeze}: where the nearest {@link SqueezeCaves squeeze} goes down from the surface. */
public final class SqueezeCaveCommands {
	private SqueezeCaveCommands() { }
	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("microvoxel").requires(dev.microvoxel.MinecraftAccess::canManageWorld)
				.then(Commands.literal("squeeze").executes(c -> locate(c.getSource()))));
	}
	private static int locate(CommandSourceStack source) {
		var level = source.getLevel();
		TerrainSettings settings = MicrovoxelConfig.terrain();
		if (!settings.enabled() || !settings.caves() || level.dimension() != Level.OVERWORLD
				|| !(level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator generator)) {
			source.sendFailure(Component.translatable("microvoxel.command.squeeze.unavailable"));
			return 0;
		}
		var position = source.getPosition();
		var plan = SqueezeCaves.of(generator).nearest(level.getChunkSource().randomState(), level, level.getSeed(), level.getSeaLevel(),
				(int) Math.floor(position.x), (int) Math.floor(position.z), 2);
		if (plan.isEmpty()) { source.sendFailure(Component.translatable("microvoxel.command.squeeze.not_found", 2 * SqueezeCaves.TILE)); return 0; }
		var p = plan.get();
		int x = (int) Math.floor(p.entrance().x()), y = (int) Math.ceil(p.entrance().y()) + 1, z = (int) Math.floor(p.entrance().z());
		String at = x + " " + y + " " + z;
		//? if >=1.21.5 {
/*Component link = Component.literal("[" + at + "]").withStyle(style -> style.withColor(0x55FF55)
				.withClickEvent(new ClickEvent.SuggestCommand( "/tp @s " + at))
				.withHoverEvent(new HoverEvent.ShowText( Component.translatable("microvoxel.command.squeeze.teleport_hint"))));
*///?} else {
Component link = Component.literal("[" + at + "]").withStyle(style -> style.withColor(0x55FF55)
				.withClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/tp @s " + at))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, Component.translatable("microvoxel.command.squeeze.teleport_hint"))));
//?}

		int drop = (int) Math.round(p.entrance().y() - p.cave().y()), length = (int) Math.round(p.length());
		source.sendSuccess(() -> Component.translatable("microvoxel.command.squeeze.found", link, drop, length), false);
		return 1;
	}
}
