package dev.microvoxel.client.model;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;

import net.minecraft.client.renderer.block.model.BakedQuad;

/** First-round reference retained for differential development probes.
 *
 * A quad that is an axis-aligned rectangle: {@code normal} is the axis it is perpendicular to, and its edges
 * from the first vertex to the second and to the fourth run along {@code first} and {@code second}.
 */
record ReferenceQuadFace(BakedQuad quad, int normal, int first, int second) {
	/** Ints per vertex of a baked quad: position, colour, texture, light, normal. */
	static final int STRIDE = DefaultVertexFormat.BLOCK.getVertexSize() / Integer.BYTES;
	static final float EPSILON = 1.0E-4F;
	private static final int TEXTURE = 4;

	/** @return null if the quad is not such a rectangle */
	@Nullable
	static ReferenceQuadFace of(BakedQuad quad) {
		int[] vertices = quad.getVertices();
		if (vertices.length != 4 * STRIDE) {
			return null;
		}
		int normal = quad.getDirection().getAxis().ordinal();
		int first = -1, second = -1;
		for (int axis = 0; axis < 3; axis++) {
			float toSecond = position(vertices, 1, axis) - position(vertices, 0, axis);
			float toFourth = position(vertices, 3, axis) - position(vertices, 0, axis);
			// A rectangle's third vertex is where its two edges lead.
			if (Math.abs(position(vertices, 0, axis) + toSecond + toFourth - position(vertices, 2, axis)) > EPSILON) {
				return null;
			}
			boolean alongFirst = Math.abs(toSecond) > EPSILON, alongSecond = Math.abs(toFourth) > EPSILON;
			if (axis == normal ? alongFirst || alongSecond : alongFirst == alongSecond) {
				return null;
			}
			if (alongFirst) {
				first = axis;
			} else if (alongSecond) {
				second = axis;
			}
		}
		return first < 0 || second < 0 ? null : new ReferenceQuadFace(quad, normal, first, second);
	}

	static float position(int[] vertices, int vertex, int axis) {
		return Float.intBitsToFloat(vertices[vertex * STRIDE + axis]);
	}

	float plane() {
		return position(quad.getVertices(), 0, normal);
	}

	/** The part of this quad, moved by {@code shift}, that is between {@code from} and {@code to}, if any. */
	@Nullable
	BakedQuad cut(float[] shift, float[] from, float[] to) {
		int[] source = quad.getVertices();
		int[] vertices = source.clone();
		for (int vertex = 0; vertex < 4; vertex++) {
			// How far along the two edges the vertex ends up, which is also how its texture coordinates mix.
			float alongFirst = 0, alongSecond = 0;
			for (int axis = 0; axis < 3; axis++) {
				float position = position(source, vertex, axis) + shift[axis];
				if (axis != normal) {
					float origin = position(source, 0, axis) + shift[axis];
					float edge = position(source, axis == first ? 1 : 3, axis) + shift[axis] - origin;
					float low = Math.max(Math.min(origin, origin + edge), from[axis]);
					float high = Math.min(Math.max(origin, origin + edge), to[axis]);
					if (high - low < EPSILON) {
						return null;
					}
					position = Math.clamp(position, low, high);
					if (axis == first) {
						alongFirst = (position - origin) / edge;
					} else {
						alongSecond = (position - origin) / edge;
					}
				}
				vertices[vertex * STRIDE + axis] = Float.floatToRawIntBits(position);
			}
			for (int i = TEXTURE; i < TEXTURE + 2; i++) {
				float origin = Float.intBitsToFloat(source[i]);
				float value = origin + alongFirst * (Float.intBitsToFloat(source[STRIDE + i]) - origin)
						+ alongSecond * (Float.intBitsToFloat(source[3 * STRIDE + i]) - origin);
				vertices[vertex * STRIDE + i] = Float.floatToRawIntBits(value);
			}
		}
		return new BakedQuad(vertices, quad.getTintIndex(), quad.getDirection(), quad.getSprite(), quad.isShade());
	}
}
