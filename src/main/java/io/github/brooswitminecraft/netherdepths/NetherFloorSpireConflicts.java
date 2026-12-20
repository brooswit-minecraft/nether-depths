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
 *   <li>A reference's start is read only when its start chunk is within {@link #maxReadStartDistance} chunks
 *       of the spire's start chunk: {@value #DECORATION_READ_RADIUS}, how far a decorating chunk can read
 *       starts, less how far the tower's own pieces (shell segments and corridors) reach from the start chunk,
 *       and never more than {@value #MAX_READ_START_DISTANCE}. So every tower chunk can read every start that
 *       is read. A reference further away cannot be read from every tower chunk, so it counts as a conflict on
 *       its own.</li>
 *   <li>The side dungeons reach further than the tower. A dungeon is kept only when every chunk it covers is
 *       within {@value #DECORATION_READ_RADIUS} chunks of every start that is read; otherwise it is left out
 *       whole ({@link #readableDungeons}), spur, doorway and all, so no chunk builds part of it. That needs only
 *       where the references start, which every spire chunk reads the same, so the result does not depend on
 *       chunk order, and the dungeon stays optional: it never rejects the tower.</li>
 * </ul>
 */
public final class NetherFloorSpireConflicts {

    /** Blocks each side of the centre column that make up the original solid spire's protected core. */
    public static final int CORE_HALF_WIDTH = 1;
    /** Furthest start chunk (chessboard distance from the spire's start chunk) that is read. */
    public static final int MAX_READ_START_DISTANCE = 7;
    /** How far (chessboard distance, in chunks) a chunk being decorated can read another structure's start. */
    public static final int DECORATION_READ_RADIUS = 8;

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
     * The furthest chunk (chessboard distance from the start chunk) any of the tower's own pieces covers: its
     * shell segments and entrance corridors, not its side dungeons.
     */
    public static int towerChunkReach(NetherFloorSpireShape shape) {
        int startChunkX = Math.floorDiv(shape.centerX(), 16);
        int startChunkZ = Math.floorDiv(shape.centerZ(), 16);
        int reach = 0;
        List<int[]> boxes = new ArrayList<>(shape.segments());
        boxes.addAll(shape.corridorBoxes());
        for (int[] box : boxes) {
            reach = Math.max(reach, chunkDistance(startChunkX, startChunkZ, box));
        }
        return reach;
    }

    /** The furthest start chunk (chessboard distance from the spire's start chunk) that is read for this spire. */
    public static int maxReadStartDistance(NetherFloorSpireShape shape) {
        return Math.min(MAX_READ_START_DISTANCE, DECORATION_READ_RADIUS - towerChunkReach(shape));
    }

    /** The furthest chessboard distance from chunk {@code (cx, cz)} to any chunk the block box covers. */
    static int chunkDistance(int cx, int cz, int[] box) {
        int x0 = Math.floorDiv(box[0], 16);
        int x1 = Math.floorDiv(box[3], 16);
        int z0 = Math.floorDiv(box[2], 16);
        int z1 = Math.floorDiv(box[5], 16);
        return Math.max(Math.max(Math.abs(cx - x0), Math.abs(cx - x1)), Math.max(Math.abs(cz - z0), Math.abs(cz - z1)));
    }

    /**
     * The spire with only the side dungeons every chunk of which can read every reference start that is read
     * (within {@link #maxReadStartDistance} of the start chunk); a dungeon with a chunk further than
     * {@value #DECORATION_READ_RADIUS} from one of those starts is left out whole. Only the references' start
     * chunks are used, never their pieces, so every chunk of the spire gets the same answer.
     */
    public static NetherFloorSpireShape readableDungeons(NetherFloorSpireShape shape, List<Reference> references) {
        NetherFloorSpireShape.Tower tower = shape.tower();
        if (tower == null || tower.dungeons().isEmpty() || references.isEmpty()) {
            return shape;
        }
        int startChunkX = Math.floorDiv(shape.centerX(), 16);
        int startChunkZ = Math.floorDiv(shape.centerZ(), 16);
        int limit = maxReadStartDistance(shape);
        List<NetherFloorSpireShape.Dungeon> kept = new ArrayList<>();
        for (NetherFloorSpireShape.Dungeon dungeon : tower.dungeons()) {
            int[] box = shape.dungeonBox(dungeon);
            boolean readable = true;
            for (Reference reference : references) {
                int distance = Math.max(Math.abs(reference.startChunkX() - startChunkX), Math.abs(reference.startChunkZ() - startChunkZ));
                if (distance <= limit && chunkDistance(reference.startChunkX(), reference.startChunkZ(), box) > DECORATION_READ_RADIUS) {
                    readable = false;
                    break;
                }
            }
            if (readable) {
                kept.add(dungeon);
            }
        }
        if (kept.size() == tower.dungeons().size()) {
            return shape;
        }
        return shape.withTower(new NetherFloorSpireShape.Tower(tower.entranceY(), tower.entranceDir(), tower.entranceEnd(),
                tower.branches(), kept));
    }

    /** What one chunk decides about the spire: why it is not built ({@code null} to build it), and what is built. */
    public record Decision(String conflict, NetherFloorSpireShape shape) {
    }

    /**
     * The decision for one chunk from the references it read ({@link Reference#pieceBoxes} {@code null} where a
     * start was out of its reach): first the dungeons it keeps ({@link #readableDungeons}), then
     * {@link #conflict} on what is left.
     */
    public static Decision decide(NetherFloorSpireShape shape, List<Reference> references) {
        NetherFloorSpireShape built = readableDungeons(shape, references);
        return new Decision(conflict(built, references), built);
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
        int limit = maxReadStartDistance(shape);
        for (Reference reference : references) {
            int distance = Math.max(Math.abs(reference.startChunkX() - startChunkX), Math.abs(reference.startChunkZ() - startChunkZ));
            if (distance > limit) {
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

    /**
     * Whether decoration leaves a block to the spire as built: every block the spire draws, its air included. No
     * feature writes there, before the spire or after it (a geode or a lake from the chunk next door, a tree, a
     * vine), so a side dungeon finds only the terrain and caves the world was carved with, and keeps every block
     * it placed. With that, what a dungeon builds depends only on the noise and the carvers, whichever chunk
     * decorates first, and a dungeon it keeps stays connected room to room. Natural cave air is still left open
     * ({@link #dungeonWrite}); only feature writes into the spire's own blocks are refused.
     */
    public static boolean reserves(NetherFloorSpireShape built, int x, int y, int z) {
        return built.materialAt(x, y, z) != null;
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
