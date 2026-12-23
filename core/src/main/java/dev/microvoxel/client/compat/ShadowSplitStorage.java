package dev.microvoxel.client.compat;

/** What Sodium's render data of a region keeps of each section's quarter terrain and coarse shape. */
public interface ShadowSplitStorage {
	/** Whether a section of the region has any of either. */
	boolean microvoxel$any();

	/**
	 * Of every section, the vertices of leaves and quarter terrain of each of its 7 slices in the order they were
	 * kept in, followed by the trailing coarse-shape vertices of leaves and quarter terrain, 16 to a section;
	 * none if no section has any.
	 */
	int[] microvoxel$split();

	boolean microvoxel$has(int section);
}
