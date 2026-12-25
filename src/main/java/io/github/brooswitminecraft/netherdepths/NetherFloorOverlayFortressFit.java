package io.github.brooswitminecraft.netherdepths;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure fit rules for the overlay fortress ({@link NetherFloorOverlayFortressStructure}), kept free of
 * Minecraft classes so every rule is checked by plain unit tests.
 *
 * <p>The original full-band fit remains available for diagnostics and old-layout regression tests.
 * New fortress and bastion starts use the rooted-footprint rule in {@link #highestRootedBase}; all pieces
 * still remain within the world's height and clear of Deep Dark. The original full-band rule was:
 * <ul>
 *   <li>every column under every piece is carved by the overlay from below the piece's floor to above its
 *       top, so the piece sits inside the final playable band: no lower than the band's first carved row
 *       (bedrock and the rows the carve leaves alone stay below it) and below that column's real carve top,
 *       computed exactly as the terrain computes it ({@link CarveTops});</li>
 *   <li>no quart cell the overlay preserves as Deep Dark lies under, inside or within the Deep Dark blend
 *       radius of any piece, from the band's first carved row up to the piece's top.</li>
 * </ul>
 * The fortress moves vertically as one unit, so the first rule gives a range of allowed base heights;
 * an empty range rejects the fortress.
 */
public final class NetherFloorOverlayFortressFit {

    private NetherFloorOverlayFortressFit() {
    }

    /** A piece's bounding box, inclusive on every axis like vanilla's {@code BoundingBox}. */
    public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        public Box moved(int dy) {
            return new Box(minX, minY + dy, minZ, maxX, maxY + dy, maxZ);
        }
    }

    /** The overlay's raw seam height for a column. */
    @FunctionalInterface
    public interface SeamSampler {
        double seam(int x, int z);
    }

    /** Whether the generator's own biome at a quart cell is Deep Dark, which the overlay preserves. */
    @FunctionalInterface
    public interface DeepDarkCells {
        boolean isDeepDark(int qx, int qy, int qz);
    }

    /**
     * The overlay's carve top for every column of a rectangle, computed exactly as
     * {@code NetherFloorBoundaryField} computes it for a chunk: raw seam samples every
     * {@link NetherFloorBoundarySmoothing#SEAM_GRID_STEP} blocks on a world-aligned grid, a min filter then a
     * box blur of {@link NetherFloorBoundarySmoothing#SEAM_SMOOTH_SAMPLES} samples, bilinear between samples,
     * never above the column's own raw seam. The grid carries the same margin as a chunk's, so every value
     * read equals the chunk's value bit for bit. The raw seam for a column is only sampled when it is asked
     * for, so only columns under pieces cost a sample.
     */
    public static final class CarveTops {
        private static final int STEP = NetherFloorBoundarySmoothing.SEAM_GRID_STEP;
        private static final int R = NetherFloorBoundarySmoothing.SEAM_SMOOTH_SAMPLES;
        /** Samples of margin a smoothed value needs to be exact: min filter radius plus blur radius. */
        static final int MARGIN_SAMPLES = 2 * R;

        private final SeamSampler seam;
        private final int minX;
        private final int minZ;
        private final int width;
        private final int depth;
        private final int gridOriginX;
        private final int gridOriginZ;
        private final int gridN;
        private final int gridM;
        private final double[] smoothed;
        private final double[] rawColumns;

        private CarveTops(SeamSampler seam, int minX, int minZ, int maxX, int maxZ) {
            this.seam = seam;
            this.minX = minX;
            this.minZ = minZ;
            this.width = maxX - minX + 1;
            this.depth = maxZ - minZ + 1;
            this.gridOriginX = (Math.floorDiv(minX, STEP) - MARGIN_SAMPLES) * STEP;
            this.gridOriginZ = (Math.floorDiv(minZ, STEP) - MARGIN_SAMPLES) * STEP;
            this.gridN = Math.floorDiv(maxX, STEP) + 1 + MARGIN_SAMPLES - (gridOriginX / STEP) + 1;
            this.gridM = Math.floorDiv(maxZ, STEP) + 1 + MARGIN_SAMPLES - (gridOriginZ / STEP) + 1;
            double[] raw = new double[gridN * gridM];
            for (int iz = 0; iz < gridM; iz++) {
                for (int ix = 0; ix < gridN; ix++) {
                    raw[iz * gridN + ix] = seam.seam(gridOriginX + ix * STEP, gridOriginZ + iz * STEP);
                }
            }
            this.smoothed = NetherFloorBoundarySmoothing.boxBlur2D(
                    NetherFloorBoundarySmoothing.minFilter2D(raw, gridN, gridM, R), gridN, gridM, R);
            this.rawColumns = new double[width * depth];
            java.util.Arrays.fill(rawColumns, Double.NaN);
        }

        /** Carve tops for the rectangle covering every box. */
        public static CarveTops over(List<Box> boxes, SeamSampler seam) {
            int minX = Integer.MAX_VALUE;
            int minZ = Integer.MAX_VALUE;
            int maxX = Integer.MIN_VALUE;
            int maxZ = Integer.MIN_VALUE;
            for (Box box : boxes) {
                minX = Math.min(minX, box.minX());
                minZ = Math.min(minZ, box.minZ());
                maxX = Math.max(maxX, box.maxX());
                maxZ = Math.max(maxZ, box.maxZ());
            }
            return new CarveTops(seam, minX, minZ, maxX, maxZ);
        }

        /** Carve tops for a rectangle, inclusive. */
        public static CarveTops over(int minX, int minZ, int maxX, int maxZ, SeamSampler seam) {
            return new CarveTops(seam, minX, minZ, maxX, maxZ);
        }

        /** The exact (unfloored) carve top for a column inside the rectangle. */
        public double carveTop(int x, int z) {
            int i = (z - minZ) * width + (x - minX);
            if (x < minX || z < minZ || x - minX >= width || z - minZ >= depth) {
                throw new IllegalArgumentException("column outside the carve-top rectangle: " + x + ", " + z);
            }
            double raw = rawColumns[i];
            if (Double.isNaN(raw)) {
                raw = seam.seam(x, z);
                rawColumns[i] = raw;
            }
            double smooth = NetherFloorBoundarySmoothing.bilinear(smoothed, gridN, gridM,
                    (x - gridOriginX) / (double) STEP, (z - gridOriginZ) / (double) STEP);
            return Math.min(raw, smooth);
        }

        /** The first row above the carved range for a column: the carve fills rows below this. */
        public int carveTopFloor(int x, int z) {
            return (int) Math.floor(carveTop(x, z));
        }
    }

    /** Lowest {@code minY} over the boxes. */
    public static int baseOf(List<Box> boxes) {
        int base = Integer.MAX_VALUE;
        for (Box box : boxes) {
            base = Math.min(base, box.minY());
        }
        return base;
    }

    /**
     * The highest base (lowest {@code minY} of the whole fortress) at which every piece's top stays below
     * the carve top of every column it covers. The lowest allowed base is {@code firstCarvedY}, so the
     * fortress fits iff the returned value is at least {@code firstCarvedY}. Stops early, returning a value
     * below {@code firstCarvedY}, as soon as the fortress cannot fit.
     */
    public static int highestBase(List<Box> boxes, CarveTops tops, int firstCarvedY) {
        int base = baseOf(boxes);
        int highest = Integer.MAX_VALUE;
        for (Box box : boxes) {
            int aboveBase = box.maxY() - base;
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    // The piece's top row must be a carved row: maxY < carveTopFloor.
                    int allowed = tops.carveTopFloor(x, z) - 1 - aboveBase;
                    if (allowed < highest) {
                        highest = allowed;
                        if (highest < firstCarvedY) {
                            return highest;
                        }
                    }
                }
            }
        }
        return highest;
    }

    /**
     * Highest base of a rooted structure, permitting its upper storeys above the band. The whole footprint has
     * a carved row at the common base, and the actual start piece's floor must also lie within the band.
     * The complete bounding boxes, including the upper storeys, must fit the real world's build height.
     */
    public static int highestRootedBase(List<Box> boxes, Box root, CarveTops tops, int firstCarvedY, int worldMaxY) {
        int base = baseOf(boxes);
        int highest = Integer.MAX_VALUE;
        for (Box box : boxes) {
            highest = Math.min(highest, worldMaxY - 1 - (box.maxY() - base));
            for (int x = box.minX(); x <= box.maxX(); x++) {
                for (int z = box.minZ(); z <= box.maxZ(); z++) {
                    highest = Math.min(highest, tops.carveTopFloor(x, z) - 1);
                }
            }
            if (highest < firstCarvedY) {
                return highest;
            }
        }
        for (int x = root.minX(); x <= root.maxX(); x++) {
            for (int z = root.minZ(); z <= root.maxZ(); z++) {
                highest = Math.min(highest, tops.carveTopFloor(x, z) - 1 - (root.minY() - base));
            }
        }
        return highest;
    }

    /** Whether every placed box lies inside the carved rows of every column it covers. */
    public static boolean everyPieceInsideBand(List<Box> boxes, CarveTops tops, int firstCarvedY) {
        for (Box box : boxes) {
            if (!pieceInsideBand(box, tops, firstCarvedY)) {
                return false;
            }
        }
        return true;
    }

    /** Whether one placed box lies inside the carved rows of every column it covers. */
    public static boolean pieceInsideBand(Box box, CarveTops tops, int firstCarvedY) {
        if (box.minY() < firstCarvedY) {
            return false;
        }
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (box.maxY() >= tops.carveTopFloor(x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Whether no Deep Dark cell lies within {@code radiusCells} quart cells of any placed box horizontally,
     * from the band's first carved row (so pillars a piece drops to the floor are covered) up to
     * {@code radiusCells} cells above the box's top. Each cell is asked once.
     */
    public static boolean avoidsDeepDark(List<Box> boxes, int firstCarvedY, int radiusCells, DeepDarkCells cells) {
        Set<Long> asked = new HashSet<>();
        for (Box box : boxes) {
            if (firstDeepDarkCell(box, firstCarvedY, radiusCells, cells, asked) != null) {
                return false;
            }
        }
        return true;
    }

    /** Whether one placed box keeps clear of Deep Dark, by the same rule as {@link #avoidsDeepDark}. */
    public static boolean pieceAvoidsDeepDark(Box box, int firstCarvedY, int radiusCells, DeepDarkCells cells) {
        return firstDeepDarkCell(box, firstCarvedY, radiusCells, cells, new HashSet<>()) == null;
    }

    private static long[] firstDeepDarkCell(Box box, int firstCarvedY, int r, DeepDarkCells cells, Set<Long> asked) {
        int qx0 = Math.floorDiv(box.minX(), 4) - r;
        int qx1 = Math.floorDiv(box.maxX(), 4) + r;
        int qz0 = Math.floorDiv(box.minZ(), 4) - r;
        int qz1 = Math.floorDiv(box.maxZ(), 4) + r;
        int qy0 = Math.floorDiv(Math.min(firstCarvedY, box.minY()), 4);
        int qy1 = Math.floorDiv(box.maxY(), 4) + r;
        for (int qx = qx0; qx <= qx1; qx++) {
            for (int qz = qz0; qz <= qz1; qz++) {
                for (int qy = qy0; qy <= qy1; qy++) {
                    long key = ((long) (qx & 0xFFFFFF) << 40) | ((long) (qz & 0xFFFFFF) << 16) | (qy & 0xFFFF);
                    if (!asked.add(key)) {
                        continue; // already asked and found clear
                    }
                    if (cells.isDeepDark(qx, qy, qz)) {
                        return new long[] {qx, qy, qz};
                    }
                }
            }
        }
        return null;
    }
}
