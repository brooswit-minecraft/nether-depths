package io.github.brooswitminecraft.netherdepths;

import it.unimi.dsi.fastutil.longs.Long2ByteLinkedOpenHashMap;

/**
 * One worker's most recently asked Deep Dark cells: neighbouring chunks' padded grids overlap, and both carve passes
 * of a chunk read the same grid.
 *
 * <p>Which cells are asked again, and in which order, is part of what a seed generates. FreeTerraForged answers
 * slightly differently before an area's terrain exists than after. Minecraft's own biome search keeps the biome its
 * thread found last at an exact tie, so a cell where Deep Dark ties with another biome answers whatever the cell asked
 * before it answered. How many cells are kept, in which order they are dropped, and that a worker sees only its own
 * must therefore all stay as they are; a cache shared by all workers gives a few chunks other blocks.
 *
 * <p>No Minecraft imports, so it is unit-testable. Not thread-safe: each worker has its own.
 */
final class NetherFloorRecentCells {

    static final int CELLS = 1 << 15;

    private static final byte UNKNOWN = -1;

    @FunctionalInterface
    interface Cell {
        boolean isDeepDark(int qx, int qy, int qz);
    }

    private Object source;
    private Object sampler;
    private final Long2ByteLinkedOpenHashMap cells = new Long2ByteLinkedOpenHashMap(CELLS + 1);

    NetherFloorRecentCells() {
        cells.defaultReturnValue(UNKNOWN);
    }

    /** Forgets everything if the answers so far came from another biome source or climate sampler. */
    void from(Object biomeSource, Object climateSampler) {
        if (biomeSource != source || climateSampler != sampler) {
            cells.clear();
            source = biomeSource;
            sampler = climateSampler;
        }
    }

    /** The remembered answer, which becomes the newest, or {@code cell}'s, kept in place of the oldest. */
    boolean isDeepDark(int qx, int qy, int qz, Cell cell) {
        return isDeepDark(qx,qy,qz,cell,null);
    }

    boolean isDeepDark(int qx, int qy, int qz, Cell cell, NetherFloorBoundaryMetrics.Sample sample) {
        // 24 bits each for X and Z cover the whole world border; 16 bits cover any build height.
        long key = ((long) (qx & 0xFFFFFF) << 40) | ((long) (qz & 0xFFFFFF) << 16) | (qy & 0xFFFF);
        byte held = cells.getAndMoveToLast(key);
        if (held != UNKNOWN) {
            return held != 0;
        }
        // Only sampled misses read a clock; the cache-hit path is identical.
        long start = sample == null ? 0 : System.nanoTime();
        boolean result = cell.isDeepDark(qx, qy, qz);
        if (sample != null) {
            sample.misses++;
            sample.lookupNanos += System.nanoTime()-start;
        }
        cells.putAndMoveToLast(key, result ? (byte) 1 : 0);
        if (cells.size() > CELLS) {
            cells.removeFirstByte();
            if (sample != null) sample.evictions++;
        }
        return result;
    }
}
