//? if >=1.21.2 {
/*package dev.microvoxel.mixin;

import java.util.List;
import dev.microvoxel.sim.impact.ExplosionBlocks;
import dev.microvoxel.sim.impact.TerrainImpacts;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerExplosion.class)
public class ExplosionMixin implements ExplosionBlocks {
	@Shadow @Final private ServerLevel level;
	@Unique private List<BlockPos> microvoxel$blocks = List.of();

	@Inject(method = "<init>", at = @At("TAIL"))
	private void microvoxel$blast(CallbackInfo ci) {
		TerrainImpacts.explosion(level, (Explosion) (Object) this);
	}

	@Inject(method = "calculateExplodedPositions", at = @At("RETURN"))
	private void microvoxel$rememberBlocks(CallbackInfoReturnable<List<BlockPos>> cir) {
		microvoxel$blocks = List.copyOf(cir.getReturnValue());
	}

	public List<BlockPos> microvoxel$explodedBlocks() { return microvoxel$blocks; }
}
*///?} else {
package dev.microvoxel.mixin;

import dev.microvoxel.sim.impact.TerrainImpacts;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Every explosion, those of other mods that are their own kind of it too, is made through this constructor. */
@Mixin(Explosion.class)
public class ExplosionMixin {
	@Shadow @Final private Level level;
	//? if <1.21 {
	/*@Shadow @Final private Explosion.BlockInteraction blockInteraction;
	@Shadow @Final private double x;
	@Shadow @Final private double y;
	@Shadow @Final private double z;
	@Shadow @Final private float radius;

	@Inject(method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZLnet/minecraft/world/level/Explosion$BlockInteraction;)V",
			at = @At("TAIL"))
	private void microvoxel$blast(CallbackInfo ci) {
		if (level instanceof ServerLevel server) {
			TerrainImpacts.explosion(server, (Explosion) (Object) this, blockInteraction, new net.minecraft.world.phys.Vec3(x, y, z), radius);
		}
	}
	*///?} else {
	@Inject(method = "<init>(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZLnet/minecraft/world/level/Explosion$BlockInteraction;Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/particles/ParticleOptions;Lnet/minecraft/core/Holder;)V",
			at = @At("TAIL"))
	private void microvoxel$blast(CallbackInfo ci) {
		if (level instanceof ServerLevel server) TerrainImpacts.explosion(server, (Explosion) (Object) this);
	}
	//?}
}

//?}
