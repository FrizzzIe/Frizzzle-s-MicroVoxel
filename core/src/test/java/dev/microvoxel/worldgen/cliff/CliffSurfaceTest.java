package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.worldgen.surface.QuarterColumns;

class CliffSurfaceTest {
	private static double[] plane(double slopeX,double slopeZ,double y) {
		double[] samples=new double[8];
		for(int bit=0;bit<8;bit++) samples[bit]=slopeX*((bit&1)==0?.25:.75)
				+slopeZ*((bit&4)==0?.25:.75)+y*((bit&2)==0?.25:.75)-.2;
		return samples;
	}

	@Test void ordinarySteepSlopesAreExcludedFromCliffCutsAndRetainSoil() {
		for(double slope:new double[]{1.21,1.3,1.49,1.8,2.4}) for(int y=64;y<96;y++) {
			double intercept=y-.2;
			var envelope=new CliffEnvelope((x,py,z)->slope*x-py+intercept,1,1);
			var relief=new CliffRelief(42,null,envelope);
			double[] samples=plane(slope,0,-1);
			assertFalse(CliffRelief.reaches(samples,0));
			long actual=relief.mask(samples,0,0,y,0,3,3,3,3);
			assertEquals(QuarterColumns.occupancy(samples,0),actual,"The original regression did not deform this slope");
			assertNotEquals(0,actual);
			assertFalse(CliffSurface.bare(samples,0,actual),"A candidate must not strip its grass/soil");
		}
	}

	@Test void nearVerticalAndObliqueWallsAreBareButCapsAreNot() {
		assertTrue(CliffSurface.bare(plane(1,0,0),0,QuarterMask.FULL));
		assertTrue(CliffSurface.bare(plane(2,2,-1),0,QuarterMask.FULL));
		assertTrue(CliffSurface.bare(plane(3,0,-1),0,QuarterMask.FULL));
		assertFalse(CliffSurface.bare(plane(0,0,-1),0,QuarterMask.FULL));
		assertFalse(CliffSurface.bare(plane(1.8,0,-1),0,QuarterMask.FULL));
		assertFalse(CliffSurface.bare(plane(1,0,0),0,0));
	}

	@Test void broadCapsKeepBothGrassAndUnderlyingSoilWhileSmallWallTreadsStayBare() {
		assertTrue(CliffSurface.supportsSoil(0xFFFF));
		assertTrue(CliffSurface.supportsSoil(0xFFF0));
		assertFalse(CliffSurface.supportsSoil(0x000F));
		assertTrue(CliffSurface.soilCap(true,0),"Soil continues underneath its broad cap");
		assertFalse(CliffSurface.soilCap(true,0x000F),"A deeper narrow tread must not inherit the cap's soil");
		for(int depth=1;depth<=8;depth++) {
			assertEquals(depth,CliffSurface.soilDepth(true,true,depth,3));
			assertEquals(depth,CliffSurface.soilDepth(false,false,depth,3));
		}
		assertTrue(CliffSurface.soilDepth(true,false,1,3)>3);
	}

	@Test void horizontalThinFloorsHaveNoInternalSideButFracturedWallFacetsDo() {
		assertFalse(CliffSurface.internalSide(QuarterMask.FULL));
		assertFalse(CliffSurface.internalSide(QuarterMask.fromColumns(new byte[]{2,2,2,2,2,2,2,2,2,2,2,2,2,2,2,2})));
		long west=0,north=0;
		for(int y=0;y<4;y++) for(int z=0;z<4;z++) for(int x=0;x<4;x++) {
			if(x<2)west|=1L<<QuarterMask.index(x,y,z);
			if(z<2)north|=1L<<QuarterMask.index(x,y,z);
		}
		assertTrue(CliffSurface.internalSide(west));assertTrue(CliffSurface.internalSide(north));
	}
}
