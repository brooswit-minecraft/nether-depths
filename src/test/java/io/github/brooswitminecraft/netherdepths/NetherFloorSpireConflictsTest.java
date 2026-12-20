package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No-boot checks that a Nether Spire is either built with an unbroken body or not built at all when another
 * structure overlaps it. Each case runs the spire's own write plan chunk by chunk, the way generation does,
 * and measures the blocks actually handed to the writer, not the shape.
 */
class NetherFloorSpireConflictsTest {

    private static final int START_CHUNK_X = 40;
    private static final int START_CHUNK_Z = -12;
    private static final int CX = START_CHUNK_X * 16 + 8;
    private static final int CZ = START_CHUNK_Z * 16 + 8;
    private static final NetherFloorSpireShape SPIRE = new NetherFloorSpireShape(CX, CZ, -59, 70, 170, 123456789L);

    /** A mineshaft-like corridor box (3 wide, 5 tall, 61 long) at height {@code y} with its middle at z offset {@code dz}. */
    private static int[] corridor(int y, int dz) {
        return new int[] {CX - 30, y, CZ + dz - 1, CX + 30, y + 4, CZ + dz + 1};
    }

    private static NetherFloorSpireConflicts.Reference mineshaft(int[]... boxes) {
        return new NetherFloorSpireConflicts.Reference("minecraft:mineshaft", START_CHUNK_X + 2, START_CHUNK_Z, List.of(boxes));
    }

    private static long key(int x, int y, int z) {
        return ((long) (x - CX + 512) << 40) | ((long) (y + 2048) << 20) | (long) (z - CZ + 512);
    }

    /** Runs every segment's plan in every chunk of the 3x3 around the start chunk, in {@code order}, as generation does. */
    private static Set<Long> generate(List<NetherFloorSpireConflicts.Reference> references, List<int[]> chunkOrder,
            List<long[]> writesInsideBoxes) {
        String conflict = NetherFloorSpireConflicts.conflict(SPIRE, references);
        Set<Long> written = new HashSet<>();
        for (int[] chunk : chunkOrder) {
            int minX = chunk[0] * 16;
            int minZ = chunk[1] * 16;
            for (int[] segment : SPIRE.segments()) {
                int x0 = Math.max(segment[0], minX);
                int x1 = Math.min(segment[3], minX + 15);
                int z0 = Math.max(segment[2], minZ);
                int z1 = Math.min(segment[5], minZ + 15);
                if (x0 > x1 || z0 > z1) {
                    continue;
                }
                int[] area = {x0, segment[1], z0, x1, segment[4], z1};
                // Like otherStructureBoxes: this chunk only sees boxes of structures referencing it that overlap the area.
                List<int[]> others = new ArrayList<>();
                for (NetherFloorSpireConflicts.Reference reference : references) {
                    if (reference.pieceBoxes() == null) {
                        continue;
                    }
                    for (int[] box : reference.pieceBoxes()) {
                        if (NetherFloorSpireConflicts.intersects(box, area)) {
                            others.add(box);
                        }
                    }
                }
                NetherFloorSpireConflicts.plan(SPIRE, conflict, x0, segment[1], z0, x1, segment[4], z1, others,
                        (x, y, z) -> false,
                        (x, y, z, material) -> {
                            written.add(key(x, y, z));
                            for (NetherFloorSpireConflicts.Reference reference : references) {
                                for (int[] box : reference.pieceBoxes()) {
                                    if (NetherFloorSpireConflicts.insideAny(List.of(box), x, y, z)) {
                                        writesInsideBoxes.add(new long[] {x, y, z});
                                    }
                                }
                            }
                        });
            }
        }
        return written;
    }

    private static List<int[]> chunks() {
        List<int[]> order = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                order.add(new int[] {START_CHUNK_X + dx, START_CHUNK_Z + dz});
            }
        }
        return order;
    }

    /** Whether the written blocks join the root of the centre column to its top by face-adjacent steps. */
    private static boolean unbroken(Set<Long> written) {
        long start = key(CX, SPIRE.rootY(), CZ);
        long goal = key(CX, SPIRE.topY(), CZ);
        if (!written.contains(start) || !written.contains(goal)) {
            return false;
        }
        Set<Long> seen = new HashSet<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[] {CX, SPIRE.rootY(), CZ});
        seen.add(start);
        int[][] steps = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        while (!queue.isEmpty()) {
            int[] p = queue.poll();
            for (int[] s : steps) {
                long k = key(p[0] + s[0], p[1] + s[1], p[2] + s[2]);
                if (written.contains(k) && seen.add(k)) {
                    if (k == goal) {
                        return true;
                    }
                    queue.add(new int[] {p[0] + s[0], p[1] + s[1], p[2] + s[2]});
                }
            }
        }
        return false;
    }

    @Test
    void aCorridorAcrossTheCoreRejectsTheWholeSpireInEveryChunk() {
        List<NetherFloorSpireConflicts.Reference> refs = List.of(mineshaft(corridor(20, 0)));
        assertNotNull(NetherFloorSpireConflicts.conflict(SPIRE, refs));
        List<int[]> order = chunks();
        for (int run = 0; run < 3; run++) {
            Collections.rotate(order, 4);
            assertEquals(0, generate(refs, order, new ArrayList<>()).size(), "no chunk writes any spire block");
        }
    }

    @Test
    void aCorridorThroughTheFlankLeavesANotchAndAnUnbrokenBody() {
        int[] flank = corridor(20, 6);
        List<NetherFloorSpireConflicts.Reference> refs = List.of(mineshaft(flank));
        assertNull(NetherFloorSpireConflicts.conflict(SPIRE, refs));
        List<long[]> inside = new ArrayList<>();
        Set<Long> written = generate(refs, chunks(), inside);
        assertTrue(inside.isEmpty(), "the spire never writes inside the other structure's box");
        int notch = 0;
        for (int x = flank[0]; x <= flank[3]; x++) {
            for (int y = flank[1]; y <= flank[4]; y++) {
                for (int z = flank[2]; z <= flank[5]; z++) {
                    if (SPIRE.materialAt(x, y, z) != null) {
                        notch++;
                    }
                }
            }
        }
        assertTrue(notch > 0, "the corridor really does cross the spire's body");
        assertTrue(unbroken(written), "placed blocks join root to top");
    }

    @Test
    void theOutcomeDoesNotDependOnWhichChunkGeneratesFirst() {
        List<NetherFloorSpireConflicts.Reference> refs = List.of(mineshaft(corridor(20, 6), corridor(90, -7)));
        List<int[]> order = chunks();
        Set<Long> first = generate(refs, order, new ArrayList<>());
        Collections.reverse(order);
        assertEquals(first, generate(refs, order, new ArrayList<>()));
        Collections.rotate(order, 5);
        assertEquals(first, generate(refs, order, new ArrayList<>()));
    }

    @Test
    void aStartTooFarToReadFromEverySpireChunkOrAnUnreadableStartRejects() {
        NetherFloorSpireConflicts.Reference far = new NetherFloorSpireConflicts.Reference("minecraft:trial_chambers",
                START_CHUNK_X - 8, START_CHUNK_Z + 3, List.of());
        assertNotNull(NetherFloorSpireConflicts.conflict(SPIRE, List.of(far)));
        assertEquals(0, generate(List.of(far), chunks(), new ArrayList<>()).size());
        NetherFloorSpireConflicts.Reference nearUnread = new NetherFloorSpireConflicts.Reference("minecraft:mineshaft",
                START_CHUNK_X + 7, START_CHUNK_Z - 7, null);
        assertNotNull(NetherFloorSpireConflicts.conflict(SPIRE, List.of(nearUnread)));
        NetherFloorSpireConflicts.Reference nearEmpty = new NetherFloorSpireConflicts.Reference("minecraft:mineshaft",
                START_CHUNK_X + 7, START_CHUNK_Z - 7, List.of());
        assertNull(NetherFloorSpireConflicts.conflict(SPIRE, List.of(nearEmpty)));
    }

    @Test
    void withNothingElseAroundEverySpireBlockIsPlacedAndJoined() {
        Set<Long> written = generate(List.of(), chunks(), new ArrayList<>());
        int expected = 0;
        for (int[] segment : SPIRE.segments()) {
            for (int x = segment[0]; x <= segment[3]; x++) {
                for (int y = segment[1]; y <= segment[4]; y++) {
                    for (int z = segment[2]; z <= segment[5]; z++) {
                        if (SPIRE.materialAt(x, y, z) != null) {
                            expected++;
                        }
                    }
                }
            }
        }
        assertEquals(expected, written.size());
        assertTrue(unbroken(written));
    }

    @Test
    void everySpireStaysWithinOneChunkOfItsStartChunkAndItsCoreInsideIt() {
        for (long seed = 0; seed < 2000; seed++) {
            NetherFloorSpireShape shape = new NetherFloorSpireShape(CX, CZ, -59, 70, 319, seed * 0x9E3779B97F4A7C15L);
            for (int[] box : shape.segments()) {
                assertTrue(Math.floorDiv(box[0], 16) >= START_CHUNK_X - 1 && Math.floorDiv(box[3], 16) <= START_CHUNK_X + 1, "seed " + seed);
                assertTrue(Math.floorDiv(box[2], 16) >= START_CHUNK_Z - 1 && Math.floorDiv(box[5], 16) <= START_CHUNK_Z + 1, "seed " + seed);
            }
            int[] core = NetherFloorSpireConflicts.coreBox(shape);
            assertEquals(START_CHUNK_X, Math.floorDiv(core[0], 16));
            assertEquals(START_CHUNK_X, Math.floorDiv(core[3], 16));
            assertEquals(START_CHUNK_Z, Math.floorDiv(core[2], 16));
            assertEquals(START_CHUNK_Z, Math.floorDiv(core[5], 16));
            assertFalse(shape.materialAt(CX, shape.rootY(), CZ) == null);
        }
    }
}
