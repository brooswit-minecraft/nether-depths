package io.github.brooswitminecraft.netherdepths.mixin;

import io.github.brooswitminecraft.netherdepths.NetherFloorGlowstoneHandler;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFeatures;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayRegistry;
import io.github.brooswitminecraft.netherdepths.NetherFloorBandFeatures;
import io.github.brooswitminecraft.netherdepths.NetherFloorBandLava;
import io.github.brooswitminecraft.netherdepths.NetherFloorFluidUpdates;
import io.github.brooswitminecraft.netherdepths.NetherFloorNativeLava;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayTerrain;
import io.github.brooswitminecraft.netherdepths.NetherFloorSpireReservation;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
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
 *
 * <p>MINECRAFT-632 review kickback (self-review-opus, comment 58277,
 * refined by comment 58291): this class now has a SECOND injection on
 * this same method, {@code netherdepths$applySeamMarginOverlayThenQuartz}
 * at {@code TAIL} -- the near-seam half of the terrain carve, followed in
 * the SAME method by {@link NetherFloorOverlayFeatures}'s own quartz-ore
 * pass (moved here from its own former {@code HEAD} injection -- see that
 * method's own Javadoc for why). Both run only after everything above
 * (vanilla's own native decoration and the glowstone guard) has already
 * completed for this chunk. See {@link NetherFloorOverlayTerrain}'s own
 * class Javadoc for the carve-split rationale.
 */
@Mixin(ChunkGenerator.class)
public abstract class ChunkGeneratorDecorationGuardMixin {

    @ModifyVariable(method = "applyBiomeDecoration", at = @At("HEAD"), argsOnly = true)
    private WorldGenLevel netherdepths$guardGlowstoneDecoration(WorldGenLevel level) {
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayRegistry.activeFor((ChunkGenerator) (Object) this);
        // Outermost, the Nether Spire reservation: no feature and no late overlay pass writes into a spire's blocks;
        // structure starts get the level underneath it (StructureStartFortressWritesMixin).
        return entry == null ? level
                : NetherFloorSpireReservation.reserving(NetherFloorGlowstoneHandler.seamGuardedLevel(level, entry.bounds()));
    }

    /**
     * MINECRAFT-632 review (comment 58291, on top of the 58277 kickback's
     * deep/near-seam carve split): {@link NetherFloorOverlayFeatures}'s
     * quartz-ore pass moved HERE, to {@code TAIL}, deliberately ordered
     * AFTER {@link NetherFloorOverlayTerrain#applyMarginOverlay} within
     * this SAME injection method (not a second, separately-ordered {@code
     * @Inject} at the same join point -- Mixin's own ordering between two
     * injectors at the identical priority/point is not something this
     * ticket wants to depend on for a correctness-critical sequence; one
     * method, explicit statement order, is unambiguous).
     *
     * <p><b>Why this had to move off {@code HEAD}:</b> at a shallow band
     * ({@code depth <= }{@link NetherFloorOverlayTerrain#SEAM_SCAN_MARGIN}),
     * {@link NetherFloorOverlayTerrain#marginSplitY} collapses to {@code
     * firstOverlayY} for every column, so {@link NetherFloorOverlayTerrain#applyDeepOverlay}
     * (still run at the original {@code fillFromNoise} RETURN site, unchanged)
     * carves NOTHING for that chunk -- the ENTIRE below-seam range becomes
     * the near-seam margin, carved only here, at {@code TAIL}. Running the
     * quartz pass at {@code HEAD} (before ANY carve exists for such a
     * chunk) meant {@code minecraft:ore_quartz_nether}'s own vanilla
     * {@code OreConfiguration} (confirmed {@code BlockMatchTest(Blocks.NETHERRACK)}
     * -- see {@link NetherFloorOverlayTerrain}'s own class Javadoc) could
     * never find an eligible target at all for a shallow-depth config:
     * zero Netherrack existed anywhere below the seam yet. Placing the
     * margin carve FIRST, then quartz, fixes this for every configured
     * depth (shallow or default) without reintroducing the near-seam
     * decoration-scan divergence the 58277 kickback's split was built to
     * close: vanilla's own native decoration body (and the glowstone
     * guard above) are the METHOD's own full body, which has already
     * finished unconditionally by the time ANY {@code TAIL} injection
     * fires -- so deferring quartz to run immediately after the margin
     * carve, both still at {@code TAIL}, never lets vanilla's own
     * decoration observe this mod's carved terrain; it only changes when
     * THIS mod's own quartz pass runs relative to its own carve, which
     * this mod fully controls.
     *
     * <p>Net effect versus the yield trade-off {@link NetherFloorOverlayTerrain}'s
     * own class Javadoc already documented: quartz coverage in the
     * near-seam margin IMPROVES (every candidate in that slice now has
     * Netherrack to target, where before none did), not merely stays the
     * same -- the only remaining, separately-documented reduction is
     * {@link NetherFloorOverlayBiomes#BIOME_ZOOM_MARGIN}'s own thinner
     * biome-side slice, unrelated to this ordering fix.
     *
     * <p>The registry-lookup -&gt; null-check -&gt; delegate decision for
     * the quartz pass itself still lives in {@link NetherFloorOverlayFeatures#dispatch}
     * (self-review kickback on de052d7) -- only ITS call site moved.
     *
     * <p>{@code applyBiomeDecoration} receives no {@code RandomState}
     * parameter, unlike {@code fillFromNoise} -- resolved once here the
     * exact same way {@link NetherFloorOverlayFeatures#featureGuardedLevel}
     * already does for this identical join point, via a cast from {@code
     * level.getChunkSource()} to the concrete {@link ServerChunkCache},
     * not a new mechanism. {@code TAIL} runs strictly after every earlier
     * injection at this same join point and after the method's own full
     * body, all before {@code ChunkStatusTasks#generateFeatures} returns,
     * which in turn is strictly before the next {@code ChunkStatus} --
     * {@code INITIALIZE_LIGHT} -- begins for this chunk (the same
     * per-chunk-status completion guarantee {@link NetherFloorOverlayTerrain}'s
     * own {@code applyDeepOverlay} Javadoc already cites for
     * BIOMES-before-NOISE).
     */
    @Inject(method = "applyBiomeDecoration", at = @At("TAIL"))
    private void netherdepths$applySeamMarginOverlayThenQuartz(
            WorldGenLevel level, ChunkAccess chunk, StructureManager structureManager, CallbackInfo ci) {
        ChunkGenerator generator = (ChunkGenerator) (Object) this;
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayRegistry.activeFor(generator);
        if (entry == null) {
            return;
        }
        RandomState randomState = ((ServerChunkCache) level.getChunkSource()).randomState();
        NetherFloorOverlayTerrain.CarveResult carve =
                NetherFloorOverlayTerrain.applyMarginOverlay(entry, randomState, generator.getBiomeSource(), chunk);
        NetherFloorNativeLava.sealEdges(level, chunk, entry, carve);
        NetherFloorFluidUpdates.scheduleAcrossEdges(level, chunk, entry, randomState);
        NetherFloorOverlayFeatures.dispatch(level, generator, chunk.getPos(), entry);
        NetherFloorBandFeatures.place(level, generator, chunk, entry, carve);
        // Natural lava pools and springs last, so every feature above keeps exactly what it placed.
        NetherFloorBandLava.place(level, generator, chunk, entry, carve);
    }
}
