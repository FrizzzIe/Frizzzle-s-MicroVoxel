package dev.microvoxel.client.compat;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class VoxyBoundaryShadersTest {
	private static final String VERTEX = "#version 460 core\nvec4 negInnerBlock;\nvoid main() {\n"
			+ "gl_Position = MVP * vec4(vec3(cubeCornerI+origin), 1);\n"
			+ "gl_Position.z += CLOSER_SIGN*0.0005f;//Bring closer to camera\n}";

	@AfterEach void reset() {
		System.clearProperty("microvoxel.voxyBoundaryOverlap");
		VoxyBoundaryShaders.patch("voxy:chunkoutline/outline.vsh", "unsupported");
	}

	@Test void onlyBoundaryShadersAreAdapted() {
		System.setProperty("microvoxel.voxyBoundaryOverlap", "true");
		String actual = VoxyBoundaryShaders.patch("voxy:chunkoutline/outline.vsh", VERTEX);
		assertTrue(actual.contains("microvoxelBoundaryPosition = vec3(cubeCornerI+origin)"));
		assertFalse(actual.contains("gl_Position.z +="));
		assertTrue(VoxyBoundaryShaders.patch("voxy:chunkoutline/outline.fsh", "original").contains("planeDistance"));
		assertEquals("original", VoxyBoundaryShaders.patch("voxy:lod/gl46/quads.frag", "original"));
	}

	@Test void unsupportedVertexKeepsBothStagesOriginalAfterReload() {
		System.setProperty("microvoxel.voxyBoundaryOverlap", "true");
		VoxyBoundaryShaders.patch("voxy:chunkoutline/outline.vsh", VERTEX);
		assertEquals("unsupported", VoxyBoundaryShaders.patch("voxy:chunkoutline/outline.vsh", "unsupported"));
		assertEquals("original", VoxyBoundaryShaders.patch("voxy:chunkoutline/outline.fsh", "original"));
	}

	@Test void overlapIsOffUnlessAskedFor() {
		assertEquals(VERTEX, VoxyBoundaryShaders.patch("voxy:chunkoutline/outline.vsh", VERTEX));
		assertEquals("original", VoxyBoundaryShaders.patch("voxy:chunkoutline/outline.fsh", "original"));
	}
}
