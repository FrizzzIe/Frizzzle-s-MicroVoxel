package dev.microvoxel.mixin;

import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.synth.ImprovedNoise;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Fully inlines {@link ImprovedNoise#noise} and {@link ImprovedNoise#sampleAndLerp} with a doubled 512-entry
 * int permutation table and zero-multiply branchless gradient dot products, eliminating per-lookup {@code p()} calls
 * and bounds masking while staying bit-identical to vanilla.
 */
@Mixin(ImprovedNoise.class)
public class ImprovedNoiseMixin {
	@Shadow @Final private byte[] p;
	@Shadow @Final public double xo;
	@Shadow @Final public double yo;
	@Shadow @Final public double zo;

	@Unique
	private final int[] microvoxel$perm = new int[512];

	@Inject(method = "<init>", at = @At("TAIL"))
	private void microvoxel$initPerm(CallbackInfo ci) {
		int[] perm = this.microvoxel$perm;
		byte[] src = this.p;
		for (int i = 0; i < 256; i++) {
			int v = src[i] & 0xFF;
			perm[i] = v;
			perm[i + 256] = v;
		}
	}

	/**
	 * @author Microvoxel
	 * @reason Pre-widened int permutation table eliminates byte sign-masking on every noise lookup
	 */
	@Overwrite
	private int p(int index) {
		return this.microvoxel$perm[index & 255];
	}

	@Unique
	private static final double[] MICROVOXEL$GRAD_X = {
		 1.0, -1.0,  1.0, -1.0,  1.0, -1.0,  1.0, -1.0,
		 0.0,  0.0,  0.0,  0.0,  1.0,  0.0, -1.0,  0.0
	};
	@Unique
	private static final double[] MICROVOXEL$GRAD_Y = {
		 1.0,  1.0, -1.0, -1.0,  0.0,  0.0,  0.0,  0.0,
		 1.0, -1.0,  1.0, -1.0,  1.0, -1.0,  1.0, -1.0
	};
	@Unique
	private static final double[] MICROVOXEL$GRAD_Z = {
		 0.0,  0.0,  0.0,  0.0,  1.0,  1.0, -1.0, -1.0,
		 1.0,  1.0, -1.0, -1.0,  0.0,  1.0,  0.0, -1.0
	};

	/**
	 * @author Microvoxel
	 * @reason Branchless flat-array gradient dot product matching SimplexNoise.GRADIENT bit-for-bit without 2D indirection or switch mispredictions
	 */
	@Overwrite
	private static double gradDot(int hash, double x, double y, double z) {
		int h = hash & 15;
		return MICROVOXEL$GRAD_X[h] * x + MICROVOXEL$GRAD_Y[h] * y + MICROVOXEL$GRAD_Z[h] * z;
	}

	/**
	 * @author Microvoxel
	 * @reason Inline doubled permutation lookup, zero-multiply gradDot, smoothstep, and lerp3 into one hot method
	 */
	@Overwrite
	public double noise(double x, double y, double z, double yScale, double yMax) {
		double px = x + this.xo;
		double py = y + this.yo;
		double pz = z + this.zo;
		int ix = Mth.floor(px);
		int iy = Mth.floor(py);
		int iz = Mth.floor(pz);
		double fx = px - ix;
		double fy = py - iy;
		double fz = pz - iz;
		double shift;
		if (yScale != 0.0) {
			double m = (yMax >= 0.0 && yMax < fy) ? yMax : fy;
			shift = (double) Mth.floor(m / yScale + 1.0000000116860974E-7) * yScale;
		} else {
			shift = 0.0;
		}
		return microvoxel$sampleAndLerpFast(ix, iy, iz, fx, fy - shift, fz, fy);
	}

	/**
	 * @author Microvoxel
	 * @reason Avoid 14 p() calls and 2D GRADIENT lookups
	 */
	@Overwrite
	private double sampleAndLerp(int ix, int iy, int iz, double fx, double fyShift, double fz, double fy) {
		return microvoxel$sampleAndLerpFast(ix, iy, iz, fx, fyShift, fz, fy);
	}

	@Unique
	private double microvoxel$sampleAndLerpFast(int ix, int iy, int iz, double fx, double fyShift, double fz, double fy) {
		int[] perm = this.microvoxel$perm;
		int xi = ix & 255;
		int yi = iy & 255;
		int zi = iz & 255;
		int a = perm[xi];
		int b = perm[xi + 1];
		int aa = perm[a + yi];
		int ab = perm[a + yi + 1];
		int ba = perm[b + yi];
		int bb = perm[b + yi + 1];

		double fx1 = fx - 1.0;
		double fy1 = fyShift - 1.0;
		double fz1 = fz - 1.0;

		double d000 = gradDot(perm[aa + zi],     fx,  fyShift, fz);
		double d100 = gradDot(perm[ba + zi],     fx1, fyShift, fz);
		double d010 = gradDot(perm[ab + zi],     fx,  fy1,     fz);
		double d110 = gradDot(perm[bb + zi],     fx1, fy1,     fz);
		double d001 = gradDot(perm[aa + zi + 1], fx,  fyShift, fz1);
		double d101 = gradDot(perm[ba + zi + 1], fx1, fyShift, fz1);
		double d011 = gradDot(perm[ab + zi + 1], fx,  fy1,     fz1);
		double d111 = gradDot(perm[bb + zi + 1], fx1, fy1,     fz1);

		double u = fx * fx * fx * (fx * (fx * 6.0 - 15.0) + 10.0);
		double v = fy * fy * fy * (fy * (fy * 6.0 - 15.0) + 10.0);
		double w = fz * fz * fz * (fz * (fz * 6.0 - 15.0) + 10.0);

		double x00 = d000 + u * (d100 - d000);
		double x10 = d010 + u * (d110 - d010);
		double x01 = d001 + u * (d101 - d001);
		double x11 = d011 + u * (d111 - d011);
		double y0 = x00 + v * (x10 - x00);
		double y1 = x01 + v * (x11 - x01);
		return y0 + w * (y1 - y0);
	}
}
