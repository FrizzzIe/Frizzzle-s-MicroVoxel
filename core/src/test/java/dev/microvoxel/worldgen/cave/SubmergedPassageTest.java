package dev.microvoxel.worldgen.cave;

import static org.junit.jupiter.api.Assertions.*;
import java.util.HashSet;
import java.util.Set;
import dev.microvoxel.entity.PostureMath;
import org.junit.jupiter.api.Test;

class SubmergedPassageTest {
	private static SubmergedPassage.Plan route(int x,int y,int z,long seed) {
		return SubmergedPassage.connect(new SubmergedPassage.Node(-1,-1,15,-15.5,-15.5),
				new SubmergedPassage.Node(x,z,y,x*32+16.5,z*32+16.5),seed);
	}
	@Test void canonicalRoutesIncludeDifferentLevelsAndVerticalConnections() {
		for(var p:new SubmergedPassage.Plan[]{route(0,31,0,123),route(-1,31,-1,123)})
			assertEquals(p,SubmergedPassage.connect(p.to(),p.from(),123));
		assertEquals(route(0,31,0,123),route(0,31,0,123));
		assertNotEquals(route(0,31,0,123),route(0,31,0,456));
	}
	@Test void wholeQuartersOfEighthsFitTheRotatedTorsoThroughCurvesAndVerticalShafts() {
		for(long seed=0;seed<8;seed++) for(int[] end:new int[][]{{0,15,0},{0,31,-1},{-1,31,-1}}) {
			var p=route(end[0],end[1],end[2],seed);
			for(int i=1;i<p.sections().size();i++) for(double t:new double[]{0,.5,1}) {
				var a=p.sections().get(i-1);var b=p.sections().get(i);
				var c=a.center().scale(1-t).add(b.center().scale(t));
				var r=a.right().scale(1-t).add(b.right().scale(t)).unit();
				var u=a.up().scale(1-t).add(b.up().scale(t)).unit();
				var f=a.forward().scale(1-t).add(b.forward().scale(t)).unit();
				var size=PostureMath.size(new PostureMath.Frame(r.vector(),u.vector(),f.vector()));
				try { assertBox(p,c,size.x(),size.y(),size.z()); }
				catch(AssertionError failure) { throw new AssertionError("seed="+seed+" end="+java.util.Arrays.toString(end)+" i="+i+" t="+t+" center="+c+" size="+size,failure); }
			}
		}
	}
	private static void assertBox(SubmergedPassage.Plan p,SubmergedPassage.Point c,double sx,double sy,double sz) {
		for(int x=(int)Math.floor((c.x()-sx/2+1e-6)*4);x<=Math.floor((c.x()+sx/2-1e-6)*4);x++)
			for(int y=(int)Math.floor((c.y()-sy/2+1e-6)*4);y<=Math.floor((c.y()+sy/2-1e-6)*4);y++)
				for(int z=(int)Math.floor((c.z()-sz/2+1e-6)*4);z<=Math.floor((c.z()+sz/2-1e-6)*4);z++)
					// Every quarter cell the body is in is opened whole, so that no grazed block is left in its way.
					for(int e=0;e<8;e++)
						assertTrue(p.opens((x*2+(e&1)+.5)/8,(y*2+(e>>1&1)+.5)/8,(z*2+(e>>2)+.5)/8),"Rotated body meets rock at "+x+","+y+","+z);
	}
	@Test void framesStayOrthonormalAndRoughnessHasMacroVariation() {
		boolean steep=false,upright=false;
		for(long seed=0;seed<12;seed++) {
			var p=route(0,31,0,seed);
			double minW=9,maxW=0,minH=9,maxH=0;
			for(var s:p.sections()) {
				assertEquals(1,s.right().length(),1e-6); assertEquals(1,s.up().length(),1e-6); assertEquals(1,s.forward().length(),1e-6);
				assertEquals(0,s.right().dot(s.up()),1e-6); assertEquals(0,s.forward().dot(s.up()),1e-6);
				assertEquals(1,s.right().cross(s.up()).dot(s.forward()),1e-6);
				minW=Math.min(minW,s.width());maxW=Math.max(maxW,s.width());minH=Math.min(minH,s.aperture());maxH=Math.max(maxH,s.aperture());
				upright|=Math.abs(s.up().y())<.25;
			}
			assertTrue(maxW-minW>.15);assertTrue(maxH-minH>.025);
			steep|=route(-1,31,-1,seed).sections().stream().anyMatch(s->Math.abs(s.forward().y())>.9);
		}
		assertTrue(steep);assertTrue(upright);
	}
	@Test void levelEndpointsStillHaveVerticalCurvesAndStandingBottlenecks() {
		var p=route(0,15,0,2);
		double min=p.spine().stream().mapToDouble(SubmergedPassage.Point::y).min().orElseThrow();
		double max=p.spine().stream().mapToDouble(SubmergedPassage.Point::y).max().orElseThrow();
		assertTrue(max-min>.5);
		int blocked=0;
		for(var s:p.sections()) {
			var c=s.center();
			if(!p.opens(c.x(),c.y()+1.4,c.z())) blocked++;
		}
		assertTrue(blocked>10);
	}
	@Test void clippedChunksHaveIdenticalQuarterOccupancyIncludingNegativeCoordinates() {
		var p=route(0,31,-1,9);
		Set<String> all=new HashSet<>(),pieces=new HashSet<>();
		int ax=(int)Math.floor(p.minX()*4),bx=(int)Math.ceil(p.maxX()*4),ay=(int)Math.floor(p.minY()*4),by=(int)Math.ceil(p.maxY()*4),az=(int)Math.floor(p.minZ()*4),bz=(int)Math.ceil(p.maxZ()*4);
		for(int x=ax;x<bx;x++)for(int y=ay;y<by;y++)for(int z=az;z<bz;z++)if(p.opens((x+.5)/4,(y+.5)/4,(z+.5)/4)) all.add(x+","+y+","+z);
		for(int cx=Math.floorDiv(ax,64);cx<=Math.floorDiv(bx,64);cx++)for(int cz=Math.floorDiv(az,64);cz<=Math.floorDiv(bz,64);cz++) {
			if(!p.intersects(cx*16,cz*16))continue;
			for(int x=Math.max(ax,cx*64);x<Math.min(bx,(cx+1)*64);x++)for(int y=ay;y<by;y++)for(int z=Math.max(az,cz*64);z<Math.min(bz,(cz+1)*64);z++)
				if(p.opens((x+.5)/4,(y+.5)/4,(z+.5)/4))assertTrue(pieces.add(x+","+y+","+z));
		}
		assertTrue(all.size()>500);assertEquals(all,pieces);
	}
	@Test void sourceTileSearchIncludesFracturesThatBendBeyondEndpointTiles() {
		for(int seed=0;seed<20;seed++)for(int[] end:new int[][]{{0,15,0},{0,31,-1},{-1,31,-1},{0,15,-2}}) {
			var p=route(end[0],end[1],end[2],seed);
			for(int x=(int)Math.floor(p.minX()/16);x<=Math.floor(p.maxX()/16);x++)
				for(int z=(int)Math.floor(p.minZ()/16);z<=Math.floor(p.maxZ()/16);z++) {
					if(!p.intersects(x*16,z*16))continue;
					assertTrue(p.from().tileX()>=Math.floorDiv(x*16-40,32));assertTrue(p.from().tileX()<=Math.floorDiv(x*16+24,32));
					assertTrue(p.from().tileZ()>=Math.floorDiv(z*16-40,32));assertTrue(p.from().tileZ()<=Math.floorDiv(z*16+56,32));
				}
		}
	}
	@Test void acceleratedBlockEighthsMatchTheFullThreeDimensionalField() {
		var p=route(-1,31,-1,4);
		int opened=0;
		for(int x=-19;x<-12;x++)for(int y=12;y<34;y++)for(int z=-19;z<-12;z++) {
			long[] expected=new long[8];
			boolean any=false;
			for(int ex=0;ex<8;ex++)for(int ey=0;ey<8;ey++)for(int ez=0;ez<8;ez++)
				if(p.opens(x+(ex+.5)/8,y+(ey+.5)/8,z+(ez+.5)/8)) { expected[ey]|=1L<<dev.microvoxel.terrain.storage.TerrainFine.index(ex,ez); any=true; }
			long[] fine=p.fine(x,y,z);
			if(any) { assertArrayEquals(expected,fine); opened++; }
			else assertNull(fine);
		}
		assertTrue(opened>20);
	}
}
