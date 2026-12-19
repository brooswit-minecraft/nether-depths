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
}
