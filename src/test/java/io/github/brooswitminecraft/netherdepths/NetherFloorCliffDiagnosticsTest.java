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
}
