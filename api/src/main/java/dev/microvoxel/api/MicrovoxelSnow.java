package dev.microvoxel.api;

import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;

/**
 * Deep snow: the snow of Microvoxel's terrain is mostly powder, that skis sink into, with wind slab and breakable
 * crust in places, see {@link #kind}. The trench that they leave in it is only drawn, by each client, see
 * {@link #trench}: nothing of the world is changed for it, and it holds nobody up. Nothing is laid on a world for
 * deep snow either: all the snow there is counts, as soon as the world is made.
 * <p>
 * Read on the thread that owns the level, as with its blocks. It answers as if there were no deep snow when the
 * player has turned it off.
 */
public interface MicrovoxelSnow {
	/** No snow at a point, as {@link #kind} has it, or none that is told apart. */
	int NONE = 0;
	/** Powder: loose, deep snow, that skis sink into as deep as {@link #fresh}. */
	int POWDER = 1;
	/** Wind slab: snow that the wind has pressed hard, that skis ride on top of. {@link #fresh} is zero on it. */
	int WIND = 2;
	/**
	 * Breakable crust: a frozen skin over powder, that holds skis up until it is loaded too hard, by a hard turn, a
	 * landing, braking or going slowly, and then lets them down into the powder under it, as deep as {@link #fresh}.
	 */
	int CRUST = 3;

	/**
	 * How deep the powder is at a point, in blocks: how much snow lies under the top of the ground there, without a
	 * break, up to a block. Zero where the ground is not snow.
	 *
	 * @param y about where the top of the ground is, as the feet of whoever stands there: it is looked for from
	 *          a block above that to two below
	 */
	double fresh(BlockGetter level, double x, double y, double z);

	/**
	 * Draws a trench into the snow along a stretch, on this client: the snow there is drawn down, smoothly, as deep
	 * as it is in the middle and as wide as it is, and heaped up a little along it. Only drawn, and not kept: it is
	 * forgotten with the level. Lay it a tick at a time, on from where its last part ended. Added after the first
	 * version of deep snow, so check for this method before calling it.
	 *
	 * @param y about where the top of the snow is
	 * @return whether it is drawn: false on a server, or where the player has the snow drawn otherwise or has
	 *         turned deep snow off, when whoever skis may draw a track of their own
	 */
	boolean trench(Level level, double fromX, double fromZ, double toX, double toZ, double y, double width, double depth);

	/**
	 * What sort of snow is at a point: {@link #POWDER}, {@link #WIND} or {@link #CRUST}, or {@link #NONE} where the
	 * ground is not snow, or deep snow is turned off. It is the block that the snow is: blocks in the tags
	 * {@code microvoxel:wind_slab} and {@code microvoxel:snow_crust} are slab and crust, and other snow is powder.
	 * Microvoxel leaves those tags empty, for whatever makes the land to lay such blocks. Added after
	 * the first version of deep snow, so check for this method before calling it: where it is not, all the snow
	 * that {@link #fresh} is more than nothing of is powder.
	 *
	 * @param y about where the top of the ground is, as for {@link #fresh}
	 */
	default int kind(BlockGetter level, double x, double y, double z) {
		return fresh(level, x, y, z) > 0 ? POWDER : NONE;
	}
}
