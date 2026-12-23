package dev.microvoxel.client.compat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import dev.microvoxel.config.DevFlags;

/**
 * Allow LOD to fill recessed section seams only where the near renderer left a pixel uncovered.
 * <p>
 * Superseded by the whole-block edge of {@code dev.microvoxel.client.model.DarkTerrain}, which leaves no recess to
 * fill, and off unless {@code -Dmicrovoxel.voxyBoundaryOverlap=true} asks for it, to compare.
 */
public final class VoxyBoundaryShaders {
	private static final String VERTEX = "voxy:chunkoutline/outline.vsh";
	private static final String FRAGMENT = "voxy:chunkoutline/outline.fsh";
	private static final String POSITION = "gl_Position = MVP * vec4(vec3(cubeCornerI+origin), 1);";
	private static boolean compatibleVertex;

	private VoxyBoundaryShaders() {}

	public static boolean enabled() {
		return compatibleVertex && DevFlags.voxyBoundaryOverlap();
	}

	public static synchronized String patch(String id, String source) {
		if (VERTEX.equals(id)) {
			compatibleVertex = DevFlags.voxyBoundaryOverlap()
					&& source.contains(POSITION) && source.contains("void main() {")
					&& source.contains("vec4 negInnerBlock;");
			if (!compatibleVertex) return source;
			return source.replace("void main() {", "out vec3 microvoxelBoundaryPosition;\n\nvoid main() {")
					.replace(POSITION, "microvoxelBoundaryPosition = vec3(cubeCornerI+origin);\n    " + POSITION)
					.replaceAll("(?m)^\\s*gl_Position\\.z\\s*\\+=\\s*CLOSER_SIGN\\s*\\*\\s*0\\.0005f\\s*;[^\\n]*", "");
		}
		if (!FRAGMENT.equals(id) || !compatibleVertex) return source;
		try (var stream = VoxyBoundaryShaders.class.getResourceAsStream("/assets/microvoxel/shaders/voxy_boundary.fsh")) {
			if (stream == null) throw new IllegalStateException("Missing Microvoxel Voxy boundary shader");
			return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException error) {
			throw new UncheckedIOException(error);
		}
	}
}
