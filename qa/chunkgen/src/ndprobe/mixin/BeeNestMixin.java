package ndprobe.mixin;

import java.util.Collections;
import java.util.List;
import java.util.Random;
import net.minecraft.world.level.levelgen.feature.treedecorators.BeehiveDecorator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** QA only. Vanilla picks a bee nest's place with an unseeded shuffle; with ndprobe.fixedTies the shuffle is seeded. */
@Mixin(BeehiveDecorator.class)
public abstract class BeeNestMixin {
    @Redirect(method = "place", at = @At(value = "INVOKE", target = "Ljava/util/Collections;shuffle(Ljava/util/List;)V"))
    private void ndprobe$seeded(List<?> places) {
        if (Boolean.getBoolean("ndprobe.fixedTies") || Boolean.getBoolean("ndprobe.fixedBees")) {
            Collections.shuffle(places, new Random(0));
        } else {
            Collections.shuffle(places);
        }
    }
}
