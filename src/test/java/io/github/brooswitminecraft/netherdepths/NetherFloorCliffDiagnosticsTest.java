package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorCliffDiagnostics.Cause;
import io.github.brooswitminecraft.netherdepths.NetherFloorCliffDiagnostics.Example;
import io.github.brooswitminecraft.netherdepths.NetherFloorCliffDiagnostics.Tally;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No-boot check of the cliff classifier behind {@code /netherdepths cliffs}:
 * plain JUnit, no Minecraft runtime (the classifier imports nothing from
 * Minecraft, for exactly this reason).
 */
class NetherFloorCliffDiagnosticsTest {

    @Test
    void deepDarkMismatchIsAPreservedCellWall() {
        assertEquals(Cause.DEEP_DARK_CELL, NetherFloorCliffDiagnostics.classify(true, false, -50, -30, -10, -10));
        assertEquals(Cause.DEEP_DARK_CELL, NetherFloorCliffDiagnostics.classify(false, true, -50, -30, -10, -10));
    }

    @Test
    void deepDarkMismatchWinsEvenWhenTheWallReachesTheSeam() {
        assertEquals(Cause.DEEP_DARK_CELL, NetherFloorCliffDiagnostics.classify(true, false, -50, -9, -10, -10));
    }

    @Test
    void wallReachingTheLowerSeamIsASeamWall() {
        assertEquals(Cause.SEAM, NetherFloorCliffDiagnostics.classify(false, false, -40, -12, -10, -10));
        assertEquals(Cause.SEAM, NetherFloorCliffDiagnostics.classify(false, false, -40, -21, -20, -4));
    }

    @Test
    void wallWellBelowTheSeamBetweenCarvedCellsIsThresholding() {
        assertEquals(Cause.THRESHOLD, NetherFloorCliffDiagnostics.classify(false, false, -50, -30, -10, -10));
    }

    @Test
    void wallStartingAtOrAboveBothSeamsIsNotTheOverlays() {
        assertEquals(Cause.ABOVE_SEAM, NetherFloorCliffDiagnostics.classify(false, false, -10, 5, -10, -12));
        assertEquals(Cause.ABOVE_SEAM, NetherFloorCliffDiagnostics.classify(true, false, 0, 20, -10, -12));
    }

    @Test
    void wallInsideOneDeepDarkRegionIsOriginalTerrain() {
        assertEquals(Cause.ABOVE_SEAM, NetherFloorCliffDiagnostics.classify(true, true, -50, -30, -10, -10));
    }

    @Test
    void quartAlignmentMatchesBiomeCellFaces() {
        assertTrue(NetherFloorCliffDiagnostics.isQuartAligned(3));
        assertTrue(NetherFloorCliffDiagnostics.isQuartAligned(-1));
        assertTrue(NetherFloorCliffDiagnostics.isQuartAligned(-5));
        assertFalse(NetherFloorCliffDiagnostics.isQuartAligned(0));
        assertFalse(NetherFloorCliffDiagnostics.isQuartAligned(4));
        assertFalse(NetherFloorCliffDiagnostics.isQuartAligned(-4));
    }

    @Test
    void tallyCountsWallsBlocksAlignmentAndKeepsTallestExamples() {
        Tally tally = new Tally();
        tally.add(Cause.DEEP_DARK_CELL, new Example(3, 0, -50, -47, 'x'), true);
        tally.add(Cause.DEEP_DARK_CELL, new Example(7, 0, -50, -31, 'x'), true);
        tally.add(Cause.DEEP_DARK_CELL, new Example(9, 0, -50, -41, 'z'), false);
        tally.add(Cause.DEEP_DARK_CELL, new Example(11, 0, -50, -45, 'x'), true);

        assertEquals(4, tally.walls(Cause.DEEP_DARK_CELL));
        assertEquals(4 + 20 + 10 + 6, tally.faceBlocks(Cause.DEEP_DARK_CELL));
        assertEquals(3, tally.alignedWalls(Cause.DEEP_DARK_CELL));
        assertEquals(75, tally.alignedPercent(Cause.DEEP_DARK_CELL));
        assertEquals(-1, tally.alignedPercent(Cause.THRESHOLD));
        assertEquals(3, tally.examples(Cause.DEEP_DARK_CELL).size());
        assertEquals(20, tally.examples(Cause.DEEP_DARK_CELL).get(0).height());
        assertEquals(6, tally.examples(Cause.DEEP_DARK_CELL).get(2).height());
    }

    @Test
    void smallDeepDarkCellInATallWallOnlyClaimsItsOwnRows() {
        // A 40-block solid/air wall, carved normally except one 4-block preserved cell on the solid side.
        int bottom = -50;
        int top = -11;
        boolean[] solidDeepDark = new boolean[40];
        boolean[] airDeepDark = new boolean[40];
        for (int i = 8; i < 12; i++) {
            solidDeepDark[i] = true;
        }
        java.util.List<NetherFloorCliffDiagnostics.Segment> segments =
                NetherFloorCliffDiagnostics.split(solidDeepDark, airDeepDark, bottom, top, -5, -5);
        assertEquals(java.util.List.of(
                new NetherFloorCliffDiagnostics.Segment(NetherFloorCliffDiagnostics.Cause.THRESHOLD, -50, -43),
                new NetherFloorCliffDiagnostics.Segment(NetherFloorCliffDiagnostics.Cause.DEEP_DARK_CELL, -42, -39),
                new NetherFloorCliffDiagnostics.Segment(NetherFloorCliffDiagnostics.Cause.THRESHOLD, -38, -11)), segments);

        NetherFloorCliffDiagnostics.Tally tally = new NetherFloorCliffDiagnostics.Tally();
        tally.addSplit(segments, new NetherFloorCliffDiagnostics.Example(0, 0, bottom, top, 'x'), true);
        assertEquals(4, tally.faceBlocks(NetherFloorCliffDiagnostics.Cause.DEEP_DARK_CELL));
        assertEquals(36, tally.faceBlocks(NetherFloorCliffDiagnostics.Cause.THRESHOLD));
        assertEquals(1, tally.walls(NetherFloorCliffDiagnostics.Cause.THRESHOLD));
        assertEquals(0, tally.walls(NetherFloorCliffDiagnostics.Cause.DEEP_DARK_CELL));
        assertEquals(1, tally.mixedWalls());
        assertEquals(40, tally.mixedFaceBlocks());
    }

    @Test
    void wallThatIsAllOneCauseIsNotMixed() {
        boolean[] solid = new boolean[12];
        boolean[] air = new boolean[12];
        java.util.Arrays.fill(solid, true);
        java.util.List<NetherFloorCliffDiagnostics.Segment> segments =
                NetherFloorCliffDiagnostics.split(solid, air, -40, -29, 0, 0);
        assertEquals(1, segments.size());
        assertEquals(NetherFloorCliffDiagnostics.Cause.DEEP_DARK_CELL, segments.get(0).cause());
        NetherFloorCliffDiagnostics.Tally tally = new NetherFloorCliffDiagnostics.Tally();
        tally.addSplit(segments, new NetherFloorCliffDiagnostics.Example(0, 0, -40, -29, 'z'), true);
        assertEquals(0, tally.mixedWalls());
        assertEquals(12, tally.faceBlocks(NetherFloorCliffDiagnostics.Cause.DEEP_DARK_CELL));
    }
}
