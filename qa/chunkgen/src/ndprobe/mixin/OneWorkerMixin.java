package ndprobe.mixin;

import java.util.concurrent.ExecutorService;
import ndprobe.OneWorker;
import net.minecraft.Util;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** QA only: see {@link OneWorker}. Nothing changes until that is active. */
@Mixin(Util.class)
public abstract class OneWorkerMixin {
    @Inject(method = "backgroundExecutor", at = @At("HEAD"), cancellable = true)
    private static void ndprobe$one(CallbackInfoReturnable<ExecutorService> found) {
        if (OneWorker.active != null && !OneWorker.askedByStorage()) {
            found.setReturnValue(OneWorker.active);
        }
    }
}
