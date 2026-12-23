package dev.microvoxel.worldgen;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Arrays;

import org.jetbrains.annotations.Nullable;

import dev.microvoxel.config.TerrainSettings;
import dev.microvoxel.terrain.block.OctantBlocks;
import dev.microvoxel.terrain.block.TerrainCarrierBlock;
import dev.microvoxel.terrain.geometry.OctantMask;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainStorage;
import dev.microvoxel.worldgen.cave.CaveRelief;
import dev.microvoxel.worldgen.cliff.CliffDensity;
import dev.microvoxel.worldgen.cliff.CliffEnvelope;
import dev.microvoxel.worldgen.cliff.CliffFaces;
import dev.microvoxel.worldgen.cliff.CliffRelief;
import dev.microvoxel.worldgen.cliff.CliffSurface;
import dev.microvoxel.worldgen.cliff.CliffWall;
import dev.microvoxel.worldgen.nether.NetherTerrain;
import dev.microvoxel.worldgen.surface.QuarterColumns;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseChunk;

/**
 * Refines the terrain a {@link NoiseChunk} produces from whole blocks to octants.
 *
 * <p>Vanilla computes density on a coarse grid of cells and interpolates it to one sample per block, taken at
 * the block's minimum corner. The same interpolation is evaluated here at two points per axis, a quarter block
 * either side of the vanilla sample, so a block's octants straddle the sample vanilla would have used and the
 * terrain keeps its vanilla height on average.
 *
 * <p>The density between a block's samples is read off at the centres of its quarter cells as well, and the
 * block is given the quarter cells that are in the ground, see {@link QuarterMask}: as a mask that is kept beside
 * the block, which is a {@link dev.microvoxel.terrain.block.TerrainCarrierBlock}.
 *
 * <p>Taken alone, that leaves level ground part of a block high wherever its height falls between two blocks,
 * which is awkward to build on. So such heights are only kept in a strip along the place where vanilla would
 * step from one block to the next.
 *
 * <p>Super-smooth terrain has no level ground made whole, and lies at the nearest step everywhere. Nor is it
 * found block by block: the surface's height is taken where the blocks' corners are, once for all the blocks
 * around a corner, and each block's shape is cut from the surface spanned between its four, see
 * {@link QuarterMask#fromCorners}. For neighbours to find the same height at a corner, whatever cell or chunk they
 * are in, the corners lie where the density is the same from either side: on vanilla's samples along x and z,
 * which are on the faces of the cells. So here a block lies between its own sample and the next along
 * those axes, where otherwise the sample is its middle, and the octants are sampled to match.
 */
public final class OctantFill {
	/**
	 * How far below the preliminary surface octants are still generated; deeper terrain stays whole blocks, unless
	 * caves are refined.
	 */
	private static final int DEPTH_BELOW_SURFACE = 8;
	/**
	 * How many half blocks above and below a block's own two samples the surface is looked for at its corners:
	 * as far as it can be from a block that it gives a shape, which is two blocks from the bottom or the top.
	 */
	private static final int LINE_REACH = 5;
	/** The first of a corner's samples is this many under the one that the cell's octants start with. */
	private static final int LINE_BELOW = LINE_REACH + 2;
	/** The heights of a corner where no surface is found above or below, and where ground hangs over the block. */
	private static final int HIGH = 64, LOW = -64, OVERHUNG = Integer.MIN_VALUE;

	/** Optional Frizzzle's Dream 2D height-field bridge, resolved without compile-time coupling. */
	private static final @Nullable MethodHandle ALPINE_THIN_CRUST = findAlpineMethod("isThinCrust",
			MethodType.methodType(boolean.class, DensityFunction.class));
	private static final @Nullable MethodHandle ALPINE_CELL_HEIGHTS = findAlpineMethod("fillCellHeights",
			MethodType.methodType(boolean.class, DensityFunction.class, int.class, int.class, int.class, double.class, double[].class));
	private static final @Nullable MethodHandle ALPINE_CORNER_HEIGHTS = findAlpineMethod("fillCornerHeights",
			MethodType.methodType(boolean.class, DensityFunction.class, int.class, int.class, int.class, double[].class));
	private static final @Nullable MethodHandle ALPINE_COLUMN_HEIGHT = findAlpineMethod("columnHeight",
			MethodType.methodType(double.class, DensityFunction.class, double.class, double.class));
	private static final @Nullable MethodHandle ALPINE_WORLD_ID = findAlpineMethod("worldId",
			MethodType.methodType(long.class, DensityFunction.class));

	private static @Nullable MethodHandle findAlpineMethod(String name, MethodType type) {
		try {
			Class<?> bridge;
			try {
				bridge = Class.forName("dev.nano.frizzzlesdream.world.DreamFastHeight");
			} catch (ClassNotFoundException legacy) {
				bridge = Class.forName("dev.nano.alpine.world.AlpineFastHeight");
			}
			return MethodHandles.publicLookup().findStatic(bridge, name, type);
		} catch (ReflectiveOperationException | LinkageError absent) {
			return null;
		}
	}

	private static boolean isAlpineThinCrust(DensityFunction density) {
		if (ALPINE_THIN_CRUST == null) return false;
		try {
			return (boolean) ALPINE_THIN_CRUST.invokeExact(density);
		} catch (Throwable ignored) {
			return false;
		}
	}

	private static boolean fillAlpineCellHeights(DensityFunction density, int startX, int startZ, int cellWidth, double first, double[] out) {
		if (ALPINE_CELL_HEIGHTS == null) return false;
		try {
			return (boolean) ALPINE_CELL_HEIGHTS.invokeExact(density, startX, startZ, cellWidth, first, out);
		} catch (Throwable ignored) {
			return false;
		}
	}

	private static boolean fillAlpineCornerHeights(DensityFunction density, int startX, int startZ, int cellWidth, double[] out) {
		if (ALPINE_CORNER_HEIGHTS == null) return false;
		try {
			return (boolean) ALPINE_CORNER_HEIGHTS.invokeExact(density, startX, startZ, cellWidth, out);
		} catch (Throwable ignored) {
			return false;
		}
	}

	/** Unwraps {@code ADD(x, emptyBeardifier)} / {@code ADD(x, 0)} (both Ap2 and MulOrAdd) without reflection. */
	private static DensityFunction unwrapEmptyBeardifier(DensityFunction density) {
		DensityFunction current = unwrapHolder(density);
		while (current instanceof DensityFunctions.TwoArgumentSimpleFunction two
				&& two.type() == DensityFunctions.TwoArgumentSimpleFunction.Type.ADD) {
			DensityFunction a1 = unwrapHolder(two.argument1());
			DensityFunction a2 = unwrapHolder(two.argument2());
			if (isZeroOrBeardifier(a1)) {
				current = a2;
			} else if (isZeroOrBeardifier(a2)) {
				current = a1;
			} else {
				break;
			}
		}
		return current;
	}

	private static boolean isZeroOrBeardifier(DensityFunction d) {
		return d instanceof DensityFunctions.BeardifierOrMarker || (d.minValue() == 0.0 && d.maxValue() == 0.0);
	}

	private static DensityFunction unwrapHolder(DensityFunction d) {
		while (d instanceof DensityFunctions.HolderHolder holder) {
			d = holder.function().value();
		}
		return d;
	}

	private final Block base;
	/**
	 * Whether this is the nether, see {@link NetherTerrain}: floors, roofs and walls alike are found from the
	 * density at every block, as there is no surface to look for them near, and its shores hold lava.
	 */
	private final boolean nether;
	/** What the chunk is generated by, whatever becomes of the settings meanwhile. */
	private final boolean superSmooth;
	/** The quarter cells of each block of the cell, as {@link #shapes} has its octants. */
	private final long[] masks;
	/** Whether steep faces may invoke {@link CliffRelief}; initialized lazily on the first steep block in the chunk. */
	private final boolean cliffsEnabled;
	private final long geologySeed;
	private boolean reliefInitialized;
	/** What breaks steep faces up into rock, or null where they are left even. */
	@Nullable
	private CliffRelief relief;
	/** Which blocks of the cell are on a face that is steep enough for that, and are not all open. */
	@Nullable
	private boolean[] cliffs;
	/** What makes the floors and roofs of caves uneven, or null where the ground is whole blocks that deep. */
	@Nullable
	private final CaveRelief caves;
	private final double stepWidth;
	/** Whether shapes are cut from a surface spanned between the blocks' corners. */
	private final boolean lattice;
	/** Where a block's first octant is sampled along x and z, from the block's own sample. */
	private final double first;
	/** How far beyond the outermost octants' samples the blocks of a cell reach along x and z, below and above. */
	private final double marginXZ, marginBelow, marginAbove;
	private final DensityFunction density;
	private final @Nullable CompiledCellDensity compiled;
	private final double[] cellDensities;
	private final int cellWidth;
	private final int cellHeight;
	/** Per-column 2D height cache for pure 2D terrain (e.g. Alpine freeride), reused across vertical cells. */
	private final double[] columnHeights;
	private final double[] cornerHeights;
	private int cachedColX = Integer.MIN_VALUE, cachedColZ = Integer.MIN_VALUE;
	private boolean cachedColValid;
	private int cachedCornerX = Integer.MIN_VALUE, cachedCornerZ = Integer.MIN_VALUE;
	private boolean cachedCornerValid;

	/** The octants of each block of the cell, after a layer that stands for the blocks under it. */
	private final short[] shapes;
	private final double[] lowestDensities;
	/** The density at each octant of each block of the cell. */
	private final double[] samples;
	private final byte[] levels = new byte[16];
	/** The density up each corner of the cell's blocks, half a block apart, in the order x, z, y. */
	private double[] lines;
	private double[] previousLines;
	private final int lineLength;
	private boolean prevLinesValid;
	private int prevLineStartX;
	private int prevLineCellY;
	private int prevLineCellZ;
	private boolean cellRefined;
	/**
	 * Whether the cell is so far under the surface that it is only refined for its caves. Shapes are not spanned
	 * between corners there but found block by block, which takes little more than half the samples: under the
	 * ground there is far more to refine than on it, and no level ground for a seam to show on.
	 */
	private boolean cellDeep;

	private OctantFill(NoiseChunk chunk, Block base, boolean nether, NoiseChunk.CacheAllInCell finalDensity,
			TerrainSettings settings, long geologySeed, boolean beardifierEmpty) {
		this.base = base;
		this.nether = nether;
		this.superSmooth = settings.superSmooth();
		this.stepWidth = settings.stepWidth();
		// The corners of the lattice are heights, which roofs and walls have none of.
		this.lattice = superSmooth && !nether;
		// Quarter cells are centred an eighth of a block beyond the octants' samples.
		double margin = 0.125;
		this.first = lattice ? 0.25 : -0.25;
		this.marginXZ = lattice ? 0.25 : margin;
		this.marginBelow = lattice ? 0.5 : margin;
		this.marginAbove = lattice ? 0.25 : margin;
		// The uncached function: the cache only holds the whole-block samples.
		this.density = beardifierEmpty ? unwrapEmptyBeardifier(finalDensity.noiseFiller) : finalDensity.noiseFiller;
		this.compiled = CompiledCellDensity.compile(this.density);
		this.cellDensities = finalDensity.values;
		this.cellWidth = chunk.cellWidth();
		this.cellHeight = chunk.cellHeight();
		this.shapes = new short[cellWidth * cellWidth * (cellHeight + 1)];
		this.masks = new long[shapes.length];
		this.cliffsEnabled = settings.cliffs() && !nether;
		this.geologySeed = geologySeed;
		this.caves = settings.caves() && !nether && !isAlpineThinCrust(this.density) ? new CaveRelief() : null;
		this.lowestDensities = new double[shapes.length];
		this.samples = new double[shapes.length * 8];
		this.lineLength = cellHeight * 2 + LINE_BELOW + LINE_REACH;
		int linesSize = lattice ? (cellWidth + 1) * (cellWidth + 1) * lineLength : 0;
		this.lines = new double[linesSize];
		this.previousLines = new double[linesSize];
		this.columnHeights = ALPINE_CELL_HEIGHTS != null ? new double[cellWidth * cellWidth * 4] : null;
		this.cornerHeights = lattice && ALPINE_CORNER_HEIGHTS != null ? new double[(cellWidth + 1) * (cellWidth + 1)] : null;
	}

	private static double alpineColumnHeight(DensityFunction density, double x, double z) {
		if (ALPINE_COLUMN_HEIGHT == null) return Double.NaN;
		try {
			return (double) ALPINE_COLUMN_HEIGHT.invokeExact(density, x, z);
		} catch (Throwable ignored) {
			return Double.NaN;
		}
	}

	private static long alpineWorldId(DensityFunction density) {
		if (ALPINE_WORLD_ID == null) return 0L;
		try {
			return (long) ALPINE_WORLD_ID.invokeExact(density);
		} catch (Throwable ignored) {
			return 0L;
		}
	}

	private void initRelief() {
		reliefInitialized = true;
		DensityFunction reference = CliffDensity.reference(density, cellWidth, cellHeight);
		if (reference == null) return;
		CliffDensity.MutableBlockContext coarseCtx = new CliffDensity.MutableBlockContext();
		CliffDensity.MutablePosition refCtx = new CliffDensity.MutablePosition();
		// When density is a pure 2D Alpine freeride height field, cache (x, z) -> height across vertical CliffEnvelope samples.
		if (ALPINE_COLUMN_HEIGHT != null && isAlpineThinCrust(density)) {
			final int MASK = 8191;
			final int[] cx = new int[MASK + 1], cz = new int[MASK + 1];
			final double[] ch = new double[MASK + 1];
			final boolean[] cValid = new boolean[MASK + 1];
			final boolean refSame = reference == density || isAlpineThinCrust(reference);
			CliffEnvelope.Height2D height2D = (x, z) -> {
				int slot = (x * 73 ^ z * 179) & MASK;
				if (cValid[slot] && cx[slot] == x && cz[slot] == z) {
					return ch[slot];
				}
				double h = alpineColumnHeight(this.density, x, z);
				cx[slot] = x; cz[slot] = z; ch[slot] = h; cValid[slot] = true;
				return h;
			};
			CliffEnvelope coarseEnv = new CliffEnvelope((x, y, z) -> {
				double h = height2D.at(x, z);
				return Double.isFinite(h) ? (h - y) * 0.03125 : this.density.compute(coarseCtx.set(x, y, z));
			}, cellWidth, cellHeight);
			CliffEnvelope refEnv = new CliffEnvelope((x, y, z) -> {
				if (refSame) {
					double h = height2D.at(x, z);
					if (Double.isFinite(h)) {
						// MutablePosition floors (y - 0.5) to integer blockY = y - 1 because it does not implement AlpineSamplePosition.
						return (h - (y - 1)) * 0.03125;
					}
				}
				return reference.compute(refCtx.set(x, y - 0.5, z));
			}, 1, 1);
			if (refSame) {
				long wid = alpineWorldId(this.density);
				if (wid != 0L) {
					coarseEnv.withHeight2D(wid, height2D, 0.0);
					refEnv.withHeight2D(wid, height2D, 1.0);
				}
			}
			this.relief = new CliffRelief(geologySeed, null, coarseEnv, refEnv);
			this.cliffs = new boolean[shapes.length];
			return;
		}
		this.relief = new CliffRelief(geologySeed, null,
				new CliffEnvelope((x, y, z) -> this.density.compute(coarseCtx.set(x, y, z)), cellWidth, cellHeight),
				new CliffEnvelope((x, y, z) -> reference.compute(refCtx.set(x, y - 0.5, z)), 1, 1));
		this.cliffs = new boolean[shapes.length];
	}

	/**
	 * @param finalDensity the chunk's final density as it wrapped it
	 * @return null if the generator's default block has no octant variant
	 */
	@Nullable
	public static OctantFill create(NoiseChunk chunk, DensityFunction finalDensity, BlockState defaultBlock, long geologySeed) {
		Pending pending = defer(chunk, finalDensity, defaultBlock, geologySeed, false);
		return pending == null ? null : pending.create();
	}

	/** Captures generation settings now, but allocates refinement buffers only when terrain is filled. */
	@Nullable
	public static Pending defer(NoiseChunk chunk, DensityFunction finalDensity, BlockState defaultBlock, long geologySeed) {
		return defer(chunk, finalDensity, defaultBlock, geologySeed, false);
	}

	/** Captures generation settings now, but allocates refinement buffers only when terrain is filled. */
	@Nullable
	public static Pending defer(NoiseChunk chunk, DensityFunction finalDensity, BlockState defaultBlock, long geologySeed, boolean beardifierEmpty) {
		TerrainSettings settings = TerrainRecovery.settings();
		if (!settings.enabled() || !(finalDensity instanceof NoiseChunk.CacheAllInCell cache)) return null;
		Block base = defaultBlock.getBlock();
		boolean overworld = OctantBlocks.isTerrain(base), nether = !overworld && NetherTerrain.refines(settings, base);
		return overworld || nether ? new Pending(chunk, base, nether, cache, settings, geologySeed, beardifierEmpty) : null;
	}

	/** Also preserves the recovery thread's profile after its scope has ended. */
	public record Pending(NoiseChunk chunk, Block base, boolean nether, NoiseChunk.CacheAllInCell density,
			TerrainSettings settings, long geologySeed, boolean beardifierEmpty) {
		public OctantFill create() {
			return new OctantFill(chunk, base, nether, density, settings, geologySeed, beardifierEmpty);
		}
	}

	/** Exact precomputed occupancy, shared by generation and missing-data recovery. */
	public long quarterMask(int x, int y, int z) {
		return cellRefined ? masks[index(x, y, z)] : 0;
	}

	/**
	 * Samples the octants of the cell the chunk has just selected, unless the cell is plainly uniform.
	 *
	 * @param cellY the cell's place among the chunk's cells, as it was given to the chunk
	 */
	public void selectCell(NoiseChunk chunk, int cellY, int cellZ) {
		cellRefined = false;
		if (!hasSurface(chunk, cellY, cellZ)) {
			prevLinesValid = false;
			return;
		}
		boolean lattice = this.lattice && !cellDeep;
		int startX = chunk.cellStartBlockX, startY = chunk.cellStartBlockY, startZ = chunk.cellStartBlockZ;
		int layer = cellWidth * cellWidth;
		boolean reuseAbove = false;
		if (lattice) {
			reuseAbove = prevLinesValid && prevLineStartX == startX && prevLineCellZ == cellZ && prevLineCellY == cellY + 1;
			double[] tmp = previousLines;
			previousLines = lines;
			lines = tmp;
		}
		prevLinesValid = false;
		if (caves != null) {
			caves.surface(chunk.preliminarySurfaceLevel(startX, startZ), chunk.preliminarySurfaceLevel(startX + cellWidth, startZ),
					chunk.preliminarySurfaceLevel(startX, startZ + cellWidth), chunk.preliminarySurfaceLevel(startX + cellWidth, startZ + cellWidth), cellWidth);
		}
		if (cliffs != null) {
			Arrays.fill(cliffs, false);
		}
		boolean usedFast2D = false;
		if (columnHeights != null && caves == null) {
			if (cachedColX != startX || cachedColZ != startZ) {
				cachedColValid = fillAlpineCellHeights(this.density, startX, startZ, cellWidth, first, columnHeights);
				cachedColX = startX;
				cachedColZ = startZ;
			}
			if (cachedColValid) {
				boolean cornerOk = !lattice;
				if (lattice && cornerHeights != null) {
					if (cachedCornerX != startX || cachedCornerZ != startZ) {
						cachedCornerValid = fillAlpineCornerHeights(this.density, startX, startZ, cellWidth, cornerHeights);
						cachedCornerX = startX;
						cachedCornerZ = startZ;
					}
					if (cachedCornerValid) {
						int n = cellWidth + 1;
						int minLine = -LINE_BELOW, maxLine = lineLength - LINE_BELOW - 1;
						for (int x = 0; x < n; x++) {
							for (int z = 0; z < n; z++) {
								double ch = cornerHeights[x * n + z];
								int base = line(x, z);
								for (int yLine = minLine; yLine <= maxLine; yLine++) {
									lines[base + yLine] = (ch - (startY + yLine * 0.5 - 0.25)) * 0.03125;
								}
							}
						}
						prevLineStartX = startX;
						prevLineCellY = cellY;
						prevLineCellZ = cellZ;
						prevLinesValid = true;
						cornerOk = true;
					}
				}
				if (cornerOk) {
					int w2 = cellWidth * 2;
					int cn = cellWidth + 1;
					for (int bx = 0; bx < cellWidth; bx++) {
						int row0 = (bx * 2) * w2;
						int row1 = (bx * 2 + 1) * w2;
						for (int bz = 0; bz < cellWidth; bz++) {
							int iz0 = bz * 2;
							double h00 = columnHeights[row0 + iz0];
							double h01 = columnHeights[row0 + iz0 + 1];
							double h10 = columnHeights[row1 + iz0];
							double h11 = columnHeights[row1 + iz0 + 1];
							double minH = Math.min(Math.min(h00, h10), Math.min(h01, h11));
							double maxH = Math.max(Math.max(h00, h10), Math.max(h01, h11));
							double dx = (h10 + h11) - (h00 + h01);
							double dz = (h01 + h11) - (h00 + h10);
							double slope2 = dx * dx + dz * dz;
							boolean colSteep = cliffsEnabled && (slope2 > 6.25);
							double minB = minH, maxB = maxH;
							double margin = 0.6 + 0.5625 * (maxH - minH);
							double cliffMinY = Double.POSITIVE_INFINITY, cliffMaxY = Double.NEGATIVE_INFINITY;
							if (colSteep) {
								double meanH = 0.25 * (h00 + h10 + h01 + h11);
								double hypot = Math.sqrt(slope2);
								double spreadH = 0.5625 * (Math.abs(dx) + 1.0 + Math.abs(dz)) + 0.05;
								cliffMinY = meanH - (9.0 * hypot + spreadH);
								cliffMaxY = meanH + (0.75 * hypot + spreadH);
							}
							if (lattice) {
								double c00 = cornerHeights[bx * cn + bz];
								double c01 = cornerHeights[bx * cn + bz + 1];
								double c10 = cornerHeights[(bx + 1) * cn + bz];
								double c11 = cornerHeights[(bx + 1) * cn + bz + 1];
								minB = Math.min(minB, Math.min(Math.min(c00, c10), Math.min(c01, c11)));
								maxB = Math.max(maxB, Math.max(Math.max(c00, c10), Math.max(c01, c11)));
								margin += 2.6;
							}
							for (int by = 0; by < cellHeight; by++) {
								int index = ((by + 1) * cellWidth + bx) * cellWidth + bz;
								double wy = startY + by;
								boolean maybeCliff = colSteep && wy >= cliffMinY && wy <= cliffMaxY;
								if (!maybeCliff) {
									if (wy + margin < minB) {
										masks[index] = QuarterMask.FULL;
										lowestDensities[index] = 1.0;
										continue;
									}
									if (wy - margin > maxB) {
										masks[index] = 0L;
										lowestDensities[index] = (minH - (wy + 0.25)) * 0.03125;
										continue;
									}
								}
								double wy0 = wy - 0.25, wy1 = wy + 0.25;
								double s0 = (h00 - wy0) * 0.03125, s1 = (h10 - wy0) * 0.03125;
								double s2 = (h00 - wy1) * 0.03125, s3 = (h10 - wy1) * 0.03125;
								double s4 = (h01 - wy0) * 0.03125, s5 = (h11 - wy0) * 0.03125;
								double s6 = (h01 - wy1) * 0.03125, s7 = (h11 - wy1) * 0.03125;
								int off = index * 8;
								samples[off] = s0; samples[off + 1] = s1; samples[off + 2] = s2; samples[off + 3] = s3;
								samples[off + 4] = s4; samples[off + 5] = s5; samples[off + 6] = s6; samples[off + 7] = s7;
								int shape = (s0 > 0 ? 1 : 0) | (s1 > 0 ? 2 : 0) | (s2 > 0 ? 4 : 0) | (s3 > 0 ? 8 : 0)
										| (s4 > 0 ? 16 : 0) | (s5 > 0 ? 32 : 0) | (s6 > 0 ? 64 : 0) | (s7 > 0 ? 128 : 0);
								shapes[index] = (short) shape;
								double lo = Math.min(Math.min(s2, s3), Math.min(s6, s7));
								lowestDensities[index] = lo;
								double reach = superSmooth || nether ? Double.POSITIVE_INFINITY : slope(index) * stepWidth / 2;
								int mask = levelOut(index, shape, reach);
								if (maybeCliff && CliffRelief.reaches(samples, off)) {
									if (!reliefInitialized) {
										initRelief();
									}
									if (relief != null) {
										masks[index] = cliff(index, startX, startY, startZ);
									} else {
										masks[index] = exactQuarterMask(index, mask, reach);
									}
								} else {
									masks[index] = exactQuarterMask(index, mask, reach);
								}
								lowestDensities[index] = Math.min(lowestDensities[index], QuarterColumns.lowestDensity(samples, off));
							}
						}
					}
					usedFast2D = true;
				}
			}
		}
		if (!usedFast2D) {
			Arrays.fill(shapes, (short) 0);
			Arrays.fill(lowestDensities, Double.POSITIVE_INFINITY);
			CompiledCellDensity comp = this.compiled;
			if (comp != null) {
				if (cellY > 0) {
					comp.loadSlice(cellY - 1, cellZ);
					comp.sampleOctantLayers(startY - cellHeight, cellWidth, cellHeight, first,
							0, 0, cellHeight * 2, shapes, samples, lowestDensities);
					if (lattice) {
						comp.sampleLineRange(startY - cellHeight, cellWidth, cellHeight, lineLength, LINE_BELOW,
								-LINE_BELOW, 0, cellHeight * 2, lines);
					}
				}
				comp.loadSlice(cellY, cellZ);
				comp.sampleOctantLayers(startY, cellWidth, cellHeight, first,
						cellY > 0 ? 1 : 0, cellHeight * 2 - 1, 0, shapes, samples, lowestDensities);
				if (lattice) {
					int startYLine = cellY > 0 ? 1 : -LINE_BELOW;
					int endYLine = cellHeight * 2;
					if (reuseAbove) {
						int prevZeroY = endYLine - LINE_BELOW;
						int reuseStartY = Math.max(startYLine, prevZeroY);
						if (startYLine < reuseStartY) {
							comp.sampleLineRange(startY, cellWidth, cellHeight, lineLength, LINE_BELOW,
									startYLine, reuseStartY - 1, 0, lines);
						}
						copyPreviousLines(prevZeroY, reuseStartY, endYLine);
						if (cellY + 1 < chunk.cellCountY && solidAtTop()) {
							copyPreviousLines(prevZeroY, endYLine + 1, lineLength - LINE_BELOW - 1);
						} else {
							comp.sampleLineRange(startY, cellWidth, cellHeight, lineLength, LINE_BELOW,
									endYLine + 1, lineLength - LINE_BELOW - 1, 0, lines);
						}
					} else {
						comp.sampleLineRange(startY, cellWidth, cellHeight, lineLength, LINE_BELOW,
								startYLine, endYLine, 0, lines);
						if (cellY + 1 < chunk.cellCountY && solidAtTop()) {
							comp.loadSlice(cellY + 1, cellZ);
							comp.sampleLineRange(startY + cellHeight, cellWidth, cellHeight, lineLength, LINE_BELOW,
									endYLine + 1, lineLength - LINE_BELOW - 1, -endYLine, lines);
						} else {
							comp.sampleLineRange(startY, cellWidth, cellHeight, lineLength, LINE_BELOW,
									endYLine + 1, lineLength - LINE_BELOW - 1, 0, lines);
						}
					}
					prevLineStartX = startX;
					prevLineCellY = cellY;
					prevLineCellZ = cellZ;
					prevLinesValid = true;
				}
			} else {
				OctantNoiseChunk noiseAccess = (OctantNoiseChunk) chunk;
				if (cellY > 0) {
					// The lowest samples lie a quarter block under the cell, where the density is the cell below's to say.
					// It changes more quickly with height in some cells than in others, so carrying this cell's on
					// downwards can put ground under it that the cell below turns out not to have.
					noiseAccess.microvoxel$selectInterpolators(cellY - 1, cellZ);
					sampleY(chunk, startY - cellHeight, cellHeight * 2, 0);
					sampleLayer(chunk, startX, startZ, 0);
					if (lattice) {
						sampleLines(chunk, startX, startY - cellHeight, startZ, -LINE_BELOW, 0, cellHeight * 2);
					}
					noiseAccess.microvoxel$selectInterpolators(cellY, cellZ);
				}
				for (int y = cellY > 0 ? 1 : 0; y < cellHeight * 2; y++) {
					sampleY(chunk, startY, y, 0);
					sampleLayer(chunk, startX, startZ, y);
				}
				if (lattice) {
					int startYLine = cellY > 0 ? 1 : -LINE_BELOW;
					int endYLine = cellHeight * 2;
					if (reuseAbove) {
						int prevZeroY = endYLine - LINE_BELOW;
						int reuseStartY = Math.max(startYLine, prevZeroY);
						if (startYLine < reuseStartY) {
							sampleLines(chunk, startX, startY, startZ, startYLine, reuseStartY - 1, 0);
						}
						copyPreviousLines(prevZeroY, reuseStartY, endYLine);
						if (cellY + 1 < chunk.cellCountY && solidAtTop()) {
							copyPreviousLines(prevZeroY, endYLine + 1, lineLength - LINE_BELOW - 1);
						} else {
							sampleLines(chunk, startX, startY, startZ, endYLine + 1, lineLength - LINE_BELOW - 1, 0);
						}
					} else {
						sampleLines(chunk, startX, startY, startZ, startYLine, endYLine, 0);
						if (cellY + 1 < chunk.cellCountY && solidAtTop()) {
							// Only ground that goes on above the cell has its surface there.
							noiseAccess.microvoxel$selectInterpolators(cellY + 1, cellZ);
							sampleLines(chunk, startX, startY + cellHeight, startZ, endYLine + 1, lineLength - LINE_BELOW - 1, -endYLine);
							noiseAccess.microvoxel$selectInterpolators(cellY, cellZ);
						} else {
							sampleLines(chunk, startX, startY, startZ, endYLine + 1, lineLength - LINE_BELOW - 1, 0);
						}
					}
					prevLineStartX = startX;
					prevLineCellY = cellY;
					prevLineCellZ = cellZ;
					prevLinesValid = true;
				}
			}
			for (int index = layer; index < shapes.length; index++) {
				// The surface rises by its slope for every block across, so within half the strip's width of a step
				// it is this close to the height at which vanilla's answer changes.
				double reach = superSmooth || nether ? Double.POSITIVE_INFINITY : slope(index) * stepWidth / 2;
				int mask = levelOut(index, shapes[index], reach);
				if (cliffsEnabled && CliffRelief.reaches(samples, index * 8)) {
					if (!reliefInitialized) {
						initRelief();
					}
					if (relief != null) {
						masks[index] = cliff(index, startX, startY, startZ);
					} else if (caves == null || !cave(index, startX, startY, startZ)) {
						masks[index] = exactQuarterMask(index, mask, reach);
					}
				} else if (caves == null || !cave(index, startX, startY, startZ)) {
					masks[index] = exactQuarterMask(index, mask, reach);
				}
				lowestDensities[index] = Math.min(lowestDensities[index], QuarterColumns.lowestDensity(samples, index * 8));
			}
		}
		cellRefined = true;
	}

	/** Shared corner heights have no catalog or steepness restriction. Overhangs retain volume occupancy. */
	private long exactQuarterMask(int index, int halfMask, double reach) {
		if (lattice && !cellDeep && OctantMask.isHeightField(halfMask)) {
			int y = index / (cellWidth * cellWidth) - 1, x = index / cellWidth % cellWidth, z = index % cellWidth;
			int h00 = corner(x, y, z), h10 = corner(x + 1, y, z), h01 = corner(x, y, z + 1), h11 = corner(x + 1, y, z + 1);
			if (finiteCorner(h00) && finiteCorner(h10) && finiteCorner(h01) && finiteCorner(h11)) {
				long mask = QuarterMask.fromCorners(h00, h10, h01, h11);
				if (mask != QuarterMask.FULL && lowestDensities[index] > 0) {
					lowestDensities[index] = 0;
				}
				return mask;
			}
		}
		// Roofs and walls are not columns from the ground up: the nether's blocks are what the density has in them.
		if (!nether && QuarterColumns.ofDensity(samples, index * 8, QuarterColumns.scale(reach), levels)) {
			return QuarterMask.fromColumns(levels);
		}
		return QuarterColumns.occupancy(samples, index * 8);
	}

	/** The rock that a block on a steep face is left with. */
	private long cliff(int index, int startX, int startY, int startZ) {
		// The density is spanned between the same values all through the cell, so its blocks know of each other's.
		int x = index / cellWidth % cellWidth, z = index % cellWidth;
		long mask = relief.mask(samples, index * 8, startX + x, startY + index / (cellWidth * cellWidth) - 1, startZ + z, x, cellWidth - 1 - x, z,
				cellWidth - 1 - z);
		cliffs[index] = CliffSurface.bare(samples, index * 8, mask);
		if (mask != QuarterMask.FULL && lowestDensities[index] > 0) {
			// Every octant is solid, but the face is cut back into the block. What fills that is found as for open space.
			lowestDensities[index] = 0;
		}
		return mask;
	}

	/**
	 * Has a block the rock that the uneven floor or roof of a cave leaves it.
	 *
	 * @return whether it is at one; it is left as it was otherwise
	 */
	private boolean cave(int index, int startX, int startY, int startZ) {
		int x = index / cellWidth % cellWidth, y = index / (cellWidth * cellWidth) - 1, z = index % cellWidth;
		if (!caves.reaches(samples, index * 8, startY + y)) {
			return false;
		}
		// The cell's lowest blocks have their lower samples from the cell below, and so neither know of the
		// blocks over them nor are known of by those. The others are spanned between the same values.
		long mask = caves.mask(samples, index * 8, startX + x, startY + y, startZ + z, x, z, y > 0 ? (y - 1) * 4 : 0,
				y > 0 ? (cellHeight - 1 - y) * 4 : 0);
		if (!caves.touched()) {
			return false;
		}
		masks[index] = mask;
		if (mask != QuarterMask.FULL && lowestDensities[index] > 0) {
			// As for a cliff that is cut back into the block.
			lowestDensities[index] = 0;
		}
		return true;
	}

	private static boolean finiteCorner(int height) {
		return height != OVERHUNG && height != HIGH && height != LOW;
	}

	/** Whether the cell the chunk has selected may have a surface in it that is near enough the top to refine. */
	private boolean hasSurface(NoiseChunk chunk, int cellY, int cellZ) {
		int startX = chunk.cellStartBlockX, startY = chunk.cellStartBlockY, startZ = chunk.cellStartBlockZ;
		int surface = nether ? 0 : chunk.preliminarySurfaceLevel(startX, startZ);
		if (cliffsEnabled) {
			// The foot of a cliff is far under its top, which may be all that the cell's first corner has over it.
			surface = Math.min(Math.min(surface, chunk.preliminarySurfaceLevel(startX + cellWidth, startZ)),
					Math.min(chunk.preliminarySurfaceLevel(startX, startZ + cellWidth), chunk.preliminarySurfaceLevel(startX + cellWidth, startZ + cellWidth)));
		}
		// The nether's surface is everywhere, so no cell is too deep under it.
		cellDeep = !nether && startY + cellHeight <= surface - DEPTH_BELOW_SURFACE;
		if (cellDeep && caves == null) {
			return false;
		}
		boolean solid = false, open = false;
		for (double value : cellDensities) {
			if (value > 0) {
				solid = true;
			} else {
				open = true;
			}
		}
		if (solid == open) {
			return true;
		}
		// Every block agrees. Interpolated density is most extreme at the corners of the sampled region, so if
		// those agree as well there is no surface in this cell. A cliff next to the cell may still be brought
		// out into it or cut back into it, so then it is looked for as far beyond the cell as that goes unless
		// the cell's own corner gradients prove no block inside it can ever reach CliffRelief.GENTLE.
		CompiledCellDensity comp = this.compiled;
		if (comp != null) {
			comp.loadSlice(cellY, cellZ);
			boolean needCliffMargin = cliffsEnabled && !comp.isProvablyNonSteep(cellWidth, cellHeight, first);
			double marginXZ = this.marginXZ + (!needCliffMargin ? 0.0 : solid ? CliffWall.CUT : CliffRelief.REACH);
			int lastXZ = cellWidth * 2 - 1, lastY = cellHeight * 2 - 1;
			double invW = 1.0 / cellWidth, invH = 1.0 / cellHeight;
			double qx0 = (first - marginXZ) * invW;
			double qx1 = (lastXZ * 0.5 + first + marginXZ) * invW;
			double qy0 = (-0.25 - marginBelow) * invH;
			double qy1 = (lastY * 0.5 - 0.25 + marginAbove) * invH;
			int by0 = startY, by1 = startY + (lastY >> 1);
			for (int yi = 0; yi < 2; yi++) {
				double qy = yi == 0 ? qy0 : qy1;
				int by = yi == 0 ? by0 : by1;
				for (int xi = 0; xi < 2; xi++) {
					double qx = xi == 0 ? qx0 : qx1;
					if (comp.eval(qx, qy, qx0, by) > 0 != solid || comp.eval(qx, qy, qx1, by) > 0 != solid) {
						return true;
					}
				}
			}
			return false;
		}
		double marginXZ = this.marginXZ + (!cliffsEnabled ? 0 : solid ? CliffWall.CUT : CliffRelief.REACH);
		int lastXZ = cellWidth * 2 - 1, lastY = cellHeight * 2 - 1;
		for (int yi = 0; yi < 2; yi++) {
			sampleY(chunk, startY, yi == 0 ? 0 : lastY, yi == 0 ? -marginBelow : marginAbove);
			for (int xi = 0; xi < 2; xi++) {
				sampleX(chunk, startX, xi == 0 ? 0 : lastXZ, xi == 0 ? -marginXZ : marginXZ);
				for (int zi = 0; zi < 2; zi++) {
					sampleZ(chunk, startZ, zi == 0 ? 0 : lastXZ, zi == 0 ? -marginXZ : marginXZ);
					if (density.compute(chunk) > 0 != solid) {
						return true;
					}
				}
			}
		}
		return false;
	}

	/** Samples the octants at one height, which the chunk has been moved to. */
	private void sampleLayer(NoiseChunk chunk, int startX, int startZ, int y) {
		for (int x = 0; x < cellWidth * 2; x++) {
			sampleX(chunk, startX, x, 0);
			for (int z = 0; z < cellWidth * 2; z++) {
				sampleZ(chunk, startZ, z, 0);
				double value = density.compute(chunk);
				int index = index(x >> 1, y >> 1, z >> 1);
				int bit = OctantMask.bit(x & 1, y & 1, z & 1);
				if (value > 0) {
					shapes[index] |= (short) (1 << bit);
				}
				samples[index * 8 + bit] = value;
				lowestDensities[index] = Math.min(lowestDensities[index], value);
			}
		}
	}

	/** How many blocks the surface through a block rises for every block across. */
	private double slope(int index) {
		double alongX = 0, alongY = 0, alongZ = 0;
		for (int bit = 0; bit < 8; bit++) {
			double value = samples[index * 8 + bit];
			alongX += OctantMask.octantX(bit) == 0 ? -value : value;
			alongY += OctantMask.octantY(bit) == 0 ? -value : value;
			alongZ += OctantMask.octantZ(bit) == 0 ? -value : value;
		}
		return Math.sqrt(alongX * alongX + alongZ * alongZ) / Math.abs(alongY);
	}

	/**
	 * Makes the half-height parts of a block whole or empty, as vanilla would have them, unless they are close
	 * to where vanilla's answer changes.
	 */
	private int levelOut(int index, int mask, double reach) {
		// The two samples of a column are a quarter block either side of the height at which vanilla's answer
		// changes, so a surface between them is never further from it. This also passes over walls, where the
		// density does not change with y.
		if (mask == 0 || mask == OctantMask.FULL || !(reach < 0.25)) {
			return mask;
		}
		for (int column = 0; column < 4; column++) {
			int lowBit = OctantMask.bit(column & 1, 0, column >> 1), highBit = OctantMask.bit(column & 1, 1, column >> 1);
			double low = samples[index * 8 + lowBit], high = samples[index * 8 + highBit];
			if (low > 0 == high > 0) {
				continue;
			}
			double surface = 0.5 * low / (low - high) - 0.25;
			if (Math.abs(surface) <= reach) {
				continue;
			}
			// Density is interpolated linearly, so the mean is what vanilla's own sample would be here.
			if (low + high > 0) {
				mask |= 1 << lowBit | 1 << highBit;
			} else {
				mask &= ~(1 << lowBit | 1 << highBit);
			}
		}
		return mask;
	}

	/**
	 * Samples the density up the corners of the cell's blocks, in the cell that the chunk has selected.
	 *
	 * @param startY that cell's
	 * @param from   the first sample to take and {@code to} the last, counted like the octants' from the bottom of
	 *               the cell that is being refined
	 * @param shift  what to add to those to count from the bottom of the selected cell instead
	 */
	private void sampleLines(NoiseChunk chunk, int startX, int startY, int startZ, int from, int to, int shift) {
		for (int y = from; y <= to; y++) {
			sampleY(chunk, startY, y + shift, 0);
			for (int x = 0; x <= cellWidth; x++) {
				// The last corners are the next cell's first blocks', and are to be the same from there.
				chunk.updateForX(startX + x, (double) x / cellWidth);
				for (int z = 0; z <= cellWidth; z++) {
					chunk.updateForZ(startZ + z, (double) z / cellWidth);
					lines[line(x, z) + y] = density.compute(chunk);
				}
			}
		}
	}

	private void copyPreviousLines(int prevZeroY, int fromY, int toY) {
		int count = toY - fromY + 1;
		if (count <= 0) {
			return;
		}
		int corners = (cellWidth + 1) * (cellWidth + 1);
		int dstStart = LINE_BELOW + fromY;
		int srcStart = fromY - prevZeroY;
		for (int c = 0; c < corners; c++) {
			int base = c * lineLength;
			System.arraycopy(previousLines, base + srcStart, lines, base + dstStart, count);
		}
	}

	/** Where the sample of a corner is that is level with the cell's first octants; the others follow upwards. */
	private int line(int x, int z) {
		return (x * (cellWidth + 1) + z) * lineLength + LINE_BELOW;
	}

	/** Whether there is ground at any corner as far up as the cell's samples go. */
	private boolean solidAtTop() {
		for (int line = LINE_BELOW + cellHeight * 2; line < lines.length; line += lineLength) {
			if (lines[line] > 0) {
				return true;
			}
		}
		return false;
	}

	/**
	 * How high the surface is above the bottom of a block at one of its corners, in quarters of a block: the
	 * surface that is reached from the block by going up through ground or down through open space.
	 *
	 * <p>Whichever block asks, it is the same place that is rounded, so that the blocks around a corner and
	 * those on top of one another agree about it.
	 */
	private int corner(int x, int y, int z) {
		int low = line(x, z) + y * 2;
		if (lines[low] > 0) {
			for (int sample = low; sample <= low + LINE_REACH; sample++) {
				if (!(lines[sample + 1] > 0)) {
					return surface(sample, low);
				}
			}
			return HIGH;
		}
		if (lines[low + 1] > 0) {
			return OVERHUNG;
		}
		for (int sample = low - 1; sample >= low - LINE_REACH; sample--) {
			if (lines[sample] > 0) {
				return surface(sample, low);
			}
		}
		return LOW;
	}

	/**
	 * @param sample the highest of a corner's samples that is in the ground
	 * @param low    the lower of the block's own two, which is a quarter of a block above its bottom
	 */
	private int surface(int sample, int low) {
		// Density is taken to change evenly between samples, which are two quarters apart.
		double above = lines[sample] / (lines[sample] - lines[sample + 1]);
		return (sample - low) * 2 + 1 + (int) Math.floor(above * 2 + 0.5);
	}

	// Half-block sample n along an axis belongs to block n / 2 of the cell and sits a quarter block before or
	// after that block's own sample; with shapes spanned between corners, a quarter and three quarters after it
	// along x and z. The chunk's block position stays that of the owning block.

	private void sampleY(NoiseChunk chunk, int startY, int sample, double shift) {
		chunk.updateForY(startY + (sample >> 1), (sample * 0.5 - 0.25 + shift) / cellHeight);
	}

	private void sampleX(NoiseChunk chunk, int startX, int sample, double shift) {
		chunk.updateForX(startX + (sample >> 1), (sample * 0.5 + first + shift) / cellWidth);
	}

	private void sampleZ(NoiseChunk chunk, int startZ, int sample, double shift) {
		chunk.updateForZ(startZ + (sample >> 1), (sample * 0.5 + first + shift) / cellWidth);
	}

	/** Blocks are held from the layer under the cell upwards, that layer being y = -1. */
	private int index(int x, int y, int z) {
		return ((y + 1) * cellWidth + x) * cellWidth + z;
	}

	/**
	 * Replaces the state vanilla chose for the chunk's current block with one that follows the sampled shape.
	 * As in vanilla, null stands for the generator's default block.
	 */
	@Nullable
	public BlockState refine(NoiseChunk chunk, @Nullable BlockState vanilla, ChunkAccess owner) {
		if (!cellRefined) {
			return vanilla;
		}
		boolean vanillaSolid = vanilla == null;
		if (!vanillaSolid && !vanilla.isAir() && vanilla.getFluidState().isEmpty()) {
			// Ore veins stay whole blocks.
			return vanilla;
		}
		int index = index(chunk.inCellX, chunk.inCellY, chunk.inCellZ);
		long mask = masks[index];
		if (cliffs != null && cliffs[index]) {
			((CliffFaces) owner).microvoxel$cliffFace(chunk.cellStartBlockX + chunk.inCellX, chunk.cellStartBlockY + chunk.inCellY,
					chunk.cellStartBlockZ + chunk.inCellZ);
		}
		if (mask == QuarterMask.FULL) {
			return null;
		}

		// What fills the space the shape leaves open: vanilla's answer if it had the block open, otherwise the
		// aquifer's answer for the most open sample.
		BlockState open = vanillaSolid ? chunk.aquifer().computeSubstance(chunk, lowestDensities[index]) : vanilla;
		if (open == null) {
			// The aquifer keeps this spot solid as a barrier between fluids.
			return null;
		}
		if (mask == 0) {
			return open;
		}
		boolean lava = open.is(Blocks.LAVA);
		if (lava && !nether) {
			// Octants cannot hold lava: leave the block whole or molten, as vanilla has it.
			return vanilla;
		}
		TerrainStorage.set(owner, chunk.cellStartBlockX + chunk.inCellX, chunk.cellStartBlockY + chunk.inCellY,
				chunk.cellStartBlockZ + chunk.inCellZ, mask);
		TerrainCarrierBlock carrier = OctantBlocks.carrierOf(base);
		if (lava) {
			return carrier.lava(true);
		}
		if (open.is(Blocks.WATER)) {
			int wl = open.hasProperty(LiquidBlock.LEVEL) ? open.getValue(LiquidBlock.LEVEL) : 0;
			return wl >= 1 && wl <= 7 ? carrier.water(wl) : carrier.state(true);
		}
		return carrier.state(false);
	}

}
