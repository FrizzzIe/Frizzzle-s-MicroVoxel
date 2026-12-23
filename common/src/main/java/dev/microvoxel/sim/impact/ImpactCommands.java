package dev.microvoxel.sim.impact;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.FloatArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Shots fired and blasts set off where the player looks, as guns and their rockets would, to see what they do. */
public final class ImpactCommands {
	private ImpactCommands() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("microvoxel").requires(dev.microvoxel.MinecraftAccess::canManageWorld)
				.then(Commands.literal("impact").executes(c -> fire(c.getSource(), 3, 1))
						.then(Commands.argument("energy", FloatArgumentType.floatArg(0.1f, TerrainImpacts.MAX_ENERGY))
								.executes(c -> fire(c.getSource(), FloatArgumentType.getFloat(c, "energy"), 1))
								.then(Commands.argument("count", IntegerArgumentType.integer(1, 64))
										.executes(c -> fire(c.getSource(), FloatArgumentType.getFloat(c, "energy"), IntegerArgumentType.getInteger(c, "count"))))))
				.then(Commands.literal("blast").executes(c -> blast(c.getSource(), 3))
						.then(Commands.argument("power", FloatArgumentType.floatArg(0.5f, 8))
								.executes(c -> blast(c.getSource(), FloatArgumentType.getFloat(c, "power"))))));
	}

	/** An explosion that breaks no whole block, as Point Blank's are by default, with the blast of it in the terrain. */
	private static int blast(CommandSourceStack source, float power) throws CommandSyntaxException {
		var player = source.getPlayerOrException();
		Vec3 eye = player.getEyePosition();
		BlockHitResult hit = source.getLevel().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(96)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
		if (hit.getType() != HitResult.Type.BLOCK) {
			source.sendFailure(Component.translatable("microvoxel.command.impact.no_target"));
			return 0;
		}
		// Just out of the face it hit, as a rocket goes off on touching it.
		Vec3 at = hit.getLocation().add(hit.getDirection().getStepX() * 0.1, hit.getDirection().getStepY() * 0.1, hit.getDirection().getStepZ() * 0.1);
		source.getLevel().explode(player, at.x, at.y, at.z, power, Level.ExplosionInteraction.NONE);
		TerrainImpacts.blast(source.getLevel(), at, power, player);
		source.sendSuccess(() -> Component.translatable("microvoxel.command.impact.blast", power), false);
		return 1;
	}

	private static int fire(CommandSourceStack source, float energy, int count) throws CommandSyntaxException {
		var player = source.getPlayerOrException();
		Vec3 eye = player.getEyePosition(), look = player.getLookAngle();
		int hits = 0;
		for (int shot = 0; shot < count; shot++) {
			// After the first, spread as a burst does.
			Vec3 direction = shot == 0 ? look : look.add(player.getRandom().triangle(0, 0.03), player.getRandom().triangle(0, 0.03),
					player.getRandom().triangle(0, 0.03)).normalize();
			BlockHitResult hit = source.getLevel().clip(new ClipContext(eye, eye.add(direction.scale(96)), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
			if (hit.getType() != HitResult.Type.BLOCK) continue;
			TerrainImpacts.impact(source.getLevel(), hit.getLocation(), direction, energy, player);
			hits++;
		}
		if (hits == 0) {
			source.sendFailure(Component.translatable("microvoxel.command.impact.no_target"));
			return 0;
		}
		int fired = hits;
		source.sendSuccess(() -> Component.translatable("microvoxel.command.impact.fired", fired, energy), false);
		return hits;
	}
}
