package ndprobe.mixin;

import ndprobe.ChunkTrace;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** QA only: see ChunkTrace. */
@Mixin(targets = "io.github.brooswitminecraft.netherdepths.NetherFloorBoundaryField", remap = false)
public abstract class TraceFieldMixin {
    @Inject(method = "deepDarkWeight", at = @At("RETURN"), remap = false)
    private void ndprobe$weight(int x, int y, int z, CallbackInfoReturnable<Double> cir) {
        int[] at = ChunkTrace.AT;
        if (at != null && x >> 4 == at[0] >> 4 && z >> 4 == at[2] >> 4) {
            ChunkTrace.line("weight " + x + "," + y + "," + z + " " + cir.getReturnValue());
        }
    }

    @Inject(method = "carveTop", at = @At("RETURN"), remap = false)
    private void ndprobe$top(int x, int z, double rawSeam, CallbackInfoReturnable<Double> cir) {
        int[] at = ChunkTrace.AT;
        if (at != null && x >> 4 == at[0] >> 4 && z >> 4 == at[2] >> 4) {
            ChunkTrace.line("carveTop " + x + "," + z + " seam " + rawSeam + " top " + cir.getReturnValue());
        }
    }
}
