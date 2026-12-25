package ndprobe.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * QA only. Vanilla's biome search starts from the biome this thread found last and keeps it at an exact tie, so a tied
 * cell depends on which cell was asked for before it. With ndprobe.fixedTies every search starts from nothing.
 */
@Mixin(targets = "net.minecraft.world.level.biome.Climate$RTree")
public abstract class BiomeTieMixin {
    private static final boolean NDPROBE_FIXED = Boolean.getBoolean("ndprobe.fixedTies");

    @Shadow @Final private ThreadLocal<?> lastResult;

    @Inject(method = "search", at = @At("HEAD"))
    private void ndprobe$forgetLast(CallbackInfoReturnable<Object> cir) {
        if (NDPROBE_FIXED) {
            lastResult.remove();
        }
    }
}
