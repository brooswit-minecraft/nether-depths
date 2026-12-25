package io.github.brooswitminecraft.netherdepths;

import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.IntPredicate;

/**
 * Recent boundary samples of one world, shared by every generation worker (no Minecraft imports, so it is
 * unit-testable). Neighbouring chunks' padded grids overlap almost entirely: of the 10 x 10 Deep Dark columns a
 * chunk reads, 16 are its own, and of its 17 x 17 seam samples, 16. Chunks next to each other are usually built by
 * different workers, so a cache per worker answered few of them.
 *
 * <p>In a world whose climate always gives the same answer for the same position ({@link NetherFloorSteadyClimate})
 * any answer serves everybody. Elsewhere only settled ones may be kept here ({@link NetherFloorSettledCells}).
 *
 * <p>Both tables are fixed size: a position has one slot, and a newer position simply replaces an older one, so
 * the cache never grows and never needs clearing. Entries are immutable and carry their own position. Two workers
 * missing the same slot at once each ask the source and store the same answer, so no lock is needed.
 */
final class NetherFloorBoundaryCache {

    /** Slots along each axis: 32 chunks of quart columns or of seam grid samples. A power of two. */
    static final int SIDE = 128;

    /** One value per block column. */
    @FunctionalInterface
    interface ColumnSampler {
        double at(int x, int z);
    }

    /** Deep Dark answers for {@code rows} quart cells upward from {@code originY}, one bit each. */
    private record DeepDarkColumn(int qx, int qz, int originY, int rows, long[] bits) {
    }

    private record SeamSample(int x, int z, double value) {
    }

    private final AtomicReferenceArray<DeepDarkColumn> deepDark = new AtomicReferenceArray<>(SIDE * SIDE);
    private final AtomicReferenceArray<SeamSample> seams = new AtomicReferenceArray<>(SIDE * SIDE);

    /**
     * Deep Dark bits of quart column (qx, qz): bit {@code r} answers row {@code originY + r}. Read with
     * {@link #bit}; the array is shared and must not be written.
     */
    long[] deepDarkColumn(int qx, int qz, int originY, int rows, IntPredicate isDeepDarkAtRow) {
        int slot = slot(qx, qz);
        DeepDarkColumn held = deepDark.getAcquire(slot);
        if (held != null && held.qx == qx && held.qz == qz && held.originY == originY && held.rows == rows) {
            return held.bits;
        }
        long[] bits = new long[(rows + 63) >> 6];
        for (int row = 0; row < rows; row++) {
            if (isDeepDarkAtRow.test(originY + row)) {
                bits[row >> 6] |= 1L << (row & 63);
            }
        }
        deepDark.setRelease(slot, new DeepDarkColumn(qx, qz, originY, rows, bits));
        return bits;
    }

    static boolean bit(long[] bits, int row) {
        return (bits[row >> 6] & (1L << (row & 63))) != 0;
    }

    /** The seam at grid node (x, z), both multiples of {@code step}. */
    double seam(int x, int z, int step, ColumnSampler sampler) {
        double held = heldSeam(x, z, step);
        if (!Double.isNaN(held)) {
            return held;
        }
        double value = sampler.at(x, z);
        keepSeam(x, z, step, value);
        return value;
    }

    /** The kept seam of a grid node, or NaN. */
    double heldSeam(int x, int z, int step) {
        SeamSample held = seams.getAcquire(slot(Math.floorDiv(x, step), Math.floorDiv(z, step)));
        return held != null && held.x == x && held.z == z ? held.value : Double.NaN;
    }

    void keepSeam(int x, int z, int step, double value) {
        seams.setRelease(slot(Math.floorDiv(x, step), Math.floorDiv(z, step)), new SeamSample(x, z, value));
    }

    private static int slot(int a, int b) {
        return (b & (SIDE - 1)) * SIDE + (a & (SIDE - 1));
    }
}
