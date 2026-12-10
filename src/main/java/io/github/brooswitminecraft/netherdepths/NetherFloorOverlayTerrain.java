package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;

/**
 * MINECRAFT-632 (John's follow-up, comment 58136): the actual below-band
 * terrain overwrite for the new Mixin-wired overlay -- the "thin glue"
 * convention this ticket asks for keeps the Mixin's {@code @Inject} method
 * itself to a one-line delegation into this plain, mixin-free class, so
 * the real decision logic stays unit-testable (see class Javadoc on
 * {@link #blockStateAt} below for what actually IS and is NOT unit-tested
 * here, and why).
 *
 * <p><b>What this reuses, deliberately, rather than reinventing:</b> the
 * seam height itself is {@link NetherFloorOverworldPreset#seamHeight(RandomState, int, int, NetherFloorOverworldPreset.Bounds)}
 * -- the EXACT same contour formula every other seam-relative system in
 * this mod already uses, sampled off the ACTIVE dimension's own
 * {@code RandomState} (so it tracks that dimension's own continentalness,
 * not some independent noise). Below the seam, the actual terrain shape
 * comes from a real, seed-correct Nether {@link RandomState}'s own
 * {@code router().finalDensity()} -- the genuine vanilla Nether terrain
 * density function, at a Y coordinate remapped so this band's own floor
 * lines up with Nether's own {@code min_y} (0) -- not an invented shape.
 *
 * <p><b>What is a deliberate, documented approximation, not a byte-exact
 * reproduction of vanilla's own pipeline (see the final ticket report for
 * why, and what remains unverified without a real boot):</b> real vanilla
 * terrain placement ({@code NoiseBasedChunkGenerator#doFill} via
 * {@code NoiseChunk#getInterpolatedState}) interpolates between noise
 * cells and additionally consults an {@link net.minecraft.world.level.levelgen.Aquifer}
 * for fluid placement; reproducing that exactly for an arbitrary active
 * dimension's own cell grid was judged disproportionate for this slice.
 * This instead samples Nether's own real {@code finalDensity} at the exact
 * block position (no cell interpolation) and classifies solid-vs-air
 * against {@code 0.390625} -- the same threshold vanilla's own
 * {@code NoiseChunk#computePreliminarySurfaceLevel} already uses for an
 * analogous "is this column solid here" decision against an
 * initial-density-style function, reused here rather than an invented
 * constant. No fluid (lava/water) placement is attempted below the band;
 * the gap this leaves (no lava pools where real Nether would have them) is
 * called out explicitly in the final report, not silently shipped as
 * "fully equivalent" to a real Nether floor.
 */
public final class NetherFloorOverlayTerrain {

    /**
     * Vanilla's own solidity threshold, reused directly from
     * {@code NoiseChunk#computePreliminarySurfaceLevel}'s
     * {@code initialDensityNoJaggedness.compute(...) > 0.390625} check --
     * see class Javadoc for why this specific vanilla constant, not an
     * invented one, is reused here for an analogous decision against a
     * different (but structurally similar) density function.
     */
    static final double SOLID_THRESHOLD = 0.390625;

    private NetherFloorOverlayTerrain() {
    }

    /**
     * Overwrites every block strictly below this chunk's own local seam
     * (per-column, via {@code entry.bounds()}) with real Nether-floor
     * terrain, leaving every block at or above the seam completely
     * untouched -- the generator's own original output. Called exactly
     * once, from {@code NoiseBasedChunkGeneratorOverlayMixin}'s thin
     * {@code @Inject} glue on {@code fillFromNoise}'s return value, strictly
     * after vanilla's own noise fill for this chunk has already completed
     * (see that mixin's Javadoc for why that ordering is guaranteed).
     */
    public static void applyOverlay(NetherFloorOverlayRegistry.Entry entry, RandomState activeRandomState, ChunkAccess chunk) {
        ChunkPos chunkPos = chunk.getPos();
        int minBuildHeight = chunk.getMinBuildHeight();
        DensityFunction netherFinalDensity = entry.netherRandomState().router().finalDensity();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int dx = 0; dx < 16; dx++) {
            int x = chunkPos.getMinBlockX() + dx;
            for (int dz = 0; dz < 16; dz++) {
                int z = chunkPos.getMinBlockZ() + dz;
                double seam = NetherFloorOverworldPreset.seamHeight(activeRandomState, x, z, entry.bounds());
                int seamFloor = (int) Math.floor(seam);
                for (int y = minBuildHeight; y < seamFloor; y++) {
                    BlockState state = blockStateAt(netherFinalDensity, x, y, z, entry.bounds().lowerY());
                    chunk.setBlockState(pos.set(x, y, z), state, false);
                }
            }
        }
    }

    /**
     * Pure (given an already-constructed {@link DensityFunction}) per-block
     * decision: Netherrack if the real Nether {@code finalDensity} at this
     * position (Y remapped so {@code bandLowerY} lines up with Nether's own
     * {@code min_y} 0) is above vanilla's own {@link #SOLID_THRESHOLD}, air
     * otherwise. Not unit-tested directly against a real seeded
     * {@code DensityFunction} (that needs a real registry/{@code RandomState}
     * bootstrap -- see {@code NetherFloorSeamArithmeticTest}'s class
     * Javadoc on why this mod's pure tests avoid that); the Y-remapping
     * arithmetic itself has no such dependency and could be pulled out
     * further if a future slice wants to unit test it in isolation.
     */
    static BlockState blockStateAt(DensityFunction netherFinalDensity, int x, int y, int z, double bandLowerY) {
        int netherY = (int) Math.round(y - bandLowerY);
        double density = netherFinalDensity.compute(new DensityFunction.SinglePointContext(x, netherY, z));
        return density > SOLID_THRESHOLD ? Blocks.NETHERRACK.defaultBlockState() : Blocks.AIR.defaultBlockState();
    }
}
