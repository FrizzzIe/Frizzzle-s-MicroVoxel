package dev.microvoxel.net;

import static org.junit.jupiter.api.Assertions.*;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.Test;
import dev.microvoxel.entity.BodyRotation;

class PostureInputPayloadTest {
	@Test void wirePreservesBodyOrientationAndAllControlDirections() {
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			for (boolean crawl : new boolean[] { false, true }) for (boolean diving : new boolean[] { false, true })
					for (int direction = -1; direction <= 1; direction++) for (int rise = -1; rise <= 1; rise++) {
				buffer.clear();
				var q = BodyRotation.turn(BodyRotation.fromAngles(51, 89.5F, 132), 12, 8, 3);
				var input = new PostureInputPayload(crawl, diving, direction, rise, q.x(), q.y(), q.z(), q.w());
				PostureInputPayload.CODEC.encode(buffer, input);
				assertEquals(20, buffer.readableBytes());
				assertEquals(input, PostureInputPayload.CODEC.decode(buffer));
				assertEquals(0, buffer.readableBytes());
			}
		} finally { buffer.release(); }
	}

	@Test void malformedRollCannotChangeServerRotationSpeed() {
		var buffer = new FriendlyByteBuf(Unpooled.buffer());
		try {
			for (int invalid : new int[] { -128, -2, 2, 127 }) {
				buffer.clear(); buffer.writeBoolean(true); buffer.writeBoolean(true); buffer.writeByte(invalid); buffer.writeByte(0);
				buffer.writeFloat(0); buffer.writeFloat(0); buffer.writeFloat(0); buffer.writeFloat(1);
				assertThrows(IllegalArgumentException.class, () -> PostureInputPayload.CODEC.decode(buffer));
			}
		} finally { buffer.release(); }
	}

	@Test void rejectsMalformedRiseAndQuaternion() {
		assertThrows(IllegalArgumentException.class, () -> new PostureInputPayload(false, true, 0, 2, 0, 0, 0, 1));
		for (float bad : new float[] { Float.NaN, Float.POSITIVE_INFINITY, 0, 2 }) {
			assertThrows(IllegalArgumentException.class, () -> new PostureInputPayload(false, true, 0, 0, 0, 0, 0, bad));
		}
	}
}
