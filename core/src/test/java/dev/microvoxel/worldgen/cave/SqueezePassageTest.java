package dev.microvoxel.worldgen.cave;

import static org.junit.jupiter.api.Assertions.*;
import dev.microvoxel.worldgen.cave.SubmergedPassage.Point;
import org.junit.jupiter.api.Test;

class SqueezePassageTest {
	private static SqueezePassage.Plan route(double dx,double drop,double dz,long seed) {
		var plan=SqueezePassage.connect(new Point(-20.5,70.8,-12.5),new Point(-20.5+dx,70.8-drop,-12.5+dz),seed);
		assertNotNull(plan);
		return plan;
	}
	private static final double[][] ENDS={{12,9,3},{-17,13,-9},{2,21,-26},{24,19,14}};

	@Test void routesAreDeterministicAndDependOnTheSalt() {
		assertEquals(route(12,9,3,5),route(12,9,3,5));
		assertNotEquals(route(12,9,3,5).sections(),route(12,9,3,6).sections());
		assertNull(SqueezePassage.connect(new Point(0,60,0),new Point(10,45,0),1),"Steeper than one crawls back up");
	}
	@Test void floorsOnlyDescendNeverTooSteeplyFromEntranceToCave() {
		for(long seed=0;seed<16;seed++) for(double[] end:ENDS) {
			var p=route(end[0],end[1],end[2],seed);
			assertEquals(p.entrance(),p.sections().get(0).floor());
			assertEquals(0,p.cave().subtract(p.sections().get(p.sections().size()-1).floor()).length(),1e-6);
			for(int i=1;i<p.sections().size();i++) {
				var a=p.sections().get(i-1).floor();var b=p.sections().get(i).floor();
				double level=Math.hypot(b.x()-a.x(),b.z()-a.z()),fall=a.y()-b.y();
				assertTrue(fall>=-1e-9,"Climbs at "+i);
				// Level distances are chords of the bends that gradients are measured along.
				assertTrue(fall<=SqueezePassage.MAX_GRADIENT*1.01*level+1e-6,"Too steep at "+i+": "+fall/level);
			}
		}
	}
	@Test void aCrawlingBodyFitsAllTheWayInWholeQuarterCells() {
		for(long seed=0;seed<8;seed++) for(double[] end:ENDS) {
			var p=route(end[0],end[1],end[2],seed);
			for(int i=1;i<p.sections().size();i++) for(double t:new double[]{0,.5,1}) {
				var q=p.sections().get(i-1).floor().scale(1-t).add(p.sections().get(i).floor().scale(t));
				// Resting on what a grazing cut may leave of the floor, at most a little under a quarter over it.
				double bottom=q.y()+.2,top=bottom+SqueezePassage.BODY_HEIGHT,b=SqueezePassage.BODY;
				for(int x=quarter(q.x()-b);x<=quarter(q.x()+b-1e-6);x++)
					for(int y=quarter(bottom);y<=quarter(top-1e-6);y++)
						for(int z=quarter(q.z()-b);z<=quarter(q.z()+b-1e-6);z++)
							for(int e=0;e<8;e++)
								assertTrue(p.opens((x*2+(e&1)+.5)/8,(y*2+(e>>1&1)+.5)/8,(z*2+(e>>2)+.5)/8),
										"seed="+seed+" i="+i+" t="+t+": body meets rock at quarter "+x+","+y+","+z);
			}
		}
	}
	private static int quarter(double v) { return (int)Math.floor(v*4); }
	@Test void blockEighthsMatchTheWholePassage() {
		var p=route(-17,13,-9,3);
		int opened=0;
		for(int x=(int)Math.floor(p.minX());x<Math.ceil(p.maxX());x++)
			for(int y=(int)Math.floor(p.minY());y<Math.ceil(p.maxY());y++)
				for(int z=(int)Math.floor(p.minZ());z<Math.ceil(p.maxZ());z++) {
					long[] fine=p.fine(x,y,z);
					boolean any=false;
					for(int ey=0;ey<8;ey++)for(int ez=0;ez<8;ez++)for(int ex=0;ex<8;ex++) {
						boolean open=p.opens(x+(ex+.5)/8,y+(ey+.5)/8,z+(ez+.5)/8);
						any|=open;
						assertEquals(open,fine!=null && (fine[ey]>>>(ex+8*ez)&1)!=0,"at "+x+","+y+","+z+" eighth "+ex+","+ey+","+ez);
					}
					if(!any) assertNull(fine); else opened++;
				}
		assertTrue(opened>100);
		for(int x=-30;x<30;x+=7) assertNull(p.fine(x+100,70,x),"Far from the passage");
	}
	@Test void passagesWindAndAlternateSqueezesWithRoomToStand() {
		int squeezes=0,standing=0,rooms=0;
		for(long seed=0;seed<16;seed++) {
			var p=route(24,19,14,seed);
			assertTrue(p.length()>Math.hypot(24,14)*1.08,"Barely winds: "+p.length());
			boolean squeeze=false,stand=false;
			for(var s:p.sections()) {
				squeeze|=s.width()<.7 && s.height()<1.2;
				stand|=s.height()>2.1;
				rooms+=s.width()>1.6?1:0;
			}
			squeezes+=squeeze?1:0;standing+=stand?1:0;
		}
		assertTrue(squeezes>=8,"squeezes="+squeezes);
		assertTrue(standing>=8,"standing="+standing);
		assertTrue(rooms>0);
	}
	@Test void theFloorIsLeftUnderThePassage() {
		var p=route(24,19,14,2);
		// The body's room reaches down to the lowest floor under it, at most its half diagonal down the steepest slope.
		for(var s:p.sections()) assertFalse(p.opens(s.floor().x(),s.floor().y()-1.05,s.floor().z()),"Floor is cut away at "+s.along());
	}
}
