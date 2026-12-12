package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;

/**
 * MINECRAFT-632 (John's follow-up, comment 58136): biome-selection half of
 * the Mixin-wired overlay -- thin glue in
 * {@code NoiseBasedChunkGeneratorOverlayMixin} wraps the original
 * {@link BiomeResolver} vanilla's own {@code doCreateBiomes} already built
 * with {@link #wrap}, so biome selection below the seam resolves to real
 * vanilla Nether biomes while leaving every column at or above the seam
 * completely untouched (delegating to the original resolver unchanged).
 *
 * <p>Reuses {@link NetherFloorOverworldPreset#isBelowSeamGivenContinentalness}
 * directly against {@code entry}'s own already-validated {@code bounds()}
 * -- the EXACT same pure seam-vs-continentalness decision
 * {@link NetherFloorBiomeSource#isBelowSeam} itself delegates to -- rather
 * than calling that method's own {@code (minY, depth)} overload, which
 * would re-derive bounds via {@link NetherFloorOverworldPreset#bandBoundsFor}
 * a second time. That re-derivation is exactly right for
 * {@link NetherFloorBiomeSource} itself (it only ever has {@code minY}/
 * {@code depth}, never a level), but would be WRONG here: {@code entry.bounds()}
 * was already resolved once, validated against the real level's own height
 * ({@link NetherFloorOverlayRegistry#prime}), and may legitimately differ
 * from what a second {@code bandBoundsFor(entry.minY(), entry.depth())}
 * call would recompute (e.g. when {@link NetherFloorBoundaryConfig}'s own
 * configurable lower bound is not exactly the dimension's real {@code minY}).
 * Using the already-resolved {@code bounds()} directly keeps terrain
 * ({@link NetherFloorOverlayTerrain}) and biome selection tracking the
 * EXACT same seam, never two independently re-derived ones.
 *
 * <p><b>MINECRAFT-632 follow-up (comment 58288, John's 58281 point):</b>
 * "at or above the seam, completely untouched" above describes the
 * {@code original} resolver's OWN per-quart-cell decision, not what a
 * caller observes through vanilla's smoothed {@code BiomeManager#getBiome}
 * zoom -- {@code BiomeFilter} and friends never call this resolver
 * directly, they call {@code LevelReader#getBiome(BlockPos) ->
 * BiomeManager#getBiome}, which can fuzzily pick either of 2 adjacent
 * quart cells per axis. Because this override creates a hard
 * Nether/original discontinuity exactly at the seam, an above-seam query
 * within the zoom's structural reach could otherwise observe the
 * Nether-substituted neighbor. {@link #BIOME_ZOOM_MARGIN} closes that:
 * see its own Javadoc for the exact derivation.
 */
public final class NetherFloorOverlayBiomes {

    /**
     * MINECRAFT-632 (comment 58288's own documented follow-up, John's
     * 58281 point): the biome-side analogue of {@link
     * NetherFloorOverlayTerrain#SEAM_SCAN_MARGIN} -- a thin slice
     * immediately below the seam where this overlay now keeps
     * {@code original}'s own biome instead of substituting Nether, so
     * {@link net.minecraft.world.level.levelgen.placement.BiomeFilter}
     * (what every vanilla-placed feature, including this mod's own
     * quartz pass, actually queries via {@code LevelReader#getBiome ->
     * BiomeManager#getBiome}) never observes a hard Nether/original
     * discontinuity within reach of a query position that is itself
     * at or above the seam.
     *
     * <p><b>Derivation, verified directly against this environment's own
     * decompiled {@code net.minecraft.world.level.biome.BiomeManager}
     * ({@code getBiome(BlockPos)}):</b> for a query block Y ({@code
     * pos.getY()}, call it {@code yQuery}), the method computes
     * {@code j = yQuery - 2} and {@code i1 = j >> 2} (Java's {@code >>}
     * on an {@code int} is arithmetic/floor-dividing, exact for any sign),
     * then considers exactly two Y-axis quart candidates for the final
     * 3D minimization: {@code i1} and {@code i1 + 1} (the loop's {@code
     * flag1 ? i1 : i1 + 1} over 8 corners, Y axis only). The fiddle term
     * added to each candidate's own squared distance ({@code
     * getFiddle}, {@code (floorMod(seed, 1024)/1024 - 0.5) * 0.9}, range
     * {@code [-0.45, 0.45)}) is seed-dependent and not otherwise bounded,
     * so BOTH candidates are structurally reachable "winners" for some
     * seed/position -- this margin must hold for either.
     *
     * <p>{@code i1} is always the SMALLER (lower) of the two candidates,
     * so it alone determines how far below {@code yQuery} the selected
     * quart cell can reach. The selected quart's own block anchor
     * (what {@link net.minecraft.core.QuartPos#toBlock} returns for it,
     * {@code i1 << 2}) is what {@link NetherFloorOverworldPreset#isBelowSeamGivenContinentalness}'s
     * own {@code QuartPos.toBlock(quartY) < seam} check -- and this
     * class's {@code resolve}, below -- actually compares against the
     * seam. Writing {@code yQuery - 2 = 4 * i1 + r} with {@code r =
     * (yQuery - 2) mod 4 in [0, 3]} (true by definition of floor
     * division/remainder), the anchor is exactly {@code 4 * i1 = yQuery
     * - 2 - r}, ranging over {@code [yQuery - 5, yQuery - 2]} as
     * {@code r} ranges {@code [3, 0]}. So the worst case -- the anchor
     * landing as far below {@code yQuery} as this algorithm can ever
     * structurally place it -- is exactly {@code yQuery - 5}, achieved
     * when {@code (yQuery - 2) mod 4 == 3} (i.e. {@code yQuery mod 4 ==
     * 1}).
     *
     * <p>For any {@code yQuery} classified "not Nether" (i.e. {@code
     * yQuery >= seam}, the same per-block comparison direction {@link
     * NetherFloorOverworldPreset#isActiveBelowZero} already uses), the
     * selected quart's anchor is therefore always {@code >= yQuery - 5
     * >= seam - 5}. Setting this margin to exactly {@code 5} is both
     * SUFFICIENT (no above-seam query's zoom can ever select a quart
     * whose anchor is strictly below {@code seam - 5}) and TIGHT/NECESSARY
     * (the bound {@code yQuery - 5} is exactly achieved, not merely
     * approached, when {@code yQuery == seam} and {@code seam mod 4 ==
     * 1} -- a margin of {@code 4} would misclassify that exact case as
     * deep Nether). No rounding-up slop is needed because this bound is
     * exact, not an estimate -- unlike {@link
     * NetherFloorOverlayTerrain#SEAM_SCAN_MARGIN}, which deliberately
     * uses a codec's upper bound rather than one observed value, this
     * value IS the structural upper bound itself, derived from the
     * zoom algorithm's own fixed {@code -2}/{@code >> 2} constants (never
     * datapack/codec-configurable), so there is no "larger but safer"
     * alternative to round up to.
     *
     * <p>The horizontal (X/Z) axes have the exact same two-candidate
     * structure, but are deliberately NOT given a matching margin here:
     * this overlay's Nether/original discontinuity is purely a function
     * of Y (the seam height varies smoothly with X/Z via continentalness,
     * but there is no HARD horizontal boundary at a fixed column the way
     * there is a hard Y boundary at the seam) -- any horizontal zoom
     * fuzziness here is the same ordinary biome-blending behavior vanilla
     * already has at every biome boundary everywhere else, not something
     * this ticket's seam introduces or needs to fix.
     */
    static final int BIOME_ZOOM_MARGIN = 5;

    private NetherFloorOverlayBiomes() {
    }

    /**
     * Wraps {@code original} with the overlay's below-seam override, given
     * an already-resolved {@link NetherFloorOverlayRegistry.Entry}.
     */
    public static BiomeResolver wrap(BiomeResolver original, NetherFloorOverlayRegistry.Entry entry) {
        return (x, y, z, sampler) -> resolve(original, entry, x, y, z, sampler);
    }

    /**
     * The actual per-quart-column decision, factored out from the lambda
     * {@link #wrap} returns so it is callable directly.
     *
     * <p>Review 58147 (CHANGES_REQUESTED): below the seam this used to
     * return a Nether biome unconditionally, discarding whatever the
     * operator's own {@code original} resolver would have produced at
     * this exact column. Vanilla's Deep Dark biome (and its Ancient City
     * structure) can legitimately occur anywhere the operator's own real
     * biome source places it, including below this mod's configured band,
     * and per the ticket text ("Preserve... Deep Dark precedence") that
     * placement must win over the Nether overlay. So {@code originalBiome}
     * is always resolved first (needed either way: as the above-seam
     * return value, or as the Deep-Dark-precedence check below the seam),
     * and the actual precedence decision is delegated to
     * {@link #selectBelowSeamBiome}, a small pure helper kept
     * unit-testable without needing a real seam/climate sample.
     */
    public static Holder<Biome> resolve(
            BiomeResolver original, NetherFloorOverlayRegistry.Entry entry, int x, int y, int z, Climate.Sampler sampler) {
        Holder<Biome> originalBiome = original.getNoiseBiome(x, y, z, sampler);
        int blockX = QuartPos.toBlock(x);
        int blockZ = QuartPos.toBlock(z);
        double continentalness = sampler.continentalness().compute(new DensityFunction.SinglePointContext(blockX, 0, blockZ));
        double seam = NetherFloorOverworldPreset.seamHeightFromContinentalness(
                continentalness, entry.bounds().lowerY(), entry.bounds().upperY());
        int anchorBlockY = QuartPos.toBlock(y);
        if (!isDeepNetherZone(seam, anchorBlockY)) {
            // Above the seam outright, OR within the thin BIOME_ZOOM_MARGIN-wide
            // slice immediately below it: keep the operator's own original biome
            // so no hard discontinuity sits within the zoom's structural reach of
            // any above-seam query -- see BIOME_ZOOM_MARGIN's own Javadoc.
            return originalBiome;
        }
        Climate.Sampler netherSampler = entry.netherRandomState().sampler();
        Climate.TargetPoint point = netherSampler.sample(x, y, z);
        Holder<Biome> netherBiome = entry.netherPreset().value().parameters().findValue(point);
        return selectBelowSeamBiome(originalBiome, netherBiome);
    }

    /**
     * Pure three-way boundary arithmetic, isolated from {@code
     * Climate.Sampler}/{@code BiomeResolver} so the margin decision itself
     * is directly unit-testable -- mirrors {@link
     * NetherFloorOverlayTerrain#marginSplitY}'s own "reduce to primitives"
     * convention. {@code true} iff {@code anchorBlockY} (the quart cell's
     * own {@code QuartPos.toBlock} anchor) is far enough below {@code seam}
     * to be outside even the zoom's structural reach ({@link
     * #BIOME_ZOOM_MARGIN} blocks) -- i.e. still genuinely, unambiguously
     * Nether. {@code false} covers both "at or above the seam" and "in the
     * thin margin slice just below it".
     */
    static boolean isDeepNetherZone(double seam, int anchorBlockY) {
        return anchorBlockY < seam - BIOME_ZOOM_MARGIN;
    }

    /**
     * True iff {@code biome} is vanilla's own {@link Biomes#DEEP_DARK}.
     * {@code Biomes} is a plain holder of interned {@link net.minecraft.resources.ResourceKey}
     * constants (same category as this mod's own {@code NETHER_PARAMETER_LIST}
     * constant in {@link NetherFloorOverlayRegistry}) -- referencing it
     * triggers no registry/{@code Bootstrap} static init, so this stays
     * callable from a bare, no-boot JUnit test. Relies on
     * {@code ResourceKey}'s own global interning ({@code ResourceKey.create}
     * always returns the same singleton for the same registry+location
     * pair), which is also why a real registry-backed {@code Holder.Reference}
     * built with nothing but the key (e.g. via
     * {@code Holder.Reference.createStandAlone}) compares equal here without
     * needing a bound value or a booted registry.
     */
    static boolean isDeepDark(Holder<Biome> biome) {
        return biome.is(Biomes.DEEP_DARK);
    }

    /**
     * The pure Deep-Dark-precedence decision itself, isolated from seam/
     * climate sampling so it can be unit tested directly: below the seam,
     * keep {@code originalBiome} unchanged when it is Deep Dark (the
     * operator's own real biome source already legitimately placed it
     * there), otherwise fall through to {@code netherBiome} as before.
     */
    static Holder<Biome> selectBelowSeamBiome(Holder<Biome> originalBiome, Holder<Biome> netherBiome) {
        return isDeepDark(originalBiome) ? originalBiome : netherBiome;
    }
}
