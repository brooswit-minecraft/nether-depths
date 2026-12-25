package ndprobe.mixin;

import ndprobe.ChunkTrace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** QA only: see ChunkTrace. */
@Mixin(targets = "io.github.brooswitminecraft.netherdepths.NetherFloorOverlayTerrain", remap = false)
public abstract class TraceCarveMixin {
    @Inject(method = "applyMarginOverlay", at = @At("HEAD"), remap = false)
    private static void ndprobe$before(CallbackInfoReturnable<?> cir) {
        ChunkTrace.home("before margin carve");
    }

    @Inject(method = "applyMarginOverlay", at = @At("RETURN"), remap = false)
    private static void ndprobe$after(CallbackInfoReturnable<?> cir) {
        ChunkTrace.home("after margin carve");
    }
}
