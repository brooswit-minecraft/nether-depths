package io.github.brooswitminecraft.netherdepths;

import java.util.BitSet;

/**
 * Pure, no-boot rules for the overlay's exposed-fluid fix: which of the air
 * blocks the overlay carves expose a neighbouring fluid that can now move,
 * and how carved air positions are recorded per chunk.
 *
 * <p>Background: vanilla only gives a generated fluid a fluid update when
 * the noise filler or a carver places it next to an opening (it marks the
 * fluid for post-processing). Lava or water sealed inside solid terrain gets
 * none. The overlay then carves air next to some of those sealed fluids,
 * above all in the ceiling right at the seam, and without an update they
 * stay frozen in place. {@link NetherFloorFluidUpdates} uses these rules to
 * schedule one normal fluid tick for each fluid a carve newly exposes.
 *
 * <p>This class imports nothing from Minecraft so it can be unit tested
 * without booting the game.
 */
public final class NetherFloorFluidExposure {

    private NetherFloorFluidExposure() {
    }

    /**
     * Whether a fluid at offset {@code (dx, dy, dz)} from a newly carved air
     * block can flow into it. Fluids flow down and sideways, never up, so a
     * fluid directly below the air ({@code dy == -1}) is not exposed by it.
     * Only the six face neighbours count.
     */
    public static boolean fluidCanFlowIntoAir(int dx, int dy, int dz) {
        int manhattan = Math.abs(dx) + Math.abs(dy) + Math.abs(dz);
        if (manhattan != 1) {
            return false;
        }
        return dy != -1;
    }

    /** Index of a block in a chunk-sized bit set: x and z are chunk-relative (0..15), y is relative to the chunk's min Y. */
    public static int index(int relX, int relYFromMin, int relZ) {
        return (relYFromMin << 8) | (relZ << 4) | relX;
    }

    public static int relX(int index) {
        return index & 15;
    }

    public static int relZ(int index) {
        return (index >> 4) & 15;
    }

    public static int relYFromMin(int index) {
        return index >>> 8;
    }

    /**
     * Whether a carve write opened a face: it wrote air where the block was not air before. Air written over
     * air (an existing Overworld cave) opens nothing, so fluids next to it keep their state.
     */
    public static boolean newlyOpened(boolean originalWasAir, boolean wroteAir) {
        return wroteAir && !originalWasAir;
    }

    /** Number of block columns on a chunk's edge. */
    public static final int PERIMETER_COLUMNS = 60;

    /**
     * Index of a chunk-relative column on the chunk's edge (0..59), or -1 for an inner column. North row
     * (z 0) first, then south row (z 15), then the west and east columns between them.
     */
    public static int perimeterIndex(int relX, int relZ) {
        if (relZ == 0) {
            return relX;
        }
        if (relZ == 15) {
            return 16 + relX;
        }
        if (relX == 0) {
            return 32 + (relZ - 1);
        }
        if (relX == 15) {
            return 46 + (relZ - 1);
        }
        return -1;
    }

    /** Chunk-relative X of the edge column {@code perimeterIndex}; the inverse of {@link #perimeterIndex}. */
    public static int perimeterRelX(int perimeterIndex) {
        if (perimeterIndex < 32) {
            return perimeterIndex & 15;
        }
        return perimeterIndex < 46 ? 0 : 15;
    }

    /** Chunk-relative Z of the edge column {@code perimeterIndex}; the inverse of {@link #perimeterIndex}. */
    public static int perimeterRelZ(int perimeterIndex) {
        if (perimeterIndex < 16) {
            return 0;
        }
        if (perimeterIndex < 32) {
            return 15;
        }
        return perimeterIndex < 46 ? perimeterIndex - 32 + 1 : perimeterIndex - 46 + 1;
    }

    /** Bit of an edge block in the newly opened edge mask: its perimeter column, then its Y above the chunk's min. */
    public static int edgeIndex(int perimeterIndex, int relYFromMin, int height) {
        return perimeterIndex * height + relYFromMin;
    }

    /** A bit set large enough for every block of a chunk {@code height} blocks tall. */
    public static BitSet newCarvedAirSet(int height) {
        return new BitSet(height << 8);
    }

    /** Where an exposed fluid sits relative to the overlay, for the read-only check's report. */
    public enum Region {
        /** At or above its column's seam: original Overworld terrain the overlay never rewrites. */
        ABOVE_SEAM,
        /** Below the seam inside a preserved Deep Dark cell: also original Overworld terrain. */
        DEEP_DARK_CELL,
        /**
         * Below the seam in carved Nether terrain. The overlay itself never writes a fluid there, so a fluid
         * here was placed afterwards by something else (vanilla carvers or features, or a future native
         * Nether lava pass), never "existing Overworld lava exposed by the carve".
         */
        CARVED
    }

    public static Region region(int y, int seamFloor, boolean deepDarkCell) {
        if (y >= seamFloor) {
            return Region.ABOVE_SEAM;
        }
        return deepDarkCell ? Region.DEEP_DARK_CELL : Region.CARVED;
    }

    /**
     * Whether an air block belongs to the overlay's carved region: between the
     * first overlay layer and its column's seam, and not inside a preserved
     * Deep Dark cell.
     */
    public static boolean isOverlayCarvedRegion(int y, int firstOverlayY, int seamFloor, boolean deepDarkCell) {
        return y >= firstOverlayY && y < seamFloor && !deepDarkCell;
    }
}
