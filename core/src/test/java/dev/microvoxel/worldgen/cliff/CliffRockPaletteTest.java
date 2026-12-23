package dev.microvoxel.worldgen.cliff;

import static org.junit.jupiter.api.Assertions.*;
import java.util.EnumSet;
import org.junit.jupiter.api.Test;

class CliffRockPaletteTest {
	@Test void stoneDominatesWhileSpecialRocksRemainInCoherentRegions() {
		int total=0,stone=0,sameNeighbor=0;
		var types=EnumSet.noneOf(CliffGeology.Rock.class);
		for(long seed:new long[]{42,710,711,271828,8675309,104729,1234567,20261012}) {
			var geology=new CliffGeology(seed);
			for(int x=-32;x<32;x++)for(int z=-32;z<32;z++) {
				double wx=x*137.31,wz=z*151.27;
				var rock=geology.rock(wx,wz);types.add(rock);total++;
				if(rock==CliffGeology.Rock.STONE)stone++;
				if(rock==geology.rock(wx+.25,wz+.25))sameNeighbor++;
			}
		}
		assertEquals(5,types.size());
		assertTrue(stone>total*.65 && stone<total*.85,"Stone must be the main rock without erasing all special regions");
		assertTrue(sameNeighbor>total*.98,"Colors must not become quarter-cell noise");
	}

	@Test void colorQueriesDoNotChangeGeometryOrDependOnCacheHistory() {
		var geology=new CliffGeology(710);
		for(int i=0;i<200;i++) {
			double x=i*173.3-19000,z=i*-219.7+25000,y=55+i*.3;
			var rock=geology.rock(x,z);double relief=geology.relief(x,y,z);
			for(int far=0;far<70;far++)geology.rock(far*400.7,far*-389.2);
			assertEquals(rock,geology.rock(x,z));
			assertEquals(rock,new CliffGeology(710).rock(x,z));
			assertEquals(relief,geology.relief(x,y,z));
			assertEquals(relief,new CliffGeology(710).relief(x,y,z));
		}
	}
}
