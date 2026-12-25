package io.github.brooswitminecraft.netherdepths;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkAccess;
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
 * of them answered from a small cache that every worker generating the world
 * shares ({@link NetherFloorBoundaryCache}). The deep pass leaves the field on
 * the chunk for the near-seam pass ({@link #forPass}), together with the real
 * seam of each of the chunk's own columns. Every
 * cell is tested, never a coarser probe, so two neighbouring chunks always
 * see the same Deep Dark cells near their shared edge; the blur is skipped
 * when the grid holds none.
 */
public final class NetherFloorBoundaryField {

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

    /** The real, unsmoothed seam of the chunk's own columns, index {@code relZ * 16 + relX}. */
    private final double[] columnSeam;

    /** What this field was computed from; {@code null} only in {@link #none}. */
    private final Source source;

    private record Source(ChunkPos chunk, NetherFloorOverlayRegistry.Entry entry, RandomState randomState,
            BiomeSource biomeSource, int fromY, int toYExclusive) {

        boolean sameAs(Source other) {
            return chunk.equals(other.chunk) && entry == other.entry && randomState == other.randomState
                    && biomeSource == other.biomeSource && fromY == other.fromY && toYExclusive == other.toYExclusive;
        }
    }

    private NetherFloorBoundaryField(
            int seamOriginX, int seamOriginZ, int seamN, double[] smoothedSeam,
            int quartOriginX, int quartOriginY, int quartOriginZ, int qnx, int qny, int qnz, double[] deepDark,
            double[] columnSeam, Source source) {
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
        this.columnSeam = columnSeam;
        this.source = source;
    }

    /**
     * The field of {@code chunk} for one carve pass. The deep pass computes it and leaves it on the chunk, in
     * memory only; the near-seam pass takes it off again, so a finished chunk never carries one. A chunk that was
     * saved and reloaded between the passes, or whose generator changed, has none that fits and gets a new one,
     * with the same values.
     */
    static NetherFloorBoundaryField forPass(
            ChunkAccess chunk, boolean deep, NetherFloorOverlayRegistry.Entry entry, RandomState activeRandomState,
            BiomeSource biomeSource, int fromY, int toYExclusive) {
        Source source = new Source(chunk.getPos(), entry, activeRandomState, biomeSource, fromY, toYExclusive);
        if (!deep && chunk.hasData(ModAttachments.NETHER_FLOOR_BOUNDARY_FIELD)) {
            NetherFloorBoundaryField held = chunk.getData(ModAttachments.NETHER_FLOOR_BOUNDARY_FIELD);
            chunk.removeData(ModAttachments.NETHER_FLOOR_BOUNDARY_FIELD);
            if (held.source != null && held.source.sameAs(source)) {
                return held;
            }
        }
        NetherFloorBoundaryField field = build(source);
        if (deep) {
            chunk.setData(ModAttachments.NETHER_FLOOR_BOUNDARY_FIELD, field);
        }
        return field;
    }

    /** The attachment's required default. It fits no chunk. */
    static NetherFloorBoundaryField none() {
        return new NetherFloorBoundaryField(0, 0, 0, new double[0], 0, 0, 0, 0, 0, 0, null, new double[0], null);
    }

    private static NetherFloorBoundaryField build(Source source) {
        ChunkPos chunkPos = source.chunk;
        RandomState activeRandomState = source.randomState;
        BiomeSource biomeSource = source.biomeSource;
        int fromY = source.fromY;
        int toYExclusive = source.toYExclusive;
        NetherFloorOverworldPreset.Bounds bounds = source.entry.bounds();
        NetherFloorBoundaryCache cache = WorldSamples.of(activeRandomState, biomeSource, bounds);
        NetherFloorBoundaryCache.ColumnSampler seam =
                (x, z) -> NetherFloorOverworldPreset.seamHeight(activeRandomState, x, z, bounds);
        // Seam grid: world-aligned samples every SEAM_GRID_STEP blocks.
        int seamN = 16 / SEAM_GRID_STEP + 1 + 2 * SEAM_MARGIN;
        int seamOriginX = chunkPos.getMinBlockX() - SEAM_MARGIN * SEAM_GRID_STEP;
        int seamOriginZ = chunkPos.getMinBlockZ() - SEAM_MARGIN * SEAM_GRID_STEP;
        double[] rawSeam = new double[seamN * seamN];
        for (int iz = 0; iz < seamN; iz++) {
            for (int ix = 0; ix < seamN; ix++) {
                rawSeam[iz * seamN + ix] = cache.seam(
                        seamOriginX + ix * SEAM_GRID_STEP, seamOriginZ + iz * SEAM_GRID_STEP, SEAM_GRID_STEP, seam);
            }
        }
        double[] columnSeam = new double[256];
        for (int dz = 0; dz < 16; dz++) {
            for (int dx = 0; dx < 16; dx++) {
                columnSeam[dz * 16 + dx] = seam.at(chunkPos.getMinBlockX() + dx, chunkPos.getMinBlockZ() + dz);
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
        long[][] deepDarkColumns = new long[qnx * qnz][];
        for (int iz = 0; iz < qnz; iz++) {
            int qz = quartOriginZ + iz;
            for (int ix = 0; ix < qnx; ix++) {
                int qx = quartOriginX + ix;
                deepDarkColumns[iz * qnx + ix] = cache.deepDarkColumn(qx, qz, quartOriginY, qny,
                        qy -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler)));
            }
        }
        double[] deepDark = NetherFloorBoundarySmoothing.deepDarkField(
                (qx, qy, qz) -> NetherFloorBoundaryCache.bit(
                        deepDarkColumns[(qz - quartOriginZ) * qnx + qx - quartOriginX], qy - quartOriginY),
                quartOriginX, quartOriginY, quartOriginZ, qnx, qny, qnz, DEEP_DARK_BLUR_CELLS);
        return new NetherFloorBoundaryField(seamOriginX, seamOriginZ, seamN, smoothedSeam,
                quartOriginX, quartOriginY, quartOriginZ, qnx, qny, qnz, deepDark, columnSeam, source);
    }

    /** The real seam of column (x, z), which must be one of this field's own chunk. */
    double seam(int x, int z) {
        return columnSeam[(z & 15) * 16 + (x & 15)];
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

    /** One per world still in use: a world's caches go when its random state does. */
    private static final Map<RandomState, WorldSamples> SAMPLES = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * A world's shared samples and what they were taken from. The sources are held weakly, so this never keeps a
     * closed world alive, and another biome source, sampler or band starts from an empty cache.
     */
    private record WorldSamples(
            WeakReference<BiomeSource> biomeSource, WeakReference<Climate.Sampler> sampler,
            NetherFloorOverworldPreset.Bounds bounds, NetherFloorBoundaryCache cache) {

        static NetherFloorBoundaryCache of(RandomState randomState, BiomeSource biomeSource, NetherFloorOverworldPreset.Bounds bounds) {
            Climate.Sampler sampler = randomState.sampler();
            return SAMPLES.compute(randomState, (key, held) ->
                    held != null && held.biomeSource.get() == biomeSource && held.sampler.get() == sampler && held.bounds.equals(bounds)
                            ? held
                            : new WorldSamples(new WeakReference<>(biomeSource), new WeakReference<>(sampler), bounds,
                                    new NetherFloorBoundaryCache())).cache;
        }
    }
}
