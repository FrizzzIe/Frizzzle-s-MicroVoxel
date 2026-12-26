package dev.microvoxel.client.model;

import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.config.ViewSettings;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

/**
 * Quarter terrain that no light reaches is drawn as whole blocks where it is far from the camera, which is most
 * of the faces there are under the ground. A whole block has all of the block's own shape within it, and the
 * blocks beside it go on hiding their faces by what it is, so that nothing can be seen through; and whole
 * blocks hide the faces between them, as those of the game's own stone do. It is all of the dark ground that
 * is drawn so, however little of its block a shape fills: a section of a cave that is far off is then one of
 * whole blocks only, and is built as one of the game's own stone is.
 * <p>
 * It is decided for a section as it is built, by how far the camera is then, and a section is built again when
 * the camera has come near enough or gone far enough for it to be otherwise. The distances at which that is
 * done are either side of the one that a build goes by, so that a section is not built over and over where the
 * camera goes back and forth. How near is near is {@link MicrovoxelConfig#detailDistance}, and all is built anew
 * when that is changed, as it is for how far the game itself draws.
 * <p>
 * Only ground is drawn so: a tree is not, nor a coral, nor ground that snow lies on.
 * <p>
 * Where a mod draws the land beyond what the game does, Voxy or Distant Horizons, it draws a block of quarter
 * terrain as the whole block that it is to the game, and from the last section the game draws a ray that
 * passes over the shape goes on into that whole block from within it, where it has no face to meet. So the
 * sections at the edge of what the game draws are drawn as whole blocks too, those with a section beside them
 * that is within {@link MicrovoxelConfig#lodEdge} chunks of where the game stops, and all the quarter terrain in
 * them, lit or not, trees and tilted stones with the ground: there the two are the same, as they are where
 * there is no quarter terrain, and where the whole blocks meet the shapes it is in what the game draws, which
 * draws the faces between them. The edge is where the game stops drawing and also where the chunks beyond have
 * not come yet, which is the edge until they do.
 * <p>
 * Lit or not, quarter terrain can be drawn more coarsely far off, as the player would have it: from
 * {@link MicrovoxelConfig#halfDistance} at half its resolution, each block in eight corners of 2 x 2 x 2 quarters
 * that are whole where they have any of the shape, and from {@link MicrovoxelConfig#wholeDistance} all of it as
 * whole blocks, as at the edge. Either has all of the shape within it, as a whole block does, so that what is
 * beside it hides no face that it should not; and each is decided, and built again, as dark terrain is.
 */
public final class DarkTerrain {
	/**
	 * How many blocks farther than what is drawn as it is a section that is built is whole, and how many farther
	 * one that was built otherwise is built again.
	 */
	static final int BUILT = 8, FAR = 16;
	private static final Direction[] SIDES = Direction.values();
	/** How many ticks there are between one look through the sections and the next. */
	private static final int LOOK = 10;
	/** How many looks there are between asking again for what was asked for and has not been built. */
	private static final int AGAIN = 10;
	/**
	 * Whether its dark terrain was built whole, that the section has been asked to be built again, whether it
	 * has any dark terrain, whether all its quarter terrain was built whole as the edge is, whether it was built
	 * at half the resolution, and whether all of it was built whole for how far off it was.
	 */
	private static final byte WHOLE = 1, ASKED = 2, DARK = 4, EDGE = 8, HALF = 16, DISTANT = 32;
	/** Nearer than this many blocks a section is not of the edge for chunks that have not come: they soon do. */
	static final int ARRIVING = 64;
	/** How many chunks away those that have not come make a section one of the edge. */
	private static final int UNLOADED = 2;
	/** The mods that draw the land beyond what the game does, by what the loaders know them as. */
	public static final String[] LOD_MODS = {"voxy", "distanthorizons", "frizzzles_dream"};
	/** Whether one of them is there. */
	private static volatile boolean lod;
	/** Whether Sodium's zero-rebuild multi-tier VBO handles half-resolution LOD switching without section rebuilds. */
	private static volatile boolean zeroRebuildHalfLod;
	/** Immutable snapshot of all camera/settings/chunk-presence state shared atomically with worker meshing threads. */
	private record State(
			@Nullable Vec3 camera,
			boolean sky,
			int near,
			int edge,
			int half,
			int halfPercent,
			int distant,
			int far,
			int forgotten,
			@Nullable ChunkGrid chunks) {
		static final State INITIAL = new State(
				null,
				false,
				MicrovoxelConfig.view().detailDistance() << 4,
				0,
				0,
				ViewSettings.DEFAULT.fullDetailPercent(),
				0,
				0,
				0,
				null);
	}

	/**
	 * Immutable bitset of loaded chunk columns captured on the client main thread so background Sodium meshing
	 * threads never call {@link ClientLevel#hasChunk(int, int)} off-thread.
	 */
	static final class ChunkGrid {
		private final int minX, minZ, size;
		private final long[] loaded;

		ChunkGrid(int minX, int minZ, int size, long[] loaded) {
			this.minX = minX;
			this.minZ = minZ;
			this.size = size;
			this.loaded = loaded;
		}

		static ChunkGrid capture(ClientLevel level, int centerX, int centerZ, int radius) {
			int r = Math.max(0, radius);
			int size = r * 2 + 1;
			int minX = centerX - r;
			int minZ = centerZ - r;
			long[] bits = new long[(size * size + 63) >>> 6];
			for (int dz = 0; dz < size; dz++) {
				int cz = minZ + dz;
				int row = dz * size;
				for (int dx = 0; dx < size; dx++) {
					if (level.hasChunk(minX + dx, cz)) {
						int idx = row + dx;
						bits[idx >>> 6] |= 1L << (idx & 63);
					}
				}
			}
			return new ChunkGrid(minX, minZ, size, bits);
		}

		boolean hasChunk(int cx, int cz) {
			int dx = cx - minX;
			int dz = cz - minZ;
			if (dx < 0 || dz < 0 || dx >= size || dz >= size) {
				return false;
			}
			int idx = dz * size + dx;
			return (loaded[idx >>> 6] & (1L << (idx & 63))) != 0L;
		}

		boolean arriving(double distance, int sectionX, int sectionZ) {
			if (distance <= ARRIVING * ARRIVING) {
				return false;
			}
			for (int z = -UNLOADED; z <= UNLOADED; z++) {
				for (int x = -UNLOADED; x <= UNLOADED; x++) {
					if (!hasChunk(sectionX + x, sectionZ + z)) {
						return true;
					}
				}
			}
			return false;
		}
	}

	/** How the quarter terrain of a section was built, for the sections that have any. */
	private static final Map<Long, Byte> SECTIONS = new ConcurrentHashMap<>();
	/** Single atomic state snapshot published on the client main thread and read by section-building workers. */
	private static volatile State state = State.INITIAL;
	/** Main-thread-only tracked world reference and tick counter. */
	private static ClientLevel trackedLevel;
	private static int ticks;

	private DarkTerrain() {
	}

	/** To be told by the loader, as the client starts, whether one of {@link #LOD_MODS} is there. */
	public static void lod(boolean present) {
		lod = present;
	}

	/** Whether any external distant-LOD mod ({@link #LOD_MODS}) was detected at startup. */
	public static boolean hasLodMod() {
		return lod;
	}

	/** Called by Sodium integration when half-resolution LOD switching is handled zero-rebuild inside the section VBO. */
	public static void zeroRebuildHalfLod(boolean enabled) {
		zeroRebuildHalfLod = enabled;
	}

	public static boolean isZeroRebuildHalfLod() {
		return zeroRebuildHalfLod;
	}

	private static int edge() {
		return lod ? MicrovoxelConfig.view().lodEdge() << 4 : 0;
	}

	/**
	 * The square of how far out the farthest of the sections beside a section is, as the game counts it for what
	 * it draws: the farther of how far off it is on the level and how far above or below. Where that is farther
	 * than the game draws, the section is the last that it does draw that way.
	 */
	static double beside(double x, double y, double z, int sectionX, int sectionY, int sectionZ) {
		double beyondX = Math.max(beyond(x, sectionX - 1 << 4), beyond(x, sectionX + 1 << 4));
		double beyondY = Math.max(beyond(y, sectionY - 1 << 4), beyond(y, sectionY + 1 << 4));
		double beyondZ = Math.max(beyond(z, sectionZ - 1 << 4), beyond(z, sectionZ + 1 << 4));
		return Math.max(beyondX * beyondX + beyondZ * beyondZ, beyondY * beyondY);
	}

	/**
	 * How far out the edge begins, by the section beside: one is built whole from {@link #BUILT} blocks farther,
	 * which is {@code edge} blocks short of where the game stops drawing.
	 */
	private static int within(int far, int edge) {
		return Math.max(far - edge - BUILT, 0);
	}

	/** Whether a section that is built with one beside it this far out, squared, is one of the edge, of which all is whole. */
	static boolean edge(double out, int far, int edge) {
		int within = within(far, edge);
		return edge > 0 && out > (within + BUILT) * (within + BUILT);
	}

	/** Whether a section is to be built again, that was built as one of the edge or not. */
	static boolean stale(double out, boolean built, int far, int edge) {
		if (edge <= 0) {
			return built;
		}
		int within = within(far, edge);
		return built ? out < within * within : out > (within + FAR) * (within + FAR);
	}

	/**
	 * Whether a chunk that has not come is near enough to a section this far off, squared, for it to be of the
	 * edge. The game draws a chunk when those about it have come, so that one which is two away has the chunk
	 * between left undrawn.
	 */
	static boolean arriving(ClientLevel level, double distance, int sectionX, int sectionZ) {
		if (distance <= ARRIVING * ARRIVING) {
			return false;
		}
		for (int z = -UNLOADED; z <= UNLOADED; z++) {
			for (int x = -UNLOADED; x <= UNLOADED; x++) {
				if (!level.hasChunk(sectionX + x, sectionZ + z)) {
					return true;
				}
			}
		}
		return false;
	}

	/** The square of how far a point is from a section, which is nothing within it. */
	static double distance(double x, double y, double z, int sectionX, int sectionY, int sectionZ) {
		double beyondX = beyond(x, sectionX << 4), beyondY = beyond(y, sectionY << 4), beyondZ = beyond(z, sectionZ << 4);
		return beyondX * beyondX + beyondY * beyondY + beyondZ * beyondZ;
	}

	private static double beyond(double at, int from) {
		return Math.max(Math.max(from - at, at - from - 16), 0);
	}

	/** Whether the dark terrain of a section that is built at this distance, squared, is whole. */
	static boolean whole(double distance, int near) {
		return near > 0 && distance > (near + BUILT) * (near + BUILT);
	}

	/** Whether a section is to be built again, that was built with its dark terrain whole or not. */
	static boolean stale(double distance, boolean whole, int near) {
		return whole ? distance < near * near : distance > (near + FAR) * (near + FAR);
	}

	/** To be called on the render thread at every tick of the client. */
	public static void tick(Minecraft minecraft) {
		ViewSettings view = MicrovoxelConfig.view();
		int detail = view.detailDistance() << 4, ring = edge();
		int pct = view.fullDetailPercent();
		int renderDistance = minecraft.options.getEffectiveRenderDistance();
		int halves = ViewSettings.halfDistanceChunks(pct, renderDistance) << 4;
		int wholes = view.wholeDistance() << 4;
		// The game builds all anew of itself when how far it draws is changed, and what is built too soon by
		// the old distance is found here as any other that is to be built again.
		int farBlocks = renderDistance << 4;
		State prev = DarkTerrain.state;
		int nextForgotten = prev.forgotten();
		if (minecraft.level != trackedLevel || detail != prev.near() || ring != prev.edge() || pct != prev.halfPercent() || wholes != prev.distant()) {
			boolean drawn = minecraft.level == trackedLevel && trackedLevel != null;
			trackedLevel = minecraft.level;
			nextForgotten = prev.forgotten() + 1;
			SECTIONS.clear();
			if (drawn) {
				// Another distance in the world that is drawn, which is all to be built by it.
				minecraft.levelRenderer.allChanged();
			}
		}
		if (detail <= 0 && ring <= 0 && halves <= 0 && wholes <= 0) {
			DarkTerrain.state = new State(null, false, detail, ring, halves, pct, wholes, farBlocks, nextForgotten, null);
			return;
		}
		Entity viewer = minecraft.getCameraEntity() != null ? minecraft.getCameraEntity() : minecraft.player;
		ClientLevel currentLevel = trackedLevel;
		if (currentLevel == null || viewer == null) {
			DarkTerrain.state = new State(null, false, detail, ring, halves, pct, wholes, farBlocks, nextForgotten, null);
			return;
		}
		boolean hasSky = currentLevel.dimensionType().hasSkyLight();
		Vec3 at = viewer.getEyePosition();
		ChunkGrid chunks = ring > 0
				? ChunkGrid.capture(currentLevel, Mth.floor(at.x) >> 4, Mth.floor(at.z) >> 4, renderDistance + UNLOADED + 1)
				: null;
		DarkTerrain.state = new State(at, hasSky, detail, ring, halves, pct, wholes, farBlocks, nextForgotten, chunks);
		if (++ticks % LOOK != 0) {
			return;
		}
		// What is not seen is not built for the asking, nor what has not been drawn yet, and asking has the
		// renderer look for what is seen anew: so that it is asked once, and now and again after that for what
		// is whole near the camera, which is not to be left so, and for what is or is not of the edge, which is
		// not to be left as it was either.
		boolean again = ticks % (LOOK * AGAIN) == 0;
		for (Map.Entry<Long, Byte> section : SECTIONS.entrySet()) {
			long position = section.getKey();
			byte built = section.getValue();
			int x = SectionPos.x(position), y = SectionPos.y(position), z = SectionPos.z(position);
			if (!currentLevel.hasChunk(x, z)) {
				// What was drawn of it has gone with it, and it is told of anew when it is built again.
				SECTIONS.remove(position, built);
				continue;
			}
			double distance = distance(at.x, at.y, at.z, x, y, z);
			boolean outer = (built & EDGE) != 0, whole = (built & WHOLE) != 0, stale, urgent;
			boolean away = (built & DISTANT) != 0, halved = (built & HALF) != 0;
			if (ring > 0 && arriving(currentLevel, distance, x, z)) {
				stale = urgent = !outer;
			} else if (stale(beside(at.x, at.y, at.z, x, y, z), outer, farBlocks, ring)) {
				stale = urgent = true;
			} else if (outer) {
				// One of the edge was not looked through for what is dark, and is built again when it is no more one.
				stale = urgent = false;
			} else if (wholes > 0 && stale(distance, away, wholes)) {
				// What is whole near the camera is not to be left so; what is not far off is only more faces.
				stale = true;
				urgent = away;
			} else if (away) {
				stale = urgent = false;
			} else {
				boolean coarse = !zeroRebuildHalfLod && halves > 0 && stale(distance, halved, halves);
				boolean dark = (built & DARK) != 0 && detail > 0 && stale(distance, whole, detail);
				stale = coarse || dark;
				urgent = coarse && halved || dark && whole;
			}
			if (stale && ((built & ASKED) == 0 || again && urgent)) {
				// Unless it has been built since, which is then what is known of it.
				SECTIONS.replace(position, built, (byte) (built | ASKED));
				minecraft.levelRenderer.setSectionDirty(x, y, z);
			}
		}
	}

	/** A section as it is built, which is for the one thread that builds it. */
	public static final class Section {
		private final long[] known = new long[64], dark = new long[64];
		private final BlockPos.MutableBlockPos beside = new BlockPos.MutableBlockPos();
		private long position;
		private int forgotten;
		private boolean building, detail, outer, ring, far, halved, whole, sky, found, quarter;

		public void begin(int sectionX, int sectionY, int sectionZ) {
			// Single atomic read of the immutable camera/settings/chunk-grid snapshot.
			State snapshot = DarkTerrain.state;
			forgotten = snapshot.forgotten();
			int near = snapshot.near(), edge = snapshot.edge(), half = snapshot.half(), distant = snapshot.distant();
			Vec3 camera = snapshot.camera();
			boolean halfRebuild = !zeroRebuildHalfLod && half > 0;
			building = (near > 0 || edge > 0 || halfRebuild || distant > 0) && camera != null;
			if (!building) {
				return;
			}
			position = SectionPos.asLong(sectionX, sectionY, sectionZ);
			double distance = distance(camera.x, camera.y, camera.z, sectionX, sectionY, sectionZ);
			ChunkGrid chunks = snapshot.chunks();
			ring = edge > 0 && (DarkTerrain.edge(beside(camera.x, camera.y, camera.z, sectionX, sectionY, sectionZ), snapshot.far(), edge)
					|| (chunks != null && chunks.arriving(distance, sectionX, sectionZ)));
			far = DarkTerrain.whole(distance, distant);
			outer = ring || far;
			halved = !outer && halfRebuild && DarkTerrain.whole(distance, half);
			detail = near > 0 && !outer;
			found = quarter = whole = false;
			if (!detail) {
				return;
			}
			Arrays.fill(known, 0);
			Arrays.fill(dark, 0);
			whole = DarkTerrain.whole(distance, near);
			sky = snapshot.sky();
		}

		/**
		 * Whether the section is one of the edge, where all quarter terrain is whole and no tilted stone is drawn
		 * apart from its blocks. To be asked where there is such terrain, of which the section is then known to
		 * have some.
		 */
		public boolean edge() {
			if (!building) {
				return false;
			}
			quarter = true;
			return outer;
		}

		/**
		 * Whether the quarter terrain of the section that is not drawn whole is drawn at half its resolution, see
		 * {@link dev.microvoxel.terrain.geometry.QuarterMask#halved}. To be asked of a block after {@link #whole}.
		 */
		public boolean halved() {
			return building && halved;
		}

		/** Whether a block of the section, one of quarter terrain that is not whole, is drawn whole. */
		public boolean whole(BlockAndTintGetter level, BlockPos pos) {
			if (!building) {
				return false;
			}
			quarter = true;
			if (outer) {
				return true;
			}
			if (!detail || found && !whole) {
				// Near the camera all that is asked is whether there is any that is dark.
				return false;
			}
			int index = (pos.getY() & 15) << 8 | (pos.getZ() & 15) << 4 | pos.getX() & 15;
			long bit = 1L << index;
			if ((known[index >>> 6] & bit) == 0) {
				known[index >>> 6] |= bit;
				if (dark(level, pos)) {
					dark[index >>> 6] |= bit;
					found = true;
				}
			}
			return whole && (dark[index >>> 6] & bit) != 0;
		}

		/** No light of the sky's or of a block's in it or in any block that a face of it is lit from. */
		private boolean dark(BlockAndTintGetter level, BlockPos pos) {
			if (lit(level, pos)) {
				return false;
			}
			BlockState state = level.getBlockState(pos);
			// Snow lies on the shape that is under it.
			if (!(state.getBlock() instanceof TerrainCarrierBlock carrier) || !carrier.ground() || state.getValue(TerrainCarrierBlock.SNOW)) {
				return false;
			}
			for (Direction side : SIDES) {
				if (lit(level, beside.setWithOffset(pos, side))) {
					return false;
				}
			}
			return true;
		}

		private boolean lit(BlockAndTintGetter level, BlockPos pos) {
			return sky && level.getBrightness(LightLayer.SKY, pos) != 0 || level.getBrightness(LightLayer.BLOCK, pos) != 0;
		}

		/** Discards an aborted or cancelled build without publishing partial section metadata. */
		public void cancel() {
			building = false;
		}

		public void end() {
			if (!building) {
				return;
			}
			building = false;
			if (forgotten != DarkTerrain.state.forgotten()) {
				// Built by what no longer holds, and built again for that.
				return;
			}
			if (quarter) {
				byte built = outer ? (byte) ((ring ? EDGE : 0) | (far ? DISTANT : 0))
						: (byte) ((found ? whole ? DARK | WHOLE : DARK : 0) | (halved ? HALF : 0));
				SECTIONS.put(position, built);
			} else {
				SECTIONS.remove(position);
			}
		}
	}
}
