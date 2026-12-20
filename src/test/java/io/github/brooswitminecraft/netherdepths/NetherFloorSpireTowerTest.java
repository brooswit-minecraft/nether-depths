package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorSpireRoute.Kind;
import io.github.brooswitminecraft.netherdepths.NetherFloorSpireRoute.Pos;
import io.github.brooswitminecraft.netherdepths.NetherFloorSpireShape.Material;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No-boot checks for the Nether Spire as a walkable dungeon tower: the route model walks the shape's own blocks
 * from the surface entrance down to the lower exit in the carved band and back, every storey connects up and
 * down, every place on the route has three clear rows above it (the narrow tapered storeys too), the optional
 * side rooms never stand on the route, the per-chunk write plan gives the same blocks whichever chunk
 * generates first, and the silhouette still runs from its root in the band to its cap.
 *
 * <p>Dimensions follow the FreeTerraForged deep preset the QA probe uses (seed 500500500): band from y -256,
 * root at -251, natural surface at 68, top at 168.
 */
class NetherFloorSpireTowerTest {

    private static final int START_CHUNK_X = -39;
    private static final int START_CHUNK_Z = 36;
    private static final int CX = START_CHUNK_X * 16 + 8;
    private static final int CZ = START_CHUNK_Z * 16 + 8;
    private static final int ROOT = -251;
    private static final int SURFACE = 68;
    private static final int TOP = 168;
    private static final int BAND_FLOOR = -246;
    private static final int BAND_USABLE_TOP = -238;

    /** Made-up terrain: a flat surface (water on the sides listed), and a flat open band floor. */
    private static final class FlatTerrain implements NetherFloorSpireTower.Terrain {
        final int surface;
        final int bandFloor;
        final boolean[] waterSide = new boolean[4];
        final Map<Integer, Integer> sideGround = new HashMap<>();
        int lavaSeaTop = Integer.MIN_VALUE;
        boolean bandOpen = true;

        FlatTerrain(int surface, int bandFloor) {
            this.surface = surface;
            this.bandFloor = bandFloor;
        }

        private int side(int x, int z) {
            int dx = x - CX;
            int dz = z - CZ;
            if (Math.abs(dx) >= Math.abs(dz)) {
                return dx >= 0 ? NetherFloorSpireShape.EAST : NetherFloorSpireShape.WEST;
            }
            return dz >= 0 ? NetherFloorSpireShape.SOUTH : NetherFloorSpireShape.NORTH;
        }

        @Override
        public int surfaceY(int x, int z) {
            return sideGround.getOrDefault(side(x, z), surface);
        }

        @Override
        public boolean water(int x, int z) {
            return waterSide[side(x, z)];
        }

        @Override
        public boolean bandSolid(int x, int y, int z) {
            return !bandOpen || y <= bandFloor;
        }

        @Override
        public boolean bandUsable(int x, int y, int z, boolean air) {
            return y >= ROOT && y < BAND_USABLE_TOP && (!air || y >= lavaSeaTop);
        }
    }

    private static NetherFloorSpireShape profile(long seed) {
        return NetherFloorSpireShape.towerProfile(CX, CZ, ROOT, SURFACE, TOP, seed);
    }

    private static NetherFloorSpireShape plannedTower(long seed, NetherFloorSpireTower.Terrain terrain) {
        NetherFloorSpireShape profile = profile(seed);
        NetherFloorSpireTower.Plan plan = NetherFloorSpireTower.plan(profile, terrain);
        assertNotNull(plan.tower(), "seed " + seed + ": " + plan.detail());
        return profile.withTower(plan.tower());
    }

    private static long seed(int i) {
        return 0x9E3779B97F4A7C15L * (i + 1) ^ 500500500L;
    }

    @Test
    void theRouteWalksFromTheSurfaceEntranceDownToTheBandExitAndBackOnTheShapesOwnBlocks() {
        for (int i = 0; i < 12; i++) {
            NetherFloorSpireShape shape = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            NetherFloorSpireRoute.Blocks blocks = NetherFloorSpireRoute.ofShape(shape);
            NetherFloorSpireRoute.Report report = NetherFloorSpireRoute.check(shape, blocks, NetherFloorSpireRoute.protectedRegion(shape));
            assertTrue(report.ok(), "seed " + i + ": " + report);
            List<Pos> down = report.down();
            assertEquals(NetherFloorSpireRoute.entrance(shape), down.get(0));
            assertEquals(NetherFloorSpireRoute.exit(shape), down.get(down.size() - 1));
            assertEquals(SURFACE, down.get(0).y(), "the entrance floor is the natural surface next to the shell");
            assertTrue(down.get(down.size() - 1).y() < BAND_USABLE_TOP, "the exit lands in the carved band");
            assertTrue(report.up().size() == down.size(), "the walk back up is as long as the walk down");
            assertTrue(report.minHeadroom() >= NetherFloorSpireShape.HEADROOM, "seed " + i + ": " + report.minHeadroom());
            // Every step: solid tread or bottom stair under the player, three clear rows above, no step over half a block.
            for (List<Pos> path : List.of(down, report.up(), report.top())) {
                for (int k = 0; k < path.size(); k++) {
                    Pos p = path.get(k);
                    assertTrue(blocks.at(p.x(), p.y(), p.z()) != Kind.AIR && blocks.at(p.x(), p.y(), p.z()) != Kind.OTHER);
                    for (int dy = 1; dy <= 3; dy++) {
                        assertEquals(Kind.AIR, blocks.at(p.x(), p.y() + dy, p.z()), "headroom at " + p);
                    }
                    if (k > 0) {
                        assertTrue(NetherFloorSpireRoute.step(blocks, path.get(k - 1), p));
                        assertTrue(NetherFloorSpireRoute.step(blocks, p, path.get(k - 1)), "the same step walks back");
                    }
                }
            }
        }
    }

    @Test
    void everyIntermediateStoreyHasAStairUpAndAStairDownIncludingTheTaperedTop() {
        int towersChecked = 0;
        for (int i = 0; i < 40; i++) {
            NetherFloorSpireShape shape = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            NetherFloorSpireRoute.Report report = NetherFloorSpireRoute.check(shape, NetherFloorSpireRoute.ofShape(shape),
                    NetherFloorSpireRoute.protectedRegion(shape));
            assertEquals(0, report.storeysWithoutUp(), "seed " + i + " first failing floor " + report.firstStoreyFailing());
            assertEquals(0, report.storeysWithoutDown(), "seed " + i + " first failing floor " + report.firstStoreyFailing());
            assertEquals(shape.highestStorey() - shape.lowestStorey() + 1, report.storeysChecked());
            assertNotNull(report.top(), "the top storey is walkable from the entrance");
            assertTrue(shape.highestStorey() >= 5, "seed " + i + ": several storeys above ground, got " + shape.highestStorey());
            assertTrue(shape.storeyFloor(shape.highestStorey()) > SURFACE + 30, "seed " + i + ": climbable well into the cone");
            for (int j = shape.lowestStorey(); j <= shape.highestStorey(); j++) {
                assertTrue(shape.storeyRadius(j) >= NetherFloorSpireShape.MIN_STOREY_RADIUS, "seed " + i + " storey " + j);
            }
            // The next storey up is not climbable: too narrow or into the crown. Everything above the ceiling is solid.
            int next = shape.storeyFloor(shape.highestStorey() + 1);
            assertTrue(next + NetherFloorSpireShape.STOREY_HEIGHT > TOP - NetherFloorSpireShape.CROWN_ROWS
                    || shape.minInteriorRadius(next, next + NetherFloorSpireShape.STOREY_HEIGHT) < NetherFloorSpireShape.MIN_STOREY_RADIUS);
            for (int y = shape.ceilingY(); y <= TOP; y++) {
                assertNotEquals(Material.AIR, shape.materialAt(CX + 1, y, CZ));
                assertNotEquals(Material.AIR, shape.materialAt(CX + 2, y, CZ + 2));
            }
            towersChecked++;
        }
        assertEquals(40, towersChecked);
    }

    @Test
    void theStairHasExactlyThreeClearRowsOverEveryTreadOnEveryStorey() {
        NetherFloorSpireShape shape = plannedTower(seed(3), new FlatTerrain(SURFACE, BAND_FLOOR));
        int treads = 0;
        for (int t = 0; t < 8; t++) {
            int dx = NetherFloorSpireShape.RING[t][0];
            int dz = NetherFloorSpireShape.RING[t][1];
            for (int y = shape.lowestFloorY() + 1; y <= shape.storeyFloor(shape.highestStorey()); y++) {
                Material m = shape.materialAt(CX + dx, y, CZ + dz);
                if (m == Material.AIR) {
                    continue;
                }
                treads++;
                for (int dy = 1; dy <= 3; dy++) {
                    assertEquals(Material.AIR, shape.materialAt(CX + dx, y + dy, CZ + dz), "ring " + t + " y " + y);
                }
                assertEquals((t & 1) == 0, m.isStair(), "sides are stairs, corners are landings");
            }
        }
        int storeys = shape.highestStorey() - shape.lowestStorey();
        assertTrue(treads >= storeys * 8 * NetherFloorSpireShape.STOREY_HEIGHT / NetherFloorSpireShape.HELIX_RISE - 8);
    }

    @Test
    void sideRoomsAreOptionalBranchesThatNeverStandOnTheRoute() {
        for (int i = 0; i < 12; i++) {
            NetherFloorSpireShape shape = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            NetherFloorSpireRoute.Report report = NetherFloorSpireRoute.check(shape, NetherFloorSpireRoute.ofShape(shape),
                    NetherFloorSpireRoute.protectedRegion(shape));
            java.util.Set<Long> routeSpace = new java.util.HashSet<>();
            for (List<Pos> path : List.of(report.down(), report.top())) {
                for (Pos p : path) {
                    for (int dy = 0; dy <= NetherFloorSpireShape.HEADROOM; dy++) {
                        routeSpace.add(key(p.x(), p.y() + dy, p.z()));
                    }
                }
            }
            int walls = 0;
            for (int j = shape.lowestStorey(); j <= shape.highestStorey(); j++) {
                int floor = shape.storeyFloor(j);
                for (int dx = -20; dx <= 20; dx++) {
                    for (int dz = -20; dz <= 20; dz++) {
                        if (!shape.sideRoomWall(j, dx, dz)) {
                            continue;
                        }
                        for (int y = floor + 1; y < floor + NetherFloorSpireShape.STOREY_HEIGHT; y++) {
                            if (shape.materialAt(CX + dx, y, CZ + dz) == null || shape.materialAt(CX + dx, y, CZ + dz) == Material.AIR) {
                                continue;
                            }
                            walls++;
                            assertFalse(routeSpace.contains(key(CX + dx, y, CZ + dz)), "seed " + i + " wall on the route at " + dx + "," + y + "," + dz);
                            assertTrue(Math.max(Math.abs(dx), Math.abs(dz)) > NetherFloorSpireShape.TOWER_CORE_HALF_WIDTH, "never on the walkway");
                        }
                    }
                }
            }
            assertTrue(walls > 0, "seed " + i + ": the wide lower storeys do have side rooms");
            // The route found inside the protected boxes is as short as the best route with the whole tower open.
            NetherFloorSpireRoute.Blocks blocks = NetherFloorSpireRoute.ofShape(shape);
            List<Pos> guarded = NetherFloorSpireRoute.walk(blocks, NetherFloorSpireRoute.entrance(shape), NetherFloorSpireRoute.exit(shape),
                    NetherFloorSpireRoute.protectedRegion(shape), 2_000_000);
            List<Pos> open = NetherFloorSpireRoute.walk(blocks, NetherFloorSpireRoute.entrance(shape), NetherFloorSpireRoute.exit(shape),
                    (x, y, z) -> shape.insideOutline(x, y, z) || shape.isProtected(x, y, z), 2_000_000);
            assertNotNull(guarded);
            assertNotNull(open);
            assertEquals(open.size(), guarded.size(), "seed " + i + ": no side room is a shortcut or an obstruction");
        }
    }

    @Test
    void sideRoomsAreReachableFromTheWalkway() {
        NetherFloorSpireShape shape = plannedTower(seed(5), new FlatTerrain(SURFACE, BAND_FLOOR));
        NetherFloorSpireRoute.Blocks blocks = NetherFloorSpireRoute.ofShape(shape);
        int j = shape.lowestStorey() + 2;
        assertTrue(shape.storeyRadius(j) >= NetherFloorSpireShape.ROOM_RADIUS);
        int floor = shape.storeyFloor(j);
        Pos start = NetherFloorSpireRoute.storeyFloor(shape, j);
        for (int d = 0; d < 4; d++) {
            Pos room = new Pos(CX + NetherFloorSpireShape.DX[d] * 4, floor, CZ + NetherFloorSpireShape.DZ[d] * 4 + (d % 2 == 0 ? 1 : 0));
            assertNotNull(NetherFloorSpireRoute.walk(blocks, start, room, (x, y, z) -> y == floor && shape.insideOutline(x, y, z), 100_000),
                    "room " + d);
        }
    }

    @Test
    void theWritePlanIsTheSameWhicheverChunkGeneratesFirstAndWritesEveryBlockOnceAcrossSeams() {
        NetherFloorSpireShape shape = plannedTower(seed(1), new FlatTerrain(SURFACE, BAND_FLOOR));
        List<int[]> boxes = shape.pieceBoxes();
        Map<Long, Material> whole = new HashMap<>();
        int[] span = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int[] b : boxes) {
            for (int x = b[0]; x <= b[3]; x++) {
                for (int z = b[2]; z <= b[5]; z++) {
                    for (int y = b[1]; y <= b[4]; y++) {
                        Material m = shape.materialAt(x, y, z);
                        if (m != null && NetherFloorSpireShape.owner(boxes, x, y, z) >= 0) {
                            whole.put(key(x, y, z), m);
                        }
                    }
                }
            }
            span[0] = Math.min(span[0], Math.floorDiv(b[0], 16));
            span[1] = Math.min(span[1], Math.floorDiv(b[2], 16));
            span[2] = Math.max(span[2], Math.floorDiv(b[3], 16));
            span[3] = Math.max(span[3], Math.floorDiv(b[5], 16));
        }
        assertTrue(span[0] == START_CHUNK_X - 1 && span[2] == START_CHUNK_X + 1, "the tower crosses both x seams");
        assertTrue(span[1] == START_CHUNK_Z - 1 && span[3] == START_CHUNK_Z + 1, "the tower crosses both z seams");
        // The corridors cross chunk seams too.
        boolean corridorCrossesSeam = false;
        for (int[] c : shape.corridorBoxes()) {
            corridorCrossesSeam |= Math.floorDiv(c[0], 16) != Math.floorDiv(c[3], 16) || Math.floorDiv(c[2], 16) != Math.floorDiv(c[5], 16);
        }
        assertTrue(corridorCrossesSeam);
        List<int[]> chunks = new ArrayList<>();
        for (int x = START_CHUNK_X - 1; x <= START_CHUNK_X + 1; x++) {
            for (int z = START_CHUNK_Z - 1; z <= START_CHUNK_Z + 1; z++) {
                chunks.add(new int[] {x, z});
            }
        }
        Random random = new Random(42);
        for (int run = 0; run < 4; run++) {
            Collections.shuffle(chunks, random);
            List<Integer> pieceOrder = new ArrayList<>();
            for (int i = 0; i < boxes.size(); i++) {
                pieceOrder.add(i);
            }
            Collections.shuffle(pieceOrder, random);
            Map<Long, Material> written = new HashMap<>();
            for (int[] chunk : chunks) {
                for (int piece : pieceOrder) {
                    int[] b = boxes.get(piece);
                    int x0 = Math.max(b[0], chunk[0] * 16);
                    int x1 = Math.min(b[3], chunk[0] * 16 + 15);
                    int z0 = Math.max(b[2], chunk[1] * 16);
                    int z1 = Math.min(b[5], chunk[1] * 16 + 15);
                    if (x0 > x1 || z0 > z1) {
                        continue;
                    }
                    NetherFloorSpireConflicts.plan(shape, null, boxes, piece, x0, b[1], z0, x1, b[4], z1, List.of(),
                            (x, y, z) -> false, (x, y, z, m) -> assertNull(written.put(key(x, y, z), m), "written twice at " + x + "," + y + "," + z));
                }
            }
            assertEquals(whole, written, "run " + run);
        }
        // And the route walks the blocks the chunks actually wrote.
        Map<Long, Material> written = whole;
        NetherFloorSpireRoute.Blocks fromWrites = (x, y, z) -> NetherFloorSpireRoute.kindOf(written.get(key(x, y, z)));
        assertTrue(NetherFloorSpireRoute.check(shape, fromWrites, NetherFloorSpireRoute.protectedRegion(shape)).ok());
    }

    @Test
    void theSilhouetteStillRunsFromTheRootInTheBandToTheCap() {
        for (int i = 0; i < 40; i++) {
            NetherFloorSpireShape shape = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            assertEquals(Material.CRYING_OBSIDIAN, shape.materialAt(CX, TOP, CZ), "a single crying obsidian tip at the cap");
            assertNull(shape.materialAt(CX, TOP + 1, CZ));
            assertNull(shape.materialAt(CX, ROOT - 1, CZ));
            assertNotNull(shape.materialAt(CX, ROOT, CZ), "rooted on the band's first carved row");
            for (int y = ROOT; y <= TOP; y++) {
                Material newel = shape.materialAt(CX, y, CZ);
                assertNotNull(newel);
                assertNotEquals(Material.AIR, newel, "the centre column is solid from root to tip");
            }
            // Hollow inside, solid shell outside the storey radius.
            int hollow = 0;
            for (int y = shape.lowestFloorY(); y < shape.ceilingY(); y++) {
                if (shape.materialAt(CX + 2, y, CZ) == Material.AIR) {
                    hollow++;
                }
            }
            assertTrue(hollow > (shape.ceilingY() - shape.lowestFloorY()) / 2, "the tower is hollow");
            // The outline never grows with height above the flare: same rule as the solid spire.
            for (int y = ROOT + NetherFloorSpireShape.FLARE_ROWS; y < TOP; y++) {
                assertTrue(shape.coreRadius(y + 1) <= shape.coreRadius(y) + 1e-9);
            }
        }
    }

    @Test
    void theLegacySolidSpireIsUnchangedForPiecesSavedBeforeTheTower() {
        NetherFloorSpireShape legacy = new NetherFloorSpireShape(CX, CZ, ROOT, SURFACE, TOP, 77L);
        assertNull(legacy.tower());
        assertFalse(legacy.isTowerProfile());
        for (int y = ROOT; y <= TOP; y += 7) {
            for (int dx = -3; dx <= 3; dx++) {
                Material m = legacy.materialAt(CX + dx, y, CZ);
                assertNotEquals(Material.AIR, m);
                if (m != null) {
                    assertFalse(m.isStair());
                }
            }
        }
        assertEquals(1, legacy.protectedBoxes().size());
        assertEquals(legacy.segments().size(), legacy.pieceBoxes().size());
    }

    @Test
    void thePlannerAvoidsWaterAndPicksTheSideWhoseGroundMatchesTheSurface() {
        FlatTerrain terrain = new FlatTerrain(SURFACE, BAND_FLOOR);
        terrain.waterSide[NetherFloorSpireShape.EAST] = true;
        terrain.sideGround.put(NetherFloorSpireShape.SOUTH, SURFACE + 4);
        terrain.sideGround.put(NetherFloorSpireShape.WEST, SURFACE - 1);
        terrain.sideGround.put(NetherFloorSpireShape.NORTH, SURFACE - 3);
        NetherFloorSpireShape shape = plannedTower(seed(2), terrain);
        assertEquals(NetherFloorSpireShape.WEST, shape.tower().entranceDir());
        assertEquals(SURFACE - 1, shape.tower().entranceY());
        assertTrue(NetherFloorSpireRoute.check(shape, NetherFloorSpireRoute.ofShape(shape), NetherFloorSpireRoute.protectedRegion(shape)).ok());
        // All water: the entrance still goes in (on the water's surface), the first side winning.
        FlatTerrain flooded = new FlatTerrain(SURFACE, BAND_FLOOR);
        java.util.Arrays.fill(flooded.waterSide, true);
        assertEquals(NetherFloorSpireShape.EAST, plannedTower(seed(2), flooded).tower().entranceDir());
    }

    @Test
    void theExitClimbsOrDescendsByStairsToWhereverTheBandFloorIs() {
        for (int floor : new int[] {-249, -247, -246, -244, -242}) {
            NetherFloorSpireShape shape = plannedTower(seed(7), new FlatTerrain(SURFACE, floor));
            NetherFloorSpireShape.Tower t = shape.tower();
            assertEquals(floor, t.exitLandingY());
            NetherFloorSpireRoute.Report report = NetherFloorSpireRoute.check(shape, NetherFloorSpireRoute.ofShape(shape),
                    NetherFloorSpireRoute.protectedRegion(shape));
            assertTrue(report.ok(), "band floor " + floor + ": " + report);
            assertTrue(t.exitEnd() <= NetherFloorSpireShape.MAX_REACH);
        }
    }

    @Test
    void noOpenBandFloorOrOnlyLavaSeaMeansNoTower() {
        FlatTerrain closed = new FlatTerrain(SURFACE, BAND_FLOOR);
        closed.bandOpen = false;
        NetherFloorSpireTower.Plan plan = NetherFloorSpireTower.plan(profile(seed(1)), closed);
        assertNull(plan.tower());
        assertFalse(plan.entranceFailed());
        FlatTerrain lava = new FlatTerrain(SURFACE, BAND_FLOOR);
        lava.lavaSeaTop = BAND_USABLE_TOP; // native lava on: the sea fills every usable air row
        assertNull(NetherFloorSpireTower.plan(profile(seed(1)), lava).tower());
        FlatTerrain lowSea = new FlatTerrain(SURFACE, BAND_FLOOR);
        lowSea.lavaSeaTop = BAND_FLOOR + 1; // sea below the floor's air: the exit still opens
        assertNotNull(NetherFloorSpireTower.plan(profile(seed(1)), lowSea).tower());
    }

    @Test
    void anotherStructureAcrossACorridorRejectsTheTowerButOneOnTheFlankDoesNot() {
        NetherFloorSpireShape shape = plannedTower(seed(1), new FlatTerrain(SURFACE, BAND_FLOOR));
        assertNull(NetherFloorSpireConflicts.conflict(shape, List.of()));
        for (int[] chunk : NetherFloorSpireConflicts.referenceChunks(shape)) {
            assertTrue(Math.abs(chunk[0] - START_CHUNK_X) <= 1 && Math.abs(chunk[1] - START_CHUNK_Z) <= 1);
        }
        int[] exitBox = shape.corridorBoxes().get(1);
        int[] across = {exitBox[3] - 1, exitBox[1], exitBox[5] - 1, exitBox[3] + 6, exitBox[1] + 2, exitBox[5] + 6};
        NetherFloorSpireConflicts.Reference cutting = new NetherFloorSpireConflicts.Reference("minecraft:mineshaft",
                Math.floorDiv(exitBox[3], 16), Math.floorDiv(exitBox[5], 16), List.of(across));
        assertNotNull(NetherFloorSpireConflicts.conflict(shape, List.of(cutting)));
        // A box on the shell's flank, clear of the core and both corridors, only notches the shell.
        int[] flank = null;
        for (int d = 0; d < 4 && flank == null; d++) {
            if (d != shape.tower().entranceDir() && d != shape.tower().exitDir()) {
                int x = CX + NetherFloorSpireShape.DX[d] * 9;
                int z = CZ + NetherFloorSpireShape.DZ[d] * 9;
                flank = new int[] {x - 1, 0, z - 1, x + 1, 10, z + 1};
            }
        }
        NetherFloorSpireConflicts.Reference notch = new NetherFloorSpireConflicts.Reference("minecraft:mineshaft",
                START_CHUNK_X, START_CHUNK_Z, List.of(flank));
        assertNull(NetherFloorSpireConflicts.conflict(shape, List.of(notch)));
    }

    @Test
    void theTowerFitsTheReachForEveryShellWidthAndStaysWithinOneChunkOfItsStart() {
        for (int i = 0; i < 300; i++) {
            NetherFloorSpireShape shape = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            for (int[] box : shape.pieceBoxes()) {
                assertTrue(Math.floorDiv(box[0], 16) >= START_CHUNK_X - 1 && Math.floorDiv(box[3], 16) <= START_CHUNK_X + 1, "seed " + i);
                assertTrue(Math.floorDiv(box[2], 16) >= START_CHUNK_Z - 1 && Math.floorDiv(box[5], 16) <= START_CHUNK_Z + 1, "seed " + i);
            }
            assertNull(NetherFloorSpireConflicts.conflict(shape, List.of()), "seed " + i);
        }
    }

    @Test
    void theTowerIsTheSameFromTheSameInputs() {
        NetherFloorSpireShape a = plannedTower(seed(9), new FlatTerrain(SURFACE, BAND_FLOOR));
        NetherFloorSpireShape b = plannedTower(seed(9), new FlatTerrain(SURFACE, BAND_FLOOR));
        assertEquals(a.tower(), b.tower());
        for (int y = ROOT; y <= TOP; y += 3) {
            for (int dx = -12; dx <= 12; dx += 3) {
                assertEquals(a.materialAt(CX + dx, y, CZ - dx), b.materialAt(CX + dx, y, CZ - dx));
            }
        }
    }

    private static void assertNotEquals(Object unexpected, Object actual) {
        org.junit.jupiter.api.Assertions.assertNotEquals(unexpected, actual);
    }

    private static void assertNotEquals(Object unexpected, Object actual, String message) {
        org.junit.jupiter.api.Assertions.assertNotEquals(unexpected, actual, message);
    }

    private static long key(int x, int y, int z) {
        return NetherFloorSpireRoute.key(x, y, z);
    }
}
