package io.github.brooswitminecraft.netherdepths;

import java.util.List;

/**
 * Pure rules that keep a Nether Spire's body unbroken while it still never cuts into another structure.
 *
 * <p>The spire skips every write inside another structure's piece box. Skipping is fine on the flanks (it
 * leaves a notch or a tunnel, and the body stays joined around it), but a box across the spire's core would
 * cut the body in two. So a spire whose core any other structure's piece box touches is rejected as a whole:
 * no chunk writes a single block of it.
 *
 * <p>The decision has to come out the same in every chunk the spire spans, whichever generates first. It
 * only reads data every one of those chunks can read:
 * <ul>
 *   <li>The core ({@link #CORE_HALF_WIDTH} blocks around the centre column, root to top) lies inside the
 *       spire's start chunk, the centre of which is the centre column. So any structure whose box touches the
 *       core has a reference in the start chunk.</li>
 *   <li>The spire is at most 21 blocks wide each side of the centre at chunk offset 8, so every chunk it spans
 *       is within one chunk of the start chunk. While a chunk decorates, chunks within one of it are at least
 *       carved, so the start chunk's references are complete and readable from each spire chunk.</li>
 *   <li>A reference's start is read only when its start chunk is within {@link #MAX_READ_START_DISTANCE}
 *       chunks of the spire's start chunk, so within eight of any spire chunk, which is how far decoration
 *       can read starts. A reference further away cannot be read from every spire chunk, so it counts as a
 *       conflict on its own (it would need a structure eight chunks across).</li>
 * </ul>
 */
public final class NetherFloorSpireConflicts {

    /** Blocks each side of the centre column that make up the protected core. */
    public static final int CORE_HALF_WIDTH = 1;
    /** Furthest start chunk (chessboard distance from the spire's start chunk) that is read. */
    public static final int MAX_READ_START_DISTANCE = 7;

    private NetherFloorSpireConflicts() {
    }

    /**
     * One reference the spire's start chunk holds to another structure: where that structure starts, and its
     * piece boxes ({@code {minX, minY, minZ, maxX, maxY, maxZ}} inclusive), or {@code null} when the start
     * could not be read.
     */
    public record Reference(String structure, int startChunkX, int startChunkZ, List<int[]> pieceBoxes) {
    }

    /** The core's box: {@code {minX, minY, minZ, maxX, maxY, maxZ}} inclusive. */
    public static int[] coreBox(NetherFloorSpireShape shape) {
        return new int[] {shape.centerX() - CORE_HALF_WIDTH, shape.rootY(), shape.centerZ() - CORE_HALF_WIDTH,
                shape.centerX() + CORE_HALF_WIDTH, shape.topY(), shape.centerZ() + CORE_HALF_WIDTH};
    }

    /**
     * Why the spire must not be built, or {@code null} when nothing touches its core. {@code references} are
     * the start chunk's references to every structure other than the spire.
     */
    public static String conflict(NetherFloorSpireShape shape, List<Reference> references) {
        int startChunkX = Math.floorDiv(shape.centerX(), 16);
        int startChunkZ = Math.floorDiv(shape.centerZ(), 16);
        int[] core = coreBox(shape);
        for (Reference reference : references) {
            int distance = Math.max(Math.abs(reference.startChunkX() - startChunkX), Math.abs(reference.startChunkZ() - startChunkZ));
            if (distance > MAX_READ_START_DISTANCE) {
                return reference.structure() + " starts " + distance + " chunks away, too far to check from every spire chunk";
            }
            if (reference.pieceBoxes() == null) {
                return reference.structure() + " at chunk " + reference.startChunkX() + ", " + reference.startChunkZ()
                        + " could not be read";
            }
            for (int[] box : reference.pieceBoxes()) {
                if (intersects(box, core)) {
                    return reference.structure() + " has a piece at x " + box[0] + ".." + box[3] + ", y " + box[1] + ".."
                            + box[4] + ", z " + box[2] + ".." + box[5] + " across the spire's core";
                }
            }
        }
        return null;
    }

    /** Where a write is kept off: another structure's box, Deep Dark, bedrock or a block entity. */
    @FunctionalInterface
    public interface Blocked {
        boolean blocked(int x, int y, int z);
    }

    /** Receives one block of spire to place. */
    @FunctionalInterface
    public interface Writer {
        void write(int x, int y, int z, NetherFloorSpireShape.Material material);
    }

    /**
     * The writes for the area {@code x0..x1, y0..y1, z0..z1} (one segment within one chunk): every spire block
     * there except where {@code otherBoxes} or {@code blocked} say no, in a fixed order. Nothing when
     * {@code conflict} is not {@code null}.
     */
    public static void plan(NetherFloorSpireShape shape, String conflict, int x0, int y0, int z0, int x1, int y1, int z1,
            List<int[]> otherBoxes, Blocked blocked, Writer writer) {
        if (conflict != null) {
            return;
        }
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    NetherFloorSpireShape.Material material = shape.materialAt(x, y, z);
                    if (material == null || insideAny(otherBoxes, x, y, z) || blocked.blocked(x, y, z)) {
                        continue;
                    }
                    writer.write(x, y, z, material);
                }
            }
        }
    }

    static boolean insideAny(List<int[]> boxes, int x, int y, int z) {
        for (int[] box : boxes) {
            if (x >= box[0] && x <= box[3] && y >= box[1] && y <= box[4] && z >= box[2] && z <= box[5]) {
                return true;
            }
        }
        return false;
    }

    static boolean intersects(int[] a, int[] b) {
        return a[0] <= b[3] && a[3] >= b[0] && a[1] <= b[4] && a[4] >= b[1] && a[2] <= b[5] && a[5] >= b[2];
    }
}
