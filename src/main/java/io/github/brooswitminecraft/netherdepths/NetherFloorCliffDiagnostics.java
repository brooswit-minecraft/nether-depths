package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Pure, no-boot classification for the overlay's "cubic cliff" question:
 * when a tall vertical wall separates solid terrain from open air below the
 * band, which of the overlay's three candidate mechanisms produced it?
 *
 * <ul>
 *   <li>{@link Cause#DEEP_DARK_CELL} -- the overlay's Deep Dark
 *       preservation. {@code NetherFloorOverlayTerrain} skips every block
 *       whose 4x4x4 biome cell is Deep Dark, so original terrain survives
 *       in whole quart cells and meets carved Nether terrain on quart-cell
 *       faces.</li>
 *   <li>{@link Cause#SEAM} -- the per-column seam: the wall touches a
 *       column's own seam, or the two columns' seams differ enough that the
 *       wall is the seam step itself.</li>
 *   <li>{@link Cause#THRESHOLD} -- both sides are ordinary carved Nether
 *       cells, so the wall comes from thresholding Nether's own density at
 *       block resolution.</li>
 *   <li>{@link Cause#ABOVE_SEAM} -- the operator's own terrain above the
 *       seam (not the overlay's doing).</li>
 * </ul>
 *
 * <p>A second, independent signal is quart-cell alignment: a face between
 * block columns {@code a} and {@code a + 1} lies on a quart-cell boundary
 * iff {@code (a + 1)} is a multiple of 4. Faces made by per-cell decisions
 * are always aligned; faces made by continuous density are aligned about a
 * quarter of the time by chance. {@link Tally} keeps both, so the live
 * report can show whether a class of walls is "cubic" rather than asserting
 * it.
 */
public final class NetherFloorCliffDiagnostics {

    /** Shortest solid/air run, in blocks, counted as a wall. */
    public static final int MIN_WALL_HEIGHT = 4;

    /** How close, in blocks, a wall's top must come to a column's seam to count as a seam wall. */
    public static final int SEAM_PROXIMITY = 2;

    public enum Cause {
        DEEP_DARK_CELL,
        SEAM,
        THRESHOLD,
        ABOVE_SEAM
    }

    private NetherFloorCliffDiagnostics() {
    }

    /**
     * Classifies one wall: a vertical run {@code [bottomY, topY]} where one
     * column is solid and its horizontal neighbour is air.
     *
     * @param solidSideDeepDark  whether the solid side's biome cell (at the
     *                           middle of the run) is Deep Dark
     * @param airSideDeepDark    the same for the air side
     * @param bottomY            lowest Y of the run, inclusive
     * @param topY               highest Y of the run, inclusive
     * @param solidSeamFloor     {@code floor(seam)} of the solid column
     * @param airSeamFloor       {@code floor(seam)} of the air column
     */
    public static Cause classify(
            boolean solidSideDeepDark, boolean airSideDeepDark, int bottomY, int topY, int solidSeamFloor, int airSeamFloor) {
        int lowerSeam = Math.min(solidSeamFloor, airSeamFloor);
        if (bottomY >= Math.max(solidSeamFloor, airSeamFloor)) {
            return Cause.ABOVE_SEAM;
        }
        if (solidSideDeepDark != airSideDeepDark) {
            return Cause.DEEP_DARK_CELL;
        }
        // A wall reaching to within SEAM_PROXIMITY of the lower of the two seams is either the seam's own
        // ceiling edge or (when the seams differ) the step between them.
        if (topY >= lowerSeam - SEAM_PROXIMITY) {
            return Cause.SEAM;
        }
        if (solidSideDeepDark) {
            // Both sides preserved: original terrain inside one Deep Dark region, not an overlay wall.
            return Cause.ABOVE_SEAM;
        }
        return Cause.THRESHOLD;
    }

    /** One stretch of a wall with a single cause. */
    public record Segment(Cause cause, int bottomY, int topY) {
        public int height() {
            return topY - bottomY + 1;
        }
    }

    /**
     * Splits one wall {@code [bottomY, topY]} where its Deep Dark situation changes, and classifies each
     * stretch on its own with {@link #classify}. Adjacent stretches with the same cause are merged. This keeps
     * a small preserved cell in a tall wall from claiming the whole wall.
     *
     * @param solidSideDeepDark per row from {@code bottomY}, whether the solid side's biome cell is Deep Dark
     * @param airSideDeepDark   the same for the air side
     */
    public static List<Segment> split(
            boolean[] solidSideDeepDark, boolean[] airSideDeepDark, int bottomY, int topY, int solidSeamFloor, int airSeamFloor) {
        List<Segment> out = new ArrayList<>();
        int start = bottomY;
        for (int y = bottomY; y <= topY; y++) {
            int i = y - bottomY;
            boolean last = y == topY;
            boolean changes = !last && (solidSideDeepDark[i] != solidSideDeepDark[i + 1] || airSideDeepDark[i] != airSideDeepDark[i + 1]);
            if (last || changes) {
                int j = start - bottomY;
                Cause cause = classify(solidSideDeepDark[j], airSideDeepDark[j], start, y, solidSeamFloor, airSeamFloor);
                if (!out.isEmpty() && out.get(out.size() - 1).cause() == cause) {
                    Segment previous = out.remove(out.size() - 1);
                    out.add(new Segment(cause, previous.bottomY(), y));
                } else {
                    out.add(new Segment(cause, start, y));
                }
                start = y + 1;
            }
        }
        return out;
    }

    /** The cause with the most rows in a split wall (ties go to the earlier cause in {@link Cause} order). */
    public static Cause dominant(List<Segment> segments) {
        Map<Cause, Integer> rows = new EnumMap<>(Cause.class);
        for (Segment segment : segments) {
            rows.merge(segment.cause(), segment.height(), Integer::sum);
        }
        Cause best = null;
        for (Map.Entry<Cause, Integer> e : rows.entrySet()) {
            if (best == null || e.getValue() > rows.get(best)) {
                best = e.getKey();
            }
        }
        return best;
    }

    /** True iff the face between block column {@code a} and {@code a + 1} lies on a quart-cell boundary. */
    public static boolean isQuartAligned(int a) {
        return Math.floorMod(a + 1, 4) == 0;
    }

    /** One example wall kept for the report. */
    public record Example(int x, int z, int bottomY, int topY, char axis) {
        public int height() {
            return topY - bottomY + 1;
        }
    }

    /** Running totals per cause. */
    public static final class Tally {
        private final Map<Cause, long[]> counts = new EnumMap<>(Cause.class);
        private final Map<Cause, List<Example>> examples = new EnumMap<>(Cause.class);
        private static final int KEEP_EXAMPLES = 3;

        public Tally() {
            for (Cause cause : Cause.values()) {
                // [walls, face blocks, quart-aligned walls]
                counts.put(cause, new long[3]);
                examples.put(cause, new ArrayList<>());
            }
        }

        public void add(Cause cause, Example example, boolean quartAligned) {
            long[] c = counts.get(cause);
            c[0]++;
            c[1] += example.height();
            if (quartAligned) {
                c[2]++;
            }
            List<Example> kept = examples.get(cause);
            kept.add(example);
            kept.sort((a, b) -> Integer.compare(b.height(), a.height()));
            if (kept.size() > KEEP_EXAMPLES) {
                kept.remove(kept.size() - 1);
            }
        }

        private long mixedWalls;
        private long mixedFaceBlocks;

        /**
         * Adds one wall split by {@link #split}: each stretch's face blocks go to its own cause; the wall itself,
         * its alignment and its example go to the {@link #dominant} cause; walls with more than one cause are
         * also counted as mixed.
         */
        public void addSplit(List<Segment> segments, Example example, boolean quartAligned) {
            if (segments.isEmpty()) {
                return;
            }
            Cause main = dominant(segments);
            long[] c = counts.get(main);
            c[0]++;
            if (quartAligned) {
                c[2]++;
            }
            boolean mixed = false;
            for (Segment segment : segments) {
                counts.get(segment.cause())[1] += segment.height();
                mixed |= segment.cause() != main;
            }
            if (mixed) {
                mixedWalls++;
                mixedFaceBlocks += example.height();
            }
            List<Example> kept = examples.get(main);
            kept.add(example);
            kept.sort((a, b) -> Integer.compare(b.height(), a.height()));
            if (kept.size() > KEEP_EXAMPLES) {
                kept.remove(kept.size() - 1);
            }
        }

        public long mixedWalls() {
            return mixedWalls;
        }

        public long mixedFaceBlocks() {
            return mixedFaceBlocks;
        }

        public long walls(Cause cause) {
            return counts.get(cause)[0];
        }

        public long faceBlocks(Cause cause) {
            return counts.get(cause)[1];
        }

        public long alignedWalls(Cause cause) {
            return counts.get(cause)[2];
        }

        /** Percentage of this cause's walls on quart-cell boundaries, or -1 if there are none. */
        public int alignedPercent(Cause cause) {
            long walls = walls(cause);
            return walls == 0 ? -1 : (int) Math.round(100.0 * alignedWalls(cause) / walls);
        }

        public List<Example> examples(Cause cause) {
            return List.copyOf(examples.get(cause));
        }
    }
}
