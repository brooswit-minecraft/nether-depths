package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorFluidExposure.Region;
import org.junit.jupiter.api.Test;

import java.util.BitSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No-boot check of the exposed-fluid rules: plain JUnit, no Minecraft
 * runtime ({@link NetherFloorFluidExposure} imports nothing from Minecraft).
 */
class NetherFloorFluidExposureTest {

    @Test
    void fluidAboveOrBesideCarvedAirCanFlowIntoIt() {
        assertTrue(NetherFloorFluidExposure.fluidCanFlowIntoAir(0, 1, 0), "ceiling lava over carved air");
        assertTrue(NetherFloorFluidExposure.fluidCanFlowIntoAir(1, 0, 0));
        assertTrue(NetherFloorFluidExposure.fluidCanFlowIntoAir(-1, 0, 0));
        assertTrue(NetherFloorFluidExposure.fluidCanFlowIntoAir(0, 0, 1));
        assertTrue(NetherFloorFluidExposure.fluidCanFlowIntoAir(0, 0, -1));
    }

    @Test
    void fluidBelowCarvedAirOrDiagonalIsNotExposedByIt() {
        assertFalse(NetherFloorFluidExposure.fluidCanFlowIntoAir(0, -1, 0));
        assertFalse(NetherFloorFluidExposure.fluidCanFlowIntoAir(1, 1, 0));
        assertFalse(NetherFloorFluidExposure.fluidCanFlowIntoAir(0, 0, 0));
        assertFalse(NetherFloorFluidExposure.fluidCanFlowIntoAir(2, 0, 0));
    }

    @Test
    void indexRoundTripsEveryChunkCorner() {
        int[][] cases = {{0, 0, 0}, {15, 0, 15}, {0, 383, 0}, {15, 383, 15}, {7, 64, 3}};
        for (int[] c : cases) {
            int index = NetherFloorFluidExposure.index(c[0], c[1], c[2]);
            assertEquals(c[0], NetherFloorFluidExposure.relX(index));
            assertEquals(c[1], NetherFloorFluidExposure.relYFromMin(index));
            assertEquals(c[2], NetherFloorFluidExposure.relZ(index));
        }
    }

    @Test
    void carvedAirSetHoldsAWholeChunk() {
        BitSet set = NetherFloorFluidExposure.newCarvedAirSet(384);
        int last = NetherFloorFluidExposure.index(15, 383, 15);
        set.set(last);
        assertEquals(384 * 256 - 1, last);
        assertTrue(set.get(last));
        assertEquals(last, set.nextSetBit(0));
    }

    @Test
    void regionSeparatesOverworldFluidsFromCarvedTerrain() {
        assertEquals(Region.ABOVE_SEAM, NetherFloorFluidExposure.region(-10, -10, false));
        assertEquals(Region.ABOVE_SEAM, NetherFloorFluidExposure.region(-5, -10, true));
        assertEquals(Region.DEEP_DARK_CELL, NetherFloorFluidExposure.region(-30, -10, true));
        assertEquals(Region.CARVED, NetherFloorFluidExposure.region(-30, -10, false));
    }

    @Test
    void overlayCarvedRegionIsBetweenFirstLayerAndSeamOutsideDeepDark() {
        assertTrue(NetherFloorFluidExposure.isOverlayCarvedRegion(-63, -63, -10, false));
        assertTrue(NetherFloorFluidExposure.isOverlayCarvedRegion(-11, -63, -10, false));
        assertFalse(NetherFloorFluidExposure.isOverlayCarvedRegion(-10, -63, -10, false), "the seam itself is not carved");
        assertFalse(NetherFloorFluidExposure.isOverlayCarvedRegion(-64, -63, -10, false), "bedrock floor is not carved");
        assertFalse(NetherFloorFluidExposure.isOverlayCarvedRegion(-30, -63, -10, true), "Deep Dark cells are preserved");
    }

    @Test
    void onlyAirWrittenOverSolidOpensAFace() {
        assertTrue(NetherFloorFluidExposure.newlyOpened(false, true), "stone carved to air");
        assertFalse(NetherFloorFluidExposure.newlyOpened(true, true), "air written over existing cave air");
        assertFalse(NetherFloorFluidExposure.newlyOpened(false, false), "netherrack written over stone");
        assertFalse(NetherFloorFluidExposure.newlyOpened(true, false), "netherrack written into a cave");
    }

    @Test
    void perimeterIndexCoversEveryEdgeColumnOnceAndRoundTrips() {
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                int perimeter = NetherFloorFluidExposure.perimeterIndex(x, z);
                boolean edge = x == 0 || x == 15 || z == 0 || z == 15;
                if (!edge) {
                    assertEquals(-1, perimeter, "inner column " + x + "," + z);
                    continue;
                }
                assertTrue(perimeter >= 0 && perimeter < NetherFloorFluidExposure.PERIMETER_COLUMNS);
                assertTrue(seen.add(perimeter), "duplicate index for " + x + "," + z);
                assertEquals(x, NetherFloorFluidExposure.perimeterRelX(perimeter));
                assertEquals(z, NetherFloorFluidExposure.perimeterRelZ(perimeter));
            }
        }
        assertEquals(NetherFloorFluidExposure.PERIMETER_COLUMNS, seen.size());
        assertEquals(0, NetherFloorFluidExposure.perimeterIndex(0, 0));
        assertEquals(31, NetherFloorFluidExposure.perimeterIndex(15, 15));
    }

    @Test
    void edgeIndexIsUniquePerColumnAndHeight() {
        int height = 384;
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (int perimeter = 0; perimeter < NetherFloorFluidExposure.PERIMETER_COLUMNS; perimeter++) {
            for (int relY = 0; relY < height; relY += 7) {
                int bit = NetherFloorFluidExposure.edgeIndex(perimeter, relY, height);
                assertTrue(seen.add(bit));
                assertEquals(perimeter, bit / height);
                assertEquals(relY, bit % height);
            }
        }
    }

    /**
     * An east-edge column where the carve wrote air at two heights: one over an existing cave (already air) and
     * one over stone. Only the stone one goes into the edge mask, so only the fluid across that face is woken.
     */
    @Test
    void existingAirEdgeNextToNewlyCarvedEdgeMarksOnlyTheNewOne() {
        int height = 384;
        int perimeter = NetherFloorFluidExposure.perimeterIndex(15, 7);
        boolean[] originalWasAir = {true, false};
        int[] relY = {40, 41};
        BitSet mask = new BitSet();
        for (int i = 0; i < 2; i++) {
            if (NetherFloorFluidExposure.newlyOpened(originalWasAir[i], true)) {
                mask.set(NetherFloorFluidExposure.edgeIndex(perimeter, relY[i], height));
            }
        }
        assertFalse(mask.get(NetherFloorFluidExposure.edgeIndex(perimeter, 40, height)), "existing cave air");
        assertTrue(mask.get(NetherFloorFluidExposure.edgeIndex(perimeter, 41, height)), "newly carved air");
        assertEquals(1, mask.cardinality());
    }
}
