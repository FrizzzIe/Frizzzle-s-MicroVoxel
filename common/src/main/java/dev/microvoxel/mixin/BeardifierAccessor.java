package dev.microvoxel.mixin;

//? if >=1.21.9 {
/*import java.util.List;
*///?} else {
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
//?}
import net.minecraft.world.level.levelgen.Beardifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Read-only access to {@link Beardifier}'s structure collections to detect chunks without structures. */
@Mixin(Beardifier.class)
public interface BeardifierAccessor {
	//? if >=1.21.9 {
	/*@Accessor("pieces")
	List<?> microvoxel$pieces();

	@Accessor("junctions")
	List<?> microvoxel$junctions();
	*///?} else {
	@Accessor("pieceIterator")
	ObjectListIterator<?> microvoxel$pieces();

	@Accessor("junctionIterator")
	ObjectListIterator<?> microvoxel$junctions();
	//?}
}
