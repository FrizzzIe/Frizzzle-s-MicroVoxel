//? if <1.21 {
/*package dev.microvoxel.net;

import java.util.function.BiConsumer;
import java.util.function.Function;

public interface CompatStreamCodec<B, V> {
	V decode(B buffer);

	void encode(B buffer, V value);

	static <B, V> CompatStreamCodec<B, V> of(BiConsumer<B, V> encoder, Function<B, V> decoder) {
		return new CompatStreamCodec<>() {
			@Override
			public V decode(B buffer) {
				return decoder.apply(buffer);
			}

			@Override
			public void encode(B buffer, V value) {
				encoder.accept(buffer, value);
			}
		};
	}
}
*///?}
