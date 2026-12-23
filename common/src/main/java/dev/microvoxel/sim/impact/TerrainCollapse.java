package dev.microvoxel.sim.impact;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Cell;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Point;
import dev.microvoxel.sim.rockfall.RockfallSimulation.Track;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.sim.Spectators;
import dev.microvoxel.sim.rockfall.Rockfall;
import dev.microvoxel.terrain.storage.TerrainEdits;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import org.jetbrains.annotations.Nullable;

/**
 * Terrain left with nothing under it falls. Where something took terrain away, what nothing holds up any more is
 * taken away at once, drawn falling as rockfall is, and put down where it comes to rest when it gets there. All of
 * it is on the server thread.
 */
public final class TerrainCollapse {
	/** How far terrain falls at most at once, in cells; what has further to go falls again from there. */
	static final int MAX_DROP = 32 * 4;
	/** How fast falling terrain comes down, in blocks a second a second, and how long it shakes loose first. */
	private static final float GRAVITY = 20, LOOSEN = 0.1f;
	private static final Map<ServerLevel, Falls> LEVELS = new WeakHashMap<>();

	/** The terrain falling in a level, and the cells it will come down in, which nothing else may fall into. */
	private static final class Falls {
		final List<Fall> falls = new ArrayList<>();
		final Long2LongOpenHashMap reserved = new Long2LongOpenHashMap();
	}

	/** Terrain on its way down: the cells it comes down in, of each material, and when. */
	private record Fall(long lands, Long2ObjectOpenHashMap<Map<Block, Long>> landings, boolean further, @Nullable Entity source) {
	}

	private TerrainCollapse() {
	}

	/** Has whatever of the terrain joined to some cells is held up by nothing fall; what may move is the source's. */
	public static void check(ServerLevel level, Long2LongMap cells, @Nullable Entity source) {
		if (cells.isEmpty()) return;
		Falls falls = LEVELS.computeIfAbsent(level, ignored -> new Falls());
		Ground ground = new Ground(level, source, falls.reserved);
		Long2LongOpenHashMap grounded = new Long2LongOpenHashMap();
		for (Long2LongMap.Entry entry : cells.long2LongEntrySet()) {
			Long2LongOpenHashMap island = Islands.island(ground, entry.getLongKey(), entry.getLongValue(), grounded);
			if (island != null) fall(level, falls, ground, island, grounded, source);
		}
	}

	private static void fall(ServerLevel level, Falls falls, Ground ground, Long2LongOpenHashMap island, Long2LongOpenHashMap grounded, @Nullable Entity source) {
		int drop = Islands.drop(ground, island, MAX_DROP);
		if (drop == 0) {
			// It lies on what it is on, which is not ground, but not to be gone through again.
			for (Long2LongMap.Entry entry : island.long2LongEntrySet()) grounded.put(entry.getLongKey(), grounded.get(entry.getLongKey()) | entry.getLongValue());
			return;
		}
		float seconds = LOOSEN + (float) Math.sqrt(2 * (drop / 4f) / GRAVITY);
		long start = level.getGameTime() + 4, lands = start + Mth.ceil(seconds * 20);
		Long2ObjectOpenHashMap<Map<Block, Long>> landings = new Long2ObjectOpenHashMap<>();
		Map<Block, List<long[]>> moved = new LinkedHashMap<>();
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, count = 0;
		for (Long2LongMap.Entry entry : island.long2LongEntrySet()) {
			long block = entry.getLongKey(), cells = entry.getLongValue();
			Ground.Info info = ground.info(block);
			Long2LongOpenHashMap one = new Long2LongOpenHashMap();
			one.put(block, cells);
			for (Long2LongMap.Entry landing : Islands.lower(one, drop).long2LongEntrySet()) {
				landings.computeIfAbsent(landing.getLongKey(), ignored -> new LinkedHashMap<>()).merge(info.material, landing.getLongValue(), (a, b) -> a | b);
				falls.reserved.put(landing.getLongKey(), falls.reserved.get(landing.getLongKey()) | landing.getLongValue());
			}
			moved.computeIfAbsent(info.material, ignored -> new ArrayList<>()).add(new long[]{block, cells});
			minX = Math.min(minX, BlockPos.getX(block));
			minY = Math.min(minY, BlockPos.getY(block));
			minZ = Math.min(minZ, BlockPos.getZ(block));
			count += Long.bitCount(cells);
		}
		long first = island.keySet().iterator().nextLong();
		SoundType sound = ground.info(first).material.defaultBlockState().getSoundType();
		// Taken away at once, so that nothing stands on it in the while it is falling.
		for (Long2LongMap.Entry entry : island.long2LongEntrySet()) {
			long block = entry.getLongKey();
			Ground.Info info = ground.info(block);
			try {
				TerrainEdits.set(level, BlockPos.of(block), info.edit, info.loose & ~entry.getLongValue());
			} catch (IllegalArgumentException failed) {
				Microvoxel.LOGGER.debug("Collapse edit rejected", failed);
			}
			ground.forget(block);
		}
		falls.falls.add(new Fall(lands, landings, drop == MAX_DROP, source));
		BlockPos origin = new BlockPos(minX, minY - Mth.ceil(drop / 4f), minZ);
		show(level, origin, start, drop, seconds, moved);
		level.playSound(null, BlockPos.of(first), sound.getBreakSound(), SoundSource.BLOCKS, Math.min(1, 0.3f + count / 512f) * sound.getVolume(), sound.getPitch() * 0.7f);
	}

	/** Has those near see the cells fall, as rockfall is seen, one event for each material. */
	private static void show(ServerLevel level, BlockPos origin, long start, int drop, float seconds, Map<Block, List<long[]>> moved) {
		int segments = Mth.clamp(Mth.ceil(drop / 4f), 2, 8);
		List<ServerPlayer> near = new ArrayList<>();
		for (ServerPlayer player : level.players()) if (player.blockPosition().distSqr(origin) < 128 * 128) near.add(player);
		if (near.isEmpty()) return;
		for (Map.Entry<Block, List<long[]>> entry : moved.entrySet()) {
			List<Track> tracks = new ArrayList<>();
			for (long[] part : entry.getValue()) {
				BlockPos pos = BlockPos.of(part[0]);
				for (long left = part[1]; left != 0; left &= left - 1) {
					int cell = Long.numberOfTrailingZeros(left);
					Cell source = new Cell((pos.getX() - origin.getX()) * 4 + (cell & 3), (pos.getY() - origin.getY()) * 4 + (cell >> 4),
							(pos.getZ() - origin.getZ()) * 4 + (cell >> 2 & 3));
					Cell target = new Cell(source.x(), source.y() - drop, source.z());
					List<Point> points = new ArrayList<>(segments + 2);
					Point from = source.center(0);
					points.add(from);
					points.add(source.center(LOOSEN));
					// As it speeds up, it goes as the square of the time.
					for (int at = 1; at <= segments; at++) {
						float along = at / (float) segments;
						points.add(new Point(from.x(), from.y() - drop / 4f * along * along, from.z(), LOOSEN + (seconds - LOOSEN) * along));
					}
					tracks.add(new Track(source, target, points));
				}
			}
			// No more than an island has, which is no more than one event may.
			Spectators.fall(near, new Rockfall(UUID.randomUUID(), level.dimension().location(), origin, start, entry.getKey(), tracks));
		}
	}

	public static void tick(ServerLevel level) {
		Falls falls = LEVELS.get(level);
		if (falls == null || falls.falls.isEmpty()) return;
		long now = level.getGameTime();
		List<Fall> landed = new ArrayList<>();
		for (Iterator<Fall> iterator = falls.falls.iterator(); iterator.hasNext(); ) {
			Fall fall = iterator.next();
			if (fall.lands > now) continue;
			iterator.remove();
			landed.add(fall);
		}
		for (Fall fall : landed) {
			Long2LongOpenHashMap placed = land(level, falls, fall);
			if (fall.further && !placed.isEmpty()) check(level, placed, fall.source);
		}
	}

	/** Puts down what is falling at once, wherever it is, as the server stops. */
	public static void stop(MinecraftServer server) {
		for (ServerLevel level : server.getAllLevels()) {
			Falls falls = LEVELS.remove(level);
			if (falls != null) for (Fall fall : falls.falls) land(level, falls, fall);
		}
	}

	/** Puts the cells of a fall where they came down, into what is there; returns those it put. */
	private static Long2LongOpenHashMap land(ServerLevel level, Falls falls, Fall fall) {
		Long2LongOpenHashMap placed = new Long2LongOpenHashMap();
		boolean heard = false;
		for (var entry : fall.landings.long2ObjectEntrySet()) {
			long block = entry.getLongKey();
			long incoming = 0;
			Block most = null;
			int mostCells = -1;
			for (Map.Entry<Block, Long> material : entry.getValue().entrySet()) {
				incoming |= material.getValue();
				if (Long.bitCount(material.getValue()) > mostCells) {
					mostCells = Long.bitCount(material.getValue());
					most = material.getKey();
				}
			}
			falls.reserved.put(block, falls.reserved.get(block) & ~incoming);
			if (falls.reserved.get(block) == 0) falls.reserved.remove(block);
			BlockPos pos = BlockPos.of(block);
			if (level.isOutsideBuildHeight(pos) || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) continue;
			BlockState state = level.getBlockState(pos);
			long put = place(level, pos, state, most, incoming);
			if (put != 0) {
				placed.put(block, put);
				if (!heard) {
					heard = true;
					SoundType sound = most.defaultBlockState().getSoundType();
					level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, sound.getVolume(), sound.getPitch() * 0.75f);
				}
			}
		}
		return placed;
	}

	/** Puts cells of a material into a block, as far as there is room; returns those it put. */
	private static long place(ServerLevel level, BlockPos pos, BlockState state, Block material, long incoming) {
		try {
			// Leaves in quarter cells are crushed as vanilla's are.
			if (state.getBlock() instanceof TerrainCarrierBlock carrier && !carrier.leaves()) {
				// What is there already is of its own material, and stays so.
				long there = TerrainCarrierBlock.mask(level, pos), free = incoming & ~there;
				if (free == 0) return 0;
				if (!set(level, pos, state, there | free, carrier.base())) return 0;
				return free;
			}
			if (OctantBlocks.carrierOf(state.getBlock()) != null || OctantBlocks.woodOf(state.getBlock()) != null || !crushed(level, pos, state)) return 0;
			TerrainCarrierBlock carrier = OctantBlocks.carrierOf(material);
			if (carrier == null) return 0;
			boolean water = state.getFluidState().is(Fluids.WATER) && state.getFluidState().isSource();
			return set(level, pos, carrier.state(water), incoming, material) ? incoming : 0;
		} catch (IllegalArgumentException failed) {
			Microvoxel.LOGGER.debug("Collapse landing rejected", failed);
			return 0;
		}
	}

	private static boolean set(ServerLevel level, BlockPos pos, BlockState edit, long mask, Block base) {
		if (mask == QuarterMask.FULL) return TerrainEdits.set(level, pos, base.defaultBlockState(), mask);
		return TerrainEdits.set(level, pos, edit, mask);
	}

	/** Whether falling terrain takes the place of what is in a block: nothing, or what is no more than in the way. */
	private static boolean crushed(ServerLevel level, BlockPos pos, BlockState state) {
		return state.canBeReplaced() || state.is(BlockTags.LEAVES) || state.is(Blocks.SNOW)
				|| state.getCollisionShape(level, pos).isEmpty() && state.getDestroySpeed(level, pos) >= 0;
	}

	/** The terrain as what falls sees it, as it is now, and what may move of it. */
	private static final class Ground implements Islands.Terrain {
		/**
		 * What a block is to falling terrain: its cells that may fall, what it is edited as and of what material,
		 * the cells it is solid in, and whether it holds up terrain beside or on it, and hanging from it.
		 */
		record Info(long loose, BlockState edit, Block material, long solid, boolean holds, boolean holdsHanging) {
		}

		private static final Info AIR = new Info(0, null, null, 0, false, false), FIXED = new Info(0, null, null, QuarterMask.FULL, true, true);
		private final ServerLevel level;
		private final @Nullable Entity source;
		private final Long2LongOpenHashMap reserved;
		private final Long2ObjectOpenHashMap<Info> blocks = new Long2ObjectOpenHashMap<>();
		private final Long2BooleanOpenHashMap allowed = new Long2BooleanOpenHashMap();

		Ground(ServerLevel level, @Nullable Entity source, Long2LongOpenHashMap reserved) {
			this.level = level;
			this.source = source;
			this.reserved = reserved;
		}

		@Override
		public long loose(long block) {
			return info(block).loose;
		}

		@Override
		public boolean holds(long block, boolean hanging) {
			Info info = info(block);
			return hanging ? info.holdsHanging : info.holds;
		}

		@Override
		public long solid(long block) {
			return info(block).solid | reserved.get(block);
		}

		void forget(long block) {
			blocks.remove(block);
		}

		Info info(long block) {
			Info info = blocks.get(block);
			if (info == null) blocks.put(block, info = read(BlockPos.of(block)));
			return info;
		}

		private Info read(BlockPos pos) {
			if (level.isOutsideBuildHeight(pos) || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return FIXED;
			BlockState state = level.getBlockState(pos);
			Block block = state.getBlock();
			Info terrain = null;
			if (block instanceof TerrainCarrierBlock carrier && !carrier.leaves()) {
				long mask = TerrainCarrierBlock.mask(level, pos);
				terrain = new Info(mask, state, carrier.base(), mask, false, false);
			} else if (OctantBlocks.carrierOf(block) != null) {
				terrain = new Info(QuarterMask.FULL, state, block, QuarterMask.FULL, false, false);
			} else {
				// A log of a tree grown finer than blocks falls as its wood.
				TerrainCarrierBlock wood = OctantBlocks.woodOf(block);
				if (wood != null) terrain = new Info(QuarterMask.FULL, wood.state(false), wood.base(), QuarterMask.FULL, false, false);
			}
			if (terrain != null) {
				// What may not be moved stays where it is, and holds up what it can.
				return allowed(pos) ? terrain : new Info(0, null, null, terrain.solid, true, true);
			}
			// Leaves, snow lying on the ground and what is not in the way hold nothing up, and are fallen through.
			if (state.is(BlockTags.LEAVES) || state.is(Blocks.SNOW) || state.getCollisionShape(level, pos).isEmpty()) return AIR;
			// Terrain rests on and leans on anything else, but hangs only from what cannot be broken.
			return new Info(0, null, null, QuarterMask.FULL, true, state.getDestroySpeed(level, pos) < 0);
		}

		private boolean allowed(BlockPos pos) {
			long block = pos.asLong();
			if (allowed.containsKey(block)) return allowed.get(block);
			boolean may = TerrainImpacts.mayEdit(level, source, pos);
			allowed.put(block, may);
			return may;
		}
	}
}
