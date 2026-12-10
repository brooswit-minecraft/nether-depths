package io.github.brooswitminecraft.netherdepths.mixin;

import io.github.brooswitminecraft.netherdepths.NetherFloorGlowstoneHandler;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayRegistry;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * MINECRAFT-632 (John's follow-up, comment 58136): route-2 of the
 * glowstone write-guard (see {@link NetherFloorGlowstoneHandler}'s class
 * Javadoc for routes 1/2, and {@code NetherFloorNoiseChunkGenerator#applyBiomeDecoration}
 * for the original, Java-override-based version of this exact guard for
 * this mod's OWN registered generator type) -- now also needed for an
 * arbitrary vanilla {@link net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator}-based
 * world, which installs no custom generator subclass to override
 * {@code applyBiomeDecoration} on at all. Targets {@link ChunkGenerator}
 * itself (the class that actually declares
 * {@link ChunkGenerator#applyBiomeDecoration}; {@code NoiseBasedChunkGenerator}
 * never overrides it) rather than reimplementing any part of vanilla's own
 * decoration pipeline.
 *
 * <p>The entire hook is a single parameter substitution at the method's
 * own head: if {@link NetherFloorOverlayRegistry#activeFor} has an entry
 * for {@code this} generator, the {@code WorldGenLevel level} parameter is
 * replaced with {@link NetherFloorGlowstoneHandler#seamGuardedLevel(WorldGenLevel, io.github.brooswitminecraft.netherdepths.NetherFloorOverworldPreset.Bounds)}'s
 * wrapper -- the exact same write-time guard route 1 and the old preset's
 * own route 2 already use -- before vanilla's own decoration body ever
 * runs against it, using this overlay's own configured bounds rather than
 * the ticket's default depth. When absent (not opted in, wrong generator
 * class, or a failed fail-safe bounds check -- including for every real
 * vanilla dimension and every other {@code ChunkGenerator} subclass, e.g.
 * {@code FlatLevelSource}), {@code level} passes through completely
 * unchanged and vanilla's own decoration runs exactly as it always did.
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorDecorationGuardMixin {

    @ModifyVariable(method = "applyBiomeDecoration", at = @At("HEAD"), argsOnly = true)
    private WorldGenLevel netherdepths$guardGlowstoneDecoration(WorldGenLevel level) {
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayRegistry.activeFor((ChunkGenerator) (Object) this);
        return entry == null ? level : NetherFloorGlowstoneHandler.seamGuardedLevel(level, entry.bounds());
    }
}
