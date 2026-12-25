package io.github.brooswitminecraft.netherdepths;

import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.IntPredicate;

/**
 * Recent boundary samples of one world, shared by every generation worker (no Minecraft imports, so it is
 * unit-testable). Neighbouring chunks' padded grids overlap almost entirely: of the 10 x 10 Deep Dark columns a
 * chunk reads, 16 are its own, and of its 17 x 17 seam samples, 16. Chunks next to each other are usually built by
 * different workers, so a cache per worker answered few of them.
 *
 * <p>Only a position's own chunk stores an answer, and it always asks the source itself. FreeTerraForged answers
 * climate questions slightly differently before an area's terrain exists than after, so an answer a neighbour took
 * early must not decide the chunk it lies in, nor be handed on. A neighbour uses the owner's answer once it is
 * there and asks the source until then, as it would without a cache.
 *
 * <p>Both tables are fixed size: a position has one slot, and a newer position simply replaces an older one, so
 * the cache never grows and never needs clearing. Entries are immutable and carry their own position. Two workers
 * missing the same slot at once each ask the source, so no lock is needed.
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
     * {@link #bit}; the array is shared and must not be written. {@code own}: the column lies in the asking chunk.
     */
    long[] deepDarkColumn(int qx, int qz, int originY, int rows, boolean own, IntPredicate isDeepDarkAtRow) {
        int slot = slot(qx, qz);
        DeepDarkColumn held = own ? null : deepDark.getAcquire(slot);
        if (held != null && held.qx == qx && held.qz == qz && held.originY == originY && held.rows == rows) {
            return held.bits;
        }
        long[] bits = new long[(rows + 63) >> 6];
        for (int row = 0; row < rows; row++) {
            if (isDeepDarkAtRow.test(originY + row)) {
                bits[row >> 6] |= 1L << (row & 63);
            }
        }
        if (own) {
            deepDark.setRelease(slot, new DeepDarkColumn(qx, qz, originY, rows, bits));
        }
        return bits;
    }

    static boolean bit(long[] bits, int row) {
        return (bits[row >> 6] & (1L << (row & 63))) != 0;
    }

    /** The seam at grid node (x, z), both multiples of {@code step}. {@code own}: it lies in the asking chunk. */
    double seam(int x, int z, int step, boolean own, ColumnSampler sampler) {
        int slot = slot(Math.floorDiv(x, step), Math.floorDiv(z, step));
        SeamSample held = own ? null : seams.getAcquire(slot);
        if (held != null && held.x == x && held.z == z) {
            return held.value;
        }
        double value = sampler.at(x, z);
        if (own) {
            seams.setRelease(slot, new SeamSample(x, z, value));
        }
        return value;
    }

    private static int slot(int a, int b) {
        return (b & (SIDE - 1)) * SIDE + (a & (SIDE - 1));
    }
}
