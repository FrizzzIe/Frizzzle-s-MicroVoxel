package dev.microvoxel.debug;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import com.mojang.authlib.GameProfile;
import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Exercises vanilla swept movement and step climbing, rather than only inspecting shape volume. */
public final class TerrainMovementProbe {
	private record Saved(BlockPos pos, BlockState state, long mask) {}

	private TerrainMovementProbe() {}

	public static void check(Level level, BlockPos spawn) {
		BlockPos origin = new BlockPos((spawn.getX() & ~15) + 15, level.getMaxBuildHeight() - 12, spawn.getZ());
		List<Saved> saved = new ArrayList<>();
		Player body = new Player(level, origin, 0, new GameProfile(new UUID(0, 0x640c7a), "OctantMovement")) {
			@Override public boolean isSpectator() { return false; }
			@Override public boolean isCreative() { return false; }
		};
		try {
			for (int x = -3; x <= 10; x++) for (int z = -2; z <= 2; z++) for (int y = -1; y <= 6; y++) {
				BlockPos pos = origin.offset(x, y, z);
				saved.add(new Saved(pos, level.getBlockState(pos), TerrainStorage.mask(level, pos)));
				put(level, pos, y == -1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), 0);
			}
			for (int x = -3; x <= 10; x++) for (int z = -2; z <= 2; z++) {
				for (int y = 0; y < 3; y++) {
					long mask = 0;
					for (int qx = 0; qx < 4; qx++) for (int qz = 0; qz < 4; qz++) for (int qy = 0; qy < 4; qy++) {
						int height = Math.clamp(Math.floorDiv(x * 4 + qx + 12, 2) + 1, 1, 12);
						if (y * 4 + qy < height) mask |= 1L << QuarterMask.index(qx, qy, qz);
					}
					if (mask != 0) put(level, origin.offset(x, y, z), mask == QuarterMask.FULL ? Blocks.STONE.defaultBlockState() : OctantBlocks.carrierOf(Blocks.STONE).state(false), mask == QuarterMask.FULL ? 0 : mask);
				}
			}
			int moves = 0;
			for (boolean jumping : new boolean[] {false, true}) for (int direction : new int[] {1, -1}) {
				body.setPos(origin.getX() + (direction > 0 ? -2.5 : 9.5), origin.getY() + 5, origin.getZ() + 0.5);
				body.setOnGround(false);
				body.fallDistance = 0;
				body.move(MoverType.SELF, new Vec3(0, -6, 0));
				requireClear(level, body, "initial landing");
				if (!body.onGround()) throw new AssertionError("Body did not land on quarter terrain");
				double vertical = -0.08;
				for (int tick = 0; tick < 120; tick++) {
					body.fallDistance = 0;
					if (jumping && tick % 24 == 12 && body.onGround()) vertical = 0.42;
					body.move(MoverType.SELF, new Vec3(direction * 0.1, vertical, jumping ? (tick / 20 % 2 == 0 ? 0.035 : -0.035) : 0));
					requireClear(level, body, "stair direction=" + direction + " tick=" + tick);
					vertical = body.onGround() ? -0.08 : (vertical - 0.08) * 0.98;
					moves++;
				}
				if (direction > 0 && body.getX() < origin.getX() + 9 || direction < 0 && body.getX() > origin.getX() - 2) throw new AssertionError("Body stuck on quarter stair: " + body.position());
			}
			Microvoxel.LOGGER.info("[sidecar-movement-probe] PASS playerBody=true sweptMoves={} stepUp=true stepDown=true jump=true diagonal=true chunkBoundary=true penetration=false", moves);
		} finally {
			body.discard();
			for (Saved cell : saved) put(level, cell.pos(), cell.state(), cell.mask());
		}
	}

	private static void put(Level level, BlockPos pos, BlockState state, long mask) {
		TerrainStorage.set(level.getChunkAt(pos), pos.getX(), pos.getY(), pos.getZ(), mask);
		level.setBlock(pos, state, 18);
	}

	private static void requireClear(Level level, Player body, String stage) {
		if (!level.noCollision(body, body.getBoundingBox().deflate(1e-6))) throw new AssertionError("Body penetrated terrain at " + stage + ": " + body.position());
	}
}
