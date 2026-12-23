package dev.microvoxel.client.model;

import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import org.jetbrains.annotations.Nullable;

/**
 * Precomputed opaque pixel coverage of a {@link TextureAtlasSprite}, evaluated once per resource reload.
 *
 * <p>Captures both the exact normalized {@code [0, 1]} opaque pixel bounding box (used to skip non-overlapping
 * transparent overlay slices such as the lower dirt region of {@code grass_block_side_overlay} without altering
 * coplanar overlay vertex geometry) and a conservative 8 x 8 occupancy bitmask for culling sub-rectangles that land
 * strictly inside interior transparent holes of complex overlay sprites.
 */
public final class SpriteAlphaBounds {
	/** Conservative full-opaque sentinel (no trimming, no interior holes). */
	public static final SpriteAlphaBounds FULL = new SpriteAlphaBounds(0.0f, 1.0f, 0.0f, 1.0f, -1L, false, false);
	/** Completely transparent sprite (zero non-transparent pixels across all frames). */
	public static final SpriteAlphaBounds EMPTY = new SpriteAlphaBounds(1.0f, 0.0f, 1.0f, 0.0f, 0L, true, false);

	/** Normalized {@code [0, 1]} sprite-local bounds of all non-transparent pixels across all frames. */
	public final float minU, maxU, minV, maxV;
	/** Conservative 8 x 8 occupancy bitmask (bit {@code gx + 8 * gy} is set if any overlapping pixel is non-transparent). */
	public final long alphaGrid;
	/** {@code true} if the sprite has zero non-transparent pixels across all frames. */
	public final boolean empty;
	/** {@code true} if {@link #alphaGrid} contains empty 1/8 cells strictly inside its opaque bounding box. */
	public final boolean hasInteriorHoles;

	private SpriteAlphaBounds(float minU, float maxU, float minV, float maxV,
			long alphaGrid, boolean empty, boolean hasInteriorHoles) {
		this.minU = minU;
		this.maxU = maxU;
		this.minV = minV;
		this.maxV = maxV;
		this.alphaGrid = alphaGrid;
		this.empty = empty;
		this.hasInteriorHoles = hasInteriorHoles;
	}

	/** Whether at least one edge of the opaque bounding box is strictly tighter than {@code [0, 1]}. */
	public boolean hasTightBounds() {
		return !empty && (minU > 0.0f || maxU < 1.0f || minV > 0.0f || maxV < 1.0f);
	}

	/** Whether this sprite is completely opaque with no transparent margins or interior 1/8 holes. */
	public boolean isFullOpaque() {
		return !empty && !hasInteriorHoles && minU <= 0.0f && maxU >= 1.0f && minV <= 0.0f && maxV >= 1.0f;
	}

	/**
	 * Conservative visibility check for a sliced sub-quad whose normalized sprite-local UV range is
	 * {@code [uMin, uMax] x [vMin, vMax]}. Returns {@code false} only when every overlapping pixel is guaranteed
	 * transparent across all animation frames.
	 */
	public boolean intersectsNormalizedUv(float uMin, float uMax, float vMin, float vMax) {
		if (empty) {
			return false;
		}
		if (uMax <= minU || uMin >= maxU || vMax <= minV || vMin >= maxV) {
			return false;
		}
		if (!hasInteriorHoles) {
			return true;
		}
		int gx0 = Math.clamp((int) Math.floor(uMin * 8.0f + 1.0e-4f), 0, 7);
		int gx1 = Math.clamp((int) Math.ceil(uMax * 8.0f - 1.0e-4f) - 1, 0, 7);
		if (gx1 < gx0) {
			gx1 = gx0;
		}
		int gy0 = Math.clamp((int) Math.floor(vMin * 8.0f + 1.0e-4f), 0, 7);
		int gy1 = Math.clamp((int) Math.ceil(vMax * 8.0f - 1.0e-4f) - 1, 0, 7);
		if (gy1 < gy0) {
			gy1 = gy0;
		}
		return (alphaGrid & rectMask8x8(gx0, gy0, gx1 - gx0 + 1, gy1 - gy0 + 1)) != 0L;
	}

	/**
	 * Scans a {@link TextureAtlasSprite}'s pixel alpha across all unique animation frames.
	 * Falls back conservatively to {@link #FULL} if the sprite or its underlying image is unavailable or already closed.
	 */
	public static SpriteAlphaBounds of(@Nullable TextureAtlasSprite sprite) {
		if (sprite == null) {
			return FULL;
		}
		try {
			SpriteContents contents = sprite.contents();
			if (contents == null) {
				return FULL;
			}
			int w = contents.width();
			int h = contents.height();
			if (w <= 0 || h <= 0) {
				return FULL;
			}
			int[] frames = contents.getUniqueFrames().toArray();
			if (frames.length == 0) {
				return FULL;
			}
			int minPx = w, maxPx = -1, minPy = h, maxPy = -1;
			long grid = 0L;
			if (frames.length == 1) {
				int frame = frames[0];
				for (int py = 0; py < h; py++) {
					int gy0 = (py * 8) / h;
					int gy1 = Math.min(7, ((py + 1) * 8 - 1) / h);
					int gh = gy1 - gy0 + 1;
					for (int px = 0; px < w; px++) {
						if (!contents.isTransparent(frame, px, py)) {
							if (px < minPx) minPx = px;
							if (px > maxPx) maxPx = px;
							if (py < minPy) minPy = py;
							if (py > maxPy) maxPy = py;
							int gx0 = (px * 8) / w;
							int gx1 = Math.min(7, ((px + 1) * 8 - 1) / w);
							grid |= rectMask8x8(gx0, gy0, gx1 - gx0 + 1, gh);
						}
					}
				}
			} else {
				for (int py = 0; py < h; py++) {
					int gy0 = (py * 8) / h;
					int gy1 = Math.min(7, ((py + 1) * 8 - 1) / h);
					int gh = gy1 - gy0 + 1;
					for (int px = 0; px < w; px++) {
						boolean opaque = false;
						for (int fi = 0; fi < frames.length; fi++) {
							if (!contents.isTransparent(frames[fi], px, py)) {
								opaque = true;
								break;
							}
						}
						if (opaque) {
							if (px < minPx) minPx = px;
							if (px > maxPx) maxPx = px;
							if (py < minPy) minPy = py;
							if (py > maxPy) maxPy = py;
							int gx0 = (px * 8) / w;
							int gx1 = Math.min(7, ((px + 1) * 8 - 1) / w);
							grid |= rectMask8x8(gx0, gy0, gx1 - gx0 + 1, gh);
						}
					}
				}
			}
			return build(w, h, minPx, maxPx, minPy, maxPy, grid);
		} catch (Throwable ignored) {
			return FULL;
		}
	}

	/** Builds bounds from an arbitrary {@code w x h} boolean opacity grid (index {@code x + y * w}), for tests. */
	static SpriteAlphaBounds fromOpacityMask(int w, int h, boolean[] opaquePixels) {
		if (w <= 0 || h <= 0 || opaquePixels.length < w * h) {
			return FULL;
		}
		int minPx = w, maxPx = -1, minPy = h, maxPy = -1;
		long grid = 0L;
		for (int py = 0; py < h; py++) {
			int gy0 = (py * 8) / h;
			int gy1 = Math.min(7, ((py + 1) * 8 - 1) / h);
			int gh = gy1 - gy0 + 1;
			int rowOff = py * w;
			for (int px = 0; px < w; px++) {
				if (opaquePixels[rowOff + px]) {
					if (px < minPx) minPx = px;
					if (px > maxPx) maxPx = px;
					if (py < minPy) minPy = py;
					if (py > maxPy) maxPy = py;
					int gx0 = (px * 8) / w;
					int gx1 = Math.min(7, ((px + 1) * 8 - 1) / w);
					grid |= rectMask8x8(gx0, gy0, gx1 - gx0 + 1, gh);
				}
			}
		}
		return build(w, h, minPx, maxPx, minPy, maxPy, grid);
	}

	private static SpriteAlphaBounds build(int w, int h, int minPx, int maxPx, int minPy, int maxPy, long grid) {
		if (maxPx < 0 || grid == 0L) {
			return EMPTY;
		}
		float minU = minPx / (float) w;
		float maxU = (maxPx + 1) / (float) w;
		float minV = minPy / (float) h;
		float maxV = (maxPy + 1) / (float) h;
		int bx0 = (minPx * 8) / w;
		int bx1 = Math.min(7, ((maxPx + 1) * 8 - 1) / w);
		int by0 = (minPy * 8) / h;
		int by1 = Math.min(7, ((maxPy + 1) * 8 - 1) / h);
		long bboxGrid = rectMask8x8(bx0, by0, bx1 - bx0 + 1, by1 - by0 + 1);
		boolean hasInteriorHoles = (grid & bboxGrid) != bboxGrid;
		if (minPx == 0 && maxPx == w - 1 && minPy == 0 && maxPy == h - 1 && !hasInteriorHoles) {
			return FULL;
		}
		return new SpriteAlphaBounds(minU, maxU, minV, maxV, grid, false, hasInteriorHoles);
	}

	static long rectMask8x8(int u, int v, int width, int height) {
		long row = ((1L << width) - 1L) << u;
		long mask = (0x0101_0101_0101_0101L >>> ((8 - height) << 3)) << (v << 3);
		return row * mask;
	}
}
