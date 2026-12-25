package io.github.brooswitminecraft.netherdepths;

import it.unimi.dsi.fastutil.longs.Long2ByteLinkedOpenHashMap;

/**
 * One worker's most recently asked Deep Dark cells, for a world whose climate can change its answer
 * ({@link NetherFloorSteadyClimate}). FreeTerraForged answers slightly differently before an area's terrain exists
 * than after, so which answer a chunk gets, the first one or a new one, decides where its carve blends near Deep
 * Dark. That is part of what a seed generates: how many cells are kept, in which order they are dropped, and that a
 * worker sees only its own must all stay as they are.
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
        // 24 bits each for X and Z cover the whole world border; 16 bits cover any build height.
        long key = ((long) (qx & 0xFFFFFF) << 40) | ((long) (qz & 0xFFFFFF) << 16) | (qy & 0xFFFF);
        byte held = cells.getAndMoveToLast(key);
        if (held != UNKNOWN) {
            return held != 0;
        }
        boolean result = cell.isDeepDark(qx, qy, qz);
        cells.putAndMoveToLast(key, result ? (byte) 1 : 0);
        if (cells.size() > CELLS) {
            cells.removeFirstByte();
        }
        return result;
    }
}
