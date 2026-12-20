package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

/**
 * MINECRAFT-632 (John's review comment 58208): the below-band NATIVE
 * feature pass John asked for after confirming the architectural gap
 * documented in {@code changelog.d/MINECRAFT-632.md}'s "Known limitation"
 * section -- vanilla's own blocked {@code ChunkGenerator#applyBiomeDecoration}
 * decoration loop (anchored to the real, declared {@code BiomeSource}, which
 * this overlay deliberately never replaces) can never select a Nether-
 * exclusive feature for a vanilla Overworld chunk. This class is a
 * SEPARATE, explicit, deterministic placement path that sidesteps that
 * blocked loop entirely rather than trying to unblock it -- starting with
 * one native marker, real vanilla Nether quartz ore
 * ({@link NetherFloorOverlayRegistry.Entry#oreQuartzNetherFeature}, registry
 * key {@code minecraft:ore_quartz_nether}).
 *
 * <p><b>Why calling the feature directly bypasses the blocked mechanism:</b>
 * {@link net.minecraft.world.level.levelgen.placement.PlacedFeature#placeWithBiomeCheck}
 * applies that ONE feature's own placement-modifier chain directly -- it
 * never touches {@code ChunkGenerator#featuresPerStep}/{@code applyBiomeDecoration}'s
 * blocked {@code set.retainAll(biomeSource.possibleBiomes())} path at all.
 * {@code ore_quartz_nether}'s own placement chain ends in
 * {@code BiomeFilter.biome()}, whose {@code shouldPlace} checks the REAL
 * per-POSITION resolved biome ({@code WorldGenLevel#getBiome}, which this
 * ticket's own {@code NoiseBasedChunkGeneratorOverlayMixin}/{@link
 * NetherFloorOverlayBiomes} wiring already makes resolve to a real Nether
 * biome below the seam) against THAT BIOME'S OWN declared features, not the
 * generator-wide blocked index -- so the check passes for our
 * overlay-resolved Nether columns. Calling the plain {@code place(...)}
 * overload instead would leave {@code PlacementContext#topFeature()} empty
 * and throw {@code IllegalStateException} from {@code BiomeFilter}, so only
 * {@code placeWithBiomeCheck} is ever used here.
 *
 * <p><b>The catch this class exists to handle:</b> {@code ore_quartz_nether}'s
 * own height-range placement modifier is relative to the ACTIVE LEVEL's
 * entire real build-height range, not this overlay's configured band -- a
 * single placement call can scatter candidate writes across nearly the
 * dimension's full vertical extent. The fix is a write-time guard
 * ({@link #featureGuardedLevel}), not a placement-modifier restriction --
 * the same pattern {@link NetherFloorGlowstoneHandler#seamGuardedLevel}
 * already established, reusing its exact {@link
 * NetherFloorGlowstoneHandler#interceptingProxy} dispatch machinery rather
 * than a parallel reimplementation. Unlike that guard (which is glowstone-
 * block-specific, since its guarded level is shared with vanilla's own
 * broader decoration body), this guard intercepts every {@code setBlock}
 * call unconditionally: the {@link WorldGenLevel} it wraps is only ever
 * handed to this one {@code placeWithBiomeCheck} call, so every write
 * reaching it is already known to be a quartz-ore-placement write.
 *
 * <p><b>Wiring:</b> called from {@code mixin.ChunkGeneratorDecorationGuardMixin}'s
 * own {@code applyBiomeDecoration} injection, NOT {@code
 * NoiseBasedChunkGeneratorOverlayMixin}'s {@code fillFromNoise} injection --
 * {@code fillFromNoise} never receives a {@code WorldGenLevel} at all
 * (confirmed against this project's own decompiled {@code
 * ChunkStatusTasks#generateNoise}, which calls it with only a
 * {@code Blender}/{@code RandomState}/{@code StructureManager}/{@code
 * ChunkAccess} -- no level), so {@code placeWithBiomeCheck} (which needs a
 * real {@code WorldGenLevel} for its own {@code BiomeFilter} check) cannot
 * be called from there. {@code applyBiomeDecoration} runs during the later
 * FEATURES chunk status (strictly after both BIOMES and NOISE, same
 * ordering guarantee {@link NetherFloorOverlayTerrain}'s own Javadoc
 * already cites), is already Mixin-wired for the glowstone write-guard, and
 * is the one call site vanilla itself ever hands a real {@code
 * WorldGenRegion} to during generation -- so it is both correct and the
 * natural reuse point, not a workaround.
 *
 * <p><b>Per-chunk randomness:</b> seeded via vanilla's own {@code
 * WorldgenRandom#setDecorationSeed(long, int, int)} -- the EXACT mechanism
 * {@code ChunkGenerator#applyBiomeDecoration} (the very method this is
 * injected into) already uses to seed its own decoration pass, keyed off
 * the real level seed and this chunk's own origin block position. This is
 * deliberately NOT {@link NetherFloorGlowstoneHandler#decorate}'s own
 * {@code RandomSource.create()} convention: that no-arg factory seeds from
 * non-deterministic entropy (a fresh value each call, confirmed from this
 * project's own decompiled {@code RandomSupport#generateUniqueSeed}), which
 * is fine for glowstone's purely cosmetic clusters but would directly
 * violate John's explicit "deterministic" requirement here. Reusing
 * vanilla's own per-chunk decoration-seed formula gives a result that is
 * both deterministic AND reproduces the exact seeding convention real
 * decoration already uses at this call site.
 *
 * <p><b>MINECRAFT-632 follow-up (comment 58288's biome-zoom gap, closed by
 * {@link NetherFloorOverlayBiomes#BIOME_ZOOM_MARGIN}):</b> this class's own
 * {@code placeWithBiomeCheck} call ends in {@code BiomeFilter.biome()},
 * which (see class Javadoc above) queries the real Nether biome below the
 * seam. The biome-zoom fix narrows "really Nether" by {@code
 * BIOME_ZOOM_MARGIN} (5) blocks immediately below the seam -- a candidate
 * quartz write landing in that thin slice now has {@code BiomeFilter} see
 * the operator's original (non-Nether) biome there and reject the
 * candidate, same as a write landing in {@link
 * NetherFloorOverlayTerrain}'s own larger near-seam margin already could.
 * This is a further, smaller reduction in quartz yield in an already-thin
 * band, not a correctness bug -- the same accepted trade-off category as
 * the terrain-side one, confirmed here rather than merely assumed.
 */
public final class NetherFloorOverlayFeatures {

    /**
     * MINECRAFT-632 review (self-review finding on 2da8357): the exact
     * real-vs-fake seam a focused integration-path regression needs.
     * {@code placeWithBiomeCheck} itself is a real vanilla method on a
     * real registered {@code PlacedFeature} -- calling it for real in a
     * plain JUnit test would need a real {@code ChunkGenerator}/{@code
     * BiomeSource} the same way every other "needs the real engine" case
     * in this suite already does (see {@code NetherFloorOverworldPresetDatapackContractTest}'s
     * own class Javadoc for why merely referencing some vanilla classes'
     * static initializers already fails outside NeoForge's own modlauncher
     * boot). {@link #placeBelowBandFeatures} always uses {@link #REAL_PLACER}
     * in production; the package-visible overload below lets a test inject
     * a recording fake instead, so everything AROUND the real placement
     * call -- which feature holder is selected, that it is invoked exactly
     * once, that the level handed to it is the write-guarded wrapper (not
     * the raw level), the computed origin, and that the per-chunk seeding
     * is genuinely deterministic -- is covered for real, without needing
     * the real placement call itself to run.
     */
    @FunctionalInterface
    interface FeaturePlacer {
        boolean place(Holder<PlacedFeature> feature, WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos pos);
    }

    private static final FeaturePlacer REAL_PLACER =
            (feature, level, generator, random, pos) -> feature.value().placeWithBiomeCheck(level, generator, random, pos);

    private NetherFloorOverlayFeatures() {
    }

    /**
     * MINECRAFT-632 review (self-review kickback on de052d7): the
     * registry-lookup -&gt; null-check -&gt; delegate dispatch decision,
     * extracted out of {@code ChunkGeneratorDecorationGuardMixin}'s own
     * {@code @Inject} body into this plain, package-visible method so it
     * is independently unit-testable -- the Mixin's own glue is now a
     * single one-line call to this. Mirrors this ticket's established
     * "thin Mixin glue, real logic in a plain testable class" convention
     * already used throughout (see {@code NoiseBasedChunkGeneratorOverlayMixin}'s
     * own class Javadoc). A {@code null} {@code entry} (not opted in,
     * wrong generator class, or a failed fail-safe bounds check -- see
     * {@link NetherFloorOverlayRegistry#activeFor}) is a complete no-op;
     * a non-null one delegates to {@link #placeBelowBandFeatures} exactly
     * once. {@code entry} is the CALLER's responsibility to resolve (the
     * Mixin passes {@code NetherFloorOverlayRegistry.activeFor(generator)}
     * directly) -- this method itself never touches the registry, so a
     * test can exercise both branches with a synthetic {@code Entry} or
     * {@code null}, without needing a real {@code ChunkGenerator} key to
     * look up.
     */
    public static void dispatch(WorldGenLevel level, ChunkGenerator generator, ChunkPos chunkPos, NetherFloorOverlayRegistry.Entry entry) {
        dispatch(level, generator, chunkPos, entry, REAL_PLACER);
    }

    /**
     * The real implementation behind {@link #dispatch(WorldGenLevel, ChunkGenerator, ChunkPos, NetherFloorOverlayRegistry.Entry)},
     * with the actual placement call factored out behind {@link FeaturePlacer}
     * for the same reason {@link #placeBelowBandFeatures(WorldGenLevel, ChunkGenerator, ChunkPos, NetherFloorOverlayRegistry.Entry, FeaturePlacer)}
     * already exists -- see that method's own Javadoc.
     */
    static void dispatch(
            WorldGenLevel level, ChunkGenerator generator, ChunkPos chunkPos, NetherFloorOverlayRegistry.Entry entry, FeaturePlacer placer) {
        if (entry == null) {
            return;
        }
        placeBelowBandFeatures(level, generator, chunkPos, entry, placer);
    }

    /**
     * Performs exactly ONE deterministic {@code placeWithBiomeCheck} call
     * per chunk, at this chunk's own origin column -- matching this mod's
     * own established "one per-chunk deterministic call" convention (see
     * class Javadoc for why the seeding itself differs from {@link
     * NetherFloorGlowstoneHandler#decorate}'s). {@code
     * ore_quartz_nether}'s own {@code CountPlacement}/{@code
     * InSquarePlacement} modifiers fan this single call out into up to 16
     * candidate ore blobs spread across the chunk, each one independently
     * subject to {@link #featureGuardedLevel}'s write-time clip.
     */
    public static void placeBelowBandFeatures(
            WorldGenLevel level, ChunkGenerator generator, ChunkPos chunkPos, NetherFloorOverlayRegistry.Entry entry) {
        placeBelowBandFeatures(level, generator, chunkPos, entry, REAL_PLACER);
    }

    /**
     * The real implementation, with the actual placement call factored out
     * behind {@link FeaturePlacer} -- see that interface's own Javadoc for
     * why. {@code placeBelowBandFeatures(WorldGenLevel, ChunkGenerator,
     * ChunkPos, Entry)} is the only production entry point ({@link
     * #REAL_PLACER} is always used there); this overload exists purely so
     * {@code NetherFloorOverlayFeaturesIntegrationPathTest} can observe
     * everything else this method does around that one call.
     */
    static void placeBelowBandFeatures(
            WorldGenLevel level, ChunkGenerator generator, ChunkPos chunkPos, NetherFloorOverlayRegistry.Entry entry, FeaturePlacer placer) {
        int originX = chunkPos.getMinBlockX();
        int originZ = chunkPos.getMinBlockZ();
        int originY = level.getMinBuildHeight();
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(RandomSupport.generateUniqueSeed()));
        random.setDecorationSeed(level.getSeed(), originX, originZ);
        WorldGenLevel guarded = featureGuardedLevel(level, chunkPos, entry);
        placer.place(entry.oreQuartzNetherFeature(), guarded, generator, random, new BlockPos(originX, originY, originZ));
    }

    /**
     * A {@link WorldGenLevel} that delegates every call to {@code level}
     * unchanged except {@code setBlock}, which is rejected (silently
     * dropped, same "did not place" contract as {@link
     * NetherFloorGlowstoneHandler#seamGuardedLevel}) whenever {@link
     * #shouldAllowWrite} says no for that exact destination -- reusing
     * {@link NetherFloorGlowstoneHandler#interceptingProxy} directly rather
     * than a parallel {@code Proxy} mechanism. Package-visible so {@code
     * NetherFloorOverlayFeaturesClipTest} can exercise the same real
     * dispatch this production call site uses.
     *
     * <p>MINECRAFT-632 review follow-up (comment 58214): also rejects any
     * write outside {@code generatingChunk} -- the one chunk this exact
     * {@code applyBiomeDecoration} call is actually generating right now.
     * {@code ore_quartz_nether}'s own {@code InSquarePlacement} modifier can
     * spread a candidate write into a NEIGHBORING chunk, and merely being
     * invoked from the FEATURES status of the chunk currently generating
     * does not by itself establish that a neighbor is also new -- unlike
     * {@link NetherFloorGlowstoneHandler}, which has a separate durable
     * pending-flag/{@code ChunkEvent.Load} gate protecting every chunk it
     * ever touches, this write-time guard is quartz's ONLY retrofit
     * protection, so for this first bounded pass a write outside the
     * generating chunk is rejected outright rather than trusted.
     */
    static WorldGenLevel featureGuardedLevel(WorldGenLevel level, ChunkPos generatingChunk, NetherFloorOverlayRegistry.Entry entry) {
        return NetherFloorGlowstoneHandler.interceptingProxy(WorldGenLevel.class, level, "setBlock", args -> {
            if (!(args.length >= 1 && args[0] instanceof BlockPos pos)) {
                return false;
            }
            boolean destinationOutsideGeneratingChunk = new ChunkPos(pos).x != generatingChunk.x || new ChunkPos(pos).z != generatingChunk.z;
            if (!destinationOutsideGeneratingChunk
                    && NetherFloorFortressWrites.wrote(level.getChunk(pos.getX() >> 4, pos.getZ() >> 4), pos)) {
                return true; // never replace a block an overlay structure wrote
            }
            double seam = NetherFloorOverworldPreset.seamHeight(
                    ((ServerChunkCache) level.getChunkSource()).randomState(),
                    pos.getX(), pos.getZ(), entry.bounds());
            Holder<Biome> destinationBiome = level.getBiome(pos);
            boolean destinationIsDeepDark = NetherFloorOverlayBiomes.isDeepDark(destinationBiome);
            return !shouldAllowWrite(destinationIsDeepDark, destinationOutsideGeneratingChunk, pos.getY(), seam);
        });
    }

    /**
     * The pure write-allow decision, with no {@code BlockPos}/{@code
     * Holder}/{@code ChunkPos} dependency at all -- same "reduce to
     * primitives" convention {@link NetherFloorGlowstoneHandler#shouldRejectWrite}
     * already established for the exact same kind of write-time guard.
     * {@code true} iff the write's destination is strictly below its own
     * column's local seam, is NOT outside the chunk actually being
     * generated right now (review 58214), AND that destination's
     * already-resolved biome is not Deep Dark -- Deep Dark always wins,
     * matching the same precedence {@link NetherFloorOverlayBiomes#selectBelowSeamBiome}/{@link
     * NetherFloorOverlayTerrain#shouldPreserveOriginal} already guarantee
     * for biome selection and terrain.
     *
     * @param destinationIsDeepDark          whether the write's destination column's own already-resolved biome is Deep Dark.
     * @param destinationOutsideGeneratingChunk whether the write's destination column falls outside the one chunk actually being generated right now.
     * @param destinationY                   the write's own destination Y.
     * @param destinationSeam                {@link NetherFloorOverworldPreset#seamHeight} at the write's own destination column (x, z).
     */
    public static boolean shouldAllowWrite(
            boolean destinationIsDeepDark, boolean destinationOutsideGeneratingChunk, int destinationY, double destinationSeam) {
        return destinationY < destinationSeam && !destinationIsDeepDark && !destinationOutsideGeneratingChunk;
    }
}
