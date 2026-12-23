package dev.microvoxel.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.microvoxel.config.MicrovoxelConfig;
import dev.microvoxel.worldgen.water.StreamsRefinement;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import org.spongepowered.asm.mixin.Mixin;

/** The configured feature is mapped by Minecraft on both loaders, unlike the optional mod's methods. */
@Mixin(ConfiguredFeature.class)
public class ConfiguredFeatureMixin {
	@WrapMethod(method = "place")
	private boolean microvoxel$streamsRiver(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin,
			Operation<Boolean> original) {
		ConfiguredFeature<?, ?> configured = (ConfiguredFeature<?, ?>) (Object) this;
		String feature = configured.feature().getClass().getName();
		if (!MicrovoxelConfig.terrain().enabled()
				|| !(feature.equals("dev.streamsreflowing.worldgen.RiverCarverFeature")
						|| feature.equals("dev.streamsreflowing.worldgen.WaterSkinFeature")
						|| feature.equals("dev.streamsreflowing.worldgen.bank.BankRockFeature")
						|| feature.equals("dev.streamsreflowing.worldgen.bank.BankTemplateFeature"))
				|| StreamsRefinement.active()) return original.call(level, generator, random, origin);
		StreamsRefinement.begin(level, feature);
		boolean completed = false;
		try {
			boolean result = original.call(level, generator, random, origin);
			completed = true;
			return result;
		} finally {
			if (completed) StreamsRefinement.end(); else StreamsRefinement.cancel();
		}
	}
}
