package dev.microvoxel.client;

import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.microvoxel.sim.impact.BrokenPieces;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.particle.ParticleRenderType;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The pieces a shot breaks off the terrain, thrown back from where it went in, tumbling, and the dust of it; those of a
 * blast, which has no way it went, are thrown out from where it was, harder.
 */
public final class ImpactDebris {
	/** Of one shot at most, as automatic fire makes many, and of one blast. */
	static final int PIECES = 40, BLAST_PIECES = 160;
	private static final RandomSource RANDOM = RandomSource.create();

	private ImpactDebris() {
	}

	public static void receive(ClientLevel level, BrokenPieces payload) {
		Minecraft minecraft = Minecraft.getInstance();
		if (minecraft.getCameraEntity() != null && minecraft.getCameraEntity().position().distanceToSqr(payload.at()) > 96 * 96) return;
		int cells = 0;
		for (BrokenPieces.Piece piece : payload.pieces()) cells += Long.bitCount(piece.cells());
		boolean blast = payload.direction().lengthSqr() < 1e-6;
		// With many cells, only some of them are thrown, and each about as one.
		float chance = Math.min(1, (blast ? BLAST_PIECES : PIECES) / (float) cells);
		Vec3 back = payload.direction().reverse();
		for (BrokenPieces.Piece piece : payload.pieces()) {
			BlockPos pos = piece.pos();
			for (long left = piece.cells(); left != 0; left &= left - 1) {
				if (RANDOM.nextFloat() >= chance) continue;
				// As in QuarterMask, a cell is x + 4z + 16y.
				int cell = Long.numberOfTrailingZeros(left);
				double x = pos.getX() + ((cell & 3) + 0.5) / 4, y = pos.getY() + ((cell >> 4) + 0.5) / 4, z = pos.getZ() + ((cell >> 2 & 3) + 0.5) / 4;
				Vec3 away = blast ? new Vec3(x, y, z).subtract(payload.at()).normalize() : back;
				minecraft.particleEngine.add(new Piece(level, x, y, z, piece.material(), pos, away, blast ? 2.5f : 1));
			}
		}
		BlockState material = payload.pieces().get(0).material();
		Vec3 at = payload.at().add(back.scale(0.05));
		//? if >=1.21 {
		BlockParticleOption dust = new BlockParticleOption(ParticleTypes.BLOCK, material), plume = new BlockParticleOption(ParticleTypes.DUST_PILLAR, material);
		//?} else {
		/*BlockParticleOption dust = new BlockParticleOption(ParticleTypes.BLOCK, material), plume = dust;
		*///?}
		for (int grain = 0; grain < (blast ? 20 + Math.min(cells, 40) : 6 + Math.min(cells, 10)); grain++) {
			Vec3 speed = spread(back, 0.15, blast ? 0.35 : 0.12);
			level.addParticle(dust, at.x, at.y, at.z, speed.x, speed.y, speed.z);
		}
		for (int puff = 0; puff < (blast ? 6 + Math.min(cells / 8, 10) : 2 + Math.min(cells / 4, 4)); puff++) {
			Vec3 speed = spread(back, 0.05, blast ? 0.15 : 0.05);
			level.addParticle(plume, at.x, at.y, at.z, speed.x, speed.y, speed.z);
		}
	}

	private static Vec3 spread(Vec3 back, double along, double across) {
		return back.scale(along * (0.5 + RANDOM.nextDouble()))
				.add(RANDOM.triangle(0, across), RANDOM.triangle(0, across) + across * 0.5, RANDOM.triangle(0, across));
	}

	/** A small cube of a block, as a terrain particle is a square of one. */
	static final class Piece extends
//? if >=1.21.9 {
/*net.minecraft.client.particle.SingleQuadParticle
*///?} else {
Particle
//?}
 {
		/** The six faces: the way each looks, and two ways along it whose product is that. */
		private static final Vector3f[][] FACES = {
				{new Vector3f(1, 0, 0), new Vector3f(0, 1, 0), new Vector3f(0, 0, 1)},
				{new Vector3f(-1, 0, 0), new Vector3f(0, 0, 1), new Vector3f(0, 1, 0)},
				{new Vector3f(0, 1, 0), new Vector3f(0, 0, 1), new Vector3f(1, 0, 0)},
				{new Vector3f(0, -1, 0), new Vector3f(1, 0, 0), new Vector3f(0, 0, 1)},
				{new Vector3f(0, 0, 1), new Vector3f(1, 0, 0), new Vector3f(0, 1, 0)},
				{new Vector3f(0, 0, -1), new Vector3f(0, 1, 0), new Vector3f(1, 0, 0)}};
		private final float u0, u1, v0, v1, size;
		private final Vector3f axis;
		private float angle, oAngle, spin;

		/** Thrown away along a way, as hard as so many times a shot throws one. */
		Piece(ClientLevel level, double x, double y, double z, BlockState material, BlockPos pos, Vec3 away, float strength) {
			//? if >=1.21.9 {
/*super(level, x, y, z, Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(material));
*///?} else {
super(level, x, y, z);
//?}

			RandomSource random = RANDOM;
			size = 0.25f * (0.35f + random.nextFloat() * 0.45f);
			setSize(size, size);
			TextureAtlasSprite sprite = Minecraft.getInstance().getBlockRenderer().getBlockModelShaper().getParticleIcon(material);
			// A quarter of the texture, as the cell is a quarter of the block.
			float u = random.nextInt(4) / 4f, v = random.nextInt(4) / 4f;
			u0 = Mth.lerp(u, sprite.getU0(), sprite.getU1());
			u1 = Mth.lerp(u + 0.25f, sprite.getU0(), sprite.getU1());
			v0 = Mth.lerp(v, sprite.getV0(), sprite.getV1());
			v1 = Mth.lerp(v + 0.25f, sprite.getV0(), sprite.getV1());
			if (!material.is(Blocks.GRASS_BLOCK)) {
				int color = Minecraft.getInstance().getBlockColors().getColor(material, level, pos, 0);
				if (color != -1) {
					setColor((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f);
				}
			}
			Vec3 speed = away.scale((0.08 + random.nextDouble() * 0.14) * strength)
					.add(random.triangle(0, 0.09), (0.05 + random.nextDouble() * 0.1) * strength, random.triangle(0, 0.09));
			xd = speed.x;
			yd = speed.y;
			zd = speed.z;
			gravity = 1;
			friction = 0.98f;
			hasPhysics = true;
			lifetime = 40 + random.nextInt(40);
			axis = new Vector3f(random.nextFloat() - 0.5f, random.nextFloat() - 0.5f, random.nextFloat() - 0.5f).normalize();
			spin = (random.nextFloat() - 0.5f) * 0.8f;
			angle = oAngle = random.nextFloat() * Mth.TWO_PI;
		}

		@Override
		public void tick() {
			oAngle = angle;
			super.tick();
			if (onGround) spin *= 0.6f;
			angle += spin;
		}

//? if >=1.21.9 {
/*@Override protected Layer getLayer() { return Layer.TERRAIN; }
  @Override public void extract(net.minecraft.client.renderer.state.QuadParticleRenderState output, Camera camera, float partialTicks) {
   Vec3 eye = camera.position();
   float half = size / 2 * Math.min(1, (lifetime - age - partialTicks) / 10f);
   if (half <= 0) return;
   float cx = (float)(Mth.lerp(partialTicks, xo, x) - eye.x);
   float cy = (float)(Mth.lerp(partialTicks, yo, y) - eye.y) + half;
   float cz = (float)(Mth.lerp(partialTicks, zo, z) - eye.z);
   Quaternionf turn = new Quaternionf().rotateAxis(Mth.lerp(partialTicks, oAngle, angle), axis);
   for (Vector3f[] face : FACES) {
    Vector3f normal = turn.transform(new Vector3f(face[0]));
    Vector3f along = turn.transform(new Vector3f(face[1]));
    Vector3f across = turn.transform(new Vector3f(face[2]));
    Quaternionf rotation = new Quaternionf().setFromNormalized(new org.joml.Matrix3f(along, across, normal));
    float shade = 0.8f + 0.2f * normal.y - 0.1f * Math.abs(normal.x);
    output.add(Layer.TERRAIN, cx + normal.x * half, cy + normal.y * half, cz + normal.z * half,
     rotation.x, rotation.y, rotation.z, rotation.w, half, u0, u1, v0, v1,
     net.minecraft.util.ARGB.colorFromFloat(alpha, rCol * shade, gCol * shade, bCol * shade), getLightColor(partialTicks));
   }
  }
*///?} else {
		@Override
		public ParticleRenderType getRenderType() {
			return ParticleRenderType.TERRAIN_SHEET;
		}

		@Override
		public void render(VertexConsumer buffer, Camera camera, float partialTicks) {
			Vec3 eye = camera.getPosition();
			float x = (float) (Mth.lerp(partialTicks, xo, this.x) - eye.x);
			// The box of a particle stands on its bottom; the cube turns about its middle.
			float half = size / 2 * Math.min(1, (lifetime - age - partialTicks) / 10f);
			if (half <= 0) return;
			float y = (float) (Mth.lerp(partialTicks, yo, this.y) - eye.y) + half;
			float z = (float) (Mth.lerp(partialTicks, zo, this.z) - eye.z);
			Quaternionf turn = new Quaternionf().rotateAxis(Mth.lerp(partialTicks, oAngle, angle), axis);
			int light = getLightColor(partialTicks);
			Vector3f normal = new Vector3f(), along = new Vector3f(), across = new Vector3f(), corner = new Vector3f();
			for (Vector3f[] face : FACES) {
				turn.transform(face[0], normal);
				turn.transform(face[1], along).mul(half);
				turn.transform(face[2], across).mul(half);
				// Lit as block faces are, brightest from above.
				float shade = 0.8f + 0.2f * normal.y - 0.1f * Math.abs(normal.x);
				float r = rCol * shade, g = gCol * shade, b = bCol * shade;
				normal.mul(half);
				for (int at = 0; at < 4; at++) {
					float s = at == 1 || at == 2 ? 1 : -1, t = at >= 2 ? 1 : -1;
					corner.set(normal).add(along.x * s + across.x * t, along.y * s + across.y * t, along.z * s + across.z * t);
					//? if >=1.21 {
					buffer.addVertex(x + corner.x, y + corner.y, z + corner.z)
							.setUv(s > 0 ? u1 : u0, t > 0 ? v0 : v1).setColor(r, g, b, alpha).setLight(light);
					//?} else {
					/*buffer.vertex(x + corner.x, y + corner.y, z + corner.z)
							.uv(s > 0 ? u1 : u0, t > 0 ? v0 : v1).color(r, g, b, alpha).uv2(light).endVertex();
					*///?}
				}
			}
		}
//?}

	}
}
