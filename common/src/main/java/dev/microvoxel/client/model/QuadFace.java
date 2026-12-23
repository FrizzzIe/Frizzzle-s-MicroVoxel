package dev.microvoxel.client.model;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;

/**
 * A quad that is an axis-aligned rectangle: {@code normal} is the axis it is perpendicular to, and its edges
 * from the first vertex to the second and to the fourth run along {@code first} and {@code second}.
 *
 * <p>When built with {@link SpriteAlphaBounds} for cutout/translucent blocks, opaque pixel bounds are tracked
 * separately from geometric bounds so completely transparent overlay slices are still skipped at zero runtime cost,
 * while visible overlay slices keep bit-identical vertex coordinates to any coplanar base quad (preserving OpenGL
 * depth invariance and preventing Z-fighting).
 */
final class QuadFace {
	/** Ints per vertex of a baked quad: position, colour, texture, light, normal. */
	static final int STRIDE = DefaultVertexFormat.BLOCK.getVertexSize() / Integer.BYTES;
	static final float EPSILON = 1.0E-4F;
	private static final int TEXTURE = 4;

	private final BakedQuad quad;
	private final int normal, first, second;
	private final int[] vertices;
	private final float firstMin, firstMax, secondMin, secondMax;
	private final float alphaFirstMin, alphaFirstMax, alphaSecondMin, alphaSecondMax;
	private final SpriteAlphaBounds alpha;
	private final boolean empty;
	private final boolean hasTightAlpha;
	private final boolean hasInteriorHoles;
	private final float spriteU0, invSpanU, spriteV0, invSpanV;

	private QuadFace(BakedQuad quad, int normal, int first, int second, int[] vertices,
			float firstMin, float firstMax, float secondMin, float secondMax,
			float alphaFirstMin, float alphaFirstMax, float alphaSecondMin, float alphaSecondMax,
			SpriteAlphaBounds alpha, boolean empty, boolean hasTightAlpha, boolean hasInteriorHoles,
			float spriteU0, float invSpanU, float spriteV0, float invSpanV) {
		this.quad = quad;
		this.normal = normal;
		this.first = first;
		this.second = second;
		this.vertices = vertices;
		this.firstMin = firstMin;
		this.firstMax = firstMax;
		this.secondMin = secondMin;
		this.secondMax = secondMax;
		this.alphaFirstMin = alphaFirstMin;
		this.alphaFirstMax = alphaFirstMax;
		this.alphaSecondMin = alphaSecondMin;
		this.alphaSecondMax = alphaSecondMax;
		this.alpha = alpha;
		this.empty = empty;
		this.hasTightAlpha = hasTightAlpha;
		this.hasInteriorHoles = hasInteriorHoles;
		this.spriteU0 = spriteU0;
		this.invSpanU = invSpanU;
		this.spriteV0 = spriteV0;
		this.invSpanV = invSpanV;
	}

	BakedQuad quad() { return quad; }
	int normal() { return normal; }
	int first() { return first; }
	int second() { return second; }
	int[] vertices() { return vertices; }
	float firstMin() { return firstMin; }
	float firstMax() { return firstMax; }
	float secondMin() { return secondMin; }
	float secondMax() { return secondMax; }
	float alphaFirstMin() { return alphaFirstMin; }
	float alphaFirstMax() { return alphaFirstMax; }
	float alphaSecondMin() { return alphaSecondMin; }
	float alphaSecondMax() { return alphaSecondMax; }
	SpriteAlphaBounds alpha() { return alpha; }
	boolean empty() { return empty; }
	boolean hasTightAlpha() { return hasTightAlpha; }
	boolean hasInteriorHoles() { return hasInteriorHoles; }
	float spriteU0() { return spriteU0; }
	float invSpanU() { return invSpanU; }
	float spriteV0() { return spriteV0; }
	float invSpanV() { return invSpanV; }

	/** @return null if the quad is not an axis-aligned rectangle */
	@Nullable
	static QuadFace of(BakedQuad quad) {
		return of(quad, SpriteAlphaBounds.FULL);
	}

	/** @return null if the quad is not an axis-aligned rectangle */
	@Nullable
	static QuadFace of(BakedQuad quad, SpriteAlphaBounds alpha) {
		TextureAtlasSprite sprite = QuadAccess.sprite(quad);
		if (sprite != null && !alpha.isFullOpaque()) {
			return of(quad, alpha, sprite.getU0(), sprite.getU1(), sprite.getV0(), sprite.getV1());
		}
		return of(quad, alpha, 0.0f, 0.0f, 0.0f, 0.0f);
	}

	/** Package-private overload accepting explicit atlas UV bounds so alpha trimming can be unit tested headlessly. */
	@Nullable
	static QuadFace of(BakedQuad quad, SpriteAlphaBounds alpha, float spriteU0, float spriteU1, float spriteV0, float spriteV1) {
		int[] vertices = QuadAccess.vertices(quad);
		if (vertices.length != 4 * STRIDE) {
			return null;
		}
		int normal = QuadAccess.direction(quad).getAxis().ordinal();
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
		if (first < 0 || second < 0) {
			return null;
		}
		float f0 = position(vertices, 0, first);
		float fEdge = position(vertices, 1, first) - f0;
		float s0 = position(vertices, 0, second);
		float sEdge = position(vertices, 3, second) - s0;
		float fMin = Math.min(f0, f0 + fEdge);
		float fMax = Math.max(f0, f0 + fEdge);
		float sMin = Math.min(s0, s0 + sEdge);
		float sMax = Math.max(s0, s0 + sEdge);

		if (alpha.empty) {
			return new QuadFace(quad, normal, first, second, vertices, fMin, fMax, sMin, sMax,
					fMin, fMax, sMin, sMax, alpha, true, false, false, 0.0f, 0.0f, 0.0f, 0.0f);
		}
		float alphaFMin = fMin, alphaFMax = fMax, alphaSMin = sMin, alphaSMax = sMax;
		boolean hasTightAlpha = false;
		float spanU = spriteU1 - spriteU0;
		float spanV = spriteV1 - spriteV0;
		boolean validSpan = Math.abs(spanU) > 1.0e-7f && Math.abs(spanV) > 1.0e-7f;
		float invSpanU = validSpan ? 1.0f / spanU : 0.0f;
		float invSpanV = validSpan ? 1.0f / spanV : 0.0f;
		boolean empty = false;
		if (validSpan && alpha.hasTightBounds()) {
			float uOrigin = Float.intBitsToFloat(vertices[TEXTURE]);
			float duFirst = Float.intBitsToFloat(vertices[STRIDE + TEXTURE]) - uOrigin;
			float duSecond = Float.intBitsToFloat(vertices[3 * STRIDE + TEXTURE]) - uOrigin;
			float vOrigin = Float.intBitsToFloat(vertices[TEXTURE + 1]);
			float dvFirst = Float.intBitsToFloat(vertices[STRIDE + TEXTURE + 1]) - vOrigin;
			float dvSecond = Float.intBitsToFloat(vertices[3 * STRIDE + TEXTURE + 1]) - vOrigin;

			float sU0 = (uOrigin - spriteU0) * invSpanU;
			float dsUF = duFirst * invSpanU;
			float dsUS = duSecond * invSpanU;
			float sV0 = (vOrigin - spriteV0) * invSpanV;
			float dsVF = dvFirst * invSpanV;
			float dsVS = dvSecond * invSpanV;

			float aFMin = 0.0f, aFMax = 1.0f, aSMin = 0.0f, aSMax = 1.0f;
			boolean axisAlignedUv = false;
			if (Math.abs(dsVF) <= 1.0e-5f && Math.abs(dsUS) <= 1.0e-5f) {
				axisAlignedUv = true;
				long fRange = intersectParam(sU0, dsUF, alpha.minU, alpha.maxU);
				long sRange = intersectParam(sV0, dsVS, alpha.minV, alpha.maxV);
				aFMin = Float.intBitsToFloat((int) (fRange >>> 32));
				aFMax = Float.intBitsToFloat((int) fRange);
				aSMin = Float.intBitsToFloat((int) (sRange >>> 32));
				aSMax = Float.intBitsToFloat((int) sRange);
			} else if (Math.abs(dsUF) <= 1.0e-5f && Math.abs(dsVS) <= 1.0e-5f) {
				axisAlignedUv = true;
				long fRange = intersectParam(sV0, dsVF, alpha.minV, alpha.maxV);
				long sRange = intersectParam(sU0, dsUS, alpha.minU, alpha.maxU);
				aFMin = Float.intBitsToFloat((int) (fRange >>> 32));
				aFMax = Float.intBitsToFloat((int) fRange);
				aSMin = Float.intBitsToFloat((int) (sRange >>> 32));
				aSMax = Float.intBitsToFloat((int) sRange);
			}
			if (axisAlignedUv) {
				if (aFMax <= aFMin || aSMax <= aSMin) {
					empty = true;
				} else {
					float fa = f0 + aFMin * fEdge, fb = f0 + aFMax * fEdge;
					float sa = s0 + aSMin * sEdge, sb = s0 + aSMax * sEdge;
					alphaFMin = Math.min(fa, fb);
					alphaFMax = Math.max(fa, fb);
					alphaSMin = Math.min(sa, sb);
					alphaSMax = Math.max(sa, sb);
					if (alphaFMax - alphaFMin < EPSILON || alphaSMax - alphaSMin < EPSILON) {
						empty = true;
					} else {
						hasTightAlpha = alphaFMin > fMin + EPSILON || alphaFMax < fMax - EPSILON
								|| alphaSMin > sMin + EPSILON || alphaSMax < sMax - EPSILON;
					}
				}
			}
		}
		boolean interiorHoles = !empty && validSpan && alpha.hasInteriorHoles;
		return new QuadFace(quad, normal, first, second, vertices, fMin, fMax, sMin, sMax,
				alphaFMin, alphaFMax, alphaSMin, alphaSMax, alpha, empty, hasTightAlpha, interiorHoles,
				spriteU0, invSpanU, spriteV0, invSpanV);
	}

	/**
	 * Intersects {@code t in [0, 1]} such that {@code s0 + t * ds in [boundMin, boundMax]},
	 * leaving full-span edges ({@code boundMin == 0} or {@code boundMax == 1}) untouched to avoid UV-shrink seam gaps.
	 */
	private static long intersectParam(float s0, float ds, float boundMin, float boundMax) {
		if (boundMin <= 0.0f && boundMax >= 1.0f) {
			return packRange(0.0f, 1.0f);
		}
		if (Math.abs(ds) <= 1.0e-6f) {
			if (s0 < boundMin || s0 > boundMax) {
				return packRange(1.0f, 0.0f);
			}
			return packRange(0.0f, 1.0f);
		}
		float tLo = 0.0f, tHi = 1.0f;
		if (ds > 0.0f) {
			if (boundMin > 0.0f) tLo = Math.max(tLo, (boundMin - s0) / ds);
			if (boundMax < 1.0f) tHi = Math.min(tHi, (boundMax - s0) / ds);
		} else {
			if (boundMax < 1.0f) tLo = Math.max(tLo, (boundMax - s0) / ds);
			if (boundMin > 0.0f) tHi = Math.min(tHi, (boundMin - s0) / ds);
		}
		return packRange(tLo, tHi);
	}

	private static long packRange(float lo, float hi) {
		return ((long) Float.floatToRawIntBits(lo) << 32) | (Float.floatToRawIntBits(hi) & 0xFFFFFFFFL);
	}

	static float position(int[] vertices, int vertex, int axis) {
		return Float.intBitsToFloat(vertices[vertex * STRIDE + axis]);
	}

	float plane() {
		return position(vertices, 0, normal);
	}

	/** The part of this quad, moved by {@code shift}, that is between {@code from} and {@code to}, if any. */
	@Nullable
	BakedQuad cut(float[] shift, float[] from, float[] to) {
		if (empty) return null;
		int[] source = vertices;
		float firstOrigin = position(source, 0, first) + shift[first];
		float firstEdge = position(source, 1, first) + shift[first] - firstOrigin;
		float firstLow = Math.max(firstMin + shift[first], from[first]);
		float firstHigh = Math.min(firstMax + shift[first], to[first]);
		float secondOrigin = position(source, 0, second) + shift[second];
		float secondEdge = position(source, 3, second) + shift[second] - secondOrigin;
		float secondLow = Math.max(secondMin + shift[second], from[second]);
		float secondHigh = Math.min(secondMax + shift[second], to[second]);
		if (firstHigh - firstLow < EPSILON || secondHigh - secondLow < EPSILON) return null;
		if (hasTightAlpha) {
			float alphaFLow = Math.max(alphaFirstMin + shift[first], firstLow);
			float alphaFHigh = Math.min(alphaFirstMax + shift[first], firstHigh);
			float alphaSLow = Math.max(alphaSecondMin + shift[second], secondLow);
			float alphaSHigh = Math.min(alphaSecondMax + shift[second], secondHigh);
			if (alphaFHigh - alphaFLow < EPSILON || alphaSHigh - alphaSLow < EPSILON) return null;
		}
		// Reject empty intersections before copying the vertex payload; all four vertices use these bounds.
		int[] vertices = source.clone();
		float uMin = Float.POSITIVE_INFINITY, uMax = Float.NEGATIVE_INFINITY;
		float vMin = Float.POSITIVE_INFINITY, vMax = Float.NEGATIVE_INFINITY;
		for (int vertex = 0; vertex < 4; vertex++) {
			float firstPosition = Math.clamp(position(source, vertex, first) + shift[first], firstLow, firstHigh);
			float secondPosition = Math.clamp(position(source, vertex, second) + shift[second], secondLow, secondHigh);
			vertices[vertex * STRIDE + normal] = Float.floatToRawIntBits(position(source, vertex, normal) + shift[normal]);
			vertices[vertex * STRIDE + first] = Float.floatToRawIntBits(firstPosition);
			vertices[vertex * STRIDE + second] = Float.floatToRawIntBits(secondPosition);
			float alongFirst = (firstPosition - firstOrigin) / firstEdge;
			float alongSecond = (secondPosition - secondOrigin) / secondEdge;
			float uOrig = Float.intBitsToFloat(source[TEXTURE]);
			float uVal = uOrig + alongFirst * (Float.intBitsToFloat(source[STRIDE + TEXTURE]) - uOrig)
					+ alongSecond * (Float.intBitsToFloat(source[3 * STRIDE + TEXTURE]) - uOrig);
			float vOrig = Float.intBitsToFloat(source[TEXTURE + 1]);
			float vVal = vOrig + alongFirst * (Float.intBitsToFloat(source[STRIDE + TEXTURE + 1]) - vOrig)
					+ alongSecond * (Float.intBitsToFloat(source[3 * STRIDE + TEXTURE + 1]) - vOrig);
			vertices[vertex * STRIDE + TEXTURE] = Float.floatToRawIntBits(uVal);
			vertices[vertex * STRIDE + TEXTURE + 1] = Float.floatToRawIntBits(vVal);
			if (hasInteriorHoles) {
				if (uVal < uMin) uMin = uVal;
				if (uVal > uMax) uMax = uVal;
				if (vVal < vMin) vMin = vVal;
				if (vVal > vMax) vMax = vVal;
			}
		}
		if (hasInteriorHoles) {
			float nU0 = (uMin - spriteU0) * invSpanU;
			float nU1 = (uMax - spriteU0) * invSpanU;
			float nV0 = (vMin - spriteV0) * invSpanV;
			float nV1 = (vMax - spriteV0) * invSpanV;
			if (!alpha.intersectsNormalizedUv(Math.min(nU0, nU1), Math.max(nU0, nU1), Math.min(nV0, nV1), Math.max(nV0, nV1))) {
				return null;
			}
		}
		return QuadAccess.create(vertices, QuadAccess.tintIndex(quad), QuadAccess.direction(quad), QuadAccess.sprite(quad), QuadAccess.shade(quad), QuadAccess.lightEmission(quad));
	}
}
