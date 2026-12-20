package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.Box;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressPortal.Choice;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressPortal.Kind;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressRoute.Cell;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressRoute.Route;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayPortalFrameFit.Layout;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks that a fortress frame on an outside landing is only taken with a walkable route to it. */
class NetherFloorOverlayFortressRouteTest {

    /** A bridge crossing start piece, 19 by 10 by 19: walkway floor at Y -226, feet at -225. */
    private static final Box START = new Box(100, -230, 200, 118, -221, 218);
    private static final int FLOOR = -226;
    private static final int FEET = -225;
    /**
     * A frame along Z west of the crossing, its pocket floor level with the walkway: write box x 85..91, z 206..213,
     * pocket x 86..90, z 207..212. The crossing's west arm end (x 100, z 208..210) faces it across x 92..99.
     */
    private static final Layout WEST = new Layout(88, FLOOR, 208, false);

    /** Terrain from carved boxes over solid rock: later boxes win. */
    private static final class Rock implements NetherFloorOverlayFortressRoute.Terrain {
        private final List<Box> boxes = new ArrayList<>();
        private final List<Cell> kinds = new ArrayList<>();
        private final Cell background;

        Rock(Cell background) {
            this.background = background;
        }

        Rock with(Cell kind, int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
            boxes.add(new Box(minX, minY, minZ, maxX, maxY, maxZ));
            kinds.add(kind);
            return this;
        }

        @Override
        public Cell at(int x, int y, int z) {
            for (int i = boxes.size() - 1; i >= 0; i--) {
                if (NetherFloorOverlayFortressRoute.contains(boxes.get(i), x, y, z)) {
                    return kinds.get(i);
                }
            }
            return background;
        }
    }

    /** Solid rock with a two-high tunnel from the crossing's west arm end to the frame, and a cave around the pocket. */
    private static Rock connected() {
        return new Rock(Cell.SOLID)
                .with(Cell.AIR, 86, FEET, 207, 90, FEET + 4, 212)
                .with(Cell.AIR, 91, FEET, 208, 99, FEET + 1, 210);
    }

    private static Optional<Route> route(Layout landing, NetherFloorOverlayFortressRoute.Terrain terrain) {
        return NetherFloorOverlayFortressRoute.find(List.of(START), START, landing, false, terrain);
    }

    @Test
    void theCrossingModelHasTheWalkwayTheRailingAndOpenCorners() {
        assertEquals(FEET, NetherFloorOverlayFortressRoute.walkwayFeetY(START));
        // Walkway: air rows 5..7 over the middle three columns of each arm, brick floor at rows 3 and 4.
        for (int py = 5; py <= 7; py++) {
            assertEquals(Cell.AIR, NetherFloorOverlayFortressRoute.crossingAt(9, py, 0));
            assertEquals(Cell.AIR, NetherFloorOverlayFortressRoute.crossingAt(18, py, 10));
        }
        assertEquals(Cell.SOLID, NetherFloorOverlayFortressRoute.crossingAt(9, 4, 0));
        assertEquals(Cell.SOLID, NetherFloorOverlayFortressRoute.crossingAt(7, 3, 2));
        // The one-block railing on the arms' outer columns, terrain above it.
        assertEquals(Cell.SOLID, NetherFloorOverlayFortressRoute.crossingAt(7, 5, 3));
        assertEquals(Cell.SOLID, NetherFloorOverlayFortressRoute.crossingAt(15, 5, 11));
        assertNull(NetherFloorOverlayFortressRoute.crossingAt(7, 6, 3));
        // Where the arms cross, the railing gives way to walkway.
        assertEquals(Cell.AIR, NetherFloorOverlayFortressRoute.crossingAt(7, 5, 9));
        // Open corners are terrain; supports under the arms are not modelled.
        assertNull(NetherFloorOverlayFortressRoute.crossingAt(2, 5, 2));
        assertNull(NetherFloorOverlayFortressRoute.crossingAt(16, 1, 16));
        assertEquals(Cell.BLOCKED, NetherFloorOverlayFortressRoute.crossingAt(9, 1, 0));
    }

    @Test
    void aConnectedLandingHasARouteFromTheWalkway() {
        Route found = route(WEST, connected()).orElseThrow();
        assertEquals(10, found.steps(), "west arm end x 100 to the pocket's near column x 90");
        assertEquals(99, found.exitX(), "leaves through the arm end");
        assertEquals(FEET, found.exitY());
        assertTrue(found.exitZ() >= 208 && found.exitZ() <= 210);
        assertTrue(found.visited() <= NetherFloorOverlayFortressRoute.MAX_STANDS);
        assertEquals(found, route(WEST, connected()).orElseThrow(), "the same every time");
        // A lit frame's portal blocks are not walked through, but the pocket is still reached in front of them.
        assertTrue(NetherFloorOverlayFortressRoute.find(List.of(START), START, WEST, true, connected()).isPresent());
    }

    @Test
    void aPocketSealedBehindRockHasNoRoute() {
        // The pocket fits (its cave is open), but one block of rock closes the tunnel.
        Rock sealed = connected().with(Cell.SOLID, 95, FEET, 208, 95, FEET + 1, 210);
        assertTrue(route(WEST, sealed).isEmpty());
        // No tunnel at all: the frame's shell closes the pocket.
        assertTrue(route(WEST, new Rock(Cell.SOLID).with(Cell.AIR, 86, FEET, 207, 90, FEET + 4, 212)).isEmpty());
        // A tunnel only one block high is not walkable.
        Rock low = connected().with(Cell.SOLID, 92, FEET + 1, 208, 99, FEET + 1, 210);
        assertTrue(route(WEST, low).isEmpty());
    }

    @Test
    void anIsolatedLedgeHasNoRoute() {
        // The frame on a ledge two rows above the walkway, with a two-block cliff below it: no jump of two.
        Layout ledge = WEST.atFloor(FLOOR + 2);
        Rock cliff = new Rock(Cell.SOLID)
                .with(Cell.AIR, 86, FEET + 2, 207, 90, FEET + 6, 212)
                .with(Cell.AIR, 91, FEET + 2, 208, 92, FEET + 4, 210)
                .with(Cell.AIR, 93, FEET, 208, 99, FEET + 4, 210);
        assertTrue(route(ledge, cliff).isEmpty());
        // One step cut into the cliff makes it reachable (one block up at a time).
        Rock stepped = new Rock(Cell.SOLID)
                .with(Cell.AIR, 86, FEET + 2, 207, 90, FEET + 6, 212)
                .with(Cell.AIR, 91, FEET + 2, 208, 92, FEET + 4, 210)
                .with(Cell.AIR, 93, FEET + 1, 208, 93, FEET + 4, 210)
                .with(Cell.AIR, 94, FEET, 208, 99, FEET + 4, 210);
        assertTrue(route(ledge, stepped).isPresent());

        // A ledge across a lava gap: the gap has no floor, only fluid.
        Rock moat = connected()
                .with(Cell.AIR, 94, FEET - 3, 208, 97, FEET - 1, 210)
                .with(Cell.BLOCKED, 94, FEET - 6, 208, 97, FEET - 4, 210);
        assertTrue(route(WEST, moat).isEmpty());
        // Lava underfoot or at head height is never walked on or through.
        assertTrue(route(WEST, connected().with(Cell.BLOCKED, 94, FLOOR, 208, 94, FLOOR, 210)).isEmpty());
        assertTrue(route(WEST, connected().with(Cell.BLOCKED, 94, FEET + 1, 208, 94, FEET + 1, 210)).isEmpty());
    }

    @Test
    void theRouteNeverPassesThroughOrUnderAnotherPiece() {
        // A bridge piece fills the tunnel's middle, above and below: the route may not go through it or under it.
        Box bridge = new Box(94, -232, 205, 96, FEET + 2, 213);
        assertTrue(NetherFloorOverlayFortressRoute.find(List.of(START, bridge), START, WEST, false, connected()).isEmpty());
        // A piece whose box is above the tunnel leaves it alone? No: its pillars may drop through, so it still blocks.
        Box above = new Box(94, FEET + 3, 205, 96, FEET + 8, 213);
        assertTrue(NetherFloorOverlayFortressRoute.find(List.of(START, above), START, WEST, false, connected()).isEmpty());
        // A piece beside the tunnel does not matter.
        Box beside = new Box(92, -232, 214, 99, FEET + 2, 220);
        assertTrue(NetherFloorOverlayFortressRoute.find(List.of(START, beside), START, WEST, false, connected()).isPresent());
    }

    @Test
    void aPlayerCanHopTheRailingIntoAnOpenCornerAndWalkOn() {
        // The frame north-west of the crossing, reached only through the crossing's open north-west corner, over the
        // railing: a cave in the corner at walkway level and a tunnel west out of it.
        Layout northWest = new Layout(88, FLOOR, 200, false); // pocket x 86..90, z 199..204
        Rock corner = new Rock(Cell.SOLID)
                .with(Cell.AIR, 86, FEET, 199, 90, FEET + 4, 204)
                .with(Cell.AIR, 91, FEET, 201, 105, FEET + 2, 203)   // tunnel into the corner (px 0..5, pz 1..3)
                .with(Cell.AIR, 101, FEET, 201, 107, FEET + 2, 206); // the corner cave up to the railing at px 7
        Route found = route(northWest, corner).orElseThrow();
        assertTrue(found.exitX() < START.minX(), "leaves the crossing's box westward: " + found);
        // Without the air over the railing (rows 6 and 7 of the railing column are terrain) there is no way out.
        Rock walled = new Rock(Cell.SOLID)
                .with(Cell.AIR, 86, FEET, 199, 90, FEET + 4, 204)
                .with(Cell.AIR, 91, FEET, 201, 105, FEET + 2, 203)
                .with(Cell.AIR, 101, FEET, 201, 106, FEET + 2, 206);
        assertTrue(route(northWest, walled).isEmpty());
    }

    @Test
    void theSearchIsBoundedInAnOpenCave() {
        // A huge flat cave with nothing to stop it: the search stops at its limit and finds nothing too far away.
        Rock plain = new Rock(Cell.AIR).with(Cell.SOLID, -100000, -260, -100000, 100000, FLOOR, 100000);
        Layout far = new Layout(START.minX() - 400, FLOOR, 208, false);
        assertTrue(route(far, plain).isEmpty());
        // Near, it is found with the shortest route.
        Route near = route(WEST, plain).orElseThrow();
        assertEquals(10, near.steps());
    }

    @Test
    void inTheChoiceAnInaccessibleLandingLosesToTheAlcoveAndAConnectedOneMayWin() {
        List<Box> pieces = List.of(START);
        NetherFloorOverlayFortressPortal.LandingSite level = (probe, from, to) -> OptionalInt.of(FLOOR);
        // Every landing fits, but the rock around the fortress is solid: every pocket is sealed, the alcove wins.
        NetherFloorOverlayFortressRoute.Terrain solid = (x, y, z) -> Cell.SOLID;
        for (long seed = 0; seed < 8; seed++) {
            Choice choice = NetherFloorOverlayFortressPortal.choose(pieces, START, seed, 0.25, level,
                    routeOver(pieces, solid), layout -> true).orElseThrow();
            assertEquals(Kind.ALCOVE, choice.kind());
            assertEquals(choice.landingsChecked(), choice.landingsWithoutRoute());
        }
        // Every landing over lava (no floor outside the fortress): isolated, the alcove wins.
        NetherFloorOverlayFortressRoute.Terrain lava = (x, y, z) -> y >= FEET ? Cell.AIR : Cell.BLOCKED;
        assertEquals(Kind.ALCOVE, NetherFloorOverlayFortressPortal.choose(pieces, START, 3L, 0.25, level,
                routeOver(pieces, lava), layout -> true).orElseThrow().kind());
        // An open cave floor level with the walkway: the first landing tried is reachable and wins.
        NetherFloorOverlayFortressRoute.Terrain open = (x, y, z) -> y > FLOOR ? Cell.AIR : Cell.SOLID;
        for (long seed = 0; seed < 8; seed++) {
            Choice choice = NetherFloorOverlayFortressPortal.choose(pieces, START, seed, 0.25, level,
                    routeOver(pieces, open), layout -> true).orElseThrow();
            assertEquals(Kind.LANDING, choice.kind());
            assertEquals(0, choice.landingsWithoutRoute());
            assertTrue(choice.routeSteps() > 0);
        }
    }

    private static NetherFloorOverlayFortressPortal.RouteCheck routeOver(List<Box> pieces,
            NetherFloorOverlayFortressRoute.Terrain terrain) {
        return (layout, lit) -> NetherFloorOverlayFortressRoute.find(pieces, START, layout, lit, terrain)
                .map(r -> OptionalInt.of(r.steps())).orElse(OptionalInt.empty());
    }

    @Test
    void keysRoundTripNegativeCoordinates() {
        assertFalse(NetherFloorOverlayFortressRoute.key(-1, -64, -1) == NetherFloorOverlayFortressRoute.key(-1, -63, -1));
        assertFalse(NetherFloorOverlayFortressRoute.key(-30000000, -64, 30000000)
                == NetherFloorOverlayFortressRoute.key(30000000, -64, -30000000));
    }
}
