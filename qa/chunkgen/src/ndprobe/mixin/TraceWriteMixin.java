package ndprobe.mixin;

import ndprobe.ChunkTrace;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ProtoChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** QA only: see ChunkTrace. */
@Mixin(ProtoChunk.class)
public abstract class TraceWriteMixin {
    @Inject(method = "setBlockState", at = @At("HEAD"))
    private void ndprobe$write(BlockPos pos, BlockState state, boolean moved, CallbackInfoReturnable<BlockState> cir) {
        ChunkTrace.write(pos.getX(), pos.getY(), pos.getZ(), state);
    }
}
