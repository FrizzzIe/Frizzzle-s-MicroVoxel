package dev.microvoxel.client.model;

import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;

/**
 * Pre-extracted, allocation-free descriptor of one axis-aligned {@link QuadFace} for direct vertex emission.
 * Captures exact vertex order, alpha-tightened geometric bounds, UV linear basis, tint index, shade flag, and sprite
 * once per resource reload.
 */
public final class DirectQuad {
	public static final float EPSILON = QuadFace.EPSILON;
	public final int normalAxis, firstAxis, secondAxis;
	public final float plane;
	public final float firstOrigin, firstEdge, firstMin, firstMax, invFirstEdge;
	public final float secondOrigin, secondEdge, secondMin, secondMax, invSecondEdge;
	/** Opaque-pixel culling bounds along firstAxis and secondAxis (never used to shrink emitted vertex positions). */
	public final float alphaFirstMin, alphaFirstMax, alphaSecondMin, alphaSecondMax;
	public final boolean hasTightAlpha;
	public final float uOrigin, duFirst, duSecond;
	public final float vOrigin, dvFirst, dvSecond;
	/** Per-vertex (0..3) original coordinate along firstAxis and secondAxis, preserving exact Minecraft winding. */
	public final float v0First, v1First, v2First, v3First;
	public final float v0Second, v1Second, v2Second, v3Second;
	public final int tintIndex;
	public final boolean shade;
	public final int lightEmission;
	public final TextureAtlasSprite sprite;
	public final Direction direction;
	/** Non-null alpha mask metadata when {@link #hasInteriorHoles} is true for 8 x 8 sub-rect transparency culling. */
	public final SpriteAlphaBounds alpha;
	public final boolean hasInteriorHoles;
	/** Whether the pre-alpha-trim quad spans the full [0, 1] block edge along firstAxis and secondAxis. */
	public final boolean origFirstFull, origSecondFull;
	private final float spriteU0, invSpanU, spriteV0, invSpanV;

	DirectQuad(QuadFace qf) {
		int[] src = qf.vertices();
		this.normalAxis = qf.normal();
		this.firstAxis = qf.first();
		this.secondAxis = qf.second();
		this.plane = qf.plane();

		this.v0First = QuadFace.position(src, 0, firstAxis);
		this.v1First = QuadFace.position(src, 1, firstAxis);
		this.v2First = QuadFace.position(src, 2, firstAxis);
		this.v3First = QuadFace.position(src, 3, firstAxis);

		this.v0Second = QuadFace.position(src, 0, secondAxis);
		this.v1Second = QuadFace.position(src, 1, secondAxis);
		this.v2Second = QuadFace.position(src, 2, secondAxis);
		this.v3Second = QuadFace.position(src, 3, secondAxis);

		this.firstOrigin = v0First;
		this.firstEdge = v1First - v0First;
		this.firstMin = qf.firstMin();
		this.firstMax = qf.firstMax();
		this.invFirstEdge = 1.0f / firstEdge;

		this.secondOrigin = v0Second;
		this.secondEdge = v3Second - v0Second;
		this.secondMin = qf.secondMin();
		this.secondMax = qf.secondMax();
		this.invSecondEdge = 1.0f / secondEdge;

		this.alphaFirstMin = qf.alphaFirstMin();
		this.alphaFirstMax = qf.alphaFirstMax();
		this.alphaSecondMin = qf.alphaSecondMin();
		this.alphaSecondMax = qf.alphaSecondMax();
		this.hasTightAlpha = qf.hasTightAlpha();

		float oFMin = Math.min(firstOrigin, firstOrigin + firstEdge);
		float oFMax = Math.max(firstOrigin, firstOrigin + firstEdge);
		float oSMin = Math.min(secondOrigin, secondOrigin + secondEdge);
		float oSMax = Math.max(secondOrigin, secondOrigin + secondEdge);
		this.origFirstFull = oFMin <= EPSILON && oFMax >= 1.0f - EPSILON;
		this.origSecondFull = oSMin <= EPSILON && oSMax >= 1.0f - EPSILON;

		int s = QuadFace.STRIDE;
		this.uOrigin = Float.intBitsToFloat(src[4]);
		this.duFirst = Float.intBitsToFloat(src[s + 4]) - uOrigin;
		this.duSecond = Float.intBitsToFloat(src[3 * s + 4]) - uOrigin;
		this.vOrigin = Float.intBitsToFloat(src[5]);
		this.dvFirst = Float.intBitsToFloat(src[s + 5]) - vOrigin;
		this.dvSecond = Float.intBitsToFloat(src[3 * s + 5]) - vOrigin;

		this.tintIndex = QuadAccess.tintIndex(qf.quad());
		this.shade = QuadAccess.shade(qf.quad());
		this.lightEmission = QuadAccess.lightEmission(qf.quad());
		this.sprite = QuadAccess.sprite(qf.quad());
		this.direction = QuadAccess.direction(qf.quad());

		this.alpha = qf.alpha();
		this.hasInteriorHoles = qf.hasInteriorHoles();
		this.spriteU0 = qf.spriteU0();
		this.invSpanU = qf.invSpanU();
		this.spriteV0 = qf.spriteV0();
		this.invSpanV = qf.invSpanV();
	}

	/**
	 * Checks whether a clipped block-local slice overlaps this quad's opaque alpha bounding box.
	 * Keeps emitted overlay vertices bit-identical to coplanar base quads while still culling fully transparent slices.
	 */
	public boolean intersectsAlphaBounds(float fShift, float sShift, float fLow, float fHigh, float sLow, float sHigh) {
		if (!hasTightAlpha) {
			return true;
		}
		float aFLow = Math.max(alphaFirstMin + fShift, fLow);
		float aFHigh = Math.min(alphaFirstMax + fShift, fHigh);
		float aSLow = Math.max(alphaSecondMin + sShift, sLow);
		float aSHigh = Math.min(alphaSecondMax + sShift, sHigh);
		return aFHigh - aFLow >= EPSILON && aSHigh - aSLow >= EPSILON;
	}

	/**
	 * Checks whether the 4 clipped vertex UVs overlap any opaque cell in this sprite's 8 x 8 alpha grid.
	 * Only invoked when {@link #hasInteriorHoles} is {@code true}.
	 */
	public boolean intersectsAlphaGrid(float[] vu, float[] vv) {
		float uMin = Math.min(Math.min(vu[0], vu[1]), Math.min(vu[2], vu[3]));
		float uMax = Math.max(Math.max(vu[0], vu[1]), Math.max(vu[2], vu[3]));
		float vMin = Math.min(Math.min(vv[0], vv[1]), Math.min(vv[2], vv[3]));
		float vMax = Math.max(Math.max(vv[0], vv[1]), Math.max(vv[2], vv[3]));
		float nU0 = (uMin - spriteU0) * invSpanU;
		float nU1 = (uMax - spriteU0) * invSpanU;
		float nV0 = (vMin - spriteV0) * invSpanV;
		float nV1 = (vMax - spriteV0) * invSpanV;
		return alpha.intersectsNormalizedUv(Math.min(nU0, nU1), Math.max(nU0, nU1), Math.min(nV0, nV1), Math.max(nV0, nV1));
	}

	public float vertexFirst(int v) {
		return switch (v) {
			case 0 -> v0First;
			case 1 -> v1First;
			case 2 -> v2First;
			default -> v3First;
		};
	}

	public float vertexSecond(int v) {
		return switch (v) {
			case 0 -> v0Second;
			case 1 -> v1Second;
			case 2 -> v2Second;
			default -> v3Second;
		};
	}
}
