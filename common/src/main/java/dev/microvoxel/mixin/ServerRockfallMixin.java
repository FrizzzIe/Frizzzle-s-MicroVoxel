package dev.microvoxel.mixin;

import java.util.function.BooleanSupplier;
import dev.microvoxel.sim.rockfall.RockfallRuntime;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerLevel.class)
public class ServerRockfallMixin {
	@Inject(method = "tick", at = @At("RETURN"))
	private void microvoxel$rockfall(BooleanSupplier hasTime, CallbackInfo ci) { RockfallRuntime.tick((ServerLevel) (Object) this); }
}
