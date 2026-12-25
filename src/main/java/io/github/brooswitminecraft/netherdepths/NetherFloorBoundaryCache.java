package io.github.brooswitminecraft.netherdepths;

import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Recent boundary samples of one world, shared by every generation worker (no Minecraft imports, so it is
 * unit-testable). Neighbouring chunks' padded grids overlap almost entirely: of the 10 x 10 Deep Dark columns a
 * chunk reads, 16 are its own, and of its 17 x 17 seam samples, 16. Chunks next to each other are usually built by
 * different workers, so a cache per worker answered few of them.
 *
 * <p>Only for a world whose climate always gives the same answer for the same position
 * ({@link NetherFloorSteadyClimate}); elsewhere one worker's answer is not another's ({@link NetherFloorRecentCells}).
 *
 * <p>Both tables are fixed size: a position has one slot, and a newer position simply replaces an older one, so
 * the cache never grows and never needs clearing. Entries are immutable and carry their own position. Two workers
 * missing the same slot at once each ask the source and store the same answer, so no lock is needed.
 */
final class NetherFloorBoundaryCache {

    /** Slots along each axis: 32 chunks of quart columns or of seam grid samples. A power of two. */
    static final int SIDE = 128;

    /** How far west to look for what settled a row of tied cells. */
    private static final int MOST_TIED_CELLS = 8;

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
     * Deep Dark bits of the {@code count} quart columns eastward from (originX, qz): bit {@code r} of a column answers
     * row {@code originY + r}. Read with {@link #bit}; the arrays are shared and must not be written.
     *
     * <p>Minecraft's biome search starts from the biome its thread found last and keeps it at an exact tie, so a cell
     * where Deep Dark ties with another biome answers whatever the cell asked before it answered. Without a cache a
     * grid is asked row by row from the west, so there that is the cell to the west. It decides here too: columns not
     * held yet are asked in that order, and where one follows a held column and answers differently, it is asked once
     * more after the cell to the west.
     */
    long[][] deepDarkRow(int originX, int count, int qz, int originY, int rows, NetherFloorRecentCells.Cell cell) {
        long[][] columns = new long[count][];
        boolean[] asked = new boolean[count];
        boolean any = false;
        for (int i = 0; i < count; i++) {
            columns[i] = held(originX + i, qz, originY, rows);
            if (columns[i] == null) {
                columns[i] = new long[(rows + 63) >> 6];
                asked[i] = true;
                any = true;
            }
        }
        if (!any) {
            return columns;
        }
        long[] westOfRow = asked[0] ? held(originX - 1, qz, originY, rows) : null;
        for (int row = 0; row < rows; row++) {
            int qy = originY + row;
            for (int i = 0; i < count; i++) {
                if (!asked[i]) {
                    continue;
                }
                int qx = originX + i;
                boolean deepDark;
                if (i > 0 && asked[i - 1]) {
                    deepDark = cell.isDeepDark(qx, qy, qz);
                } else {
                    long[] west = i > 0 ? columns[i - 1] : westOfRow;
                    if (west == null) {
                        cell.isDeepDark(qx - 1, qy, qz);
                        deepDark = cell.isDeepDark(qx, qy, qz);
                    } else {
                        deepDark = cell.isDeepDark(qx, qy, qz);
                        if (deepDark != bit(west, row)) {
                            deepDark = afterWest(cell, qx, qy, qz, bit(west, row));
                        }
                    }
                }
                if (deepDark) {
                    columns[i][row >> 6] |= 1L << (row & 63);
                }
            }
        }
        for (int i = 0; i < count; i++) {
            if (asked[i]) {
                deepDark.setRelease(slot(originX + i, qz), new DeepDarkColumn(originX + i, qz, originY, rows, columns[i]));
            }
        }
        return columns;
    }

    /**
     * The answer of (qx, qy, qz) when the cell to its west has just answered {@code west}. That cell may be tied as
     * well, so this starts from the nearest cell to the west that gives that answer now.
     */
    private static boolean afterWest(NetherFloorRecentCells.Cell cell, int qx, int qy, int qz, boolean west) {
        int back = 1;
        while (cell.isDeepDark(qx - back, qy, qz) != west && back < MOST_TIED_CELLS) {
            back++;
        }
        boolean deepDark = west;
        while (--back >= 0) {
            deepDark = cell.isDeepDark(qx - back, qy, qz);
        }
        return deepDark;
    }

    private long[] held(int qx, int qz, int originY, int rows) {
        DeepDarkColumn held = deepDark.getAcquire(slot(qx, qz));
        return held != null && held.qx == qx && held.qz == qz && held.originY == originY && held.rows == rows
                ? held.bits : null;
    }

    static boolean bit(long[] bits, int row) {
        return (bits[row >> 6] & (1L << (row & 63))) != 0;
    }

    /** The seam at grid node (x, z), both multiples of {@code step}. */
    double seam(int x, int z, int step, ColumnSampler sampler) {
        int slot = slot(Math.floorDiv(x, step), Math.floorDiv(z, step));
        SeamSample held = seams.getAcquire(slot);
        if (held != null && held.x == x && held.z == z) {
            return held.value;
        }
        double value = sampler.at(x, z);
        seams.setRelease(slot, new SeamSample(x, z, value));
        return value;
    }

    private static int slot(int a, int b) {
        return (b & (SIDE - 1)) * SIDE + (a & (SIDE - 1));
    }
}
