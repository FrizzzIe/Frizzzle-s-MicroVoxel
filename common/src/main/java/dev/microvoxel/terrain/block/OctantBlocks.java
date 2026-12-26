package dev.microvoxel.terrain.block;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.api.MicrovoxelApi;
import dev.microvoxel.mixin.FireBlockAccessor;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public final class OctantBlocks {
	/** Natural blocks that terrain generation may leave at the surface. */
	private static final List<Block> BASES = List.of(
			Blocks.STONE, Blocks.DEEPSLATE, Blocks.GRANITE, Blocks.DIORITE, Blocks.ANDESITE, Blocks.TUFF, Blocks.CALCITE,
			Blocks.GRASS_BLOCK, Blocks.DIRT, Blocks.COARSE_DIRT, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.MUD, Blocks.CLAY,
			Blocks.SAND, Blocks.RED_SAND, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.GRAVEL,
			Blocks.SNOW_BLOCK, Blocks.POWDER_SNOW, Blocks.ICE, Blocks.PACKED_ICE, Blocks.BLUE_ICE,
			Blocks.TERRACOTTA, Blocks.WHITE_TERRACOTTA, Blocks.ORANGE_TERRACOTTA, Blocks.YELLOW_TERRACOTTA,
			Blocks.BROWN_TERRACOTTA, Blocks.RED_TERRACOTTA, Blocks.LIGHT_GRAY_TERRACOTTA,
			Blocks.COBBLESTONE, Blocks.MOSSY_COBBLESTONE, Blocks.MOSS_BLOCK);

	/** The wood of the trees that are grown finer than blocks, and the log that each is to the player. */
	private static final Map<Block, Block> WOODS = Map.of(
			Blocks.OAK_WOOD, Blocks.OAK_LOG, Blocks.BIRCH_WOOD, Blocks.BIRCH_LOG, Blocks.SPRUCE_WOOD, Blocks.SPRUCE_LOG,
			Blocks.JUNGLE_WOOD, Blocks.JUNGLE_LOG, Blocks.ACACIA_WOOD, Blocks.ACACIA_LOG, Blocks.DARK_OAK_WOOD, Blocks.DARK_OAK_LOG,
			Blocks.CHERRY_WOOD, Blocks.CHERRY_LOG, Blocks.MANGROVE_WOOD, Blocks.MANGROVE_LOG);

	/** The corals that colonies finer than blocks are of, and what each is when it has died. */
	private static final List<Block> CORALS = List.of(
			Blocks.TUBE_CORAL_BLOCK, Blocks.BRAIN_CORAL_BLOCK, Blocks.BUBBLE_CORAL_BLOCK, Blocks.FIRE_CORAL_BLOCK, Blocks.HORN_CORAL_BLOCK),
			DEAD_CORALS = List.of(
			Blocks.DEAD_TUBE_CORAL_BLOCK, Blocks.DEAD_BRAIN_CORAL_BLOCK, Blocks.DEAD_BUBBLE_CORAL_BLOCK, Blocks.DEAD_FIRE_CORAL_BLOCK, Blocks.DEAD_HORN_CORAL_BLOCK);

	/** What the stones are of that water has left in a cave, which are finer than blocks though no terrain is of it. */
	private static final Block DRIPSTONE = Blocks.DRIPSTONE_BLOCK;

	/**
	 * What the nether's floors, roofs and walls are made of, which are only ever quarter cells; its gravel and
	 * basalt are those of the overworld's terrain.
	 */
	private static final List<Block> NETHER = List.of(
			Blocks.NETHERRACK, Blocks.SOUL_SAND, Blocks.SOUL_SOIL, Blocks.CRIMSON_NYLIUM, Blocks.WARPED_NYLIUM,
			Blocks.NETHER_WART_BLOCK, Blocks.WARPED_WART_BLOCK, Blocks.BLACKSTONE, Blocks.MAGMA_BLOCK);

	/** The flesh of the nether's huge fungi, and the stem that each is to the player; they do not burn. */
	private static final Map<Block, Block> FUNGI = Map.of(Blocks.CRIMSON_HYPHAE, Blocks.CRIMSON_STEM, Blocks.WARPED_HYPHAE, Blocks.WARPED_STEM);

	/** What grows out of the nether's ground or hangs from it finer than blocks: crystals of glowstone, and the lights of its fungi. */
	private static final List<Block> ORNAMENTS = List.of(Blocks.GLOWSTONE, Blocks.SHROOMLIGHT);

	/**
	 * The caps and stems of the overworld's huge mushrooms grown finer than blocks. Each has a model of its own,
	 * as theirs are of one face only: a cap's underside is of its gills, and a stem's ends of its flesh.
	 */
	private static final List<Block> MUSHROOMS = List.of(Blocks.RED_MUSHROOM_BLOCK, Blocks.BROWN_MUSHROOM_BLOCK, Blocks.MUSHROOM_STEM);

	/**
	 * The leaves of round trees grown in quarter cells. They are kept apart from the other carriers, and no vanilla
	 * leaves are ever taken for terrain by them: leaves are not ground, and fall or break as nothing else does.
	 */
	private static final List<Block> LEAVES = List.of(
			Blocks.OAK_LEAVES, Blocks.BIRCH_LEAVES, Blocks.SPRUCE_LEAVES, Blocks.JUNGLE_LEAVES, Blocks.ACACIA_LEAVES, Blocks.DARK_OAK_LEAVES,
			Blocks.CHERRY_LEAVES, Blocks.MANGROVE_LEAVES, Blocks.AZALEA_LEAVES, Blocks.FLOWERING_AZALEA_LEAVES);

	private static final Set<Block> TERRAIN = Set.copyOf(BASES);
	private static final Map<Block, TerrainCarrierBlock> CARRIERS = new ConcurrentHashMap<>(), LEAF_CARRIERS = new ConcurrentHashMap<>();

	static {
		MicrovoxelApi.provideCarrierRegistrar(OctantBlocks::registerExternalCarrier);
	}

	private OctantBlocks() {
	}

	/**
	 * Registers (or returns an existing) Microvoxel terrain carrier for an external mod's base block.
	 * Thread-safe and idempotent per {@code base}.
	 */
	public static synchronized Block registerExternalCarrier(ResourceLocation id, Block base, @Nullable Block drop) {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(base, "base");
		TerrainCarrierBlock existing = CARRIERS.get(base);
		if (existing != null) {
			return existing;
		}
		TerrainCarrierBlock carrier = drop == null ? new TerrainCarrierBlock(base) : new TerrainCarrierBlock(base, drop);
		Registry.register(BuiltInRegistries.BLOCK, id, carrier);
		CARRIERS.put(base, carrier);
		return carrier;
	}

	public static void register() {
		for (Block base : BASES) {
			TerrainCarrierBlock carrier = base == Blocks.POWDER_SNOW ? new PowderSnowTerrainBlock()
					: base == Blocks.ICE ? new IceTerrainBlock() : base == Blocks.SNOW_BLOCK ? new SnowTerrainBlock() : new TerrainCarrierBlock(base);
			Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_" + BuiltInRegistries.BLOCK.getKey(base).getPath()), carrier);
			CARRIERS.put(base, carrier);
		}
		for (Block wood : List.of(Blocks.OAK_WOOD, Blocks.BIRCH_WOOD, Blocks.SPRUCE_WOOD, Blocks.JUNGLE_WOOD, Blocks.ACACIA_WOOD, Blocks.DARK_OAK_WOOD,
				Blocks.CHERRY_WOOD, Blocks.MANGROVE_WOOD)) {
			TerrainCarrierBlock carrier = new TerrainCarrierBlock(wood, WOODS.get(wood));
			Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_" + BuiltInRegistries.BLOCK.getKey(wood).getPath()), carrier);
			CARRIERS.put(wood, carrier);
			// As a log burns.
			((FireBlockAccessor) Blocks.FIRE).microvoxel$setFlammable(carrier, 5, 5);
		}
		for (int coral = 0; coral < CORALS.size(); coral++) {
			TerrainCarrierBlock dead = TerrainCarrierBlock.coral(DEAD_CORALS.get(coral), null), live = TerrainCarrierBlock.coral(CORALS.get(coral), dead);
			for (TerrainCarrierBlock carrier : List.of(dead, live)) {
				Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_" + BuiltInRegistries.BLOCK.getKey(carrier.base()).getPath()), carrier);
				CARRIERS.put(carrier.base(), carrier);
			}
		}
		TerrainCarrierBlock dripstone = new TerrainCarrierBlock(DRIPSTONE);
		Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_" + BuiltInRegistries.BLOCK.getKey(DRIPSTONE).getPath()), dripstone);
		CARRIERS.put(DRIPSTONE, dripstone);
		// Columnar cliffs use basalt without adding another legacy catalog of thousands of block states.
		TerrainCarrierBlock basalt = new TerrainCarrierBlock(Blocks.BASALT);
		Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_basalt"), basalt);
		CARRIERS.put(Blocks.BASALT, basalt);
		// The roots of an azalea go down through the ground it stands on to the roof of the cave under it.
		TerrainCarrierBlock rooted = new TerrainCarrierBlock(Blocks.ROOTED_DIRT);
		Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_rooted_dirt"), rooted);
		CARRIERS.put(Blocks.ROOTED_DIRT, rooted);
		for (Block base : NETHER) {
			TerrainCarrierBlock carrier = new NetherTerrainBlock(base);
			Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_" + BuiltInRegistries.BLOCK.getKey(base).getPath()), carrier);
			CARRIERS.put(base, carrier);
		}
		for (Map.Entry<Block, Block> fungus : FUNGI.entrySet()) {
			TerrainCarrierBlock carrier = new TerrainCarrierBlock(fungus.getKey(), fungus.getValue());
			Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_" + BuiltInRegistries.BLOCK.getKey(fungus.getKey()).getPath()), carrier);
			CARRIERS.put(fungus.getKey(), carrier);
		}
		for (Block base : MUSHROOMS) {
			TerrainCarrierBlock carrier = TerrainCarrierBlock.ornament(base);
			Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_" + BuiltInRegistries.BLOCK.getKey(base).getPath()), carrier);
			CARRIERS.put(base, carrier);
		}
		for (Block base : ORNAMENTS) {
			TerrainCarrierBlock carrier = TerrainCarrierBlock.ornament(base);
			Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_" + BuiltInRegistries.BLOCK.getKey(base).getPath()), carrier);
			CARRIERS.put(base, carrier);
		}
		for (Block base : LEAVES) {
			TerrainCarrierBlock carrier = new LeafTerrainBlock(base);
			Registry.register(BuiltInRegistries.BLOCK, Microvoxel.id("terrain_" + BuiltInRegistries.BLOCK.getKey(base).getPath()), carrier);
			LEAF_CARRIERS.put(base, carrier);
			// As leaves burn.
			((FireBlockAccessor) Blocks.FIRE).microvoxel$setFlammable(carrier, 30, 60);
		}
	}

	/** Whether a vanilla block is what the overworld's terrain is made of, which world generation refines. */
	public static boolean isTerrain(Block base) {
		return TERRAIN.contains(base);
	}

	@Nullable
	public static TerrainCarrierBlock carrierOf(Block base) {
		return CARRIERS.get(base);
	}

	/** The carrier of the wood of the tree that a log is of, or null if such trees are whole blocks. */
	@Nullable
	public static TerrainCarrierBlock woodOf(Block log) {
		for (Map.Entry<Block, Block> wood : WOODS.entrySet()) {
			if (wood.getValue() == log) {
				return CARRIERS.get(wood.getKey());
			}
		}
		return null;
	}

	/** The carrier of leaves grown in quarter cells, or null for leaves that are only ever whole blocks. */
	@Nullable
	public static TerrainCarrierBlock leavesOf(Block leaves) {
		return LEAF_CARRIERS.get(leaves);
	}

	/** The carrier of the flesh of a huge fungus whose stem this is, or null if such fungi are whole blocks. */
	@Nullable
	public static TerrainCarrierBlock fungusOf(Block stem) {
		for (Map.Entry<Block, Block> fungus : FUNGI.entrySet()) {
			if (fungus.getValue() == stem) {
				return CARRIERS.get(fungus.getKey());
			}
		}
		return null;
	}

	/** The model that a carrier's cells are cut from: its own, or else its base block's. */
	public static ResourceLocation model(TerrainCarrierBlock carrier) {
		ResourceLocation base = BuiltInRegistries.BLOCK.getKey(carrier.base());
		return MUSHROOMS.contains(carrier.base()) ? Microvoxel.id("block/terrain_" + base.getPath()) : base.withPrefix("block/");
	}

	/** The carriers of the corals that colonies finer than blocks are of, alive. */
	public static List<TerrainCarrierBlock> corals() {
		return CORALS.stream().map(CARRIERS::get).toList();
	}

	/** Whether a block is ground that is finer than blocks, or a whole block of what such ground is made of. */
	public static boolean isGround(BlockState state) {
		Block base = state.getBlock() instanceof TerrainCarrierBlock carrier ? carrier.base() : state.getBlock();
		TerrainCarrierBlock carrier = CARRIERS.get(base);
		return carrier != null && carrier.ground();
	}

	/**
	 * All the carriers, those of leaves too. Read anew at every call, never kept from when they were registered:
	 * another mod can add carriers of its own after them, as Alpine does its rocks, and those need their models,
	 * colours and layers as these do, or are drawn as the whole blocks of their base.
	 */
	public static Collection<TerrainCarrierBlock> carriers() {
		List<TerrainCarrierBlock> all = new ArrayList<>(CARRIERS.size() + LEAF_CARRIERS.size());
		all.addAll(CARRIERS.values());
		all.addAll(LEAF_CARRIERS.values());
		return Collections.unmodifiableList(all);
	}

	/**
	 * The state to place when {@code replacement} takes the place of {@code existing}: if the existing block is
	 * of cells and the replacement has a carrier, the replacement's carrier, which keeps the cells.
	 */
	public static BlockState withShapeOf(BlockState existing, BlockState replacement) {
		if (!(existing.getBlock() instanceof TerrainCarrierBlock)) {
			return replacement;
		}
		TerrainCarrierBlock block = carrierOf(replacement.getBlock());
		return block == null ? replacement : block.holding(existing);
	}
}
