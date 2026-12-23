package dev.microvoxel.terrain.storage;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import dev.microvoxel.terrain.rock.RockBody;

class TerrainSectionBodiesTest {
	private static RockBody stone(double x, float tilt) {
		float cos = (float) Math.cos(tilt), sin = (float) Math.sin(tilt);
		return new RockBody(x, 70.5, 3.25, new float[] { cos, sin, 0, 2, -cos, -sin, 0, 2, -sin, cos, 0, 1, sin, -cos, 0, 1, 0, 0, 1, 1.5f, 0, 0, -1, 1.5f }, 2);
	}

	@Test
	void aSectionWithoutStonesIsWrittenAsItAlwaysWas() throws IOException {
		TerrainSectionSnapshot section = TerrainSectionSnapshot.EMPTY.with(7, 0xffL).with(900, 0xf0f0L);
		byte[] bytes = TerrainSectionCodec.encode(section);
		assertEquals(TerrainSectionCodec.FORMAT_VERSION, bytes[0]);
		assertEquals(12 + 2 * 10, bytes.length);
		assertEquals(0, TerrainSectionCodec.decode(bytes).bodies().length);
	}

	@Test
	void stonesAreKeptWithTheirSection() throws IOException {
		RockBody first = stone(4.5, 0.3f), second = stone(9.25, -0.2f);
		TerrainSectionSnapshot section = TerrainSectionSnapshot.EMPTY.with(7, 0xffL).with(900, 0xf0f0L).withBodies(new RockBody[] { first, second });
		assertEquals(3, section.revision());
		byte[] bytes = TerrainSectionCodec.encode(section);
		assertEquals(TerrainSectionCodec.BODIES_VERSION, bytes[0]);
		assertTrue(bytes.length <= TerrainSectionCodec.MAX_BYTES);
		TerrainSectionSnapshot read = TerrainSectionCodec.decode(bytes);
		assertEquals(section.revision(), read.revision());
		assertEquals(0xffL, read.mask(7));
		assertEquals(0xf0f0L, read.mask(900));
		assertArrayEquals(section.bodies(), read.bodies());
		assertEquals(first.cells(4, 70, 3), read.bodies()[0].cells(4, 70, 3));
		// Edits to the cells keep the stones, and they go with the last of the cells.
		assertArrayEquals(section.bodies(), read.with(8, 1).bodies());
		TerrainSectionSnapshot.Builder builder = read.edit();
		builder.set(12, 5);
		assertArrayEquals(section.bodies(), builder.build().bodies());
		assertEquals(0, read.with(7, 0).with(900, 0).bodies().length);
		assertEquals(0, TerrainSectionSnapshot.EMPTY.withBodies(new RockBody[] { first }).bodies().length);
		assertSame(TerrainSectionCodec.shared(stone(4.5, 0.3f)), read.bodies()[0]);
	}

	@Test
	void aFullSectionOfStonesFits() throws IOException {
		RockBody[] bodies = new RockBody[RockBody.MAX_PER_SECTION];
		for (int i = 0; i < bodies.length; i++) {
			float[] planes = new float[RockBody.MAX_PLANES * 4];
			for (int plane = 0; plane < RockBody.MAX_PLANES; plane++) {
				double angle = plane * Math.PI * 2 / (RockBody.MAX_PLANES - 2);
				float[] normal = plane == 0 ? new float[] { 0, 1, 0 } : plane == 1 ? new float[] { 0, -1, 0 } : new float[] { (float) Math.cos(angle), 0, (float) Math.sin(angle) };
				System.arraycopy(normal, 0, planes, plane * 4, 3);
				planes[plane * 4 + 3] = 1.5f;
			}
			bodies[i] = new RockBody(i * 0.25, 70, 0, planes, 1);
		}
		TerrainSectionSnapshot.Builder builder = new TerrainSectionSnapshot.Builder();
		for (int i = 0; i < 4096; i++) {
			// In every quarter layer, that each eighth layer of the block may be of it.
			builder.set(i, 0x0001_0001_0001_ffffL | (long) i << 20);
		}
		builder.bodies(bodies);
		byte[] bytes = TerrainSectionCodec.encode(builder.build());
		assertTrue(bytes[0] == TerrainSectionCodec.BODIES_VERSION || bytes[0] == TerrainSectionCodec.V5_VERSION);
		assertArrayEquals(bodies, TerrainSectionCodec.decode(bytes).bodies());
		// And with a second material in every block.
		for (int i = 0; i < 4096; i++) {
			builder.hybrid(i, new TerrainHybrid(0xffL, i & 255));
		}
		// And with eighth cells in every one, of every layer.
		for (int i = 0; i < 4096; i++) {
			long[] layers = TerrainFine.whole(0x0001_0001_0001_ffffL | (long) i << 20);
			layers[0] &= ~1L;
			builder.fine(i, TerrainFine.of(layers));
		}
		bytes = TerrainSectionCodec.encode(builder.build());
		assertEquals(TerrainSectionCodec.V5_VERSION, bytes[0]);
		assertTrue(bytes.length < TerrainSectionCodec.MAX_BYTES / 2, "Codec v5 should compress full section well below MAX_BYTES, got " + bytes.length);
		TerrainSectionSnapshot read = TerrainSectionCodec.decode(bytes);
		assertArrayEquals(bodies, read.bodies());
		assertEquals(new TerrainHybrid(0xffL, 4095 & 255), read.hybrid(4095));
		assertEquals(builder.fine(4095), read.fine(4095));
		assertFalse(read.fine(4095).has(0, 0, 0));
		assertThrows(IllegalArgumentException.class, () -> builder.bodies(new RockBody[RockBody.MAX_PER_SECTION + 1]));
	}

	@Test
	void stonesThatAreNotStonesAreRefused() {
		TerrainSectionSnapshot section = TerrainSectionSnapshot.EMPTY.with(7, 0xffL).withBodies(new RockBody[] { stone(4.5, 0.3f) });
		byte[] bytes = TerrainSectionCodec.encode(section);
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(Arrays.copyOf(bytes, bytes.length - 1)));
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(Arrays.copyOf(bytes, bytes.length + 1)));
		byte[] none = bytes.clone();
		none[12 + 10 + 1] = 0;
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(none));
		byte[] open = bytes.clone();
		// The first plane's distance: a stone that reaches further than a stone may.
		int distance = 12 + 10 + 2 + 26 + 12;
		open[distance] = 0x42;
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(open));
		byte[] twice = TerrainSectionCodec.encode(TerrainSectionSnapshot.EMPTY.with(7, 0xffL).withBodies(new RockBody[] { stone(4.5, 0.3f), stone(5.5, 0.3f) }));
		int body = 26 + 6 * 16;
		System.arraycopy(twice, 12 + 10 + 2, twice, 12 + 10 + 2 + body, body);
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(twice));
		byte[] old = bytes.clone();
		old[0] = TerrainSectionCodec.FORMAT_VERSION;
		assertThrows(IOException.class, () -> TerrainSectionCodec.decode(old));
	}
}
