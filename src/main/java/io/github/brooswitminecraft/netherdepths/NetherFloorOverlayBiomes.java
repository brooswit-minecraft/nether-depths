package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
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
     */
    public static Holder<Biome> resolve(
            BiomeResolver original, NetherFloorOverlayRegistry.Entry entry, int x, int y, int z, Climate.Sampler sampler) {
        int blockX = QuartPos.toBlock(x);
        int blockZ = QuartPos.toBlock(z);
        double continentalness = sampler.continentalness().compute(new DensityFunction.SinglePointContext(blockX, 0, blockZ));
        boolean belowSeam = NetherFloorOverworldPreset.isBelowSeamGivenContinentalness(
                continentalness, y, entry.bounds().lowerY(), entry.bounds().upperY());
        if (!belowSeam) {
            return original.getNoiseBiome(x, y, z, sampler);
        }
        Climate.Sampler netherSampler = entry.netherRandomState().sampler();
        Climate.TargetPoint point = netherSampler.sample(x, y, z);
        return entry.netherPreset().value().parameters().findValue(point);
    }
}
