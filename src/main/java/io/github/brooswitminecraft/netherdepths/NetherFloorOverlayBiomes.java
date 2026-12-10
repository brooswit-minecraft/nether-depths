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
 */
public final class NetherFloorOverlayBiomes {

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
        boolean belowSeam = NetherFloorOverworldPreset.isBelowSeamGivenContinentalness(
                continentalness, y, entry.bounds().lowerY(), entry.bounds().upperY());
        if (!belowSeam) {
            return originalBiome;
        }
        Climate.Sampler netherSampler = entry.netherRandomState().sampler();
        Climate.TargetPoint point = netherSampler.sample(x, y, z);
        Holder<Biome> netherBiome = entry.netherPreset().value().parameters().findValue(point);
        return selectBelowSeamBiome(originalBiome, netherBiome);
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
