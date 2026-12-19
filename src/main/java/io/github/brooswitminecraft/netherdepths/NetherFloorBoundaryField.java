package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.QuartPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.RandomState;

import static io.github.brooswitminecraft.netherdepths.NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS;
import static io.github.brooswitminecraft.netherdepths.NetherFloorBoundarySmoothing.SEAM_GRID_STEP;
import static io.github.brooswitminecraft.netherdepths.NetherFloorBoundarySmoothing.SEAM_SMOOTH_SAMPLES;

/**
 * Per-chunk boundary data for the smoothed carve: the smoothed carve top for
 * each column and a blurred Deep Dark field (see {@link NetherFloorBoundarySmoothing}).
 *
 * <p>Both grids are world-aligned and sized with enough margin that every
 * value read for a block in the chunk depends only on world position, never
 * on which chunk computed it, so neighbouring chunks agree at their shared
 * edge. Deep Dark status outside the chunk comes from the generator's own
 * biome source, the same source the chunk's biomes came from; nothing is
 * loaded.
 *
 * <p>Cost per chunk: one seam sample per 4x4 blocks over the chunk plus a
 * 24-block margin, and a coarse Deep Dark probe (one biome lookup per 2x2x2
 * quart cells); the full Deep Dark grid is only filled when the probe finds
 * Deep Dark nearby. A Deep Dark patch smaller than two cells on some axis
 * can slip past the probe; it is then still preserved exactly as before,
 * just without the blend around it.
 */
final class NetherFloorBoundaryField {

    private static final int SEAM_MARGIN = 2 * SEAM_SMOOTH_SAMPLES;
    private static final int QUART_MARGIN = DEEP_DARK_BLUR_CELLS + 1;

    private final int seamOriginX;
    private final int seamOriginZ;
    private final int seamN;
    private final double[] smoothedSeam;

    private final int quartOriginX;
    private final int quartOriginY;
    private final int quartOriginZ;
    private final int qnx;
    private final int qny;
    private final int qnz;
    private final double[] deepDark;

    private NetherFloorBoundaryField(
            int seamOriginX, int seamOriginZ, int seamN, double[] smoothedSeam,
            int quartOriginX, int quartOriginY, int quartOriginZ, int qnx, int qny, int qnz, double[] deepDark) {
        this.seamOriginX = seamOriginX;
        this.seamOriginZ = seamOriginZ;
        this.seamN = seamN;
        this.smoothedSeam = smoothedSeam;
        this.quartOriginX = quartOriginX;
        this.quartOriginY = quartOriginY;
        this.quartOriginZ = quartOriginZ;
        this.qnx = qnx;
        this.qny = qny;
        this.qnz = qnz;
        this.deepDark = deepDark;
    }

    static NetherFloorBoundaryField build(
            ChunkPos chunkPos, NetherFloorOverlayRegistry.Entry entry, RandomState activeRandomState,
            BiomeSource biomeSource, int fromY, int toYExclusive) {
        // Seam grid: world-aligned samples every SEAM_GRID_STEP blocks.
        int seamN = 16 / SEAM_GRID_STEP + 1 + 2 * SEAM_MARGIN;
        int seamOriginX = chunkPos.getMinBlockX() - SEAM_MARGIN * SEAM_GRID_STEP;
        int seamOriginZ = chunkPos.getMinBlockZ() - SEAM_MARGIN * SEAM_GRID_STEP;
        double[] rawSeam = new double[seamN * seamN];
        for (int iz = 0; iz < seamN; iz++) {
            for (int ix = 0; ix < seamN; ix++) {
                rawSeam[iz * seamN + ix] = NetherFloorOverworldPreset.seamHeight(activeRandomState,
                        seamOriginX + ix * SEAM_GRID_STEP, seamOriginZ + iz * SEAM_GRID_STEP, entry.bounds());
            }
        }
        double[] smoothedSeam = NetherFloorBoundarySmoothing.boxBlur2D(
                NetherFloorBoundarySmoothing.minFilter2D(rawSeam, seamN, seamN, SEAM_SMOOTH_SAMPLES),
                seamN, seamN, SEAM_SMOOTH_SAMPLES);

        // Deep Dark grid at quart resolution.
        int quartOriginX = QuartPos.fromBlock(chunkPos.getMinBlockX()) - QUART_MARGIN;
        int quartOriginZ = QuartPos.fromBlock(chunkPos.getMinBlockZ()) - QUART_MARGIN;
        int quartOriginY = QuartPos.fromBlock(fromY) - QUART_MARGIN;
        int qnx = 4 + 2 * QUART_MARGIN;
        int qnz = qnx;
        int qny = Math.max(1, QuartPos.fromBlock(Math.max(fromY, toYExclusive - 1)) - QuartPos.fromBlock(fromY) + 1 + 2 * QUART_MARGIN);
        Climate.Sampler sampler = activeRandomState.sampler();
        double[] deepDark = null;
        if (anyDeepDark(biomeSource, sampler, quartOriginX, quartOriginY, quartOriginZ, qnx, qny, qnz)) {
            double[] indicator = new double[qnx * qny * qnz];
            for (int z = 0; z < qnz; z++) {
                for (int y = 0; y < qny; y++) {
                    for (int x = 0; x < qnx; x++) {
                        indicator[NetherFloorBoundarySmoothing.index3(x, y, z, qnx, qny)] =
                                isDeepDark(biomeSource, sampler, quartOriginX + x, quartOriginY + y, quartOriginZ + z) ? 1.0 : 0.0;
                    }
                }
            }
            deepDark = NetherFloorBoundarySmoothing.boxBlur3D(indicator, qnx, qny, qnz, DEEP_DARK_BLUR_CELLS);
        }
        return new NetherFloorBoundaryField(seamOriginX, seamOriginZ, seamN, smoothedSeam,
                quartOriginX, quartOriginY, quartOriginZ, qnx, qny, qnz, deepDark);
    }

    /** The carve's top for a column: the smoothed seam, never above the column's real seam. */
    double carveTop(int x, int z, double rawSeam) {
        double smooth = NetherFloorBoundarySmoothing.bilinear(smoothedSeam, seamN, seamN,
                (x - seamOriginX) / (double) SEAM_GRID_STEP, (z - seamOriginZ) / (double) SEAM_GRID_STEP);
        return Math.min(rawSeam, smooth);
    }

    /** Blend weight toward the original terrain near Deep Dark, for a block outside any Deep Dark cell. */
    double deepDarkWeight(int x, int y, int z) {
        if (deepDark == null) {
            return 0.0;
        }
        // Cell centres sit at quart * 4 + 2.
        double gx = (x - 2) / 4.0 - quartOriginX;
        double gy = (y - 2) / 4.0 - quartOriginY;
        double gz = (z - 2) / 4.0 - quartOriginZ;
        return NetherFloorBoundarySmoothing.deepDarkBlendWeight(
                NetherFloorBoundarySmoothing.trilinear(deepDark, qnx, qny, qnz, gx, gy, gz));
    }

    private static boolean anyDeepDark(
            BiomeSource biomeSource, Climate.Sampler sampler, int ox, int oy, int oz, int nx, int ny, int nz) {
        for (int z = 0; z < nz; z += 2) {
            for (int y = 0; y < ny; y += 2) {
                for (int x = 0; x < nx; x += 2) {
                    if (isDeepDark(biomeSource, sampler, ox + x, oy + y, oz + z)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isDeepDark(BiomeSource biomeSource, Climate.Sampler sampler, int qx, int qy, int qz) {
        return NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler));
    }
}
