package io.github.brooswitminecraft.netherdepths;

import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Deep Dark answers that will not change any more, shared by every generation worker of a world whose climate can
 * change its answer ({@link NetherFloorSteadyClimate}). FreeTerraForged's stop changing for a position once its own
 * chunk has terrain, so only that chunk, which asks after its own noise, may {@link #settle} them. They stand in for
 * asking the climate again, and only there: a worker's own memory ({@link NetherFloorRecentCells}) still comes first.
 *
 * <p>Fixed size: a cell has one slot, and a newer cell simply replaces an older one. An entry is one long holding
 * its cell and its answer, so no lock is needed. No Minecraft imports, so it is unit-testable.
 */
final class NetherFloorSettledCells {

    static final byte UNKNOWN = -1;

    /** Slots across, in quart columns (32 chunks), and up, in quart cells. Powers of two. */
    static final int SIDE = 128;
    static final int ROWS = 32;

    private static final long HELD = 2;

    private final AtomicLongArray cells = new AtomicLongArray(SIDE * SIDE * ROWS);

    /** 1 or 0 as the cell is Deep Dark or not, or {@link #UNKNOWN}. */
    byte answer(int qx, int qy, int qz) {
        long entry = cells.getAcquire(slot(qx, qy, qz));
        return (entry & ~1L) == (key(qx, qy, qz) | HELD) ? (byte) (entry & 1) : UNKNOWN;
    }

    void settle(int qx, int qy, int qz, boolean deepDark) {
        cells.setRelease(slot(qx, qy, qz), key(qx, qy, qz) | HELD | (deepDark ? 1 : 0));
    }

    /** 24 bits each for X and Z cover the whole world border, 14 for Y any build height; the low 2 are the answer. */
    private static long key(int qx, int qy, int qz) {
        return (long) (qx & 0xFFFFFF) << 40 | (long) (qz & 0xFFFFFF) << 16 | (qy & 0x3FFF) << 2;
    }

    private static int slot(int qx, int qy, int qz) {
        return ((qz & (SIDE - 1)) * SIDE + (qx & (SIDE - 1))) * ROWS + (qy & (ROWS - 1));
    }
}
