package dev.microvoxel.worldgen.feature;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.Test;

import dev.microvoxel.terrain.geometry.QuarterMask;
import it.unimi.dsi.fastutil.longs.Long2LongMap;

class TreeShapeTest {
	private record Cell(int x, int y, int z) {
	}

	private static Set<Cell> cells(Long2LongMap blocks) {
		Set<Cell> cells = new HashSet<>();
		for (Long2LongMap.Entry entry : blocks.long2LongEntrySet()) {
			long block = entry.getLongKey();
			assertNotEquals(0, entry.getLongValue());
			for (int cell = 0; cell < 64; cell++) {
				if ((entry.getLongValue() >>> cell & 1) != 0) {
					cells.add(new Cell(TreeShape.blockX(block) * 4 + (cell & 3), TreeShape.blockY(block) * 4 + (cell >> 4), TreeShape.blockZ(block) * 4 + (cell >> 2 & 3)));
				}
			}
		}
		return cells;
	}

	private static TreeShape grow(TreeShape.Kind kind, long seed, int variant) {
		return switch (kind) {
			case OAK -> variant == 0 ? TreeShape.grow(kind, seed, 7 + (int) (seed % 5), 0, 0, 0, 0) : TreeShape.grow(kind, seed, 11 + (int) (seed % 7), 1, 0, 0.5, -0.3);
			case BIRCH -> TreeShape.grow(kind, seed, 8 + (int) (seed % 10), 0, 0, variant * 0.4, 0);
			case SPRUCE -> variant == 0 ? TreeShape.grow(kind, seed, 9 + (int) (seed % 8), 0, seed % 2 == 0 ? 0.8 : 0.4, 0, 0)
					: TreeShape.grow(kind, seed, 13 + (int) (seed % 21), 2, seed % 2 == 0 ? 0.9 : 0.25, 0, 0.6);
			case JUNGLE -> variant == 0 ? TreeShape.grow(kind, seed, 8 + (int) (seed % 11), 0, 0, 0.3, 0) : TreeShape.grow(kind, seed, 14 + (int) (seed % 21), 2, 0, 0, -0.4);
			case ACACIA -> TreeShape.grow(kind, seed, 7 + (int) (seed % 7), 0, 0, variant * 0.4, 0);
			case DARK_OAK -> TreeShape.grow(kind, seed, 8 + (int) (seed % 6), 2, 0, 0, variant * -0.4);
			case CHERRY -> TreeShape.grow(kind, seed, 8 + (int) (seed % 4), 0, 0, variant * 0.4, 0);
			case MANGROVE -> variant == 0 ? TreeShape.grow(kind, seed, 6 + (int) (seed % 8), 0, 0, 0, 0) : TreeShape.grow(kind, seed, 9 + (int) (seed % 16), 0, 0, 0.3, 0);
			case AZALEA -> TreeShape.grow(kind, seed, 5 + (int) (seed % 4), 0, 0, 0, variant * 0.4);
			case PINE -> TreeShape.grow(kind, seed, 17 + (int) (seed % 12), 0, 0, variant * 0.4, 0);
		};
	}

	@Test
	void blocksAreToldApart() {
		for (int x = -40; x <= 40; x += 5) for (int y = -9; y <= 60; y += 3) for (int z = -40; z <= 40; z += 5) {
			long block = TreeShape.block(x, y, z);
			assertEquals(x, TreeShape.blockX(block));
			assertEquals(y, TreeShape.blockY(block));
			assertEquals(z, TreeShape.blockZ(block));
		}
	}

	@Test
	void aTreeIsOfAPieceAndStandsWhereItIsPut() {
		for (TreeShape.Kind kind : TreeShape.Kind.values()) for (int variant = 0; variant < 2; variant++) for (long seed = 0; seed < 150; seed++) {
			TreeShape tree = grow(kind, seed, variant);
			String which = kind + " " + variant + " " + seed;
			Set<Cell> wood = cells(tree.wood()), foot = cells(tree.foot());
			assertTrue(wood.containsAll(foot), which);
			// It stands in its block, and goes on under it for ground that is lower.
			boolean four = kind == TreeShape.Kind.DARK_OAK || variant == 1 && (kind == TreeShape.Kind.SPRUCE || kind == TreeShape.Kind.JUNGLE);
			int middle = four ? 3 : 2;
			assertTrue(wood.contains(new Cell(middle, 0, middle)) && foot.contains(new Cell(middle, -1, middle)) && foot.contains(new Cell(middle, -8, middle)), which);
			// From any of its wood to any other, cell by cell.
			ArrayDeque<Cell> queue = new ArrayDeque<>();
			Set<Cell> reached = new HashSet<>();
			queue.add(new Cell(middle, 0, middle));
			reached.add(queue.peek());
			while (!queue.isEmpty()) {
				Cell cell = queue.poll();
				for (int side = 0; side < 6; side++) {
					int step = (side & 1) * 2 - 1;
					Cell next = new Cell(cell.x + (side >> 1 == 0 ? step : 0), cell.y + (side >> 1 == 1 ? step : 0), cell.z + (side >> 1 == 2 ? step : 0));
					if (wood.contains(next) && reached.add(next)) {
						queue.add(next);
					}
				}
			}
			assertEquals(wood.size(), reached.size(), which);

			assertFalse(tree.leaves().isEmpty(), which);
			for (long block : tree.leaves()) {
				assertFalse(tree.wood().containsKey(block), which);
			}
			// Within the chunks about the one that it is generated in, wherever in that it stands.
			for (long block : tree.wood().keySet()) {
				assertTrue(Math.abs(TreeShape.blockX(block)) <= 15 && Math.abs(TreeShape.blockZ(block)) <= 15 && TreeShape.blockY(block) >= -5, which);
			}
			for (long block : tree.leaves()) {
				assertTrue(Math.abs(TreeShape.blockX(block)) <= 15 && Math.abs(TreeShape.blockZ(block)) <= 15 && TreeShape.blockY(block) >= 0, which);
			}
		}
	}

	@Test
	void theSameSeedGrowsTheSameTree() {
		for (TreeShape.Kind kind : TreeShape.Kind.values()) {
			TreeShape tree = grow(kind, 42, 0), again = grow(kind, 42, 0), other = grow(kind, 43, 0);
			assertEquals(tree.wood(), again.wood());
			assertEquals(tree.leaves(), again.leaves());
			assertNotEquals(tree.wood(), other.wood());
		}
	}

	/** How many cells of a trunk are wood at a height, for trunks that have nothing else that low. */
	private static int across(Set<Cell> wood, int y) {
		return (int) wood.stream().filter(cell -> cell.y == y).count();
	}

	@Test
	void treesAreNotAlike() {
		for (TreeShape.Kind kind : TreeShape.Kind.values()) {
			int plain = 0, wide = 0, upright = 0, crooked = 0, rounds = 400;
			Set<Integer> widths = new HashSet<>();
			for (long seed = 0; seed < rounds; seed++) {
				TreeShape tree = TreeShape.grow(kind, seed * 31 + 5, 10, 0, 0.8, 0, 0);
				Set<Cell> wood = cells(tree.wood());
				// Under the ground a trunk is as it is where it is not wider for its foot.
				int trunk = across(wood, -6), ground = across(wood, 0);
				widths.add(trunk);
				if (ground == trunk) plain++; else wide++;
				Cell top = wood.stream().max((one, two) -> Integer.compare(one.y, two.y)).orElseThrow();
				double away = Math.hypot(top.x - 2, top.z - 2);
				if (away < 4) upright++;
				if (away > 8) crooked++;
			}
			assertTrue(widths.size() >= 2, kind + " trunks are of " + widths);
			// Some have a foot that is wider than the trunk and some have none. A mangrove has roots, every one.
			assertTrue(kind == TreeShape.Kind.MANGROVE ? plain == 0 : plain > rounds / 10 && wide > rounds / 10, kind + " " + plain + " plain, " + wide + " wide");
			if (kind == TreeShape.Kind.AZALEA) {
				// None of them is upright.
				assertTrue(crooked > rounds / 2, kind + " " + crooked + " crooked");
				continue;
			}
			assertTrue(upright > rounds / 4, kind + " " + upright + " upright");
			if (kind != TreeShape.Kind.SPRUCE && kind != TreeShape.Kind.PINE) {
				assertTrue(crooked > rounds / 20 && crooked < rounds / 3, kind + " " + crooked + " crooked");
			}
		}
	}

	@Test
	void aTrunkIsRound() {
		// Four cells across is a block with its corners off, not a post.
		for (long seed = 0; seed < 200; seed++) {
			TreeShape tree = TreeShape.grow(TreeShape.Kind.OAK, seed, 7, 0, 0, 0, 0);
			Set<Cell> wood = cells(tree.wood());
			if (across(wood, -6) == 12) {
				long under = tree.wood().get(TreeShape.block(0, -2, 0));
				assertEquals(48, Long.bitCount(under));
				assertFalse(QuarterMask.occupied(under, 0, 1, 0) || QuarterMask.occupied(under, 3, 1, 3));
				return;
			}
		}
		fail("No oak of four cells");
	}

	@Test
	void leavesInCellsAreAboutTheWoodAndNotInIt() {
		for (TreeShape.Kind kind : TreeShape.Kind.values()) for (int variant = 0; variant < 2; variant++) for (long seed = 0; seed < 60; seed++) {
			TreeShape tree = grow(kind, seed, variant);
			String which = kind + " " + variant + " " + seed;
			Set<Cell> wood = cells(tree.wood()), leaves = cells(tree.leafCells());
			assertFalse(leaves.isEmpty(), which);
			for (Cell cell : leaves) {
				assertFalse(wood.contains(cell), which);
			}
			// Where the leaves in whole blocks are, so mostly are those in cells.
			int both = 0;
			for (long block : tree.leaves()) {
				if (tree.leafCells().containsKey(block)) {
					both++;
				}
			}
			assertTrue(both >= tree.leaves().size() * 0.6, which + ": " + both + " of " + tree.leaves().size());
		}
	}
}
