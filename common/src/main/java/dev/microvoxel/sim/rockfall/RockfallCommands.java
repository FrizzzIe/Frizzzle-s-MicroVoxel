package dev.microvoxel.sim.rockfall;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public final class RockfallCommands {
	private RockfallCommands() { }
	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("microvoxel").requires(dev.microvoxel.MinecraftAccess::canManageWorld)
				.then(Commands.literal("rockfall").executes(c -> aimed(c.getSource(), 96))
						.then(Commands.argument("count", IntegerArgumentType.integer(1, RockfallSimulation.MAX_STONES))
								.executes(c -> aimed(c.getSource(), IntegerArgumentType.getInteger(c, "count"))))
						.then(Commands.literal("at").then(Commands.argument("pos", BlockPosArgument.blockPos())
								.then(Commands.argument("direction", StringArgumentType.word())
										.suggests((c, b) -> { for (String s : new String[]{"north", "south", "east", "west", "up"}) b.suggest(s); return b.buildFuture(); })
										.executes(c -> at(c.getSource(), BlockPosArgument.getLoadedBlockPos(c, "pos"), StringArgumentType.getString(c, "direction"), 96))
										.then(Commands.argument("count", IntegerArgumentType.integer(1, RockfallSimulation.MAX_STONES))
												.executes(c -> at(c.getSource(), BlockPosArgument.getLoadedBlockPos(c, "pos"), StringArgumentType.getString(c, "direction"), IntegerArgumentType.getInteger(c, "count")))))))));
	}
	private static int aimed(CommandSourceStack source, int count) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
		var player = source.getPlayerOrException(); var eye = player.getEyePosition();
		BlockHitResult hit = source.getLevel().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(32)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
		if (hit.getType() != HitResult.Type.BLOCK) { source.sendFailure(Component.translatable("microvoxel.command.rockfall.no_target")); return 0; }
		RockfallRuntime.start(source.getLevel(), hit.getBlockPos(), hit.getDirection(), count, text -> source.sendSuccess(() -> text, false)); return 1;
	}
	private static int at(CommandSourceStack source, BlockPos pos, String name, int count) {
		Direction direction = Direction.byName(name);
		if (direction == null || direction == Direction.DOWN) { source.sendFailure(Component.translatable("microvoxel.command.rockfall.invalid_direction")); return 0; }
		RockfallRuntime.start(source.getLevel(), pos, direction, count, text -> source.sendSuccess(() -> text, false)); return 1;
	}
}
