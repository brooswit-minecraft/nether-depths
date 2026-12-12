package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.slf4j.Logger;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * MINECRAFT-632 (John's follow-up, comment 58136): "Proceed on the actual
 * overlay, not the alternate JSON/codec demo... evaluate the smallest
 * isolated generation hook." This is the registry half of that hook: it
 * decides, once per level load, whether a {@code ServerLevel} using
 * vanilla's own exact {@link NoiseBasedChunkGenerator} class (never a
 * custom subclass -- see {@link #onLevelLoad}) actually has the new
 * {@link NetherFloorOverlayConfig} opt-in enabled for it, and if so caches
 * a validated {@link Entry} keyed by that generator INSTANCE -- the same
 * registry-singleton-keyed caching convention {@link NetherFloorNetherClimate}
 * already established for exactly the same "can't thread the ServerLevel
 * through a generator-only callback" problem (see that class's Javadoc for
 * why keying by instance, not by any derived object, is correct and safe
 * here for the same reasons).
 *
 * <p>The two mixins in {@code io.github.brooswitminecraft.netherdepths.mixin}
 * ({@code NoiseBasedChunkGeneratorOverlayMixin}, {@code ChunkGeneratorDecorationGuardMixin})
 * are the only callers of {@link #activeFor}/{@link #isActiveFor} in real
 * generation code -- both are thin glue that look up this registry and, if
 * present, delegate to {@link NetherFloorOverlayTerrain}/{@link NetherFloorGlowstoneHandler}'s
 * guard; if absent (not opted in, wrong generator class, or failed
 * validation), every hook is a single map lookup that changes nothing,
 * including for the real vanilla Nether and End (which also use
 * {@link NoiseBasedChunkGenerator} but are never registered here -- see
 * {@link #onLevelLoad}'s explicit {@code Level.OVERWORLD} gate).
 */
public final class NetherFloorOverlayRegistry {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final ResourceKey<MultiNoiseBiomeSourceParameterList> NETHER_PARAMETER_LIST = ResourceKey.create(
            Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST, ResourceLocation.withDefaultNamespace("nether"));
    /**
     * MINECRAFT-632 (John's follow-up, comment 58208): the one native
     * Nether marker feature {@link NetherFloorOverlayFeatures} explicitly
     * places below the band -- real vanilla Nether quartz ore, resolved
     * once here (not per-chunk) the same way {@link #NETHER_PARAMETER_LIST}
     * already is.
     *
     * <p>Package-visible (MINECRAFT-632 review, self-review kickback on
     * de052d7) so {@code NetherFloorOverlayRegistryLookupContractTest} can
     * assert this is genuinely the real vanilla
     * {@code minecraft:ore_quartz_nether} resource location -- {@code
     * ResourceKey.create} is the same boot-free construction already used
     * throughout this suite (e.g. {@link #NETHER_PARAMETER_LIST} above,
     * {@code Biomes.DEEP_DARK}'s own equality check in {@code
     * NetherFloorOverlayDeepDarkPrecedenceTest}), so referencing this
     * constant triggers no registry/{@code Bootstrap} static init.
     */
    static final ResourceKey<PlacedFeature> ORE_QUARTZ_NETHER = ResourceKey.create(
            Registries.PLACED_FEATURE, ResourceLocation.withDefaultNamespace("ore_quartz_nether"));

    private static final Map<ChunkGenerator, Entry> ACTIVE = new ConcurrentHashMap<>();
    private static final java.util.Set<ResourceLocation> WARNED_UNSAFE_BAND =
            java.util.Collections.newSetFromMap(new ConcurrentHashMap<>());

    private NetherFloorOverlayRegistry() {
    }

    /**
     * Everything {@link NetherFloorOverlayTerrain} and {@link NetherFloorOverlayBiomes}
     * need to apply the overlay for one generator instance, resolved once
     * at level-load time rather than recomputed per-chunk: the validated
     * seam {@code bounds} (already reconciled against the real level's own
     * height by {@link #prime} -- every downstream consumer reuses THIS
     * object directly rather than ever re-deriving bounds from a bare
     * {@code minY}/{@code depth} pair, so terrain and biome selection can
     * never drift onto two independently-recomputed seams), and a real,
     * seed-correct Nether {@link RandomState} ({@link NetherFloorNetherClimate#buildRandomStateForSeed}'s
     * own construction, reused here) plus the resolved real vanilla
     * {@code minecraft:nether} {@link MultiNoiseBiomeSourceParameterList}
     * holder for below-seam biome classification.
     */
    public record Entry(
            NetherFloorOverworldPreset.Bounds bounds,
            RandomState netherRandomState,
            Holder<MultiNoiseBiomeSourceParameterList> netherPreset,
            Holder<PlacedFeature> oreQuartzNetherFeature) {
    }

    @SubscribeEvent
    public static void onLevelLoad(LevelEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level) {
            prime(level);
        }
    }

    /**
     * Validates and (if valid) registers {@code level}'s overlay, or clears
     * any previous registration for its generator if it is no longer valid
     * -- idempotent and safe to call more than once for the same level
     * (the real production path via {@link #onLevelLoad}, and direct test
     * calls, cannot double-register incorrectly).
     *
     * <p>Strictly scoped per John's own direction: only
     * {@code minecraft:overworld} (never any other dimension, regardless
     * of what {@link NetherFloorOverlayConfig#ENABLED_DIMENSIONS} lists --
     * forward-proofing that config's shape is not the same as actually
     * supporting another dimension yet), only vanilla's own EXACT
     * {@link NoiseBasedChunkGenerator} class (a {@code ==} check against
     * {@code NoiseBasedChunkGenerator.class} itself, deliberately excluding
     * both subclasses in general and this mod's own {@link NetherFloorNoiseChunkGenerator}
     * specifically -- that registered generator type already has its own,
     * unrelated opt-in mechanism and must never double-apply this one on
     * top of it), and only while {@link NetherFloorOverlayConfig#isDimensionListed}
     * is true and the resulting band is actually safe
     * ({@link NetherFloorOverworldPreset#isSafeOverlayBand}).
     */
    public static void prime(ServerLevel level) {
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        boolean eligible = level.dimension().equals(Level.OVERWORLD)
                && generator.getClass() == NoiseBasedChunkGenerator.class
                && NetherFloorOverlayConfig.isDimensionListed(level.dimension());
        if (!eligible) {
            ACTIVE.remove(generator);
            return;
        }
        int minBuildHeight = level.getMinBuildHeight();
        int height = level.getHeight();
        double depth = NetherFloorOverlayConfig.depth();
        // MINECRAFT-632 review (comment 58204, finding 1): NEVER bandBoundsFor(minBuildHeight, depth) here --
        // that helper deliberately defers to the legacy NetherFloorBoundaryConfig TOML whenever
        // (minBuildHeight, depth) happens to equal (-64, DEFAULT_DEPTH), which is correct for the ORIGINAL
        // preset (whose own minY/depth are always exactly that pair) but wrong for this overlay: a vanilla
        // Overworld (minY -64) left at this overlay's own default depth (64) would otherwise silently inherit
        // whatever band an operator customized in the UNRELATED legacy config, instead of this overlay's own
        // [minY, minY + depth) computed purely from its own netherFloorOverlayDepth. genericBandBounds never
        // consults the legacy config at all, so the two specs can never cross-contaminate each other's bounds.
        NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.genericBandBounds(minBuildHeight, depth);
        if (!NetherFloorOverworldPreset.isSafeOverlayBand(minBuildHeight, height, bounds.lowerY(), bounds.upperY(), depth)) {
            ACTIVE.remove(generator);
            if (WARNED_UNSAFE_BAND.add(level.dimension().location())) {
                LOGGER.error(
                        "netherdepths: MINECRAFT-632: the Nether-floor overlay's configured band "
                                + "[{}, {}) does not fit dimension {}'s own real build-height range "
                                + "[{}, {}) -- disabling the overlay for this dimension rather than applying "
                                + "a divergent/invalid band. Check netherFloorOverlayDepth.",
                        bounds.lowerY(), bounds.upperY(), level.dimension().location(), minBuildHeight, minBuildHeight + height);
            }
            return;
        }
        Holder<MultiNoiseBiomeSourceParameterList> netherPreset =
                level.registryAccess().lookupOrThrow(Registries.MULTI_NOISE_BIOME_SOURCE_PARAMETER_LIST).getOrThrow(NETHER_PARAMETER_LIST);
        RandomState netherRandomState = NetherFloorNetherClimate.buildRandomStateForSeed(level.registryAccess(), level.getSeed());
        Holder<PlacedFeature> oreQuartzNetherFeature =
                level.registryAccess().lookupOrThrow(Registries.PLACED_FEATURE).getOrThrow(ORE_QUARTZ_NETHER);
        ACTIVE.put(generator, new Entry(bounds, netherRandomState, netherPreset, oreQuartzNetherFeature));
    }

    /** The validated {@link Entry} for {@code generator}, or {@code null} if the overlay is not active for it. */
    public static Entry activeFor(ChunkGenerator generator) {
        return ACTIVE.get(generator);
    }

    public static boolean isActiveFor(ChunkGenerator generator) {
        return ACTIVE.get(generator) != null;
    }
}
