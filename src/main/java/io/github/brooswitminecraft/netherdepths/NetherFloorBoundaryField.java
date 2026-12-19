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
 * 24-block margin, and one biome lookup per quart cell of the padded Deep
 * Dark grid (10 x 10 cells across, the band's height in cells plus 6), most
 * of them answered from a small per-thread cache shared with the second carve
 * pass and with neighbouring chunks. Every
 * cell is tested, never a coarser probe, so two neighbouring chunks always
 * see the same Deep Dark cells near their shared edge; the blur is skipped
 * when the grid holds none.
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
        double[] deepDark = NetherFloorBoundarySmoothing.deepDarkField(
                (qx, qy, qz) -> isDeepDark(biomeSource, sampler, qx, qy, qz),
                quartOriginX, quartOriginY, quartOriginZ, qnx, qny, qnz, DEEP_DARK_BLUR_CELLS);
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
        return NetherFloorBoundarySmoothing.deepDarkWeightAt(
                deepDark, quartOriginX, quartOriginY, quartOriginZ, qnx, qny, qnz, x, y, z);
    }

    private static boolean isDeepDark(BiomeSource biomeSource, Climate.Sampler sampler, int qx, int qy, int qz) {
        return DEEP_DARK_CACHE.get().isDeepDark(biomeSource, sampler, qx, qy, qz);
    }

    /** Cells in each worker thread's cache; a few MB at most per thread. */
    private static final int CACHE_CELLS = 1 << 15;

    private static final ThreadLocal<DeepDarkCache> DEEP_DARK_CACHE = ThreadLocal.withInitial(DeepDarkCache::new);

    /**
     * Neighbouring chunks' padded grids overlap, and both carve passes of a chunk read the same grid, so each
     * worker thread keeps a small, bounded cache of recent quart-cell answers. Its answers are exactly the biome
     * source's; it is cleared whenever the biome source or climate sampler changes.
     */
    private static final class DeepDarkCache {
        private BiomeSource source;
        private Climate.Sampler sampler;
        private final java.util.LinkedHashMap<Long, Boolean> cells = new java.util.LinkedHashMap<>(CACHE_CELLS * 4 / 3, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(java.util.Map.Entry<Long, Boolean> eldest) {
                return size() > CACHE_CELLS;
            }
        };

        boolean isDeepDark(BiomeSource biomeSource, Climate.Sampler climateSampler, int qx, int qy, int qz) {
            if (biomeSource != source || climateSampler != sampler) {
                cells.clear();
                source = biomeSource;
                sampler = climateSampler;
            }
            // 24 bits each for X and Z cover the whole world border; 16 bits cover any build height.
            long key = ((long) (qx & 0xFFFFFF) << 40) | ((long) (qz & 0xFFFFFF) << 16) | (qy & 0xFFFF);
            Boolean cached = cells.get(key);
            if (cached != null) {
                return cached;
            }
            boolean result = NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, climateSampler));
            cells.put(key, result);
            return result;
        }
    }
}
