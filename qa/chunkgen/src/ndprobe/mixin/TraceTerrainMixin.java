package ndprobe.mixin;

import ndprobe.ChunkTrace;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** QA only: see ChunkTrace. */
@Mixin(value = NoiseBasedChunkGenerator.class, priority = 3000)
public abstract class TraceTerrainMixin {
    private static final String BUILD = "buildSurface(Lnet/minecraft/server/level/WorldGenRegion;Lnet/minecraft/world/level/StructureManager;"
            + "Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/chunk/ChunkAccess;)V";

    @Inject(method = BUILD, at = @At("HEAD"))
    private void ndprobe$filled(WorldGenRegion level, StructureManager structures, RandomState random, ChunkAccess chunk, CallbackInfo ci) {
        ChunkTrace.step("noise and deep carve", chunk.getPos(), chunk);
    }

    @Inject(method = BUILD, at = @At("RETURN"))
    private void ndprobe$surfaced(WorldGenRegion level, StructureManager structures, RandomState random, ChunkAccess chunk, CallbackInfo ci) {
        ChunkTrace.step("surface", chunk.getPos(), chunk);
    }
}
