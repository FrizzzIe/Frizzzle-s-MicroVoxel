package dev.microvoxel.worldgen.cliff;

import dev.microvoxel.terrain.geometry.QuarterMask;

/** Soil and color policy, separate from the wider range in which cliff geometry can be shaped. */
public final class CliffSurface {
	private CliffSurface() { }

	/** Only near-vertical original faces are bare; the relief's broad-phase candidates include grass slopes. */
	public static boolean bare(double[] samples, int offset, long mask) {
		if (mask == 0) return false;
		double x=0,y=0,z=0;
		for (int bit=0;bit<8;bit++) {
			double value=samples[offset+bit];
			x+=(bit&1)==0?-value:value;
			y+=(bit&2)==0?-value:value;
			z+=(bit&4)==0?-value:value;
		}
		return Math.hypot(x,z)>1E-10 && Math.hypot(x,z)>=2.5*Math.abs(y);
	}

	/** Broad upward caps carry normal biome soil; narrow treads on a wall do not reset its soil depth. */
	public static boolean supportsSoil(int newlyOpenColumns) {
		return Integer.bitCount(newlyOpenColumns & 0xFFFF)>=12;
	}

	public static boolean soilCap(boolean previous, int newlyOpenColumns) {
		return newlyOpenColumns == 0 ? previous : supportsSoil(newlyOpenColumns);
	}

	public static int soilDepth(boolean cliff, boolean soilCap, int depth, int surfaceDepth) {
		return cliff && !soilCap ? Math.max(depth,surfaceDepth+2) : depth;
	}

	/** An interior horizontal-facing rock facet, excluding the block boundaries checked against neighbors. */
	static boolean internalSide(long mask) {
		for (int axis=0;axis<=2;axis+=2) for (int plane=0;plane<3;plane++)
			if (QuarterMask.plane(mask,axis,plane)!=QuarterMask.plane(mask,axis,plane+1)) return true;
		return false;
	}
}
