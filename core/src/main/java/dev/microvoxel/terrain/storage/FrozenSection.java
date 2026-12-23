package dev.microvoxel.terrain.storage;

/** Generation-only source materials, owned by the section and persisted across partial generation saves. */
public interface FrozenSection {
	byte[] microvoxel$frozenOriginals();
	void microvoxel$rememberFrozen(int index, byte material);
	void microvoxel$loadFrozen(byte[] originals);
}
