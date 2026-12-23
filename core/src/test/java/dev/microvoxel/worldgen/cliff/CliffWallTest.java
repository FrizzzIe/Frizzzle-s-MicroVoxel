package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CliffWallTest {
	private static CliffWall wall(long seed, CliffEnvelope.Density density) {
		return new CliffWall(seed, new CliffEnvelope(density, 4, 8));
	}

	@Test
	void tallVerticalFacesAreClassifiedForEveryHorizontalOrientation() {
		for (double angle : new double[] {0, 0.3, 1, 2.5, 4.2, 5.8}) {
			double nx=Math.cos(angle), nz=Math.sin(angle);
			CliffWall wall = wall(42, (x,y,z) -> nx*x+nz*z);
			for (int y=40;y<150;y+=7) assertEquals(1,wall.weight(-nz*17,y,nx*17,Double.POSITIVE_INFINITY),1E-9);
		}
	}

	@Test
	void nonlinearSaturatedDensityStillRecognizesAThickWall() {
		// Minecraft's final density saturates inside rock. Density/gradient is not a thickness there.
		CliffWall wall=wall(42,(x,y,z)->0.4*Math.tanh(-x*0.8));
		assertEquals(1,wall.weight(0,90,0,100),1E-9);
	}

	@Test
	void mountainSlopesRemainOutsideTheWallModel() {
		for (double slope : new double[] {1, 1.8, 2.4, 3, 4, 4.5}) {
			CliffWall wall = wall(17, (x,y,z) -> -x-y/slope);
			assertEquals(0,wall.weight(-90/slope,90,0,slope));
		}
	}

	@Test
	void shortStepsThinSheetsAndSummitEdgesDoNotQualifyAsTallWalls() {
		CliffWall step = wall(42,(x,y,z) -> Math.min(-x,Math.min(y-80,92-y)));
		assertEquals(0,step.weight(0,86,0,100));
		CliffWall thin = wall(42,(x,y,z) -> 2-Math.abs(x));
		assertEquals(0,thin.weight(2,80,0,100));
		CliffWall summit = wall(42,(x,y,z) -> Math.min(-x,100-y));
		assertTrue(summit.weight(0,80,0,100)>0.9);
		assertEquals(0,summit.weight(0,99,0,100));
	}

	@Test
	void classificationFadesContinuouslyAcrossCrestsAndChunkBoundaries() {
		CliffWall wall = wall(42,(x,y,z) -> Math.min(-x,100-y));
		double previous=wall.weight(0,68,16,100);
		for(double y=68.05;y<102;y+=0.05) {
			double next=wall.weight(0,y,16,100);
			assertTrue(Math.abs(next-previous)<0.025,"abrupt wall transition y="+y+" from="+previous+" to="+next);previous=next;
		}
		assertEquals(wall.weight(0,78,16-1E-7,100),wall.weight(0,78,16+1E-7,100),1E-6);
	}

	@Test
	void planarFacetsReproduceAnyPlaneAndDoNotRoundItsNormal() {
		CliffWall wall=wall(42,(x,y,z)->-2*x-0.08*y+0.7*z);
		double norm=Math.sqrt(4+0.7*0.7);
		for(int i=-20;i<20;i++) {
			double y=111+i*0.41,z=17+i*0.79,x=(-0.08*y+0.7*z)/2;
			CliffWall.Field f=wall.field(x,y,z);
			assertEquals(0,f.value(),1E-8);
			assertEquals(-2/norm,f.x(),1E-9);assertEquals(-0.08/norm,f.y(),1E-9);assertEquals(0.7/norm,f.z(),1E-9);
		}
	}

	@Test
	void saturatedDensityFitsAnIntactPlaneInsteadOfATetrahedronOfClippedValues() {
		CliffWall wall=wall(42,(x,y,z)->0.4*Math.tanh(-x*0.8));
		for (int i=-12;i<=12;i++) {
			CliffWall.Field f=wall.field(i,90,i*1.7);
			assertEquals(-i,f.value(),1E-7);
			assertEquals(-1,f.x(),1E-8);assertEquals(0,f.y(),1E-8);assertEquals(0,f.z(),1E-8);
		}
	}

	@Test
	void facetsAndWeightsSurviveCacheEvictionWithoutSeams() {
		CliffEnvelope.Density density=(x,y,z)->-x+0.5*Math.sin(z/20.0)+0.2*Math.sin(y/30.0);
		CliffWall a=wall(17,density),b=wall(17,density);
		for(int i=0;i<1400;i++) {a.field(i*37,i%130,-i*29);a.weight(0,i%130,-i*29,100);}
		for(double z=-65;z<65;z+=0.77) {
			assertEquals(a.field(0,80,z).value(),b.field(0,80,z).value(),1E-9);
			assertEquals(a.weight(0,80,z,100),b.weight(0,80,z,100),1E-9);
			assertEquals(a.field(0,80,z-1E-7).value(),b.field(0,80,z+1E-7).value(),1E-6);
		}
	}

	@Test
	void sparseJointsLeaveMostOfTheFaceIntactAndDoNotLoopAroundPanels() {
		CliffWall wall=wall(42,(x,y,z)->-x);
		int seams=0,total=0;
		for(int y=60;y<180;y+=3) for(double z=-150;z<150;z+=0.25) {
			if(wall.joint(0,y,z,-1,0)>0.05) seams++;total++;
		}
		assertTrue(seams>20,"fixture missed all primary joints");
		assertTrue(seams<total*0.06,"too much of the face is jointed");
	}

	@Test
	void wrongFacingAndDistantFacetsCannotCutTheOtherSideOfAMountain() {
		CliffWall wall=wall(42,(x,y,z)->-x);
		assertEquals(0,wall.retreat(0,80,0,1,0));
		assertEquals(0,wall.retreat(13,80,0,-1,0));
		for(double z=-80;z<80;z+=0.37) {
			double cut=wall.retreat(0,80,z,-1,0);
			assertTrue(cut>=3-1E-9&&cut<=CliffWall.CUT);
		}
	}
}
