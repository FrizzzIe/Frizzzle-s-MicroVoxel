package dev.microvoxel.worldgen;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import dev.microvoxel.mixin.ClampAccessor;
import dev.microvoxel.mixin.MappedAccessor;
import dev.microvoxel.mixin.NoiseInterpolatorAccessor;
import dev.microvoxel.mixin.RangeChoiceAccessor;
import dev.microvoxel.mixin.YClampedGradientAccessor;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.NoiseChunk;
import org.jetbrains.annotations.Nullable;

/**
 * Cell-native compiled evaluator for {@link OctantFill}'s density graph.
 *
 * <p>In Vanilla Overworld, Nether, End, and standard datapack worldgen, {@code finalDensity} above the
 * {@link NoiseChunk.NoiseInterpolator} leaves is a small pure DAG of algebraic/range operations. Compiling it once
 * per {@link OctantFill} lets {@code selectCell} read the 8 corner values directly from each referenced interpolator's
 * {@code slice0}/{@code slice1} (including {@code cellY - 1} and {@code cellY + 1}) with:
 * <ul>
 *   <li>Zero {@code NoiseChunk.updateForY/X/Z} calls and zero updates to unrelated aquifer/vein interpolators.</li>
 *   <li>Per-cell collapse to an exact register-only {@code squeeze(scale * trilinear)} kernel whenever noodle-cave
 *       {@code RangeChoice} guards are provably constant across the cell (~97% of Overworld, 100% of Nether/End).</li>
 *   <li>Exact corner-gradient non-steepness proof so flat cells skip the ±6-block {@code CliffWall.CUT} probe margin.</li>
 *   <li>Compact lazy short-circuiting bytecode evaluation for cells where noodle caves or custom DAG ops are active.</li>
 * </ul>
 */
public final class CompiledCellDensity {
	private static final int OP_CONST = 0;
	private static final int OP_INTERP = 1;
	private static final int OP_ADD = 2;
	private static final int OP_MUL = 3;
	private static final int OP_MIN = 4;
	private static final int OP_MAX = 5;
	private static final int OP_ADD_C = 6;
	private static final int OP_MUL_C = 7;
	private static final int OP_ABS = 8;
	private static final int OP_SQUARE = 9;
	private static final int OP_CUBE = 10;
	private static final int OP_HALF_NEG = 11;
	private static final int OP_QUARTER_NEG = 12;
	private static final int OP_SQUEEZE = 13;
	private static final int OP_CLAMP = 14;
	private static final int OP_MAPPED_FALLBACK = 15;
	private static final int OP_Y_GRAD = 16;
	private static final int OP_BRANCH_RANGE = 17; // if !(minInc <= reg[a] < maxExc) jump to b
	private static final int OP_JUMP = 18;         // unconditional jump to a
	private static final int OP_COPY = 19;         // reg[dst] = reg[a]

	private static final KeyDispatchDataCodec<? extends DensityFunction> CACHE_ONCE_CODEC =
			DensityFunctions.cacheOnce(DensityFunctions.zero()).codec();

	private final NoiseInterpolatorAccessor[] interps;
	/** Packed 8 corners per interpolator: [interpIdx * 8 + c], c order: 000,100,010,110,001,101,011,111. */
	private final double[] corners;
	private final double[] regs;

	// Bytecode streams (fixed 4-word stride per instruction? Keep parallel arrays for zero boxing & tight caches).
	private final int[] op;
	private final int[] dst;
	private final int[] argA;
	private final int[] argB;
	private final double[] valA;
	private final double[] valB;
	private final MappedAccessor[] mappedFallbacks;
	private final int rootReg;

	// Optional fast-path descriptor for squeeze(scale * interp[pureInterp]) guarded by 0 or 1 RangeChoice (noodle).
	private final boolean hasPurePattern;
	private final int pureInterp;
	private final double pureScale;
	private final boolean pureSqueeze;
	private final int guardInterp; // -1 if unconditional (Nether/End)
	private final double guardMinInc;
	private final double guardMaxExc;
	// Optional Overworld noodle branch: add(thick, mul(ridgeScale, max(abs(ridgeA), abs(ridgeB))))
	private final boolean hasNoodleDetail;
	private final int noodleThickInterp;
	private final int noodleRidgeAInterp;
	private final int noodleRidgeBInterp;
	private final double noodleRidgeScale;

	private CompiledCellDensity(
			NoiseInterpolatorAccessor[] interps, int regCount, int rootReg,
			int[] op, int[] dst, int[] argA, int[] argB, double[] valA, double[] valB,
			MappedAccessor[] mappedFallbacks,
			boolean hasPurePattern, int pureInterp, double pureScale, boolean pureSqueeze,
			int guardInterp, double guardMinInc, double guardMaxExc,
			boolean hasNoodleDetail, int noodleThickInterp, int noodleRidgeAInterp, int noodleRidgeBInterp,
			double noodleRidgeScale) {
		this.interps = interps;
		this.corners = new double[interps.length * 8];
		this.regs = new double[regCount];
		this.rootReg = rootReg;
		this.op = op;
		this.dst = dst;
		this.argA = argA;
		this.argB = argB;
		this.valA = valA;
		this.valB = valB;
		this.mappedFallbacks = mappedFallbacks;
		this.hasPurePattern = hasPurePattern;
		this.pureInterp = pureInterp;
		this.pureScale = pureScale;
		this.pureSqueeze = pureSqueeze;
		this.guardInterp = guardInterp;
		this.guardMinInc = guardMinInc;
		this.guardMaxExc = guardMaxExc;
		this.hasNoodleDetail = hasNoodleDetail;
		this.noodleThickInterp = noodleThickInterp;
		this.noodleRidgeAInterp = noodleRidgeAInterp;
		this.noodleRidgeBInterp = noodleRidgeBInterp;
		this.noodleRidgeScale = noodleRidgeScale;
	}

	/**
	 * Attempts to compile {@code root} into a cell-native evaluator.
	 * Returns {@code null} if {@code root} contains any unsupported custom {@link DensityFunction} node.
	 */
	@Nullable
	public static CompiledCellDensity compile(DensityFunction root) {
		Compiler c = new Compiler();
		int rootReg = c.compileNode(root, new IdentityHashMap<>());
		if (rootReg < 0 || c.interps.isEmpty()) {
			return null;
		}
		return c.build(root, rootReg);
	}

	/** Loads the 8 corners of every referenced interpolator for {@code (cellY, cellZ)} from {@code slice0}/{@code slice1}. */
	public void loadSlice(int cellY, int cellZ) {
		for (int i = 0; i < interps.length; i++) {
			NoiseInterpolatorAccessor ni = interps[i];
			double[][] s0 = ni.microvoxel$slice0();
			double[][] s1 = ni.microvoxel$slice1();
			double[] s0z0 = s0[cellZ], s0z1 = s0[cellZ + 1];
			double[] s1z0 = s1[cellZ], s1z1 = s1[cellZ + 1];
			int base = i << 3;
			corners[base]     = s0z0[cellY];     // 000
			corners[base + 1] = s1z0[cellY];     // 100
			corners[base + 2] = s0z0[cellY + 1]; // 010
			corners[base + 3] = s1z0[cellY + 1]; // 110
			corners[base + 4] = s0z1[cellY];     // 001
			corners[base + 5] = s1z1[cellY];     // 101
			corners[base + 6] = s0z1[cellY + 1]; // 011
			corners[base + 7] = s1z1[cellY + 1]; // 111
		}
	}

	/**
	 * Returns {@code true} if the currently loaded slice provably collapses to {@code squeeze(pureScale * trilinear)}
	 * across the entire fractional box {@code [qxMin..qxMax] x [qyMin..qyMax] x [qzMin..qzMax]}.
	 */
	public boolean isPureOnBox(double qxMin, double qxMax, double qyMin, double qyMax, double qzMin, double qzMax) {
		if (!hasPurePattern) return false;
		if (guardInterp < 0) return true;
		int base = guardInterp << 3;
		double c000 = corners[base],     c100 = corners[base + 1];
		double c010 = corners[base + 2], c110 = corners[base + 3];
		double c001 = corners[base + 4], c101 = corners[base + 5];
		double c011 = corners[base + 6], c111 = corners[base + 7];
		// Fast check when box is within [0, 1]^3: convex hull of 8 corners bounds all interior points!
		if (qxMin >= 0.0 && qxMax <= 1.0 && qyMin >= 0.0 && qyMax <= 1.0 && qzMin >= 0.0 && qzMax <= 1.0) {
			double lo = Math.min(Math.min(Math.min(c000, c100), Math.min(c010, c110)),
					Math.min(Math.min(c001, c101), Math.min(c011, c111)));
			double hi = Math.max(Math.max(Math.max(c000, c100), Math.max(c010, c110)),
					Math.max(Math.max(c001, c101), Math.max(c011, c111)));
			if (lo >= guardMinInc && hi < guardMaxExc) {
				return true;
			}
			if (hasNoodleDetail) {
				double minNoodle = noodleLowerBoundUnitBox();
				double maxPure = pureUpperBoundUnitBox();
				return minNoodle > maxPure + 1.0E-12;
			}
			return false;
		}
		// General multilinear box extrema occur at the 8 vertices of the box.
		for (int yi = 0; yi < 2; yi++) {
			double qy = yi == 0 ? qyMin : qyMax;
			double xz00 = c000 + qy * (c010 - c000);
			double xz10 = c100 + qy * (c110 - c100);
			double xz01 = c001 + qy * (c011 - c001);
			double xz11 = c101 + qy * (c111 - c101);
			for (int xi = 0; xi < 2; xi++) {
				double qx = xi == 0 ? qxMin : qxMax;
				double z0 = xz00 + qx * (xz10 - xz00);
				double z1 = xz01 + qx * (xz11 - xz01);
				double v0 = z0 + qzMin * (z1 - z0);
				double v1 = z0 + qzMax * (z1 - z0);
				if (!(v0 >= guardMinInc && v0 < guardMaxExc && v1 >= guardMinInc && v1 < guardMaxExc)) {
					return false;
				}
			}
		}
		return true;
	}

	/**
	 * Returns {@code true} if the compiled density is strictly {@code > 0.0} everywhere inside the unit cell
	 * {@code [0, 1]^3} (convex hull of corners strictly positive, and noodle cave either off or strictly positive).
	 */
	public boolean isStrictlyPositiveUnitCell() {
		if (!hasPurePattern) return false;
		int base = pureInterp << 3;
		if (!(corners[base] > 0.0 && corners[base + 1] > 0.0 && corners[base + 2] > 0.0 && corners[base + 3] > 0.0
				&& corners[base + 4] > 0.0 && corners[base + 5] > 0.0 && corners[base + 6] > 0.0 && corners[base + 7] > 0.0)) {
			return false;
		}
		if (guardInterp < 0) return true;
		int gb = guardInterp << 3;
		double lo = Math.min(Math.min(Math.min(corners[gb], corners[gb + 1]), Math.min(corners[gb + 2], corners[gb + 3])),
				Math.min(Math.min(corners[gb + 4], corners[gb + 5]), Math.min(corners[gb + 6], corners[gb + 7])));
		double hi = Math.max(Math.max(Math.max(corners[gb], corners[gb + 1]), Math.max(corners[gb + 2], corners[gb + 3])),
				Math.max(Math.max(corners[gb + 4], corners[gb + 5]), Math.max(corners[gb + 6], corners[gb + 7])));
		if (lo >= guardMinInc && hi < guardMaxExc) {
			return true;
		}
		return hasNoodleDetail && noodleLowerBoundUnitBox() > 0.0;
	}

	private double minAbsUnitBox(int interpIdx) {
		int b = interpIdx << 3;
		double c0 = corners[b], c1 = corners[b + 1], c2 = corners[b + 2], c3 = corners[b + 3];
		double c4 = corners[b + 4], c5 = corners[b + 5], c6 = corners[b + 6], c7 = corners[b + 7];
		double lo = Math.min(Math.min(Math.min(c0, c1), Math.min(c2, c3)), Math.min(Math.min(c4, c5), Math.min(c6, c7)));
		if (lo >= 0.0) return lo;
		double hi = Math.max(Math.max(Math.max(c0, c1), Math.max(c2, c3)), Math.max(Math.max(c4, c5), Math.max(c6, c7)));
		if (hi <= 0.0) return -hi;
		return 0.0;
	}

	private double noodleLowerBoundUnitBox() {
		int tb = noodleThickInterp << 3;
		double minThick = Math.min(Math.min(Math.min(corners[tb], corners[tb + 1]), Math.min(corners[tb + 2], corners[tb + 3])),
				Math.min(Math.min(corners[tb + 4], corners[tb + 5]), Math.min(corners[tb + 6], corners[tb + 7])));
		double minRidge = Math.max(minAbsUnitBox(noodleRidgeAInterp), minAbsUnitBox(noodleRidgeBInterp));
		return minThick + noodleRidgeScale * minRidge;
	}

	private double pureUpperBoundUnitBox() {
		int b = pureInterp << 3;
		double hi = Math.max(Math.max(Math.max(corners[b], corners[b + 1]), Math.max(corners[b + 2], corners[b + 3])),
				Math.max(Math.max(corners[b + 4], corners[b + 5]), Math.max(corners[b + 6], corners[b + 7]))) * pureScale;
		if (pureSqueeze) {
			double c = hi < -1.0 ? -1.0 : (hi > 1.0 ? 1.0 : hi);
			return c * 0.5 - c * c * c * (1.0 / 24.0);
		}
		return hi;
	}

	/**
	 * Returns {@code true} if the currently loaded cell is provably non-steep everywhere inside {@code [0, 1]^3},
	 * guaranteeing that {@link dev.microvoxel.worldgen.cliff.CliffRelief#reaches} cannot trigger on any block
	 * in this cell (allowing {@code hasSurface} to omit the ±6-block {@code CliffWall.CUT} probe expansion).
	 */
	public boolean isProvablyNonSteep(int cellWidth, int cellHeight, double first) {
		double qMin = first / cellWidth;
		double qMax = ((cellWidth * 2 - 1) * 0.5 + first) / cellWidth;
		double yMin = -0.25 / cellHeight;
		double yMax = ((cellHeight * 2 - 1) * 0.5 - 0.25) / cellHeight;
		if (!isPureOnBox(qMin, qMax, yMin, yMax, qMin, qMax)) {
			return false;
		}
		int base = pureInterp << 3;
		double c000 = corners[base],     c100 = corners[base + 1];
		double c010 = corners[base + 2], c110 = corners[base + 3];
		double c001 = corners[base + 4], c101 = corners[base + 5];
		double c011 = corners[base + 6], c111 = corners[base + 7];

		// Vertical derivatives along the 4 vertical cell edges (per block).
		double invH = 1.0 / cellHeight;
		double dy00 = (c010 - c000) * invH;
		double dy10 = (c110 - c100) * invH;
		double dy01 = (c011 - c001) * invH;
		double dy11 = (c111 - c101) * invH;
		boolean allNeg = dy00 < 0.0 && dy10 < 0.0 && dy01 < 0.0 && dy11 < 0.0;
		boolean allPos = dy00 > 0.0 && dy10 > 0.0 && dy01 > 0.0 && dy11 > 0.0;
		if (!allNeg && !allPos) {
			return false;
		}
		double minDy = Math.min(Math.min(Math.abs(dy00), Math.abs(dy10)), Math.min(Math.abs(dy01), Math.abs(dy11)));
		// Note: when qx/qz slightly extrapolate outside [0, 1] by 1/16 (when !lattice), bilinear interpolation of dy
		// can shift by at most 1/16 of the edge spread; account conservatively!
		if (qMin < 0.0 || qMax > 1.0) {
			double maxDy = Math.max(Math.max(Math.abs(dy00), Math.abs(dy10)), Math.max(Math.abs(dy01), Math.abs(dy11)));
			minDy -= 0.15 * (maxDy - minDy);
			if (minDy <= 0.0) return false;
		}
		double invW = 1.0 / cellWidth;
		double dxMax = Math.max(Math.max(Math.abs(c100 - c000), Math.abs(c110 - c010)),
				Math.max(Math.abs(c101 - c001), Math.abs(c111 - c011))) * invW;
		double dzMax = Math.max(Math.max(Math.abs(c001 - c000), Math.abs(c101 - c100)),
				Math.max(Math.abs(c011 - c010), Math.abs(c111 - c110))) * invW;
		// Account for possible 1/16 extrapolation and keep generous margin below CliffRelief.GENTLE = 2.5.
		double horizBound = Math.hypot(dxMax, dzMax) * 1.15;
		return horizBound < minDy * 2.1;
	}

	/** Evaluates the compiled density at a single fractional point in the currently loaded slice. */
	public double eval(double qx, double qy, double qz, int blockY) {
		int[] ops = this.op;
		int[] dsts = this.dst;
		int[] as = this.argA;
		int[] bs = this.argB;
		double[] vas = this.valA;
		double[] vbs = this.valB;
		double[] r = this.regs;
		double[] cs = this.corners;
		int len = ops.length;
		for (int pc = 0; pc < len; pc++) {
			int d = dsts[pc];
			switch (ops[pc]) {
				case OP_CONST -> r[d] = vas[pc];
				case OP_INTERP -> {
					int base = as[pc] << 3;
					double xz00 = cs[base]     + qy * (cs[base + 2] - cs[base]);
					double xz10 = cs[base + 1] + qy * (cs[base + 3] - cs[base + 1]);
					double xz01 = cs[base + 4] + qy * (cs[base + 6] - cs[base + 4]);
					double xz11 = cs[base + 5] + qy * (cs[base + 7] - cs[base + 5]);
					double z0 = xz00 + qx * (xz10 - xz00);
					double z1 = xz01 + qx * (xz11 - xz01);
					r[d] = z0 + qz * (z1 - z0);
				}
				case OP_ADD -> r[d] = r[as[pc]] + r[bs[pc]];
				case OP_MUL -> r[d] = r[as[pc]] * r[bs[pc]];
				case OP_MIN -> r[d] = Math.min(r[as[pc]], r[bs[pc]]);
				case OP_MAX -> r[d] = Math.max(r[as[pc]], r[bs[pc]]);
				case OP_ADD_C -> r[d] = r[as[pc]] + vas[pc];
				case OP_MUL_C -> r[d] = r[as[pc]] * vas[pc];
				case OP_ABS -> r[d] = Math.abs(r[as[pc]]);
				case OP_SQUARE -> {
					double v = r[as[pc]];
					r[d] = v * v;
				}
				case OP_CUBE -> {
					double v = r[as[pc]];
					r[d] = v * v * v;
				}
				case OP_HALF_NEG -> {
					double v = r[as[pc]];
					r[d] = v > 0.0 ? v : v * 0.5;
				}
				case OP_QUARTER_NEG -> {
					double v = r[as[pc]];
					r[d] = v > 0.0 ? v : v * 0.25;
				}
				case OP_SQUEEZE -> {
					double c = Math.clamp(r[as[pc]], -1.0, 1.0);
					r[d] = c * 0.5 - c * c * c / 24.0;
				}
				case OP_CLAMP -> r[d] = Math.clamp(r[as[pc]], vas[pc], vbs[pc]);
				case OP_MAPPED_FALLBACK -> r[d] = mappedFallbacks[bs[pc]].microvoxel$transform(r[as[pc]]);
				case OP_Y_GRAD -> r[d] = Mth.clampedMap((double) blockY, (double) as[pc], (double) bs[pc], vas[pc], vbs[pc]);
				case OP_BRANCH_RANGE -> {
					double v = r[as[pc]];
					if (!(v >= vas[pc] && v < vbs[pc])) {
						pc = bs[pc] - 1;
					}
				}
				case OP_JUMP -> pc = as[pc] - 1;
				case OP_COPY -> r[d] = r[as[pc]];
			}
		}
		return r[rootReg];
	}

	/**
	 * Fills one Y-layer (or range of Y-layers) of {@code samples}, {@code shapes}, and {@code lowestDensities}
	 * for the currently loaded slice using either the zero-overhead pure-trilinear register loop or the flat RPN loop.
	 */
	public void sampleOctantLayers(
			int startY, int cellWidth, int cellHeight, double first,
			int yFrom, int yToInclusive, int yShift,
			short[] shapes, double[] samples, double[] lowestDensities) {
		int w2 = cellWidth * 2;
		double invW = 1.0 / cellWidth;
		double invH = 1.0 / cellHeight;
		double qxMin = first * invW;
		double qxMax = ((w2 - 1) * 0.5 + first) * invW;
		double qyMin = ((yFrom + yShift) * 0.5 - 0.25) * invH;
		double qyMax = ((yToInclusive + yShift) * 0.5 - 0.25) * invH;

		if (isPureOnBox(qxMin, qxMax, qyMin, qyMax, qxMin, qxMax)) {
			int base = pureInterp << 3;
			double c000 = corners[base],     c100 = corners[base + 1];
			double c010 = corners[base + 2], c110 = corners[base + 3];
			double c001 = corners[base + 4], c101 = corners[base + 5];
			double c011 = corners[base + 6], c111 = corners[base + 7];
			double d00 = c010 - c000, d10 = c110 - c100, d01 = c011 - c001, d11 = c111 - c101;
			double scale = pureScale;
			boolean squeeze = pureSqueeze;
			double stepXZ = 0.5 * invW;
			for (int y = yFrom; y <= yToInclusive; y++) {
				double qy = ((y + yShift) * 0.5 - 0.25) * invH;
				double xz00 = c000 + qy * d00;
				double xz10 = c100 + qy * d10;
				double xz01 = c001 + qy * d01;
				double xz11 = c101 + qy * d11;
				double dx0 = xz10 - xz00;
				double dx1 = xz11 - xz01;
				int yBlockBase = ((y >> 1) + 1) * cellWidth;
				int yBit = (y & 1) << 1;
				for (int x = 0; x < w2; x++) {
					double qx = qxMin + x * stepXZ;
					double z0 = xz00 + qx * dx0;
					double dz = (xz01 + qx * dx1) - z0;
					int xBlockBase = (yBlockBase + (x >> 1)) * cellWidth;
					int xyBit = (x & 1) | yBit;
					for (int z = 0; z < w2; z++) {
						double qz = qxMin + z * stepXZ;
						double val = (z0 + qz * dz) * scale;
						if (squeeze) {
							double c = val < -1.0 ? -1.0 : (val > 1.0 ? 1.0 : val);
							val = c * 0.5 - c * c * c * (1.0 / 24.0);
						}
						int index = xBlockBase + (z >> 1);
						int bit = xyBit | ((z & 1) << 2);
						if (val > 0.0) {
							shapes[index] |= (short) (1 << bit);
						}
						samples[(index << 3) + bit] = val;
						if (val < lowestDensities[index]) {
							lowestDensities[index] = val;
						}
					}
				}
			}
			return;
		}

		if (hasNoodleDetail) {
			sampleOctantLayersNoodle(cellWidth, cellHeight, yFrom, yToInclusive, yShift, qxMin, 0.5 * invW, invH,
					shapes, samples, lowestDensities);
			return;
		}

		// General compiled RPN path (custom DAGs)
		double stepXZ = 0.5 * invW;
		for (int y = yFrom; y <= yToInclusive; y++) {
			int sY = y + yShift;
			double qy = (sY * 0.5 - 0.25) * invH;
			int blockY = startY + (sY >> 1);
			int yBlockBase = ((y >> 1) + 1) * cellWidth;
			int yBit = (y & 1) << 1;
			for (int x = 0; x < w2; x++) {
				double qx = qxMin + x * stepXZ;
				int xBlockBase = (yBlockBase + (x >> 1)) * cellWidth;
				int xyBit = (x & 1) | yBit;
				for (int z = 0; z < w2; z++) {
					double qz = qxMin + z * stepXZ;
					double val = eval(qx, qy, qz, blockY);
					int index = xBlockBase + (z >> 1);
					int bit = xyBit | ((z & 1) << 2);
					if (val > 0.0) {
						shapes[index] |= (short) (1 << bit);
					}
					samples[(index << 3) + bit] = val;
					if (val < lowestDensities[index]) {
						lowestDensities[index] = val;
					}
				}
			}
		}
	}

	/**
	 * Fills {@code lines[]} along the block corners for {@code y in [from..to]} using the currently loaded slice.
	 */
	public void sampleLineRange(
			int startY, int cellWidth, int cellHeight, int lineLength, int lineBelow,
			int from, int to, int shift, double[] lines) {
		if (from > to) return;
		double invW = 1.0 / cellWidth;
		double invH = 1.0 / cellHeight;
		double qyMin = ((from + shift) * 0.5 - 0.25) * invH;
		double qyMax = ((to + shift) * 0.5 - 0.25) * invH;
		int cornersPerAxis = cellWidth + 1;

		if (isPureOnBox(0.0, 1.0, qyMin, qyMax, 0.0, 1.0)) {
			int base = pureInterp << 3;
			double c000 = corners[base],     c100 = corners[base + 1];
			double c010 = corners[base + 2], c110 = corners[base + 3];
			double c001 = corners[base + 4], c101 = corners[base + 5];
			double c011 = corners[base + 6], c111 = corners[base + 7];
			double d00 = c010 - c000, d10 = c110 - c100, d01 = c011 - c001, d11 = c111 - c101;
			double scale = pureScale;
			boolean squeeze = pureSqueeze;
			for (int y = from; y <= to; y++) {
				double qy = ((y + shift) * 0.5 - 0.25) * invH;
				double xz00 = c000 + qy * d00;
				double xz10 = c100 + qy * d10;
				double xz01 = c001 + qy * d01;
				double xz11 = c101 + qy * d11;
				double dx0 = xz10 - xz00;
				double dx1 = xz11 - xz01;
				int yOff = lineBelow + y;
				for (int x = 0; x <= cellWidth; x++) {
					double qx = x * invW;
					double z0 = xz00 + qx * dx0;
					double dz = (xz01 + qx * dx1) - z0;
					int xLineBase = x * cornersPerAxis;
					for (int z = 0; z <= cellWidth; z++) {
						double val = (z0 + (z * invW) * dz) * scale;
						if (squeeze) {
							double c = val < -1.0 ? -1.0 : (val > 1.0 ? 1.0 : val);
							val = c * 0.5 - c * c * c * (1.0 / 24.0);
						}
						lines[(xLineBase + z) * lineLength + yOff] = val;
					}
				}
			}
			return;
		}

		if (hasNoodleDetail) {
			sampleLineRangeNoodle(cellWidth, cellHeight, lineLength, lineBelow, from, to, shift, invW, invH, lines);
			return;
		}

		for (int y = from; y <= to; y++) {
			int sY = y + shift;
			double qy = (sY * 0.5 - 0.25) * invH;
			int blockY = startY + (sY >> 1);
			int yOff = lineBelow + y;
			for (int x = 0; x <= cellWidth; x++) {
				double qx = x * invW;
				int xLineBase = x * cornersPerAxis;
				for (int z = 0; z <= cellWidth; z++) {
					lines[(xLineBase + z) * lineLength + yOff] = eval(qx, qy, z * invW, blockY);
				}
			}
		}
	}

	private void sampleOctantLayersNoodle(
			int cellWidth, int cellHeight, int yFrom, int yToInclusive, int yShift,
			double qxMin, double stepXZ, double invH,
			short[] shapes, double[] samples, double[] lowestDensities) {
		int w2 = cellWidth * 2;
		double[] cs = this.corners;
		int pb = pureInterp << 3, gb = guardInterp << 3;
		int tb = noodleThickInterp << 3, ab = noodleRidgeAInterp << 3, bb = noodleRidgeBInterp << 3;
		double scale = pureScale, rScale = noodleRidgeScale;
		boolean squeeze = pureSqueeze;
		double gMin = guardMinInc, gMax = guardMaxExc;

		for (int y = yFrom; y <= yToInclusive; y++) {
			double qy = ((y + yShift) * 0.5 - 0.25) * invH;
			double px00 = cs[pb]     + qy * (cs[pb + 2] - cs[pb]),     px10 = cs[pb + 1] + qy * (cs[pb + 3] - cs[pb + 1]);
			double px01 = cs[pb + 4] + qy * (cs[pb + 6] - cs[pb + 4]), px11 = cs[pb + 5] + qy * (cs[pb + 7] - cs[pb + 5]);
			double gx00 = cs[gb]     + qy * (cs[gb + 2] - cs[gb]),     gx10 = cs[gb + 1] + qy * (cs[gb + 3] - cs[gb + 1]);
			double gx01 = cs[gb + 4] + qy * (cs[gb + 6] - cs[gb + 4]), gx11 = cs[gb + 5] + qy * (cs[gb + 7] - cs[gb + 5]);
			double tx00 = cs[tb]     + qy * (cs[tb + 2] - cs[tb]),     tx10 = cs[tb + 1] + qy * (cs[tb + 3] - cs[tb + 1]);
			double tx01 = cs[tb + 4] + qy * (cs[tb + 6] - cs[tb + 4]), tx11 = cs[tb + 5] + qy * (cs[tb + 7] - cs[tb + 5]);
			double ax00 = cs[ab]     + qy * (cs[ab + 2] - cs[ab]),     ax10 = cs[ab + 1] + qy * (cs[ab + 3] - cs[ab + 1]);
			double ax01 = cs[ab + 4] + qy * (cs[ab + 6] - cs[ab + 4]), ax11 = cs[ab + 5] + qy * (cs[ab + 7] - cs[ab + 5]);
			double bx00 = cs[bb]     + qy * (cs[bb + 2] - cs[bb]),     bx10 = cs[bb + 1] + qy * (cs[bb + 3] - cs[bb + 1]);
			double bx01 = cs[bb + 4] + qy * (cs[bb + 6] - cs[bb + 4]), bx11 = cs[bb + 5] + qy * (cs[bb + 7] - cs[bb + 5]);

			int yBlockBase = ((y >> 1) + 1) * cellWidth;
			int yBit = (y & 1) << 1;
			for (int x = 0; x < w2; x++) {
				double qx = qxMin + x * stepXZ;
				double pz0 = px00 + qx * (px10 - px00), pdz = (px01 + qx * (px11 - px01)) - pz0;
				double gz0 = gx00 + qx * (gx10 - gx00), gdz = (gx01 + qx * (gx11 - gx01)) - gz0;
				double tz0 = tx00 + qx * (tx10 - tx00), tdz = (tx01 + qx * (tx11 - tx01)) - tz0;
				double az0 = ax00 + qx * (ax10 - ax00), adz = (ax01 + qx * (ax11 - ax01)) - az0;
				double bz0 = bx00 + qx * (bx10 - bx00), bdz = (bx01 + qx * (bx11 - bx01)) - bz0;
				int xBlockBase = (yBlockBase + (x >> 1)) * cellWidth;
				int xyBit = (x & 1) | yBit;
				for (int z = 0; z < w2; z++) {
					double qz = qxMin + z * stepXZ;
					double val = (pz0 + qz * pdz) * scale;
					if (squeeze) {
						double c = val < -1.0 ? -1.0 : (val > 1.0 ? 1.0 : val);
						val = c * 0.5 - c * c * c * (1.0 / 24.0);
					}
					double g = gz0 + qz * gdz;
					if (!(g >= gMin && g < gMax)) {
						double rA = Math.abs(az0 + qz * adz);
						double rB = Math.abs(bz0 + qz * bdz);
						double n = (tz0 + qz * tdz) + rScale * (rA >= rB ? rA : rB);
						if (n < val) val = n;
					}
					int index = xBlockBase + (z >> 1);
					int bit = xyBit | ((z & 1) << 2);
					if (val > 0.0) {
						shapes[index] |= (short) (1 << bit);
					}
					samples[(index << 3) + bit] = val;
					if (val < lowestDensities[index]) {
						lowestDensities[index] = val;
					}
				}
			}
		}
	}

	private void sampleLineRangeNoodle(
			int cellWidth, int cellHeight, int lineLength, int lineBelow,
			int from, int to, int shift, double invW, double invH, double[] lines) {
		int cornersPerAxis = cellWidth + 1;
		double[] cs = this.corners;
		int pb = pureInterp << 3, gb = guardInterp << 3;
		int tb = noodleThickInterp << 3, ab = noodleRidgeAInterp << 3, bb = noodleRidgeBInterp << 3;
		double scale = pureScale, rScale = noodleRidgeScale;
		boolean squeeze = pureSqueeze;
		double gMin = guardMinInc, gMax = guardMaxExc;

		for (int y = from; y <= to; y++) {
			double qy = ((y + shift) * 0.5 - 0.25) * invH;
			double px00 = cs[pb]     + qy * (cs[pb + 2] - cs[pb]),     px10 = cs[pb + 1] + qy * (cs[pb + 3] - cs[pb + 1]);
			double px01 = cs[pb + 4] + qy * (cs[pb + 6] - cs[pb + 4]), px11 = cs[pb + 5] + qy * (cs[pb + 7] - cs[pb + 5]);
			double gx00 = cs[gb]     + qy * (cs[gb + 2] - cs[gb]),     gx10 = cs[gb + 1] + qy * (cs[gb + 3] - cs[gb + 1]);
			double gx01 = cs[gb + 4] + qy * (cs[gb + 6] - cs[gb + 4]), gx11 = cs[gb + 5] + qy * (cs[gb + 7] - cs[gb + 5]);
			double tx00 = cs[tb]     + qy * (cs[tb + 2] - cs[tb]),     tx10 = cs[tb + 1] + qy * (cs[tb + 3] - cs[tb + 1]);
			double tx01 = cs[tb + 4] + qy * (cs[tb + 6] - cs[tb + 4]), tx11 = cs[tb + 5] + qy * (cs[tb + 7] - cs[tb + 5]);
			double ax00 = cs[ab]     + qy * (cs[ab + 2] - cs[ab]),     ax10 = cs[ab + 1] + qy * (cs[ab + 3] - cs[ab + 1]);
			double ax01 = cs[ab + 4] + qy * (cs[ab + 6] - cs[ab + 4]), ax11 = cs[ab + 5] + qy * (cs[ab + 7] - cs[ab + 5]);
			double bx00 = cs[bb]     + qy * (cs[bb + 2] - cs[bb]),     bx10 = cs[bb + 1] + qy * (cs[bb + 3] - cs[bb + 1]);
			double bx01 = cs[bb + 4] + qy * (cs[bb + 6] - cs[bb + 4]), bx11 = cs[bb + 5] + qy * (cs[bb + 7] - cs[bb + 5]);

			int yOff = lineBelow + y;
			for (int x = 0; x <= cellWidth; x++) {
				double qx = x * invW;
				double pz0 = px00 + qx * (px10 - px00), pdz = (px01 + qx * (px11 - px01)) - pz0;
				double gz0 = gx00 + qx * (gx10 - gx00), gdz = (gx01 + qx * (gx11 - gx01)) - gz0;
				double tz0 = tx00 + qx * (tx10 - tx00), tdz = (tx01 + qx * (tx11 - tx01)) - tz0;
				double az0 = ax00 + qx * (ax10 - ax00), adz = (ax01 + qx * (ax11 - ax01)) - az0;
				double bz0 = bx00 + qx * (bx10 - bx00), bdz = (bx01 + qx * (bx11 - bx01)) - bz0;
				int xLineBase = x * cornersPerAxis;
				for (int z = 0; z <= cellWidth; z++) {
					double qz = z * invW;
					double val = (pz0 + qz * pdz) * scale;
					if (squeeze) {
						double c = val < -1.0 ? -1.0 : (val > 1.0 ? 1.0 : val);
						val = c * 0.5 - c * c * c * (1.0 / 24.0);
					}
					double g = gz0 + qz * gdz;
					if (!(g >= gMin && g < gMax)) {
						double rA = Math.abs(az0 + qz * adz);
						double rB = Math.abs(bz0 + qz * bdz);
						double n = (tz0 + qz * tdz) + rScale * (rA >= rB ? rA : rB);
						if (n < val) val = n;
					}
					lines[(xLineBase + z) * lineLength + yOff] = val;
				}
			}
		}
	}

	// ---------- Compiler ----------

	private static final class Compiler {
		final List<NoiseInterpolatorAccessor> interps = new ArrayList<>();
		final Map<Object, Integer> interpIds = new IdentityHashMap<>();
		final List<MappedAccessor> fallbacks = new ArrayList<>();
		int[] op = new int[32], dst = new int[32], argA = new int[32], argB = new int[32];
		double[] valA = new double[32], valB = new double[32];
		int count = 0;
		int nextReg = 0;

		private int emit(int opcode, int d, int a, int b, double va, double vb) {
			if (count == op.length) {
				int n = op.length * 2;
				op = Arrays.copyOf(op, n);
				dst = Arrays.copyOf(dst, n);
				argA = Arrays.copyOf(argA, n);
				argB = Arrays.copyOf(argB, n);
				valA = Arrays.copyOf(valA, n);
				valB = Arrays.copyOf(valB, n);
			}
			int idx = count++;
			op[idx] = opcode;
			dst[idx] = d;
			argA[idx] = a;
			argB[idx] = b;
			valA[idx] = va;
			valB[idx] = vb;
			return idx;
		}

		private int allocReg() {
			return nextReg++;
		}

		private int internInterp(NoiseInterpolatorAccessor ni) {
			Integer existing = interpIds.get(ni);
			if (existing != null) return existing;
			int id = interps.size();
			interps.add(ni);
			interpIds.put(ni, id);
			return id;
		}

		static DensityFunction unwrap(DensityFunction fn) {
			while (true) {
				if (fn instanceof DensityFunctions.HolderHolder hh) {
					fn = hh.function().value();
				} else if (fn instanceof DensityFunctions.MarkerOrMarked mom
						&& !(fn instanceof NoiseInterpolatorAccessor)
						&& !(fn instanceof NoiseChunk.NoiseInterpolator)
						&& mom.codec() == CACHE_ONCE_CODEC) {
					fn = mom.wrapped();
				} else {
					return fn;
				}
			}
		}

		int compileNode(DensityFunction raw, Map<DensityFunction, Integer> memo) {
			DensityFunction fn = unwrap(raw);
			Integer cached = memo.get(fn);
			if (cached != null) return cached;

			int reg;
			if (fn instanceof NoiseInterpolatorAccessor ni) {
				int id = internInterp(ni);
				reg = allocReg();
				emit(OP_INTERP, reg, id, 0, 0.0, 0.0);
			} else if (fn.minValue() == fn.maxValue()) {
				reg = allocReg();
				emit(OP_CONST, reg, 0, 0, fn.minValue(), 0.0);
			} else if (fn instanceof MappedAccessor mapped) {
				int inReg = compileNode(mapped.microvoxel$input(), memo);
				if (inReg < 0) return -1;
				reg = allocReg();
				int mop = classifyMapped(mapped);
				if (mop == OP_MAPPED_FALLBACK) {
					int fid = fallbacks.size();
					fallbacks.add(mapped);
					emit(OP_MAPPED_FALLBACK, reg, inReg, fid, 0.0, 0.0);
				} else {
					emit(mop, reg, inReg, 0, 0.0, 0.0);
				}
			} else if (fn instanceof ClampAccessor clamp) {
				int inReg = compileNode(clamp.microvoxel$input(), memo);
				if (inReg < 0) return -1;
				reg = allocReg();
				emit(OP_CLAMP, reg, inReg, 0, fn.minValue(), fn.maxValue());
			} else if (fn instanceof DensityFunctions.TwoArgumentSimpleFunction two) {
				DensityFunction a1 = unwrap(two.argument1());
				DensityFunction a2 = unwrap(two.argument2());
				DensityFunctions.TwoArgumentSimpleFunction.Type type = two.type();
				if ((type == DensityFunctions.TwoArgumentSimpleFunction.Type.ADD
						|| type == DensityFunctions.TwoArgumentSimpleFunction.Type.MUL)
						&& (a1.minValue() == a1.maxValue() || a2.minValue() == a2.maxValue())) {
					boolean firstConst = a1.minValue() == a1.maxValue();
					double cVal = firstConst ? a1.minValue() : a2.minValue();
					int inReg = compileNode(firstConst ? a2 : a1, memo);
					if (inReg < 0) return -1;
					reg = allocReg();
					emit(type == DensityFunctions.TwoArgumentSimpleFunction.Type.ADD ? OP_ADD_C : OP_MUL_C,
							reg, inReg, 0, cVal, 0.0);
				} else {
					int r1 = compileNode(a1, memo);
					if (r1 < 0) return -1;
					int r2 = compileNode(a2, memo);
					if (r2 < 0) return -1;
					reg = allocReg();
					int opcode = switch (type) {
						case ADD -> OP_ADD;
						case MUL -> OP_MUL;
						case MIN -> OP_MIN;
						case MAX -> OP_MAX;
					};
					emit(opcode, reg, r1, r2, 0.0, 0.0);
				}
			} else if (fn instanceof RangeChoiceAccessor rc) {
				int inReg = compileNode(rc.microvoxel$input(), memo);
				if (inReg < 0) return -1;
				reg = allocReg();
				int branchPc = emit(OP_BRANCH_RANGE, 0, inReg, 0, rc.microvoxel$minInclusive(), rc.microvoxel$maxExclusive());
				// Isolated child memo tables inherit outer already-evaluated nodes without leaking branch-local ones.
				Map<DensityFunction, Integer> inMemo = new IdentityHashMap<>(memo);
				int rIn = compileNode(rc.microvoxel$whenInRange(), inMemo);
				if (rIn < 0) return -1;
				emit(OP_COPY, reg, rIn, 0, 0.0, 0.0);
				int jumpPc = emit(OP_JUMP, 0, 0, 0, 0.0, 0.0);
				argB[branchPc] = count; // jump here when out of range
				Map<DensityFunction, Integer> outMemo = new IdentityHashMap<>(memo);
				int rOut = compileNode(rc.microvoxel$whenOutOfRange(), outMemo);
				if (rOut < 0) return -1;
				emit(OP_COPY, reg, rOut, 0, 0.0, 0.0);
				argA[jumpPc] = count; // jump here after in-range branch
			} else if (fn instanceof YClampedGradientAccessor yg) {
				reg = allocReg();
				emit(OP_Y_GRAD, reg, yg.microvoxel$fromY(), yg.microvoxel$toY(), yg.microvoxel$fromValue(), yg.microvoxel$toValue());
			} else {
				return -1;
			}
			memo.put(fn, reg);
			return reg;
		}

		private static int classifyMapped(MappedAccessor m) {
			double neg = m.microvoxel$transform(-2.0);
			double half = m.microvoxel$transform(0.5);
			double pos = m.microvoxel$transform(2.0);
			if (Math.abs(neg - (-11.0 / 24.0)) < 1e-12 && Math.abs(pos - (11.0 / 24.0)) < 1e-12
					&& Math.abs(half - (0.25 - 0.125 / 24.0)) < 1e-12) {
				return OP_SQUEEZE;
			}
			if (neg == 2.0 && pos == 2.0 && half == 0.5) return OP_ABS;
			if (neg == 4.0 && pos == 4.0 && half == 0.25) return OP_SQUARE;
			if (neg == -8.0 && pos == 8.0 && half == 0.125) return OP_CUBE;
			if (neg == -1.0 && pos == 2.0 && half == 0.5) return OP_HALF_NEG;
			if (neg == -0.5 && pos == 2.0 && half == 0.5) return OP_QUARTER_NEG;
			return OP_MAPPED_FALLBACK;
		}

		private record PureMatch(int interpId, double scale, boolean squeeze, double maxVal) { }

		@Nullable
		private PureMatch matchPurePostProcess(DensityFunction raw) {
			DensityFunction fn = unwrap(raw);
			boolean squeeze = false;
			if (fn instanceof MappedAccessor m && classifyMapped(m) == OP_SQUEEZE) {
				squeeze = true;
				fn = unwrap(m.microvoxel$input());
			}
			double scale = 1.0;
			if (fn instanceof DensityFunctions.TwoArgumentSimpleFunction two
					&& two.type() == DensityFunctions.TwoArgumentSimpleFunction.Type.MUL) {
				DensityFunction a1 = unwrap(two.argument1()), a2 = unwrap(two.argument2());
				if (a1.minValue() == a1.maxValue() && a1.minValue() > 0.0) {
					scale = a1.minValue();
					fn = a2;
				} else if (a2.minValue() == a2.maxValue() && a2.minValue() > 0.0) {
					scale = a2.minValue();
					fn = a1;
				}
			}
			if (fn instanceof NoiseInterpolatorAccessor ni) {
				Integer id = interpIds.get(ni);
				if (id != null) {
					return new PureMatch(id, scale, squeeze, squeeze ? 0.5 : raw.maxValue());
				}
			}
			return null;
		}

		private record NoodleMatch(int thickId, int ridgeAId, int ridgeBId, double ridgeScale) { }

		@Nullable
		private NoodleMatch matchNoodleBody(DensityFunction raw) {
			DensityFunction fn = unwrap(raw);
			if (!(fn instanceof DensityFunctions.TwoArgumentSimpleFunction add)
					|| add.type() != DensityFunctions.TwoArgumentSimpleFunction.Type.ADD) {
				return null;
			}
			DensityFunction a1 = unwrap(add.argument1()), a2 = unwrap(add.argument2());
			NoiseInterpolatorAccessor thickNi = null;
			DensityFunction ridgeMul = null;
			if (a1 instanceof NoiseInterpolatorAccessor ni) {
				thickNi = ni;
				ridgeMul = a2;
			} else if (a2 instanceof NoiseInterpolatorAccessor ni) {
				thickNi = ni;
				ridgeMul = a1;
			}
			if (thickNi == null || !(ridgeMul instanceof DensityFunctions.TwoArgumentSimpleFunction mul)
					|| mul.type() != DensityFunctions.TwoArgumentSimpleFunction.Type.MUL) {
				return null;
			}
			DensityFunction m1 = unwrap(mul.argument1()), m2 = unwrap(mul.argument2());
			double rScale;
			DensityFunction maxFn;
			if (m1.minValue() == m1.maxValue() && m1.minValue() > 0.0) {
				rScale = m1.minValue();
				maxFn = m2;
			} else if (m2.minValue() == m2.maxValue() && m2.minValue() > 0.0) {
				rScale = m2.minValue();
				maxFn = m1;
			} else {
				return null;
			}
			if (!(maxFn instanceof DensityFunctions.TwoArgumentSimpleFunction mx)
					|| mx.type() != DensityFunctions.TwoArgumentSimpleFunction.Type.MAX) {
				return null;
			}
			Integer thickId = interpIds.get(thickNi);
			Integer ridgeAId = matchAbsInterp(mx.argument1());
			Integer ridgeBId = matchAbsInterp(mx.argument2());
			if (thickId == null || ridgeAId == null || ridgeBId == null) {
				return null;
			}
			return new NoodleMatch(thickId, ridgeAId, ridgeBId, rScale);
		}

		@Nullable
		private Integer matchAbsInterp(DensityFunction raw) {
			DensityFunction fn = unwrap(raw);
			if (fn instanceof MappedAccessor m && classifyMapped(m) == OP_ABS) {
				DensityFunction in = unwrap(m.microvoxel$input());
				if (in instanceof NoiseInterpolatorAccessor ni) {
					return interpIds.get(ni);
				}
			}
			return null;
		}

		CompiledCellDensity build(DensityFunction root, int rootReg) {
			boolean hasPure = false;
			int pureInterp = -1;
			double pureScale = 1.0;
			boolean pureSqueeze = false;
			int guardInterp = -1;
			double guardMin = 0.0, guardMax = 0.0;
			boolean hasNoodle = false;
			int noodleThick = -1, noodleRidgeA = -1, noodleRidgeB = -1;
			double noodleRidgeScale = 0.0;

			DensityFunction top = unwrap(root);
			PureMatch direct = matchPurePostProcess(top);
			if (direct != null) {
				hasPure = true;
				pureInterp = direct.interpId;
				pureScale = direct.scale;
				pureSqueeze = direct.squeeze;
			} else if (top instanceof DensityFunctions.TwoArgumentSimpleFunction two
					&& two.type() == DensityFunctions.TwoArgumentSimpleFunction.Type.MIN) {
				DensityFunction a1 = unwrap(two.argument1()), a2 = unwrap(two.argument2());
				PureMatch pm = matchPurePostProcess(a1);
				DensityFunction other = a2;
				if (pm == null) {
					pm = matchPurePostProcess(a2);
					other = a1;
				}
				if (pm != null && other instanceof RangeChoiceAccessor rc) {
					DensityFunction rcIn = unwrap(rc.microvoxel$input());
					DensityFunction rcWhenIn = unwrap(rc.microvoxel$whenInRange());
					if (rcIn instanceof NoiseInterpolatorAccessor gNi
							&& rcWhenIn.minValue() == rcWhenIn.maxValue()
							&& rcWhenIn.minValue() >= pm.maxVal) {
						Integer gid = interpIds.get(gNi);
						if (gid != null) {
							hasPure = true;
							pureInterp = pm.interpId;
							pureScale = pm.scale;
							pureSqueeze = pm.squeeze;
							guardInterp = gid;
							guardMin = rc.microvoxel$minInclusive();
							guardMax = rc.microvoxel$maxExclusive();
							NoodleMatch nm = matchNoodleBody(rc.microvoxel$whenOutOfRange());
							if (nm != null) {
								hasNoodle = true;
								noodleThick = nm.thickId;
								noodleRidgeA = nm.ridgeAId;
								noodleRidgeB = nm.ridgeBId;
								noodleRidgeScale = nm.ridgeScale;
							}
						}
					}
				}
			}

			return new CompiledCellDensity(
					interps.toArray(NoiseInterpolatorAccessor[]::new),
					nextReg, rootReg,
					Arrays.copyOf(op, count),
					Arrays.copyOf(dst, count),
					Arrays.copyOf(argA, count),
					Arrays.copyOf(argB, count),
					Arrays.copyOf(valA, count),
					Arrays.copyOf(valB, count),
					fallbacks.toArray(MappedAccessor[]::new),
					hasPure, pureInterp, pureScale, pureSqueeze,
					guardInterp, guardMin, guardMax,
					hasNoodle, noodleThick, noodleRidgeA, noodleRidgeB, noodleRidgeScale);
		}
	}
}
