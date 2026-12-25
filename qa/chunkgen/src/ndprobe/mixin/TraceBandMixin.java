package ndprobe.mixin;

import java.util.function.Predicate;
import ndprobe.ChunkTrace;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** QA only: see ChunkTrace. */
@Mixin(targets = "io.github.brooswitminecraft.netherdepths.NetherFloorBandFeatures", remap = false)
public abstract class TraceBandMixin {
    @Inject(method = "placeOne", at = @At("RETURN"), remap = false)
    private static void ndprobe$one(Holder<PlacedFeature> feature, WorldGenLevel band, ChunkGenerator generator, WorldgenRandom random,
            long seed, int index, int step, BlockPos origin, CallbackInfo ci) {
        ChunkTrace.feature(feature, random, index, step, origin);
    }

    @Inject(method = "placeRooted", at = @At("RETURN"), remap = false)
    private static void ndprobe$rooted(Holder<PlacedFeature> feature, WorldGenLevel placement, WorldGenLevel growth, ChunkGenerator generator,
            WorldgenRandom random, long seed, int index, int step, BlockPos origin, Predicate<BlockPos> rooted, CallbackInfo ci) {
        ChunkTrace.feature(feature, random, index, step, origin);
    }
}
