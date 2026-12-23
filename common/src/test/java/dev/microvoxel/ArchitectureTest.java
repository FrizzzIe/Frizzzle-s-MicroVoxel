package dev.microvoxel;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.belongToAnyOf;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.simpleNameEndingWith;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

import dev.microvoxel.api.MicrovoxelApi;
import dev.microvoxel.entity.PostureMath;
import dev.microvoxel.terrain.geometry.QuarterMask;
import dev.microvoxel.terrain.storage.TerrainApi;
import dev.microvoxel.worldgen.cave.SubmergedPassage;

/**
 * Which part of the mod may use which: the terrain is at the bottom, what generates, moves or stands on it over that,
 * then what goes between server and client, then the client. The mixins and the other mods' compatibility join them
 * to Minecraft and so may use all of them, but are used by none, but for the accessors the mixins make.
 */
class ArchitectureTest {
	private static JavaClasses classes;

	@BeforeAll
	static void load() {
		classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("dev.microvoxel");
	}

	@Test
	void coreApiAndCommonAreAllLookedAt() {
		// Those of core, api and common, or the rule below would hold of nothing.
		for (Class<?> type : new Class<?>[] { QuarterMask.class, MicrovoxelApi.class, TerrainApi.class }) {
			assertTrue(classes.contain(type), type.getName());
		}
	}

	@Test
	void eachPartUsesOnlyThoseUnderIt() {
		layeredArchitecture().consideringOnlyDependenciesInLayers()
				.layer("Shared").definedBy("dev.microvoxel", "dev.microvoxel.config..", "dev.microvoxel.api..")
				.layer("Terrain").definedBy("dev.microvoxel.terrain..")
				.layer("Worldgen").definedBy("dev.microvoxel.worldgen..")
				.layer("Sim").definedBy("dev.microvoxel.sim..")
				.layer("Entity").definedBy("dev.microvoxel.entity..")
				.layer("Net").definedBy("dev.microvoxel.net..")
				.layer("Client").definedBy("dev.microvoxel.client..")
				.layer("Glue").definedBy("dev.microvoxel.mixin..", "dev.microvoxel.compat..")

				.whereLayer("Shared").mayNotAccessAnyLayer()
				.whereLayer("Terrain").mayOnlyBeAccessedByLayers("Worldgen", "Sim", "Entity", "Net", "Client", "Glue")
				.whereLayer("Worldgen").mayOnlyBeAccessedByLayers("Net", "Client", "Glue")
				.whereLayer("Sim").mayOnlyBeAccessedByLayers("Net", "Client", "Glue")
				.whereLayer("Entity").mayOnlyBeAccessedByLayers("Net", "Client", "Glue")
				.whereLayer("Net").mayOnlyBeAccessedByLayers("Client", "Glue")
				.whereLayer("Client").mayOnlyBeAccessedByLayers("Glue")
				.whereLayer("Glue").mayNotBeAccessedByAnyLayer()

				// An accessor only opens up a part of Minecraft, and is used where that is needed.
				.ignoreDependency(DescribedPredicate.alwaysTrue(), resideInAPackage("dev.microvoxel.mixin..").and(simpleNameEndingWith("Accessor")))
				// Passages under water are made wide enough for a player to swim through.
				.ignoreDependency(belongToAnyOf(SubmergedPassage.class), belongToAnyOf(PostureMath.class))
				.check(classes);
	}
}
