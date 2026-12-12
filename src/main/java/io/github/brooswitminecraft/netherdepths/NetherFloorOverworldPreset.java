package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * Identifies a {@link ServerLevel} running the registered
 * {@code netherdepths:nether_floor_overworld} noise settings (the
 * opt-in World Type added by MINECRAFT-601), and the seam within it where
 * that terrain actually becomes Nether-like.
 *
 * <p>This preset's {@code minecraft:overworld} dimension entry reuses
 * vanilla Overworld biome IDs ({@code biome_source.preset: "minecraft:overworld"}
 * in {@code nether_floor_overworld.json}), so a biome check alone cannot
 * distinguish it from a normal Overworld. Keying off the generator's noise
 * settings identity instead -- the same check
 * {@code NetherFloorOverworldGameTests#presetLeavesNetherAndEndOnVanillaSettings}
 * already uses via {@link NoiseBasedChunkGenerator#stable} -- naturally
 * protects normal Overworld worlds, the real Nether/End (different
 * settings keys), and personal islands (a different, non-noise chunk
 * generator) without needing a dimension-key check that would also make
 * this untestable via the throwaway dynamic-dimension GameTest pattern
 * MINECRAFT-601 established.
 *
 * <p><b>MINECRAFT-608 -- the seam is a contour, not a flat Y=0 line:</b>
 * per John's direction, the boundary now varies smoothly with X/Z instead
 * of sitting at a fixed height. {@link #seamHeight} reproduces the active
 * contour formula in Java by reading the same registered density function
 * back off the level's own {@code RandomState} (the same seed-aware
 * instance the chunk generator itself uses) so every seam-relative check
 * in this mod -- terrain, biomes, mob spawns, zombification -- tracks the
 * identical contour rather than drifting into a second, independent flat
 * line. Gameplay portal routing ({@code PlayerEventHandler}) deliberately
 * still splits at a flat Y=0 -- John's brief calls that out explicitly as
 * unchanged.
 *
 * <p><b>MINECRAFT-612 -- configurable lower/upper Y bounds, superseding
 * 608's fixed +/-6 amplitude:</b> per John's direction ("nether fluctuation
 * height should be configurable, but the height should by default go
 * between -64 and 0"), the seam now linearly interpolates between a
 * configurable {@code lowerY} and {@code upperY} (read from
 * {@link NetherFloorBoundaryConfig}, default {@link #DEFAULT_LOWER_Y}/
 * {@link #DEFAULT_UPPER_Y}) as {@code minecraft:overworld/continents}
 * swings across its full [-1, 1] range, instead of swinging +/-6 blocks
 * around a fixed Y=0 midpoint. {@code nether_floor_overworld.json}'s
 * {@code noise_router.final_density.input} no longer bakes a literal
 * multiplier; it now invokes the registered
 * {@code personalendissland:nether_floor_seam_gate} custom density
 * function ({@link NetherFloorSeamGateDensityFunction}), which reads the
 * same live config this class does, so terrain shape tracks config
 * changes exactly like biome selection ({@link NetherFloorBiomeSource}) and
 * every other seam-relative check in this mod already does -- see that
 * class's Javadoc. The pure arithmetic below ({@link
 * #seamHeightFromContinentalness(double, double, double)} and {@link
 * #isBelowSeamGivenContinentalness(double, int, double, double)}) takes
 * {@code lowerY}/{@code upperY} as explicit parameters rather than reading
 * {@link NetherFloorBoundaryConfig} itself, deliberately: this class must
 * stay loadable with zero engine/registry bootstrap (see
 * {@code NetherFloorSeamArithmeticTest}'s class Javadoc for why), and while
 * {@link NetherFloorBoundaryConfig}'s own {@code ModConfigSpec} does not
 * require Minecraft's registries, keeping the bounds as plain parameters
 * here means this class's no-boot guarantee never depends on that staying
 * true.
 *
 * <p><b>MINECRAFT-632 -- generic generator support, decoupling "is the
 * Nether floor active here" from this one preset's generator-class
 * identity:</b> {@link #isNetherFloorOverworld} stays exactly as it was
 * (same identity check, same behavior, no regression) -- it is still the
 * ONLY signal used by anything that must keep working exactly as before.
 * {@link #isNetherFloorActive} is the new, additional entry point every
 * seam-relative handler now gates on: {@code isNetherFloorOverworld(level)
 * || isGenericNetherFloorBiomeSource(level)}. The second disjunct is
 * generator-class-agnostic by construction -- {@link #isGenericNetherFloorBiomeSource}
 * only ever asks {@link net.minecraft.world.level.chunk.ChunkGenerator#getBiomeSource()}
 * (a method every {@code ChunkGenerator} subclass has, not just
 * {@code NoiseBasedChunkGenerator}) whether the biome source actually
 * installed there is a {@link NetherFloorBiomeSource} -- true for vanilla's
 * own {@code minecraft:noise} generator type when a dimension JSON's own
 * {@code biome_source} field is set to our registered
 * {@code netherdepths:nether_floor_biome_source} type (vanilla's generator
 * type is data-driven/open for exactly this substitution), and in
 * principle true for any third-party {@code ChunkGenerator} whose own
 * dimension JSON format allows the same {@code biome_source} substitution
 * -- see {@code docs/overworld-generic-generator-support.md} for which
 * generators this is actually confirmed against versus merely documented
 * as a compatibility story. Gated additionally on {@code level.dimension()
 * == Level.OVERWORLD} so a biome source installed somewhere unrelated
 * (not this ticket's concern) can never accidentally suppress
 * zombification or widen mob spawns outside the Overworld, and so the real
 * Nether/End are never affected even if, hypothetically, misconfigured.
 *
 * <p>The seam's own Y-bounds generalize the same way: {@link #bandBoundsFor}
 * uses {@link NetherFloorBoundaryConfig}'s live, user-configurable range
 * when the active dimension's {@code minY} is this preset's own default
 * ({@link #DEFAULT_LOWER_Y}, -64 -- true for both the existing preset and
 * for a generic dimension sharing vanilla's own default Overworld floor),
 * and otherwise falls back to {@link #genericBandBounds}, which derives
 * the ticket's required {@code [minY, minY + 64)} band directly from
 * whatever {@code minY} the active dimension actually reports (e.g.
 * {@code [-128, -64)} for a deeper dimension) -- never a hardcoded
 * constant. This exactly preserves the existing preset's behavior (its own
 * {@code minY} is always -64) while generalizing to any other dimension's
 * own floor.
 */
public final class NetherFloorOverworldPreset {

    public static final ResourceKey<NoiseGeneratorSettings> SETTINGS_KEY = ResourceKey.create(
            Registries.NOISE_SETTINGS,
            ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "nether_floor_overworld"));

    /** Default lower Y bound of the seam's fluctuation range -- this preset's own world floor (matches {@code noise.min_y}). */
    public static final double DEFAULT_LOWER_Y = -64.0;
    /** Default upper Y bound of the seam's fluctuation range -- John's original Y=0 midpoint. */
    public static final double DEFAULT_UPPER_Y = 0.0;
    /**
     * MINECRAFT-632 review (comment 58094/58116): the ticket's default band
     * depth -- {@code DEFAULT_UPPER_Y - DEFAULT_LOWER_Y}, i.e. exactly the
     * existing preset's own 64-block range -- now an explicit, configurable
     * value ({@link NetherFloorBiomeSource}'s own {@code depth} JSON field)
     * rather than a width baked unconditionally into {@link #genericBandBounds}.
     */
    public static final double DEFAULT_DEPTH = DEFAULT_UPPER_Y - DEFAULT_LOWER_Y;

    private NetherFloorOverworldPreset() {
    }

    /**
     * A validated (lowerY, upperY) pair for the seam's fluctuation range.
     * {@link NetherFloorBoundaryConfig#currentBounds()} is the only
     * producer in production code; constructed directly in tests to inject
     * specific bounds without touching the live config.
     */
    public record Bounds(double lowerY, double upperY) {
    }

    /**
     * True iff (lowerY, upperY) is an acceptable seam-fluctuation range:
     * both finite and strictly ordered. Does not check against this
     * preset's own world Y limits -- {@link NetherFloorBoundaryConfig}'s
     * {@code ModConfigSpec} range already clamps each bound independently
     * to those limits before this ordering check ever runs.
     */
    public static boolean isValidBoundary(double lowerY, double upperY) {
        return Double.isFinite(lowerY) && Double.isFinite(upperY) && lowerY < upperY;
    }

    public static boolean isNetherFloorOverworld(ServerLevel level) {
        return level.getChunkSource().getGenerator() instanceof NoiseBasedChunkGenerator generator
                && generator.stable(SETTINGS_KEY);
    }

    /**
     * MINECRAFT-632: true iff {@code level}'s own {@code minecraft:overworld}
     * dimension is using our registered {@link NetherFloorBiomeSource} as
     * its {@code ChunkGenerator#getBiomeSource()} -- generator-class-agnostic
     * by construction (see class Javadoc): vanilla's own {@code minecraft:noise}
     * generator type qualifies directly, since it reads {@code biome_source}
     * as an ordinary substitutable field, with no custom chunk-generator
     * subclass required at all.
     */
    public static boolean isGenericNetherFloorBiomeSource(ServerLevel level) {
        return level.dimension().equals(net.minecraft.world.level.Level.OVERWORLD)
                && level.getChunkSource().getGenerator().getBiomeSource() instanceof NetherFloorBiomeSource biomeSource
                && !NetherFloorNetherClimate.isDisabled(biomeSource);
    }

    /**
     * MINECRAFT-632: the generalized activation check every seam-relative
     * handler now gates on, in place of {@link #isNetherFloorOverworld}
     * alone -- see class Javadoc for why this is a strict superset (never a
     * behavior change) of the original check.
     */
    public static boolean isNetherFloorActive(ServerLevel level) {
        return isNetherFloorOverworld(level) || isGenericNetherFloorBiomeSource(level) || isGenericOverlayActive(level);
    }

    /**
     * MINECRAFT-632 (John's follow-up, comment 58136): true iff {@code level}
     * has a currently-valid, Mixin-wired Nether-floor OVERLAY registered for
     * it ({@link NetherFloorOverlayRegistry}) -- the actual "overlay the
     * selected generator" mechanism, as opposed to {@link #isGenericNetherFloorBiomeSource}'s
     * "the installed biome source happens to be ours" check. Folded into
     * {@link #isNetherFloorActive} so every existing seam-relative handler
     * (bedrock sealing, glowstone, mob spawns, zombification, climate
     * priming) picks up the new overlay mechanism for free, with no changes
     * of their own.
     */
    public static boolean isGenericOverlayActive(ServerLevel level) {
        return NetherFloorOverlayRegistry.isActiveFor(level.getChunkSource().getGenerator());
    }

    /**
     * MINECRAFT-632 review (CHANGES_REQUESTED 58135, point 2): the fail-safe
     * replacement for the old "warn and continue" behavior. True iff
     * {@code [lowerY, upperY)} is both a valid ordering ({@link #isValidBoundary})
     * AND actually fits inside the active dimension's own real build-height
     * range -- the single check {@link NetherFloorOverlayRegistry#onLevelLoad}
     * and {@link NetherFloorNetherClimate#warnIfMinYMismatched} both use to
     * decide "apply the overlay/seam" vs. "disable it for this dimension
     * and log loudly, once" rather than ever applying a divergent or
     * out-of-bounds seam. Pure and engine-free -- see {@code NetherFloorFailSafeBoundsTest}.
     */
    public static boolean isSafeOverlayBand(int levelMinBuildHeight, int levelHeight, double lowerY, double upperY, double depth) {
        return Double.isFinite(depth) && depth > 0.0
                && isValidBoundary(lowerY, upperY)
                && lowerY >= levelMinBuildHeight
                && upperY <= (double) levelMinBuildHeight + levelHeight;
    }

    /**
     * MINECRAFT-632 review follow-up (John's comment 58151): the single
     * validated source of truth every LIVE caller (one holding an actual
     * {@code ServerLevel}/{@code WorldGenLevel} at runtime, as opposed to
     * generation-time code that already has its own resolved {@code Entry}
     * or decoded config in hand) must resolve its seam bounds from, instead
     * of ever re-deriving them via {@code bandBoundsFor(level.getMinBuildHeight())}
     * -- which silently assumes the ticket's own default 64-block depth
     * regardless of what is actually active for this level. Encodes exactly
     * three cases, checked in this order:
     * <ol>
     * <li>{@link #isNetherFloorOverworld}: the original preset's own
     * dimension. Its minY/depth are always -64/64 by construction, so
     * {@link #bandBoundsFor(int)} (equivalently {@link NetherFloorBoundaryConfig#currentBounds()}
     * here) is already correct and must stay exactly as it is -- no
     * behavior change for this legacy case.</li>
     * <li>{@link NetherFloorOverlayRegistry#activeFor}: the new,
     * Mixin-wired generic overlay is active for this level's generator.
     * Its cached {@link NetherFloorOverlayRegistry.Entry#bounds()} is the
     * EXACT same validated bounds (including its real configured depth)
     * {@code NoiseBasedChunkGeneratorOverlayMixin} already uses for
     * generation -- reused directly, never re-derived via a default-depth
     * path.</li>
     * <li>Otherwise (nothing active for this level at all): falls back to
     * {@link #bandBoundsFor(int)} at the level's own {@code minY} -- the
     * same bounds a live call would have resolved before this fix. Every
     * caller already gates on {@link #isNetherFloorActive}/{@link #isActiveBelowZero}
     * before treating the result as meaningful, so an inexact fallback
     * bound here changes nothing observable: it is only ever consulted
     * when the caller is about to no-op anyway.</li>
     * </ol>
     */
    public static Bounds liveBoundsFor(ServerLevel level) {
        if (isNetherFloorOverworld(level)) {
            return bandBoundsFor(level.getMinBuildHeight());
        }
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayRegistry.activeFor(level.getChunkSource().getGenerator());
        if (entry != null) {
            return entry.bounds();
        }
        return bandBoundsFor(level.getMinBuildHeight());
    }

    /**
     * {@link #liveBoundsFor(ServerLevel)}'s {@link WorldGenLevel} overload --
     * needed by {@link NetherFloorGlowstoneHandler#seamGuardedLevel(WorldGenLevel)},
     * whose {@code setBlock} guard only ever has a {@code WorldGenLevel} (a
     * {@code WorldGenRegion} during real chunk generation) in hand, never a
     * {@code ServerLevel} directly. {@code WorldGenLevel} does not expose
     * {@link #isNetherFloorOverworld}/{@link NetherFloorOverlayRegistry#activeFor}'s
     * own {@code ServerLevel}-shaped checks directly, but every
     * {@code ChunkGenerator} instance it carries is the same singleton key
     * {@link NetherFloorOverlayRegistry} caches by, and {@link
     * NoiseBasedChunkGenerator#stable} only needs the generator, not the
     * level -- so both cases resolve identically without a real
     * {@code ServerLevel} at all.
     */
    public static Bounds liveBoundsFor(WorldGenLevel level) {
        net.minecraft.world.level.chunk.ChunkGenerator generator = level.getChunkSource() instanceof ServerChunkCache cache
                ? cache.getGenerator()
                : null;
        if (generator instanceof NoiseBasedChunkGenerator noiseGenerator && noiseGenerator.stable(SETTINGS_KEY)) {
            return bandBoundsFor(level.getMinBuildHeight());
        }
        NetherFloorOverlayRegistry.Entry entry = generator == null ? null : NetherFloorOverlayRegistry.activeFor(generator);
        if (entry != null) {
            return entry.bounds();
        }
        return bandBoundsFor(level.getMinBuildHeight());
    }

    /**
     * The local seam height at this column, in blocks -- 0 at
     * {@code continentalness == 0}, swinging up to +/- {@link #SEAM_AMPLITUDE_BLOCKS}
     * at the extremes. Matches {@code nether_floor_overworld.json}'s
     * {@code final_density.input} formula exactly (see class Javadoc).
     *
     * <p>MINECRAFT-632 review follow-up (58151): resolves its bounds via
     * {@link #liveBoundsFor(ServerLevel)} -- the validated, three-way
     * source of truth -- rather than {@code bandBoundsFor(level.getMinBuildHeight())},
     * which silently assumed the default 64-block depth even when a
     * non-default-depth overlay is actually active for this level.
     */
    public static double seamHeight(ServerLevel level, int x, int z) {
        return seamHeight(level.getChunkSource().randomState(), x, z, liveBoundsFor(level));
    }

    /**
     * MINECRAFT-612 review follow-up (John, comment 57536 -- "check both
     * ServerLevel and WorldGenRegion paths"): a {@link WorldGenLevel}
     * (concretely a {@code WorldGenRegion} during real chunk generation,
     * e.g. inside {@code ChunkGenerator#applyBiomeDecoration}) only
     * declares {@link net.minecraft.world.level.chunk.ChunkSource}'s
     * generic return type for {@code getChunkSource()}, not the concrete
     * {@link ServerChunkCache} that carries {@code randomState()} -- but
     * every {@code ChunkSource} this mod ever runs against (a real
     * {@code ServerLevel}'s own, or a {@code WorldGenRegion}'s delegated-
     * through-to-the-real-level one) actually is one, the same way
     * {@link #isNetherFloorOverworld} already assumes a concrete
     * {@code NoiseBasedChunkGenerator}. See {@link #seamHeight(RandomState, int, int)}
     * for the shared core both this and {@link #seamHeight(ServerLevel, int, int)}
     * delegate to.
     *
     * <p>MINECRAFT-632 review follow-up (58151): resolves its bounds via
     * {@link #liveBoundsFor(WorldGenLevel)}, same reasoning as {@link
     * #seamHeight(ServerLevel, int, int)}'s own fix.
     */
    public static double seamHeight(WorldGenLevel level, int x, int z) {
        return seamHeight(((ServerChunkCache) level.getChunkSource()).randomState(), x, z,
                liveBoundsFor(level));
    }

    /** Shared core of both {@code seamHeight} overloads -- see their Javadoc. */
    public static double seamHeight(RandomState randomState, int x, int z, Bounds bounds) {
        DensityFunction continentalness = randomState.sampler().continentalness();
        double sample = continentalness.compute(new DensityFunction.SinglePointContext(x, 0, z));
        return seamHeightFromContinentalness(sample, bounds.lowerY(), bounds.upperY());
    }

    /**
     * MINECRAFT-632: true iff {@code minY} is this preset's own default
     * world floor ({@link #DEFAULT_LOWER_Y}, -64) -- the case where
     * {@link NetherFloorBoundaryConfig}'s live, user-configurable range
     * (which defaults to exactly {@code [-64, 0)}, and is itself clamped to
     * a -64..320 world) remains meaningful. Pure and engine-free so it can
     * be unit tested directly -- see {@code NetherFloorGenericBandTest}.
     */
    public static boolean usesConfiguredBounds(int minY) {
        return minY == (int) DEFAULT_LOWER_Y;
    }

    /**
     * MINECRAFT-632, generalized by the review follow-up to take an
     * explicit {@code depth} rather than a hardcoded 64: the
     * {@code [minY, minY + depth)} band the ticket requires, derived
     * purely from the active dimension's own actual {@code minY} and a
     * caller-supplied band thickness -- never a hardcoded constant. Pure
     * and engine-free -- see {@code NetherFloorGenericBandTest} for
     * coverage at this preset's own default floor (-64), a deeper
     * dimension's (-128, the ticket's own example), the default 64-block
     * depth, and a non-default, non-64-aligned depth (65, per review).
     */
    public static Bounds genericBandBounds(int minY, double depth) {
        return new Bounds(minY, minY + depth);
    }

    /** Overload using the ticket's default 64-block depth -- see {@link #genericBandBounds(int, double)}. */
    public static Bounds genericBandBounds(int minY) {
        return genericBandBounds(minY, DEFAULT_DEPTH);
    }

    /**
     * MINECRAFT-632: resolves the seam's actual (lowerY, upperY) bounds for
     * a dimension whose own build-height floor is {@code minY} and whose
     * configured band thickness is {@code depth} -- reusing
     * {@link NetherFloorBoundaryConfig}'s live, user-configurable range
     * when {@code minY} is this preset's own default floor AND
     * {@code depth} is the ticket's own default ({@link
     * #usesConfiguredBounds}, which both the existing preset and a generic
     * dimension sharing vanilla's default -64 floor and the default depth
     * satisfy), and {@link #genericBandBounds(int, double)} otherwise.
     * Reusing the configured range only when BOTH conditions hold avoids
     * silently ignoring a server operator's explicit non-default
     * {@code depth} just because {@code minY} happens to be -64 -- a
     * review follow-up (comment 58116: "test both the default depth and a
     * non-default, non-64-aligned depth"). This is what lets {@link
     * #seamHeight(ServerLevel, int, int)}/{@link #seamHeight(WorldGenLevel, int, int)}
     * and {@link NetherFloorBiomeSource#isBelowSeam} track the active
     * dimension's own floor and configured depth instead of a value baked
     * in for one specific preset.
     */
    public static Bounds bandBoundsFor(int minY, double depth) {
        return usesConfiguredBounds(minY) && depth == DEFAULT_DEPTH
                ? NetherFloorBoundaryConfig.currentBounds()
                : genericBandBounds(minY, depth);
    }

    /** Overload using the ticket's default 64-block depth -- see {@link #bandBoundsFor(int, double)}. */
    public static Bounds bandBoundsFor(int minY) {
        return bandBoundsFor(minY, DEFAULT_DEPTH);
    }

    /**
     * MINECRAFT-632 review (comment 58094): single source-of-truth check
     * between {@link NetherFloorBiomeSource}'s own decoded {@code min_y}
     * JSON field and the active level's real {@code getMinBuildHeight()}
     * -- these must never be allowed to silently disagree, since every
     * seam-relative system that reads the level directly ({@link
     * #seamHeight(ServerLevel, int, int)}, {@link #seamHeight(WorldGenLevel, int, int)})
     * uses the LEVEL's {@code minY}, while {@link NetherFloorBiomeSource#getNoiseBiome}
     * (which never receives the level -- see that class's Javadoc) uses its
     * OWN decoded {@code min_y}; a mismatch there would silently split
     * terrain and biomes at two different seams. Pure and engine-free (no
     * {@code ServerLevel} dependency at all) so it is unit-testable
     * directly against injected ints -- see
     * {@code NetherFloorGenericBandTest}; the real wiring that calls this
     * against production data lives in
     * {@code NetherFloorNetherClimate#prime}, the one call site that
     * already has both a real {@code ServerLevel} and its real
     * {@code NetherFloorBiomeSource} instance at once.
     */
    public static boolean minYMatchesLevel(int biomeSourceMinY, int levelMinBuildHeight) {
        return biomeSourceMinY == levelMinBuildHeight;
    }

    /**
     * Pure arithmetic half of {@link #seamHeight} -- the clamp+interpolate
     * formula applied to an already-sampled continentalness value, with no
     * engine/registry dependency at all (John's comment 57458, extended by
     * MINECRAFT-612 to take explicit bounds instead of a fixed amplitude).
     * Lets the branch arithmetic itself be unit tested with injected
     * values (no server/GameTestServer boot), separately from whether the
     * real density function is wired up correctly -- see
     * {@code NetherFloorSeamArithmeticTest}. {@code continentalness == -1}
     * maps to {@code lowerY}, {@code +1} maps to {@code upperY}, {@code 0}
     * maps to their midpoint; out-of-range samples clamp to [-1, 1] first,
     * never extrapolating past {@code lowerY}/{@code upperY}.
     */
    public static double seamHeightFromContinentalness(double continentalness, double lowerY, double upperY) {
        double clamped = Mth.clamp(continentalness, -1.0, 1.0);
        return Mth.lerp((clamped + 1.0) * 0.5, lowerY, upperY);
    }

    /**
     * Pure arithmetic half of {@code NetherFloorBiomeSource#isBelowSeam} --
     * the seam-height formula and the quart-anchor-vs-seam comparison,
     * given an already-sampled continentalness value, with no
     * engine/registry dependency at all (John's comment 57458: inject a
     * continentalness value directly rather than search for a seed where a
     * real sample happens to land on the discriminating side).
     *
     * <p>Deliberately kept on this class, not on {@code NetherFloorBiomeSource}:
     * that class's static {@code CODEC} field transitively triggers
     * {@code BuiltInRegistries}/{@code FeatureFlags} static init the
     * moment the class is loaded (confirmed locally -- fails outside a
     * full NeoForge modlauncher boot with "Not bootstrapped" / a
     * {@code LoadingModList} NPE, even after calling vanilla's own
     * {@code Bootstrap.bootStrap()}), which would defeat the entire point
     * of a no-boot unit test. This class has no such static initializer.
     *
     * <p>Note that {@code quartY}'s own anchor ({@link net.minecraft.core.QuartPos#toBlock})
     * is the only quart-rounding this formula itself performs -- which
     * world X/Z the caller's continentalness value came from (and that it
     * would really be sampled at that quart cell's own anchor, e.g. world
     * x=15 maps to block x=12, x=16 to x=16 unchanged) is a fact about the
     * real engine's density function, not something this pure method can
     * confirm by itself.
     */
    public static boolean isBelowSeamGivenContinentalness(double continentalness, int quartY, double lowerY, double upperY) {
        double seam = seamHeightFromContinentalness(continentalness, lowerY, upperY);
        return net.minecraft.core.QuartPos.toBlock(quartY) < seam;
    }

    /** True at (x, y, z) strictly below this column's local seam height -- see class Javadoc. */
    public static boolean isActiveBelowZero(ServerLevel level, int x, int y, int z) {
        return isNetherFloorActive(level) && y < seamHeight(level, x, z);
    }

    /**
     * MINECRAFT-637: true at integer {@code y} within the active band
     * {@code [bounds.lowerY(), bounds.upperY())} -- inclusive at the lower
     * bound, exclusive at the upper, exactly as the ticket specifies.
     * Deliberately column-independent (no x/z, no {@link #seamHeight}):
     * the ticket's own worked example (minY -256, depth 64, local seam at
     * -224) requires Y -200 and -193 to read as inside and Y -192 as
     * outside EVEN THOUGH the variable per-column seam sits at -224 inside
     * that same range -- i.e. this is a flat cut at the band's own
     * {@code [minY, minY + depth)} edges, never the fluctuating terrain
     * seam {@link #isActiveBelowZero} uses. Every mob-conversion handler
     * (prevention, conversion, reversal) must share this one check rather
     * than reusing {@link #isActiveBelowZero}'s seam predicate, which
     * would misplace the boundary by however far the seam has swung away
     * from the band's own edge.
     */
    public static boolean isInBand(int y, Bounds bounds) {
        return y >= bounds.lowerY() && y < bounds.upperY();
    }

    /** Live wrapper for {@link #isInBand} -- true iff {@link #isNetherFloorActive} and {@code y} is within {@link #liveBoundsFor(ServerLevel)}'s band. */
    public static boolean isActiveInBand(ServerLevel level, int y) {
        return isNetherFloorActive(level) && isInBand(y, liveBoundsFor(level));
    }

    /**
     * MINECRAFT-637: true iff the active band is in effect for {@code level}
     * and {@code y} has risen at or above its upper edge -- the "rises
     * above the band" trigger reversal handlers (zombie-villager cure) key
     * on, as opposed to {@link #isActiveInBand}'s "inside" trigger. Gated
     * on {@link #isNetherFloorActive} the same way, so a marked entity
     * carried into an unrelated dimension is never acted on there (ticket:
     * "No change in other dimensions").
     */
    public static boolean isActiveAboveBand(ServerLevel level, int y) {
        return isNetherFloorActive(level) && y >= liveBoundsFor(level).upperY();
    }
}
