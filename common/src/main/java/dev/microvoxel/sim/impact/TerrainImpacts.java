package dev.microvoxel.sim.impact;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.mixin.GameRulesAccessor;
import dev.microvoxel.mixin.GameRulesBooleanAccessor;
import dev.microvoxel.sim.Spectators;
import dev.microvoxel.terrain.storage.TerrainEdits;
import it.unimi.dsi.fastutil.longs.Long2BooleanOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongLinkedOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Explosion;
//? if >=1.21.11 {
/*import net.minecraft.world.level.gamerules.GameRules;
*///?} else {
import net.minecraft.world.level.GameRules;
//?}

import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Shots and blasts that take terrain away. They may be told of from any thread, and are spent at the end of the tick
 * of the level they hit, at most so many a tick, against the terrain and one another; each block they reach is edited
 * once. Then what they left with nothing under it falls, as {@link TerrainCollapse} has it.
 */
public final class TerrainImpacts {
	/** Whether shots take terrain away. */
	//? if >=1.21.11 {
/*public static net.minecraft.world.level.gamerules.GameRule<Boolean> RULE;
*///?} else {
public static GameRules.Key<GameRules.BooleanValue> RULE;
//?}

	static final int PER_TICK = 64, QUEUED = 1024, BLASTS_PER_TICK = 8, BLASTS_QUEUED = 64;
	static final float MAX_ENERGY = 16;
	private static final Map<ServerLevel, Pending> LEVELS = Collections.synchronizedMap(new WeakHashMap<>());

	private record Impact(Vec3 at, Vec3 direction, float energy, @Nullable Entity source) {
	}

	/** A blast, and the explosion it is of, if any, which may have broken whole blocks of its own. */
	private record Blast(Vec3 at, float radius, @Nullable Entity source, @Nullable Explosion explosion) {
	}

	private static final class Pending {
		final Queue<Impact> queue = new ConcurrentLinkedQueue<>();
		final AtomicInteger size = new AtomicInteger();
		final Queue<Blast> blasts = new ConcurrentLinkedQueue<>();
		final AtomicInteger blastCount = new AtomicInteger();
		final ImpactChips chips = new ImpactChips();
		long shots;
	}

	private TerrainImpacts() {
	}

	/** Preserve the impact switch when Minecraft 1.21.11 migrates game rules to registry IDs. */
	public static <T> com.mojang.serialization.Dynamic<T> migrateRules(com.mojang.serialization.Dynamic<T> data) {
		return data.update("game_rules", rules -> {
			var legacy = rules.get("microvoxelImpactTerrain").asString().result();
			if (legacy.isEmpty()) return rules;
			var migrated = rules.remove("microvoxelImpactTerrain");
			return rules.get("microvoxel:impact_terrain").result().isPresent() ? migrated
					: migrated.set("microvoxel:impact_terrain", rules.createBoolean(Boolean.parseBoolean(legacy.get())));
		});
	}

	/** Before any world is made, as game rules are copied into each from those registered. */
	public static void registerRules() {
		if (RULE == null) {
			//? if >=1.21.11 {
/*RULE = GameRulesAccessor.microvoxel$register("microvoxel:impact_terrain", net.minecraft.world.level.gamerules.GameRuleCategory.MISC, true);
*///?} else {
RULE = GameRulesAccessor.microvoxel$register("microvoxelImpactTerrain", GameRules.Category.MISC, GameRulesBooleanAccessor.microvoxel$create(true));
//?}

		}
	}

 private static boolean enabled(ServerLevel level) {
//? if >=1.21.11 {
/*return level.getGameRules().get(RULE);
*///?} else {
return level.getGameRules().getBoolean(RULE);
//?}
 }
 private static boolean mobGriefing(ServerLevel level) {
//? if >=1.21.11 {
/*return level.getGameRules().get(GameRules.MOB_GRIEFING);
*///?} else {
return level.getGameRules().getBoolean(GameRules.RULE_MOBGRIEFING);
//?}
 }

	/**
	 * Has a shot hit terrain at a point, going along a direction, with an energy as {@link ImpactHardness} has
	 * them; what may take terrain away is that of the source, any if it is null.
	 */
	public static void impact(ServerLevel level, Vec3 at, Vec3 direction, float energy, @Nullable Entity source) {
		if (!(energy > 0) || direction.lengthSqr() < 1e-12) return;
		Pending pending = LEVELS.computeIfAbsent(level, ignored -> new Pending());
		if (pending.size.incrementAndGet() > QUEUED) {
			pending.size.decrementAndGet();
			return;
		}
		pending.queue.add(new Impact(at, direction.normalize(), Math.min(energy, MAX_ENERGY), source));
	}

	/** Has a blast of a radius in blocks gone off at a point; what may take terrain away is that of the source. */
	public static void blast(ServerLevel level, Vec3 at, float radius, @Nullable Entity source) {
		blast(level, at, radius, source, null);
	}

	/**
	 * As an explosion is made: those of Point Blank take terrain away whether or not they break blocks, as their
	 * own rule only keeps them from breaking whole ones, and others only if they break blocks.
	 */
	//? if <1.21 {
	/*public static void explosion(ServerLevel level, Explosion explosion, Explosion.BlockInteraction interaction, Vec3 center, float radius) {
		boolean breaks = interaction == Explosion.BlockInteraction.DESTROY || interaction == Explosion.BlockInteraction.DESTROY_WITH_DECAY;
		if (!breaks && !explosion.getClass().getName().startsWith("com.vicmatskiv.pointblank.")) return;
		Entity source = explosion.getIndirectSourceEntity();
		blast(level, center, radius, source != null ? source : explosion.getDirectSourceEntity(), explosion);
	}
	*///?} else {
	public static void explosion(ServerLevel level, Explosion explosion) {
		Explosion.BlockInteraction interaction = explosion.getBlockInteraction();
		boolean breaks = interaction == Explosion.BlockInteraction.DESTROY || interaction == Explosion.BlockInteraction.DESTROY_WITH_DECAY;
		if (!breaks && !explosion.getClass().getName().startsWith("com.vicmatskiv.pointblank.")) return;
		Entity source = explosion.getIndirectSourceEntity();
		blast(level, explosion.center(), explosion.radius(), source != null ? source : explosion.getDirectSourceEntity(), explosion);
	}
	//?}

	private static void blast(ServerLevel level, Vec3 at, float radius, @Nullable Entity source, @Nullable Explosion explosion) {
		if (!(radius > 0)) return;
		Pending pending = LEVELS.computeIfAbsent(level, ignored -> new Pending());
		if (pending.blastCount.incrementAndGet() > BLASTS_QUEUED) {
			pending.blastCount.decrementAndGet();
			return;
		}
		pending.blasts.add(new Blast(at, radius, source, explosion));
	}

	public static void tick(ServerLevel level) {
		TerrainCollapse.tick(level);
		Pending pending = LEVELS.get(level);
		if (pending == null || pending.queue.isEmpty() && pending.blasts.isEmpty()) return;
		if (RULE != null && !enabled(level)) {
			pending.queue.clear();
			pending.size.set(0);
			pending.blasts.clear();
			pending.blastCount.set(0);
			return;
		}
		WorldCells cells = new WorldCells(level, pending.chips);
		List<Shot> shots = new ArrayList<>();
		List<Blasted> blasts = new ArrayList<>();
		for (int count = 0; count < PER_TICK; count++) {
			Impact impact = pending.queue.poll();
			if (impact == null) break;
			pending.size.decrementAndGet();
			cells.begin(impact.source);
			// From just before the surface, so that the first cell it goes into is gone into through a face.
			Vec3 from = impact.at.subtract(impact.direction.scale(0.01));
			long seed = level.getGameTime() * 0x2545F4914F6CDD1DL + pending.shots++;
			if (Crater.carve(from.x, from.y, from.z, impact.direction.x, impact.direction.y, impact.direction.z, impact.energy, seed, cells) > 0) {
				shots.add(new Shot(impact, cells.taken()));
			}
		}
		for (int count = 0; count < BLASTS_PER_TICK; count++) {
			Blast blast = pending.blasts.poll();
			if (blast == null) break;
			pending.blastCount.decrementAndGet();
			cells.begin(blast.source);
			long seed = level.getGameTime() * 0x2545F4914F6CDD1DL + pending.shots++;
			Crater.blast(blast.at.x, blast.at.y, blast.at.z, blast.radius, seed, cells);
			blasts.add(new Blasted(blast, cells.taken()));
		}
		cells.apply();
		for (Shot shot : shots) shot.tell(level, cells);
		for (Blasted blast : blasts) blast.tell(level, cells);
		// Only once all of it is taken away is it known what is left with nothing under it.
		for (Shot shot : shots) TerrainCollapse.check(level, Islands.around(shot.taken), shot.impact.source);
		for (Blasted blast : blasts) TerrainCollapse.check(level, blast.around(), blast.blast.source);
	}

	private record Blasted(Blast blast, Long2LongLinkedOpenHashMap taken) {
		void tell(ServerLevel level, WorldCells cells) {
			if (taken.isEmpty()) return;
			List<BrokenPieces.Piece> pieces = new ArrayList<>();
			for (Long2LongMap.Entry entry : taken.long2LongEntrySet()) {
				if (pieces.size() == BrokenPieces.MAX_PIECES) break;
				pieces.add(new BrokenPieces.Piece(BlockPos.of(entry.getLongKey()), cells.look(entry.getLongKey()), entry.getLongValue()));
			}
			// With no way it went, the pieces are thrown out from where it was.
			BrokenPieces broken = new BrokenPieces(blast.at, Vec3.ZERO, pieces);
			List<ServerPlayer> near = new ArrayList<>();
			for (ServerPlayer player : level.players()) {
				if (player.position().distanceToSqr(blast.at) < 96 * 96) near.add(player);
			}
			Spectators.broken(near, broken);
		}

		/** The cells next to what it took away, and next to the whole blocks its explosion broke. */
		Long2LongOpenHashMap around() {
			Long2LongOpenHashMap gone = new Long2LongOpenHashMap(taken);
			if (blast.explosion != null) {
				//? if >=1.21.2 {
				/*				if (blast.explosion instanceof ExplosionBlocks blocks)
					for (BlockPos pos : blocks.microvoxel$explodedBlocks()) gone.put(pos.asLong(), QuarterMask.FULL);
				*///?} else {
				for (BlockPos pos : List.copyOf(blast.explosion.getToBlow())) gone.put(pos.asLong(), QuarterMask.FULL);
				//?}
			}
			return Islands.around(gone);
		}
	}

	private record Shot(Impact impact, Long2LongLinkedOpenHashMap taken) {
		void tell(ServerLevel level, WorldCells cells) {
			List<BrokenPieces.Piece> pieces = new ArrayList<>();
			int count = 0;
			for (Long2LongMap.Entry entry : taken.long2LongEntrySet()) {
				if (pieces.size() == BrokenPieces.MAX_PIECES) break;
				pieces.add(new BrokenPieces.Piece(BlockPos.of(entry.getLongKey()), cells.look(entry.getLongKey()), entry.getLongValue()));
				count += Long.bitCount(entry.getLongValue());
			}
			Vec3 at = impact.at;
			SoundType sound = pieces.get(0).material().getSoundType();
			level.playSound(null, at.x, at.y, at.z, sound.getBreakSound(), SoundSource.BLOCKS,
					Math.min(1, 0.25f + 0.04f * count) * sound.getVolume(), sound.getPitch() * (0.85f + level.random.nextFloat() * 0.3f));
			BrokenPieces broken = new BrokenPieces(at, impact.direction, pieces);
			Spectators.broken(level.getChunkSource().chunkMap.getPlayers(new ChunkPos(BlockPos.containing(at)), false), broken);
		}
	}

	/** The cells of the terrain as shots in a tick see them, and what they take away of it, until it is applied. */
	private static final class WorldCells implements Crater.Cells {
		/** What a block is to a shot: what it is edited as and looks as, its cells, and what each costs. */
		private record Info(BlockState edit, BlockState look, long mask, float hardness) {
		}

		private static final Info EMPTY = new Info(null, null, 0, 0), SOLID = new Info(null, null, QuarterMask.FULL, Float.POSITIVE_INFINITY);
		private final ServerLevel level;
		private final ImpactChips chips;
		private final Long2ObjectOpenHashMap<Info> blocks = new Long2ObjectOpenHashMap<>();
		private final Long2LongLinkedOpenHashMap removed = new Long2LongLinkedOpenHashMap();
		private final Long2BooleanOpenHashMap allowed = new Long2BooleanOpenHashMap();
		private Long2LongLinkedOpenHashMap taken = new Long2LongLinkedOpenHashMap();
		private @Nullable Entity source;

		WorldCells(ServerLevel level, ImpactChips chips) {
			this.level = level;
			this.chips = chips;
		}

		void begin(@Nullable Entity source) {
			this.source = source;
			allowed.clear();
			taken = new Long2LongLinkedOpenHashMap();
		}

		Long2LongLinkedOpenHashMap taken() {
			return taken;
		}

		BlockState look(long block) {
			return blocks.get(block).look;
		}

		@Override
		public float hardness(int x, int y, int z) {
			long block = BlockPos.asLong(x >> 2, y >> 2, z >> 2);
			long bit = 1L << QuarterMask.index(x & 3, y & 3, z & 3);
			Info info = info(block);
			if ((info.mask & bit) == 0 || (removed.get(block) & bit) != 0) return 0;
			return info.hardness == Float.POSITIVE_INFINITY || !allowed(block) ? Float.POSITIVE_INFINITY : info.hardness;
		}

		@Override
		public float chipped(int x, int y, int z) {
			long block = BlockPos.asLong(x >> 2, y >> 2, z >> 2);
			Info info = info(block);
			return info.look == null ? 0 : chips.get(block, QuarterMask.index(x & 3, y & 3, z & 3), info.look.getBlock(), level.getGameTime());
		}

		@Override
		public void chip(int x, int y, int z, float spent) {
			long block = BlockPos.asLong(x >> 2, y >> 2, z >> 2);
			Info info = info(block);
			if (info.look != null) chips.put(block, QuarterMask.index(x & 3, y & 3, z & 3), info.look.getBlock(), spent, level.getGameTime());
		}

		@Override
		public void remove(int x, int y, int z) {
			long block = BlockPos.asLong(x >> 2, y >> 2, z >> 2);
			long bit = 1L << QuarterMask.index(x & 3, y & 3, z & 3);
			removed.put(block, removed.get(block) | bit);
			taken.put(block, taken.get(block) | bit);
		}

		void apply() {
			for (Long2LongMap.Entry entry : removed.long2LongEntrySet()) {
				long block = entry.getLongKey(), cells = entry.getLongValue();
				Info info = blocks.get(block);
				chips.forget(block, cells);
				try {
					TerrainEdits.set(level, BlockPos.of(block), info.edit, info.mask & ~cells);
				} catch (IllegalArgumentException failed) {
					Microvoxel.LOGGER.debug("Impact edit rejected", failed);
				}
			}
		}

		private Info info(long block) {
			Info info = blocks.get(block);
			if (info == null) {
				blocks.put(block, info = read(BlockPos.of(block)));
			}
			return info;
		}

		private Info read(BlockPos pos) {
			if (level.isOutsideBuildHeight(pos) || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) return SOLID;
			BlockState state = level.getBlockState(pos);
			Block block = state.getBlock();
			if (block instanceof TerrainCarrierBlock carrier) {
				return new Info(state, carrier.base().defaultBlockState(), TerrainCarrierBlock.mask(level, pos), ImpactHardness.of(carrier.base()));
			}
			if (OctantBlocks.carrierOf(block) != null) {
				return new Info(state, block.defaultBlockState(), QuarterMask.FULL, ImpactHardness.of(block));
			}
			// A log of a tree that is grown finer than blocks becomes its wood, as the rest of such a tree is.
			TerrainCarrierBlock wood = OctantBlocks.woodOf(block);
			if (wood != null) {
				return new Info(wood.state(false), wood.base().defaultBlockState(), QuarterMask.FULL, ImpactHardness.of(wood.base()));
			}
			// Snow that lies on the ground is gone through, to what is under it.
			if (state.is(Blocks.SNOW) || state.getCollisionShape(level, pos).isEmpty()) return EMPTY;
			return SOLID;
		}

		private boolean allowed(long block) {
			if (source == null) return true;
			if (allowed.containsKey(block)) return allowed.get(block);
			boolean may = mayEdit(level, source, BlockPos.of(block));
			allowed.put(block, may);
			return may;
		}
	}

	/** Whether what a source does may take terrain away from a block: anything may, but players and mobs as they may break blocks. */
	public static boolean mayEdit(ServerLevel level, @Nullable Entity source, BlockPos pos) {
		if (source instanceof Player player) {
			GameType mode = player instanceof ServerPlayer server ? server.gameMode.getGameModeForPlayer() : GameType.SURVIVAL;
			return level.mayInteract(player, pos) && !player.blockActionRestricted(level, pos, mode);
		}
		return !(source instanceof Mob) || mobGriefing(level);
	}

	/** The energy of a shot that does as much damage, as guns tell it. */
	public static float energyOfDamage(float damage) {
		return Mth.clamp(damage * 0.4f, 0, MAX_ENERGY);
	}
}
