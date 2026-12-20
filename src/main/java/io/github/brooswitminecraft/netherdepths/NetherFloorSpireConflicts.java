package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure rules that keep a Nether Spire's body and its walking route unbroken while it still never cuts into
 * another structure.
 *
 * <p>The spire skips every write inside another structure's piece box. Skipping is fine on the flanks (it
 * leaves a notch or a tunnel, and the body stays joined around it), but a box across the spire's protected
 * boxes ({@link NetherFloorSpireShape#protectedBoxes}: the tower's newel, stair and walkway, five columns
 * square from root to top, and its entrance corridor; for the original solid spire the 3x3 core)
 * would cut the body or the route. So a spire whose protected boxes any other structure's piece box touches is
 * rejected as a whole: no chunk writes a single block of it.
 *
 * <p>The decision has to come out the same in every chunk the spire spans, whichever generates first. It
 * only reads data every one of those chunks can read:
 * <ul>
 *   <li>Every protected box lies in the spire's start chunk or a chunk next to it (the core is inside the start
 *       chunk, whose centre is the centre column, and the corridors reach at most
 *       {@link NetherFloorSpireShape#MAX_REACH} blocks out). Any structure whose box touches a protected box has
 *       a reference in a chunk the box overlaps, so the references of those chunks are read.</li>
 *   <li>While any spire chunk decorates, the start chunk next to it is at least carved, so it has generated
 *       its noise, which needed every chunk next to it to have its biomes, so those chunks' references are
 *       complete. A chunk next to the start chunk can be two chunks from the one decorating, where a world-gen
 *       region only serves chunks at their structure-starts status, so the piece reads them at that status
 *       (the references are there all the same) and checks the chunk got past its references step.</li>
 *   <li>A reference's start is read only when its start chunk is within {@link #MAX_READ_START_DISTANCE}
 *       chunks of the spire's start chunk, so within eight of any spire chunk, which is how far decoration
 *       can read starts. A reference further away cannot be read from every spire chunk, so it counts as a
 *       conflict on its own.</li>
 * </ul>
 */
public final class NetherFloorSpireConflicts {

    /** Blocks each side of the centre column that make up the original solid spire's protected core. */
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

    /** The original solid spire's core box: {@code {minX, minY, minZ, maxX, maxY, maxZ}} inclusive. */
    public static int[] coreBox(NetherFloorSpireShape shape) {
        return new int[] {shape.centerX() - CORE_HALF_WIDTH, shape.rootY(), shape.centerZ() - CORE_HALF_WIDTH,
                shape.centerX() + CORE_HALF_WIDTH, shape.topY(), shape.centerZ() + CORE_HALF_WIDTH};
    }

    /**
     * The chunks whose references must be read: every chunk a protected box overlaps, as {@code {x, z}}.
     */
    public static List<int[]> referenceChunks(NetherFloorSpireShape shape) {
        List<int[]> chunks = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (int[] box : shape.protectedBoxes()) {
            for (int cx = Math.floorDiv(box[0], 16); cx <= Math.floorDiv(box[3], 16); cx++) {
                for (int cz = Math.floorDiv(box[2], 16); cz <= Math.floorDiv(box[5], 16); cz++) {
                    if (seen.add(((long) cx << 32) ^ (cz & 0xFFFFFFFFL))) {
                        chunks.add(new int[] {cx, cz});
                    }
                }
            }
        }
        return chunks;
    }

    /**
     * Why the spire must not be built, or {@code null} when nothing touches its protected boxes.
     * {@code references} are the references to every structure other than the spire held by the chunks
     * {@link #referenceChunks} names.
     */
    public static String conflict(NetherFloorSpireShape shape, List<Reference> references) {
        int startChunkX = Math.floorDiv(shape.centerX(), 16);
        int startChunkZ = Math.floorDiv(shape.centerZ(), 16);
        for (int[] chunk : referenceChunks(shape)) {
            if (Math.max(Math.abs(chunk[0] - startChunkX), Math.abs(chunk[1] - startChunkZ)) > 1) {
                return "a protected box reaches chunk " + chunk[0] + ", " + chunk[1] + ", more than one chunk from the start chunk";
            }
        }
        List<int[]> core = shape.protectedBoxes();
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
                for (int[] guarded : core) {
                    if (intersects(box, guarded)) {
                        return reference.structure() + " has a piece at x " + box[0] + ".." + box[3] + ", y " + box[1] + ".."
                                + box[4] + ", z " + box[2] + ".." + box[5] + " across the spire's core or route";
                    }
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
        plan(shape, conflict, null, -1, x0, y0, z0, x1, y1, z1, otherBoxes, blocked, writer);
    }

    /** What the world holds at a block before the spire writes it. */
    public enum Natural {
        /** Air, or something air-like a player walks through (a plant, snow layer...), with no fluid. */
        OPEN,
        /** Water, lava or any other fluid. */
        FLUID,
        /** Anything else: terrain. */
        SOLID
    }

    /** Reads what the world holds at a block. */
    @FunctionalInterface
    public interface NaturalBlocks {
        Natural at(int x, int y, int z);
    }

    /**
     * As {@link #plan(NetherFloorSpireShape, String, int, int, int, int, int, int, List, Blocked, Writer)}, but
     * only the blocks piece {@code owner} of {@code boxes} owns ({@link NetherFloorSpireShape#owner}), so a
     * block two piece boxes share is written once; {@code boxes == null} writes every block.
     */
    public static void plan(NetherFloorSpireShape shape, String conflict, List<int[]> boxes, int owner,
            int x0, int y0, int z0, int x1, int y1, int z1, List<int[]> otherBoxes, Blocked blocked, Writer writer) {
        plan(shape, conflict, boxes, owner, x0, y0, z0, x1, y1, z1, otherBoxes, blocked, null, writer);
    }

    /**
     * As above, and where {@code natural} is given, the side dungeons' blocks outside the tower's outline
     * ({@link NetherFloorSpireShape#dungeonOutside}) only replace solid terrain: their air is carved only where
     * the world is {@link Natural#SOLID} (a fluid stays, open air needs nothing), and their floor, wall and
     * ceiling blocks are never placed where the world is {@link Natural#OPEN}, so a cave, the band's open air or
     * the open surface a dungeon meets stays open as a way in. The world block of a dungeon cell is never one the
     * spire wrote (dungeon cells are nobody else's), so the answer is the same whatever order chunks run in.
     */
    public static void plan(NetherFloorSpireShape shape, String conflict, List<int[]> boxes, int owner,
            int x0, int y0, int z0, int x1, int y1, int z1, List<int[]> otherBoxes, Blocked blocked, NaturalBlocks natural,
            Writer writer) {
        if (conflict != null) {
            return;
        }
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    if (boxes != null && NetherFloorSpireShape.owner(boxes, x, y, z) != owner) {
                        continue;
                    }
                    NetherFloorSpireShape.Material material = shape.materialAt(x, y, z);
                    if (material == null || insideAny(otherBoxes, x, y, z) || blocked.blocked(x, y, z)) {
                        continue;
                    }
                    if (natural != null) {
                        material = dungeonWrite(shape, natural, x, y, z, material);
                        if (material == null) {
                            continue;
                        }
                    }
                    writer.write(x, y, z, material);
                }
            }
        }
    }

    /**
     * What a side dungeon writes here outside the shell, or {@code null} to write nothing; blocks no dungeon draws
     * outside the shell are written as they are. Natural air (or a plant) is never written into, so a cave, the
     * band or the open Overworld the dungeon meets stays an opening. Solid terrain takes the dungeon's block. A
     * fluid takes the dungeon's floor, wall or ceiling block, and where the dungeon wants air it is sealed with
     * blackstone rather than opened, so no fluid ever stands in or next to the dungeon's carved air. The answer
     * depends only on this block, so it is the same whichever chunk decorates first.
     */
    public static NetherFloorSpireShape.Material dungeonWrite(NetherFloorSpireShape shape, NaturalBlocks natural, int x, int y,
            int z, NetherFloorSpireShape.Material material) {
        if (!shape.dungeonOutside(x, y, z)) {
            return material;
        }
        return switch (natural.at(x, y, z)) {
            case OPEN -> null;
            case FLUID -> material == NetherFloorSpireShape.Material.AIR ? NetherFloorSpireShape.Material.BLACKSTONE : material;
            case SOLID -> material;
        };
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
