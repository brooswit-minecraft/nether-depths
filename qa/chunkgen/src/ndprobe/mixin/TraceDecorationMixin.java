package ndprobe.mixin;

import ndprobe.ChunkTrace;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** QA only: see ChunkTrace. */
@Mixin(value = ChunkGenerator.class, priority = 3000)
public abstract class TraceDecorationMixin {
    @Inject(method = "applyBiomeDecoration", at = @At("HEAD"))
    private void ndprobe$before(WorldGenLevel level, ChunkAccess chunk, StructureManager structures, CallbackInfo ci) {
        ndprobe$all("before decoration", level, chunk);
        ChunkTrace.decorating(chunk);
    }

    @Inject(method = "applyBiomeDecoration", at = @At("TAIL"))
    private void ndprobe$after(WorldGenLevel level, ChunkAccess chunk, StructureManager structures, CallbackInfo ci) {
        ndprobe$all("after decoration", level, chunk);
    }

    private static void ndprobe$all(String name, WorldGenLevel level, ChunkAccess chunk) {
        if (ChunkTrace.AT == null || Math.abs(chunk.getPos().x - (ChunkTrace.AT[0] >> 4)) > 2
                || Math.abs(chunk.getPos().z - (ChunkTrace.AT[2] >> 4)) > 2) {
            return;
        }
        for (int z = -1; z <= 1; z++) {
            for (int x = -1; x <= 1; x++) {
                ChunkTrace.step(name, chunk.getPos(), level.getChunk(chunk.getPos().x + x, chunk.getPos().z + z));
            }
        }
    }
}
