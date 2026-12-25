package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.Box;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.CarveTops;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.SeamSampler;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayStructureFit.SolidAt;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks for the overlay fossil and ruined portal placement rules. */
class NetherFloorOverlayStructureFitTest {

    private static final int FIRST_CARVED_Y = -59;

    private static final SeamSampler FLAT = (x, z) -> -4.0;

    /** A bumpy seam between the band's bottom (-64) and top (0), with fractional heights. */
    private static final SeamSampler BUMPY = (x, z) -> {
        double s = -10.3 + 6 * Math.sin(x * 0.11) + 5 * Math.cos(z * 0.07) + (x > 20 ? -9 : 0);
        return Math.max(-64, Math.min(0, s));
    };

    @Test
    void unblendedTopIsTheCarveTopLessTheTaper() {
        CarveTops tops = CarveTops.over(0, 0, 15, 15, FLAT);
        assertEquals(-4 - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS, NetherFloorOverlayStructureFit.unblendedTop(tops, 3, 7));
    }

    @Test
    void everyRowBelowTheUnblendedTopIsWrittenWithoutBlending() {
        CarveTops tops = CarveTops.over(-20, -20, 60, 60, BUMPY);
        for (int x = -20; x <= 60; x += 3) {
            for (int z = -20; z <= 60; z += 3) {
                int top = NetherFloorOverlayStructureFit.unblendedTop(tops, x, z);
                double carveTop = tops.carveTop(x, z);
                for (int y = FIRST_CARVED_Y; y < top; y++) {
                    assertEquals(0.0, NetherFloorBoundarySmoothing.seamBlendWeight(y, carveTop),
                            "row " + y + " of column " + x + "," + z + " must hold pure Nether terrain");
                }
                if (top >= FIRST_CARVED_Y) {
                    // The rule is tight to within one row: the row above the top may already be blended.
                    assertTrue(NetherFloorBoundarySmoothing.seamBlendWeight(top + 1, carveTop) > 0.0
                            || carveTop - (top + 1.5) >= NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS - 1.0);
                }
            }
        }
    }

    @Test
    void boxesMustSitBetweenTheFirstCarvedRowAndTheUnblendedTop() {
        CarveTops tops = CarveTops.over(0, 0, 15, 15, FLAT);
        int top = NetherFloorOverlayStructureFit.unblendedTop(tops, 0, 0);
        assertTrue(NetherFloorOverlayStructureFit.insideUnblended(new Box(2, FIRST_CARVED_Y, 2, 9, top - 1, 9), tops, FIRST_CARVED_Y));
        assertFalse(NetherFloorOverlayStructureFit.insideUnblended(new Box(2, FIRST_CARVED_Y, 2, 9, top, 9), tops, FIRST_CARVED_Y));
        assertFalse(NetherFloorOverlayStructureFit.insideUnblended(new Box(2, FIRST_CARVED_Y - 1, 2, 9, top - 1, 9), tops, FIRST_CARVED_Y));
    }

    @Test
    void aLowSeamColumnUnderAnyPartOfABoxRejectsIt() {
        SeamSampler dip = (x, z) -> x >= 30 ? -30.0 : -4.0;
        CarveTops tops = CarveTops.over(0, 0, 40, 15, dip);
        Box clearOfDip = new Box(0, -50, 0, 5, -14, 5);
        Box overDip = new Box(26, -50, 0, 34, -14, 5);
        assertTrue(NetherFloorOverlayStructureFit.insideUnblended(clearOfDip, tops, FIRST_CARVED_Y));
        assertFalse(NetherFloorOverlayStructureFit.insideUnblended(overDip, tops, FIRST_CARVED_Y));
        assertFalse(NetherFloorOverlayStructureFit.everyInsideUnblended(List.of(clearOfDip, overDip), tops, FIRST_CARVED_Y));
    }

    @Test
    void fossilFloorIsTheSolidBlockUnderTheFirstAirAboveTheSeaLevel() {
        // Solid below y = 10 and between 20 and 24; air elsewhere.
        SolidAt terrain = (x, y, z) -> y < 10 || (y >= 20 && y <= 24);
        assertEquals(24, NetherFloorOverlayStructureFit.fossilFloor(0, 0, 40, 5, terrain));
        assertEquals(9, NetherFloorOverlayStructureFit.fossilFloor(0, 0, 19, 5, terrain));
        // Starting inside solid ground walks down to the next air-on-solid.
        assertEquals(9, NetherFloorOverlayStructureFit.fossilFloor(0, 0, 22, 5, terrain));
        // A floor at or below the lowest row is no floor, as at vanilla's sea level.
        assertEquals(Integer.MIN_VALUE, NetherFloorOverlayStructureFit.fossilFloor(0, 0, 19, 9, terrain));
        assertEquals(Integer.MIN_VALUE, NetherFloorOverlayStructureFit.fossilFloor(0, 0, 40, 40, terrain));
    }

    @Test
    void ruinedPortalSettlesWhereThreeCornersAreSolid() {
        int[][] corners = {{0, 0}, {9, 0}, {0, 9}, {9, 9}};
        // Three corners have ground from y = 30 down; the fourth only below y = 12.
        SolidAt terrain = (x, y, z) -> (x == 9 && z == 9) ? y < 12 : y <= 30;
        assertEquals(30, NetherFloorOverlayStructureFit.ruinedPortalY(corners, 60, 20, terrain));
        // Two solid corners are not enough.
        SolidAt twoCorners = (x, y, z) -> x == 0 ? y <= 30 : y < 12;
        assertEquals(11, NetherFloorOverlayStructureFit.ruinedPortalY(corners, 60, 5, twoCorners));
        // A start at or below the lowest row tests no row, so there is no ground contact.
        assertEquals(Integer.MIN_VALUE, NetherFloorOverlayStructureFit.ruinedPortalY(corners, 15, 20, terrain));
    }

    @Test
    void aTallCavernWithNoSupportIsRejectedNotPlacedAtTheLowestRow() {
        int[][] corners = {{0, 0}, {9, 0}, {0, 9}, {9, 9}};
        // All air from the start down to the lowest row: vanilla would fall back to the lowest row; the overlay
        // reports no ground so the caller rejects the start.
        assertEquals(Integer.MIN_VALUE, NetherFloorOverlayStructureFit.ruinedPortalY(corners, 60, 20, (x, y, z) -> false));
        // Ground only at the lowest row itself, which is not tested, is still no ground.
        assertEquals(Integer.MIN_VALUE, NetherFloorOverlayStructureFit.ruinedPortalY(corners, 60, 20, (x, y, z) -> y <= 20));
        // Ground under only two corners in a tall cavern is not enough either.
        SolidAt twoPillars = (x, y, z) -> x == 0 && y <= 40;
        assertEquals(Integer.MIN_VALUE, NetherFloorOverlayStructureFit.ruinedPortalY(corners, 60, 20, twoPillars));
        // One row of three-corner ground just above the lowest row is found.
        assertEquals(21, NetherFloorOverlayStructureFit.ruinedPortalY(corners, 60, 20, (x, y, z) -> y <= 21 && !(x == 9 && z == 9)));
    }

    @Test
    void ruinedPortalWriteBoxCoversTheSpreadAndTheDrips() {
        Box template = new Box(100, 10, 200, 106, 18, 204);
        Box writes = NetherFloorOverlayStructureFit.ruinedPortalWriteBox(template);
        int centerX = 100 + 7 / 2;
        int centerZ = 200 + 5 / 2;
        assertEquals(new Box(centerX - 13, 10 - 12, centerZ - 13, centerX + 13, 18, centerZ + 13), writes);
        Box giant = new Box(0, 0, 0, 40, 30, 40);
        Box giantWrites = NetherFloorOverlayStructureFit.ruinedPortalWriteBox(giant);
        assertEquals(0, giantWrites.minX());
        assertEquals(40, giantWrites.maxX());
        assertEquals(-12, giantWrites.minY());
    }

    @Test
    void netherHeightsMapOntoTheBandFromItsLowerEdge() {
        assertEquals(-32, NetherFloorOverlayStructureFit.bandY(32, -64.0));
        assertEquals(-64, NetherFloorOverlayStructureFit.bandY(0, -64.0));
        assertEquals(46, NetherFloorOverlayStructureFit.bandY(46, 0.0));
    }

    @Test
    void templateRootMustFitButRoofMayCrossBand() {
        var box = new NetherFloorOverlayFortressFit.Box(0, -36, 0, 10, 18, 10);
        var tops = NetherFloorOverlayFortressFit.CarveTops.over(java.util.List.of(box), (x, z) -> -10);
        assertTrue(NetherFloorOverlayStructureFit.rootedTemplate(box, tops, -59, -35, 320));
        assertFalse(NetherFloorOverlayStructureFit.insideUnblended(box, tops, -59));
        assertFalse(NetherFloorOverlayStructureFit.rootedTemplate(box, tops, -59, -10, 320));
        assertFalse(NetherFloorOverlayStructureFit.rootedTemplate(box, tops, -59, -35, 18));
        assertFalse(NetherFloorOverlayStructureFit.rootedTemplate(box, tops, -35, -35, 320));
    }
}
