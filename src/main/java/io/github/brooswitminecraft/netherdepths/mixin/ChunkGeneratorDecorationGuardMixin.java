package io.github.brooswitminecraft.netherdepths.mixin;

import io.github.brooswitminecraft.netherdepths.NetherFloorGlowstoneHandler;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFeatures;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayRegistry;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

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

    /**
     * MINECRAFT-632 (John's review comment 58208): the below-band native-
     * feature pass (see {@link NetherFloorOverlayFeatures}'s class
     * Javadoc for why it is wired HERE -- {@code applyBiomeDecoration},
     * which already receives a real {@link WorldGenLevel} -- and not
     * {@code NoiseBasedChunkGeneratorOverlayMixin}'s {@code fillFromNoise}
     * injection, which never does). A plain {@code @Inject} at {@code
     * HEAD}, deliberately separate from {@link
     * #netherdepths$guardGlowstoneDecoration} above: that method's own
     * {@link NetherFloorGlowstoneHandler#seamGuardedLevel} guard is
     * glowstone-block-specific and shared with vanilla's own broader
     * decoration body below it, while {@link
     * NetherFloorOverlayFeatures#placeBelowBandFeatures} needs its OWN
     * {@link NetherFloorOverlayFeatures#featureGuardedLevel}-wrapped level
     * (deep-dark + seam, not glowstone-specific), used ONLY for this one
     * explicit placement call -- the two guards never interact and do not
     * need to be composed or ordered relative to each other, so reading
     * the raw, not-yet-glowstone-guarded {@code level} parameter here is
     * correct and simpler than depending on {@code @ModifyVariable}/{@code
     * @Inject} ordering at the same injection point.
     *
     * <p>MINECRAFT-632 review (self-review kickback on de052d7): the
     * registry-lookup -&gt; null-check -&gt; delegate decision itself now
     * lives in {@link NetherFloorOverlayFeatures#dispatch}, a plain
     * package-visible method with its own unit test -- this method's own
     * body is reduced to resolving the one real {@code Entry} (which
     * genuinely needs the registry, hence stays here) and a single
     * one-line call.
     */
    @Inject(method = "applyBiomeDecoration", at = @At("HEAD"))
    private void netherdepths$placeBelowBandFeatures(
            WorldGenLevel level, ChunkAccess chunk, StructureManager structureManager, CallbackInfo ci) {
        ChunkGenerator generator = (ChunkGenerator) (Object) this;
        NetherFloorOverlayFeatures.dispatch(level, generator, chunk.getPos(), NetherFloorOverlayRegistry.activeFor(generator));
    }
}
