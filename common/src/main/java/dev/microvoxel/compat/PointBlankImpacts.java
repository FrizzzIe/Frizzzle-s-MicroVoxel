package dev.microvoxel.compat;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

import dev.microvoxel.Microvoxel;
import dev.microvoxel.sim.impact.TerrainImpacts;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Has the shots of Vic's Point Blank take terrain away, by listening on its own event bus for the blocks they hit.
 * No Point Blank classes are linked when the mod is absent.
 */
public final class PointBlankImpacts {
	private static final String PACKAGE = "com.vicmatskiv.pointblank.";
	private static boolean installed;
	private static Method player, hit, projectile, damage;
	private static Class<?> hurting;

	private PointBlankImpacts() {
	}

	/** Once the server starts, when Point Blank has made its event bus; nothing if it is not there. */
	public static synchronized void install() {
		if (installed) return;
		installed = true;
		ClassLoader loader = PointBlankImpacts.class.getClassLoader();
		Class<?> platform;
		try {
			platform = Class.forName(PACKAGE + "Platform", false, loader);
		} catch (ClassNotFoundException absent) {
			return;
		}
		try {
			Class<?> event = Class.forName(PACKAGE + "event.BlockHitEvent", false, loader);
			Class<?> listener = Class.forName(PACKAGE + "event.EventListener", false, loader);
			hurting = Class.forName(PACKAGE + "item.HurtingItem", false, loader);
			player = event.getMethod("getPlayer");
			hit = event.getMethod("getBlockHitResult");
			projectile = event.getMethod("getProjectile");
			damage = hurting.getMethod("getDamage");
			Class<?> eventBus = Class.forName(PACKAGE + "event.EventBus", false, loader);
			Object handler = Proxy.newProxyInstance(listener.getClassLoader(), new Class<?>[]{listener}, (self, method, arguments) -> switch (method.getName()) {
				case "handleEvent" -> {
					if (event.isInstance(arguments[0])) hit(arguments[0]);
					yield null;
				}
				case "hashCode" -> System.identityHashCode(self);
				case "equals" -> self == arguments[0];
				case "toString" -> "Microvoxel impacts";
				default -> null;
			});
			Object bus = platform.getMethod("getEventBus").invoke(platform.getMethod("getInstance").invoke(null));
			eventBus.getMethod("addListener", Class.class, listener).invoke(bus, event, handler);
			Microvoxel.LOGGER.info("Point Blank shots take quarter terrain away");
		} catch (ReflectiveOperationException | RuntimeException | LinkageError changed) {
			Microvoxel.LOGGER.warn("Point Blank is not as Microvoxel knows it; its shots leave terrain as it is", changed);
		}
	}

	private static void hit(Object event) {
		try {
			if (!(hit.invoke(event) instanceof BlockHitResult result) || result.getType() != HitResult.Type.BLOCK) return;
			LivingEntity shooter = (LivingEntity) player.invoke(event);
			Entity bullet = (Entity) projectile.invoke(event);
			Entity source = shooter != null ? shooter : bullet;
			if (source == null || !(source.level() instanceof ServerLevel level)) return;
			Vec3 at = result.getLocation();
			// A bullet goes as it moves; a shot that has none comes from the eye of the one that fired it.
			Vec3 direction = bullet != null && bullet.getDeltaMovement().lengthSqr() > 1e-6 ? bullet.getDeltaMovement()
					: shooter != null ? at.subtract(shooter.getEyePosition()) : Vec3.ZERO;
			if (direction.lengthSqr() < 1e-6 && shooter != null) direction = shooter.getLookAngle();
			TerrainImpacts.impact(level, at, direction, TerrainImpacts.energyOfDamage(damage(shooter)), shooter);
		} catch (ReflectiveOperationException | RuntimeException failed) {
			Microvoxel.LOGGER.debug("Point Blank hit not understood", failed);
		}
	}

	/** Of the gun in the hand of the one that fired, or as much as Point Blank gives a gun if that is not known. */
	private static float damage(LivingEntity shooter) throws ReflectiveOperationException {
		if (shooter != null) {
			for (var stack : new net.minecraft.world.item.ItemStack[]{shooter.getMainHandItem(), shooter.getOffhandItem()}) {
				Item item = stack.getItem();
				if (hurting.isInstance(item)) return (float) damage.invoke(item);
			}
		}
		return 5;
	}
}
