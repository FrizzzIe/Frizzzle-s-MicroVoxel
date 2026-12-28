package dev.microvoxel.worldgen.surface;

import dev.microvoxel.MinecraftAccess;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

import dev.microvoxel.config.DevFlags;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.rock.RockBody;
import dev.microvoxel.terrain.rock.RockMaterials;
import dev.microvoxel.terrain.rock.StoneGround;
import dev.microvoxel.terrain.rock.StonePile;
import dev.microvoxel.terrain.rock.StoneShape;
import dev.microvoxel.terrain.storage.RockBodyEdits;
import dev.microvoxel.terrain.storage.TerrainSection;
import dev.microvoxel.terrain.storage.TerrainSectionCodec;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.FeatureWriter;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Seas of stone: slopes that are covered with great angular blocks of rock, heaped on each other as they came
 * to lie, as on the heights of the Qinling.
 *
 * <p>They are what frost leaves of a mountain's rock, split off along its joints and crept a little way down
 * the slope: blocks from three to six metres long with broad flat faces, lying at every angle, one on the edge
 * of another, with dark gaps under them and smaller stones in between. The ground under them is rubble and
 * not soil, so that little grows there but at the edges.
 *
 * <p>Each stone is a {@link RockBody}, cut by {@link StoneShape} and let down by a {@link StonePile} onto the
 * ground and onto the stones that lie there already, which is what has them lean on each other. What is in the
 * world of a stone is the quarter cells that are within it, so that it is walked on and dug as other terrain.
 */
public final class StoneSeas {
	/** How far a stone may come to lie from where it was let go, in blocks. */
	private static final double DRIFT = 3.5;
	/** How far about the ground that stones are let down on the ground is looked at, in blocks. */
	private static final int MARGIN = 16;
	/** How many quarter cells a stone has to have in the world to be one there. */
	private static final int LEAST_CELLS = 24;
	/** How steep the ground may be, as rise over run, and from how gentle on stones lie on it thinner. */
	private static final double STEEPEST = 0.7, GENTLE = 0.1;

	/**
	 * Stones of a kind, which come one from each square of a grid, more or less.
	 *
	 * @param cell  how wide a square is, in blocks
	 * @param least how long the stones are, and at the {@code most}
	 * @param share how many of the squares have a stone, where the sea is thickest
	 * @param lean  how far from lying flat they are let go, at the most, in radians
	 * @param heart whether they are only of the thick of a sea
	 */
	private record Layer(double cell, double least, double most, double share, double lean, boolean heart) {
	}

	/** The stones that lie on the ground, those that lie on them, and the lesser ones between and on both. */
	private static final Layer[] LAYERS = { new Layer(3.7, 3, 6, 0.95, 0.4, false), new Layer(5.3, 3, 5, 0.65, 0.8, true),
			new Layer(3.1, 1.3, 2.6, 0.45, 0.8, false) };

	/** How much of a sea a place is of, from nothing to one. */
	@FunctionalInterface
	private interface Field {
		double at(double x, double z);
	}

	private StoneSeas() {
	}

	/** Lays the stones of a chunk that is being generated, before anything grows there. */
	public static void generate(WorldGenLevel level, ChunkAccess chunk) {
		if (!(level instanceof WorldGenRegion) || chunk instanceof ImposterProtoChunk || DevFlags.STONE_SEAS <= 0) {
			return;
		}
		long seed = level.getSeed();
		ChunkPos at = chunk.getPos();
		int minX = at.getMinBlockX(), minZ = at.getMinBlockZ();
		boolean any = false;
		for (int corner = 0; corner < 9 && !any; corner++) {
			any = share(seed, minX + corner % 3 * 8, minZ + corner / 3 * 8) > 0;
		}
		if (!any) {
			return;
		}
		for (Map.Entry<Structure, LongSet> reference : chunk.getAllReferences().entrySet()) {
			// What is built on the ground there is not buried. What is built deep under it is not in the way.
			if (!reference.getValue().isEmpty() && reference.getKey().step() == GenerationStep.Decoration.SURFACE_STRUCTURES) {
				return;
			}
		}
		Sea sea = new Sea(level, seed, (x, z) -> share(seed, x, z), minX - MARGIN, minZ - MARGIN, 16 + 2 * MARGIN, 16 + 2 * MARGIN, Heightmap.Types.OCEAN_FLOOR_WG, true);
		try {
			sea.fill(minX, minZ, minX + 16, minZ + 16);
		} finally {
			sea.close();
		}
	}

	/**
	 * After a chunk has been decorated: has the stones that something was since put into be terrain, see
	 * {@link RockBodyEdits}.
	 */
	public static void validate(WorldGenLevel level, ChunkAccess chunk) {
		if (!(level instanceof WorldGenRegion) || chunk instanceof ImposterProtoChunk) {
			return;
		}
		Set<RockBody> seen = null, broken = null;
		for (int index = 0; index < chunk.getSectionsCount(); index++) {
			for (RockBody body : ((TerrainSection) chunk.getSection(index)).microvoxel$bodies()) {
				if (seen == null) {
					seen = new HashSet<>();
					broken = new LinkedHashSet<>();
				}
				if (seen.add(body) && !RockBodyEdits.whole(chunk, body)) {
					broken.add(body);
				}
			}
		}
		if (broken == null) {
			return;
		}
		ChunkPos at = chunk.getPos();
		for (RockBody body : broken) {
			for (int chunkX = Math.max(at.x - 1, body.minX() >> 4); chunkX <= Math.min(at.x + 1, body.maxX() >> 4); chunkX++) {
				for (int chunkZ = Math.max(at.z - 1, body.minZ() >> 4); chunkZ <= Math.min(at.z + 1, body.maxZ() >> 4); chunkZ++) {
					ChunkAccess other = level.getChunk(chunkX, chunkZ);
					// One that is done with is told as it is sent, see RockBodyEdits.mend.
					if (!(other instanceof ImposterProtoChunk)) {
						RockBodyEdits.forget(other, body);
					}
				}
			}
		}
	}

	/**
	 * Heaps stones about a place of a world that is there, whatever the ground is.
	 *
	 * @param radius how far about, in blocks
	 * @return how many stones came to lie, or less than nothing if not all of the ground there is loaded
	 */
	public static int scatter(ServerLevel level, BlockPos centre, int radius) {
		int minX = centre.getX() - radius, minZ = centre.getZ() - radius, size = radius * 2 + 1;
		for (int chunkX = minX - MARGIN >> 4; chunkX <= minX + size + MARGIN >> 4; chunkX++) {
			for (int chunkZ = minZ - MARGIN >> 4; chunkZ <= minZ + size + MARGIN >> 4; chunkZ++) {
				if (level.getChunkSource().getChunkNow(chunkX, chunkZ) == null) {
					return -1;
				}
			}
		}
		double middleX = centre.getX() + 0.5, middleZ = centre.getZ() + 0.5;
		Sea sea = new Sea(level, level.getSeed() ^ centre.asLong(), (x, z) -> Mth.clamp((radius - Math.hypot(x - middleX, z - middleZ)) / 3, 0, 1),
				minX - MARGIN, minZ - MARGIN, size + 2 * MARGIN, size + 2 * MARGIN, Heightmap.Types.OCEAN_FLOOR, false);
		try {
			sea.fill(minX, minZ, minX + size, minZ + size);
		} finally {
			sea.close();
		}
		// The stones are told with their chunks, and not one by one.
		for (ChunkAccess touched : sea.touched) {
			LevelChunk chunk = level.getChunkSource().getChunkNow(touched.getPos().x, touched.getPos().z);
			if (chunk != null) {
				for (ServerPlayer player : level.getChunkSource().chunkMap.getPlayers(chunk.getPos(), false)) {
					//? if >=1.21 {
					player.connection.chunkSender.markChunkPendingToSend(chunk);
					//?} else {
					/*((dev.microvoxel.mixin.ChunkMapAccessor) level.getChunkSource().chunkMap)
							.microvoxel$sendChunk(player, new org.apache.commons.lang3.mutable.MutableObject<>(), chunk);
					*///?}
				}
			}
		}
		return sea.placed;
	}

	/** How much of a sea of stone a place of a world is of, by the lie of the land only. */
	static double share(long seed, double x, double z) {
		return share(seed, x, z, DevFlags.STONE_SEAS);
	}

	/**
	 * @param share how much of the land is to be of seas of stone, from nothing to one
	 */
	static double share(long seed, double x, double z, double share) {
		if (share >= 1) {
			return 1;
		}
		if (share <= 0) {
			return 0;
		}
		// A sea is a slope's width or more across, which is what has it be one and not a heap.
		double noise = 0.7 * value(seed ^ 0x53544F4E45L, x / 170, z / 170) + 0.3 * value(seed ^ 0x534541L, x / 61, z / 61);
		// As much as that of the land is under any height, about.
		double even = 1 / (1 + Math.exp(-1.702 * (noise - 0.5) / 0.147));
		return Mth.clamp((even - (1 - share)) / (share * 0.4), 0, 1);
	}

	private static double value(long seed, double x, double z) {
		int wholeX = Mth.floor(x), wholeZ = Mth.floor(z);
		double s = x - wholeX, t = z - wholeZ;
		s = s * s * (3 - 2 * s);
		t = t * t * (3 - 2 * t);
		double a = unit(mix(seed, wholeX, wholeZ)), b = unit(mix(seed, wholeX + 1, wholeZ)), c = unit(mix(seed, wholeX, wholeZ + 1)),
				d = unit(mix(seed, wholeX + 1, wholeZ + 1));
		return a + (b - a) * s + (c - a) * t + (a - b - c + d) * s * t;
	}

	private static long mix(long seed, long a, long b) {
		long mixed = seed ^ a * 0x9E3779B97F4A7C15L ^ Long.rotateLeft(b * 0xC2B2AE3D27D4EB4FL, 31);
		mixed = (mixed ^ mixed >>> 32) * 0xFF51AFD7ED558CCDL;
		mixed = (mixed ^ mixed >>> 29) * 0xC4CEB9FE1A85EC53L;
		return mixed ^ mixed >>> 32;
	}

	private static double unit(long mixed) {
		return (mixed >>> 11) * 0x1.0p-53;
	}

	/** The stones of a part of a world, as they are laid. */
	private static final class Sea {
		private final WorldGenLevel level;
		private final long seed;
		private final Field field;
		private final Heightmap.Types surface;
		/** Whether the stones only lie where a slope would have them. */
		private final boolean natural;
		private final FeatureWriter writer;
		private final StoneGround ground;
		private final StonePile pile;
		private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		/** The chunks that stones were put into. */
		final Set<ChunkAccess> touched = new LinkedHashSet<>();
		int placed;
		/** Of the last column looked at: the cells of its highest block of ground that are not a stone's. */
		private long own;

		Sea(WorldGenLevel level, long seed, Field field, int minX, int minZ, int sizeX, int sizeZ, Heightmap.Types surface, boolean natural) {
			this.level = level;
			this.seed = seed;
			this.field = field;
			this.surface = surface;
			this.natural = natural;
			this.writer = new FeatureWriter(level);
			this.ground = new StoneGround(minX, minZ, sizeX, sizeZ, this::column);
			this.pile = new StonePile(ground);
			// On those that lie there already, of the chunks about.
			Set<RockBody> lying = new LinkedHashSet<>();
			for (int chunkX = minX >> 4; chunkX <= minX + sizeX - 1 >> 4; chunkX++) {
				for (int chunkZ = minZ >> 4; chunkZ <= minZ + sizeZ - 1 >> 4; chunkZ++) {
					ChunkAccess chunk = level.getChunk(chunkX, chunkZ);
					for (int index = 0; index < chunk.getSectionsCount(); index++) {
						for (RockBody body : ((TerrainSection) chunk.getSection(index)).microvoxel$bodies()) {
							lying.add(body);
						}
					}
				}
			}
			for (RockBody body : lying) {
				pile.add(body);
			}
		}

		void close() {
			writer.close();
		}

		/** The highest block of a column that is ground and not all of a stone, or the lowest there could be if none is near. */
		private int top(int x, int z) {
			int free = level.getHeight(surface, x, z);
			ChunkAccess chunk = level.getChunk(x >> 4, z >> 4);
			for (int y = free - 1; y >= Math.max(MinecraftAccess.minY(level), free - 32); y--) {
				BlockState state = chunk.getBlockState(pos.set(x, y, z));
				long mask = QuarterMask.FULL;
				if (state.getBlock() instanceof TerrainCarrierBlock carrier) {
					if (!carrier.ground()) {
						continue;
					}
					mask = TerrainStorage.mask(chunk, x, y, z);
					if (mask == 0) {
						mask = QuarterMask.FULL;
					}
					long stone = TerrainStorage.bodyCells(chunk, x, y, z);
					// A block that is all stone has its middle left out, see RockBody.HEART.
					mask = (stone | RockBody.HEART) == QuarterMask.FULL ? 0 : mask & ~stone;
				} else if (!state.blocksMotion() || state.is(BlockTags.LEAVES) || state.is(BlockTags.LOGS)) {
					continue;
				}
				if (mask != 0) {
					own = mask;
					return y;
				}
			}
			own = QuarterMask.FULL;
			return Integer.MIN_VALUE;
		}

		private double column(int x, int z) {
			int free = level.getHeight(surface, x, z), y = top(x, z);
			return y == Integer.MIN_VALUE ? free : y + ((63 - Long.numberOfLeadingZeros(own)) / 16 + 1) / 4.0;
		}

		/** How readily stones lie at a place, from not at all to as readily as anywhere. */
		private double lie(double x, double z) {
			int blockX = Mth.floor(x), blockZ = Mth.floor(z);
			if (!writer.within(pos.set(blockX, MinecraftAccess.minY(level), blockZ))) {
				return 0;
			}
			int y = top(blockX, blockZ);
			if (y == Integer.MIN_VALUE || !level.getFluidState(pos.set(blockX, y + 1, blockZ)).isEmpty()) {
				return 0;
			}
			if (!natural) {
				return 1;
			}
			Block soil = base(level.getBlockState(pos.set(blockX, y, blockZ)));
			if (y < level.getSeaLevel() + 2 || soil == Blocks.SAND || soil == Blocks.RED_SAND || soil == Blocks.SANDSTONE || soil == Blocks.RED_SANDSTONE
					|| soil == Blocks.MUD || soil == Blocks.CLAY || soil == Blocks.MYCELIUM || soil == Blocks.PACKED_ICE || !OctantBlocks.isGround(soil.defaultBlockState())
					|| soil.defaultBlockState().is(BlockTags.TERRACOTTA)) {
				return 0;
			}
			double east = ground.height(x + 4, z) - ground.height(x - 4, z), south = ground.height(x, z + 4) - ground.height(x, z - 4);
			double slope = Math.sqrt(east * east + south * south) / 8;
			return Mth.clamp((STEEPEST - slope) / 0.15, 0, 1) * (0.25 + 0.75 * Mth.clamp(slope / GENTLE, 0, 1));
		}

		private static Block base(BlockState state) {
			return state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base() : state.getBlock();
		}

		/** The rock that the stones of a place mostly are, which is that of the mountain there. */
		private int rock(double x, double z) {
			double kind = value(seed ^ 0x524F434BL, x / 220, z / 220);
			return kind < 0.5 ? RockMaterials.ANDESITE : kind < 0.66 ? RockMaterials.STONE : RockMaterials.TUFF;
		}

		void fill(int minX, int minZ, int maxX, int maxZ) {
			rubble(minX, minZ, maxX, maxZ);
			for (int index = 0; index < LAYERS.length; index++) {
				stones(index, minX, minZ, maxX, maxZ);
			}
		}

		/** Has the soil of a sea be the broken rock that its stones lie in, but for some at its edge. */
		private void rubble(int minX, int minZ, int maxX, int maxZ) {
			for (int z = minZ; z < maxZ; z++) {
				for (int x = minX; x < maxX; x++) {
					double share = field.at(x + 0.5, z + 0.5);
					long mixed = mix(seed ^ 0x52554242L, x, z);
					if (share <= 0 || (mixed >>> 40 & 1023) / 1024.0 >= Math.min(1, share / 0.6) * 0.97) {
						continue;
					}
					int y = top(x, z);
					if (y == Integer.MIN_VALUE || natural && y < level.getSeaLevel() + 2 || !writer.within(pos.set(x, y, z))) {
						continue;
					}
					BlockState state = level.getBlockState(pos);
					Block soil = base(state);
					if (soil != Blocks.GRASS_BLOCK && soil != Blocks.DIRT && soil != Blocks.PODZOL && soil != Blocks.COARSE_DIRT
							|| state.hasProperty(TerrainCarrierBlock.SNOW) && state.getValue(TerrainCarrierBlock.SNOW) || !level.getFluidState(pos.above()).isEmpty()) {
						continue;
					}
					long mask = state.getBlock() instanceof TerrainCarrierBlock ? writer.mask(pos) : QuarterMask.FULL;
					int rock = rock(x, z);
					double pick = (mixed & 1023) / 1024.0;
					Block broken = pick < 0.46 ? RockMaterials.block(rock)
							: pick < 0.58 ? RockMaterials.block(rock == RockMaterials.STONE ? RockMaterials.ANDESITE : RockMaterials.STONE)
							: pick < 0.78 ? Blocks.GRAVEL : pick < 0.92 ? Blocks.COBBLESTONE : pick < 0.95 ? Blocks.COARSE_DIRT : Blocks.MOSSY_COBBLESTONE;
					BlockPos above = pos.above();
					BlockState plant = level.getBlockState(above);
					if (plant.getBlock() instanceof BushBlock && writer.within(above)) {
						writer.set(above, plant, Blocks.AIR.defaultBlockState(), QuarterMask.FULL);
					}
					// A block of terrain that is whole is not one of terrain.
					writer.set(pos.set(x, y, z), state, mask == 0 || mask == QuarterMask.FULL ? broken.defaultBlockState()
							: OctantBlocks.withShapeOf(state, broken.defaultBlockState()), mask);
				}
			}
		}

		/** Lets down the stones of a kind that come from the squares of its grid in some part of the world. */
		private void stones(int index, int minX, int minZ, int maxX, int maxZ) {
			Layer layer = LAYERS[index];
			long salt = seed ^ (index + 1) * 0xD6E8FEB86659FD93L;
			double shift = index * 1.9;
			List<long[]> squares = new ArrayList<>();
			for (int squareZ = Mth.floor((minZ - shift) / layer.cell) - 1; squareZ <= Mth.floor((maxZ - shift) / layer.cell) + 1; squareZ++) {
				for (int squareX = Mth.floor((minX - shift) / layer.cell) - 1; squareX <= Mth.floor((maxX - shift) / layer.cell) + 1; squareX++) {
					squares.add(new long[] { mix(salt, squareX, squareZ), squareX, squareZ });
				}
			}
			// In no order of place, so that they do not lean all one way.
			squares.sort(Comparator.comparingLong(square -> square[0]));
			for (long[] square : squares) {
				SplittableRandom random = new SplittableRandom(square[0]);
				double x = (square[1] + 0.5 + (random.nextDouble() - 0.5) * 0.7) * layer.cell + shift, z = (square[2] + 0.5 + (random.nextDouble() - 0.5) * 0.7) * layer.cell + shift;
				if (x < minX || x >= maxX || z < minZ || z >= maxZ) {
					continue;
				}
				double share = field.at(x, z);
				if (share > 0) {
					share *= lie(x, z);
				}
				double chance = random.nextDouble(), length = layer.least + (layer.most - layer.least) * Math.pow(random.nextDouble(), 1.5);
				if (chance >= layer.share * (layer.heart ? share * share : share)) {
					continue;
				}
				int rock = rock(x, z);
				if (random.nextDouble() < 0.12) {
					rock = random.nextBoolean() ? RockMaterials.STONE : rock == RockMaterials.ANDESITE ? RockMaterials.TUFF : RockMaterials.ANDESITE;
				}
				StoneShape shape = StoneShape.cut(random.nextLong(), length);
				for (int attempt = 0; attempt < (index == 0 ? 2 : 1); attempt++) {
					// Lying on its broad side, more or less, and turned any way about.
					double yaw = random.nextDouble() * Math.PI, lean = random.nextDouble() * layer.lean, about = random.nextDouble() * Math.PI * 2;
					double tip = Math.sin(lean / 2), tipX = tip * Math.cos(about), tipZ = tip * Math.sin(about), flat = Math.cos(lean / 2);
					double cos = Math.cos(yaw), sin = Math.sin(yaw);
					double[] turn = { flat * cos, tipX * cos - tipZ * sin, flat * sin, tipZ * cos + tipX * sin };
					RockBody body = pile.drop(shape, x + attempt * (random.nextDouble() - 0.5) * 2, z + attempt * (random.nextDouble() - 0.5) * 2, turn, rock, DRIFT);
					if (body == null) {
						continue;
					}
					if (place(body)) {
						placed++;
						break;
					}
					pile.remove(body);
				}
			}
		}

		/** Whether a stone can have cells of a block that is something. */
		private static boolean takes(BlockState state) {
			if (state.getBlock() instanceof TerrainCarrierBlock carrier) {
				return carrier.ground();
			}
			if (state.isAir()) {
				return true;
			}
			if (state.hasBlockEntity() || state.is(BlockTags.LOGS)
					|| !state.getFluidState().isEmpty() && !state.getFluidState().is(FluidTags.WATER)) {
				return false;
			}
			return state.is(BlockTags.LEAVES) || state.canBeReplaced() || state.getBlock() instanceof BushBlock || soil(state);
		}

		/** Whether a block is whole ground that can be the ground about a stone that is in it. */
		private static boolean soil(BlockState state) {
			TerrainCarrierBlock carrier = OctantBlocks.carrierOf(state.getBlock());
			return carrier != null && carrier.ground() && state.blocksMotion() && state.getFluidState().isEmpty();
		}

		/**
		 * Has a stone be in the world where it has come to lie, all of it or none.
		 *
		 * @return whether it is
		 */
		private boolean place(RockBody body) {
			int cells = 0;
			for (int y = body.minY(); y <= body.maxY(); y++) {
				for (int z = body.minZ(); z <= body.maxZ(); z++) {
					for (int x = body.minX(); x <= body.maxX(); x++) {
						long stone = body.cells(x, y, z);
						if (stone == 0) {
							continue;
						}
						if (!writer.within(pos.set(x, y, z))) {
							return false;
						}
						ChunkAccess chunk = level.getChunk(pos);
						if (chunk instanceof ImposterProtoChunk || !takes(chunk.getBlockState(pos))
								|| ((TerrainSection) chunk.getSection(chunk.getSectionIndex(y))).microvoxel$bodies().length >= RockBody.MAX_PER_SECTION) {
							return false;
						}
						cells += Long.bitCount(stone);
					}
				}
			}
			if (cells < LEAST_CELLS) {
				return false;
			}
			TerrainCarrierBlock rock = OctantBlocks.carrierOf(RockMaterials.block(body.material()));
			for (int y = body.minY(); y <= body.maxY(); y++) {
				for (int z = body.minZ(); z <= body.maxZ(); z++) {
					for (int x = body.minX(); x <= body.maxX(); x++) {
						long stone = body.cells(x, y, z);
						if (stone == 0) {
							continue;
						}
						ChunkAccess chunk = level.getChunk(pos.set(x, y, z));
						BlockState state = chunk.getBlockState(pos), next;
						long before = 0, mask;
						if (state.getBlock() instanceof TerrainCarrierBlock) {
							before = TerrainStorage.mask(chunk, x, y, z);
							mask = (before == 0 ? QuarterMask.FULL : before) | stone;
							// What is mostly stone is stone: nothing grows on it.
							next = Long.bitCount(stone) * 2 >= Long.bitCount(mask) ? rock.state(state.getValue(TerrainCarrierBlock.WATERLOGGED)) : state;
						} else if (soil(state) && !state.canBeReplaced()) {
							mask = QuarterMask.FULL;
							next = (Long.bitCount(stone) >= 32 ? rock : OctantBlocks.carrierOf(state.getBlock())).state(false);
						} else {
							mask = stone;
							next = rock.state(state.getFluidState().is(FluidTags.WATER) && state.getFluidState().isSource());
						}
						if (mask == QuarterMask.FULL) {
							mask &= ~RockBody.HEART;
						}
						if (next != state || mask != before) {
							writer.set(pos, state, next, mask);
						}
					}
				}
			}
			// Told of it once all of it is there.
			RockBody shared = TerrainSectionCodec.shared(body);
			for (int y = body.minY(); y <= body.maxY(); y++) {
				for (int z = body.minZ(); z <= body.maxZ(); z++) {
					for (int x = body.minX(); x <= body.maxX(); x++) {
						if (body.cells(x, y, z) != 0) {
							ChunkAccess chunk = level.getChunk(pos.set(x, y, z));
							TerrainStorage.addBody(chunk, chunk.getSectionIndex(y), shared);
							touched.add(chunk);
						}
					}
				}
			}
			return true;
		}
	}
}
