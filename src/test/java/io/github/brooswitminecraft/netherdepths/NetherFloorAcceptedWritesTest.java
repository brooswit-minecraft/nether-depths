package io.github.brooswitminecraft.netherdepths;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import org.junit.jupiter.api.Test;

class NetherFloorAcceptedWritesTest {

    private static final int MIN_Y = -64;
    private static final int HEIGHT = 384;

    /** A stand-in for the level: only the method name and the boolean result matter to the proxy. */
    interface Level {
        boolean setBlock(int[] pos, String state, int flags);

        String name();
    }

    /** Accepts a write inside chunk x 0..15 and refuses one outside it, like a generation region's edge. */
    static final class RegionEdge implements Level {
        final List<int[]> placed = new ArrayList<>();

        @Override
        public boolean setBlock(int[] pos, String state, int flags) {
            if (state.equals("boom")) {
                throw new IllegalStateException("delegate failure");
            }
            if (pos[0] < 0 || pos[0] > 15) {
                return false;
            }
            placed.add(pos);
            return true;
        }

        @Override
        public String name() {
            return "region";
        }
    }

    private static Level recording(Level level, BitSet mask) {
        return NetherFloorAcceptedWrites.reportingAccepted(Level.class, level, "setBlock", args -> {
            int[] pos = (int[]) args[0];
            NetherFloorAcceptedWrites.mark(mask, MIN_Y, HEIGHT, pos[0], pos[1], pos[2]);
        });
    }

    @Test
    void anAcceptedWriteIsMarkedAndKeepsItsResult() {
        BitSet mask = new BitSet();
        RegionEdge region = new RegionEdge();
        Level level = recording(region, mask);

        assertTrue(level.setBlock(new int[] {3, -40, 9}, "nether_bricks", 2));

        assertEquals(1, region.placed.size());
        assertTrue(NetherFloorAcceptedWrites.marked(mask, MIN_Y, 3, -40, 9));
        assertEquals(1, mask.cardinality());
    }

    @Test
    void aRefusedWriteIsNotMarkedAndStillReturnsFalse() {
        BitSet mask = new BitSet();
        RegionEdge region = new RegionEdge();
        Level level = recording(region, mask);

        // x 16 is the next chunk over; the region refuses it. Its local column (0) must stay unmarked.
        assertFalse(level.setBlock(new int[] {16, -40, 9}, "nether_bricks", 2));

        assertEquals(0, region.placed.size());
        assertFalse(NetherFloorAcceptedWrites.marked(mask, MIN_Y, 16, -40, 9));
        assertFalse(NetherFloorAcceptedWrites.marked(mask, MIN_Y, 0, -40, 9));
        assertEquals(0, mask.cardinality());
    }

    @Test
    void aMixOfAcceptedAndRefusedWritesMarksOnlyTheAcceptedOnes() {
        BitSet mask = new BitSet();
        Level level = recording(new RegionEdge(), mask);

        assertTrue(level.setBlock(new int[] {0, -59, 0}, "nether_brick_fence", 2));
        assertFalse(level.setBlock(new int[] {-1, -59, 0}, "nether_brick_fence", 2));
        assertTrue(level.setBlock(new int[] {15, -30, 15}, "air", 2));
        assertFalse(level.setBlock(new int[] {31, -30, 15}, "air", 2));

        assertTrue(NetherFloorAcceptedWrites.marked(mask, MIN_Y, 0, -59, 0));
        assertTrue(NetherFloorAcceptedWrites.marked(mask, MIN_Y, 15, -30, 15));
        assertEquals(2, mask.cardinality());
    }

    @Test
    void aThrowingWriteRethrowsTheDelegatesOwnExceptionAndMarksNothing() {
        BitSet mask = new BitSet();
        Level level = recording(new RegionEdge(), mask);

        IllegalStateException thrown = assertThrows(IllegalStateException.class,
                () -> level.setBlock(new int[] {3, -40, 9}, "boom", 2));

        assertEquals("delegate failure", thrown.getMessage());
        assertEquals(0, mask.cardinality());
    }

    @Test
    void otherMethodsForwardUnchangedAndAreNotReported() {
        BitSet mask = new BitSet();
        RegionEdge region = new RegionEdge();
        Level level = recording(region, mask);

        assertSame("region", level.name());
        assertEquals(0, mask.cardinality());
    }

    @Test
    void rowsOutsideTheChunkAreIgnored() {
        BitSet mask = new BitSet();
        NetherFloorAcceptedWrites.mark(mask, MIN_Y, HEIGHT, 1, MIN_Y - 1, 1);
        NetherFloorAcceptedWrites.mark(mask, MIN_Y, HEIGHT, 1, MIN_Y + HEIGHT, 1);
        assertEquals(0, mask.cardinality());
        assertFalse(NetherFloorAcceptedWrites.marked(null, MIN_Y, 1, 0, 1));
    }
}
