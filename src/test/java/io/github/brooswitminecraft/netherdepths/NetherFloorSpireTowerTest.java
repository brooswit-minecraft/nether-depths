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
 * from the surface entrance down to the lowest storey in the carved band and back, every storey connects up and
 * down, every place on the route has three clear rows above it (the narrow tapered storeys too), the optional
 * side rooms never stand on the route, side mini-dungeons grow larger and longer with depth within their cap,
 * every dungeon room is reachable from its storey, a dungeon never puts a block into natural air so a cave it
 * meets stays a way in, dungeons keep out of the lava sea, the late-carved seam and sea floors, the per-chunk
 * write plan gives the same blocks whichever chunk generates first, older saved layouts still load, and the
 * silhouette still runs from its root in the band to its cap.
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
        int lateFrom = Integer.MAX_VALUE;
        int lateTo = Integer.MIN_VALUE;
        /** A box of Overworld noise fluid (x0, y0, z0, x1, y1, z1), such as an aquifer's lava; none by default. */
        int[] fluidBox;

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

        @Override
        public boolean lateCarve(int x, int y, int z) {
            return y >= lateFrom && y <= lateTo;
        }

        @Override
        public boolean fluid(int x, int y, int z) {
            int[] b = fluidBox;
            return b != null && x >= b[0] && y >= b[1] && z >= b[2] && x <= b[3] && y <= b[4] && z <= b[5];
        }

        boolean lava(int x, int y, int z) {
            return bandUsable(x, y, z, false) && !bandSolid(x, y, z) && !bandUsable(x, y, z, true);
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
    void theRouteWalksFromTheSurfaceEntranceDownToTheLowestStoreyAndBackOnTheShapesOwnBlocks() {
        for (int i = 0; i < 12; i++) {
            NetherFloorSpireShape shape = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            NetherFloorSpireRoute.Blocks blocks = NetherFloorSpireRoute.ofShape(shape);
            NetherFloorSpireRoute.Report report = NetherFloorSpireRoute.check(shape, blocks, NetherFloorSpireRoute.protectedRegion(shape));
            assertTrue(report.ok(), "seed " + i + ": " + report);
            List<Pos> down = report.down();
            assertEquals(NetherFloorSpireRoute.entrance(shape), down.get(0));
            assertEquals(NetherFloorSpireRoute.bottom(shape), down.get(down.size() - 1));
            assertEquals(SURFACE, down.get(0).y(), "the entrance floor is the natural surface next to the shell");
            assertTrue(down.get(down.size() - 1).y() < BAND_USABLE_TOP, "the stair reaches the carved band");
            assertEquals(0, report.branchesBlocked(), "seed " + i + ": every side branch is reachable from its storey");
            assertEquals(0, report.roomsUnreachable(), "seed " + i + ": every dungeon room is reachable from its storey: "
                    + report.firstRoomUnreachable());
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
            List<Pos> guarded = NetherFloorSpireRoute.walk(blocks, NetherFloorSpireRoute.entrance(shape), NetherFloorSpireRoute.bottom(shape),
                    NetherFloorSpireRoute.protectedRegion(shape), 2_000_000);
            List<Pos> open = NetherFloorSpireRoute.walk(blocks, NetherFloorSpireRoute.entrance(shape), NetherFloorSpireRoute.bottom(shape),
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
        for (int i = 0; i < 4; i++) {
            writePlanIsChunkOrderIndependent(plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR)), null);
        }
        // With the dungeons' natural-air rule on, over a world with a cave next to the tower.
        NetherFloorSpireShape shape = plannedTower(seed(3), new FlatTerrain(SURFACE, BAND_FLOOR));
        NetherFloorSpireShape.Dungeon deep = shape.tower().dungeons().get(0);
        int cave = deep.floorY();
        writePlanIsChunkOrderIndependent(shape, (x, y, z) -> y > cave && y <= cave + 3 && (x + z) % 7 == 0
                ? NetherFloorSpireConflicts.Natural.OPEN : NetherFloorSpireConflicts.Natural.SOLID);
    }

    @Test
    void aFeatureNeverWritesIntoTheSpireSoAKeptDungeonStaysWholeWhicheverChunkDecoratesFirst() {
        // An amethyst geode right under a dungeon room (as found live): its cavity reaches the room's floor and its
        // shell the room's air. Each chunk decorates in turn: the geode with its own chunk, then that chunk's part of
        // the spire, in shuffled chunk orders, so the geode lands before some dungeon blocks and after others.
        NetherFloorSpireShape shape = plannedTower(seed(3), new FlatTerrain(SURFACE, BAND_FLOOR));
        NetherFloorSpireShape.Dungeon deep = shape.tower().dungeons().get(0);
        NetherFloorSpireShape.Rect room = deep.rects().stream().filter(NetherFloorSpireShape.Rect::room).reduce((a, b) -> b).orElseThrow();
        Pos centre = NetherFloorSpireRoute.roomCentre(shape, deep, room);
        int gx = centre.x();
        int gy = centre.y() - 7;
        int gz = centre.z();
        Map<Long, Kind> geode = new HashMap<>();
        for (int x = gx - 10; x <= gx + 10; x++) {
            for (int z = gz - 10; z <= gz + 10; z++) {
                for (int y = gy - 10; y <= gy + 10; y++) {
                    double d = Math.sqrt((double) (x - gx) * (x - gx) + (double) (y - gy) * (y - gy) + (double) (z - gz) * (z - gz));
                    if (d <= 9.5) {
                        geode.put(key(x, y, z), d <= 7.5 ? Kind.AIR : Kind.SOLID);
                    }
                }
            }
        }
        long geodeChunk = chunkKey(Math.floorDiv(gx, 16), Math.floorDiv(gz, 16));
        Map<Long, Kind> plain = decorate(shape, Map.of(), geodeChunk, true, new ArrayList<>(spireChunks(shape)));
        assertEquals(0, roomsUnreachable(shape, plain), "every room is reachable with no geode");
        Random random = new Random(7);
        int brokenWithoutReservation = 0;
        for (int run = 0; run < 3; run++) {
            List<long[]> order = spireChunks(shape);
            Collections.shuffle(order, random);
            Map<Long, Kind> kept = decorate(shape, geode, geodeChunk, true, order);
            for (Map.Entry<Long, Kind> e : plain.entrySet()) {
                assertEquals(e.getValue(), kept.get(e.getKey()), "run " + run + ": the spire's blocks are the same with the geode");
            }
            assertEquals(0, roomsUnreachable(shape, kept), "run " + run + ": every room is reachable over the geode");
            brokenWithoutReservation += roomsUnreachable(shape, decorate(shape, geode, geodeChunk, false, order)) > 0 ? 1 : 0;
        }
        assertEquals(3, brokenWithoutReservation, "without the reservation the geode cuts the room off in every order");
    }

    private static long chunkKey(int cx, int cz) {
        return ((long) cx << 32) ^ (cz & 0xFFFFFFFFL);
    }

    /** Every chunk the spire's pieces cover, as {@code {x, z}}. */
    private static List<long[]> spireChunks(NetherFloorSpireShape shape) {
        List<long[]> chunks = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (int[] b : shape.pieceBoxes()) {
            for (int cx = Math.floorDiv(b[0], 16); cx <= Math.floorDiv(b[3], 16); cx++) {
                for (int cz = Math.floorDiv(b[2], 16); cz <= Math.floorDiv(b[5], 16); cz++) {
                    if (seen.add(chunkKey(cx, cz))) {
                        chunks.add(new long[] {cx, cz});
                    }
                }
            }
        }
        return chunks;
    }

    /**
     * The world's blocks after decorating {@code order}: each chunk places its feature (the geode, from its own chunk,
     * reaching into its neighbours; refused on the spire's blocks when {@code reserve}), then its part of the spire.
     * Unwritten blocks are terrain: air above the surface, solid below.
     */
    private static Map<Long, Kind> decorate(NetherFloorSpireShape shape, Map<Long, Kind> feature, long featureChunk, boolean reserve,
            List<long[]> order) {
        Map<Long, Kind> world = new HashMap<>();
        List<int[]> boxes = shape.pieceBoxes();
        NetherFloorSpireConflicts.NaturalBlocks natural = (x, y, z) -> {
            Kind k = world.get(key(x, y, z));
            return (k == null ? y > SURFACE : k == Kind.AIR) ? NetherFloorSpireConflicts.Natural.OPEN : NetherFloorSpireConflicts.Natural.SOLID;
        };
        for (long[] c : order) {
            if (chunkKey((int) c[0], (int) c[1]) == featureChunk) {
                for (Map.Entry<Long, Kind> e : feature.entrySet()) {
                    long k = e.getKey();
                    int x = (int) (k >> 42);
                    int z = (int) (k << 22 >> 42);
                    int y = (int) (k << 44 >> 44);
                    if (!reserve || !NetherFloorSpireConflicts.reserves(shape, x, y, z)) {
                        world.put(k, e.getValue());
                    }
                }
            }
            for (int i = 0; i < boxes.size(); i++) {
                int[] b = boxes.get(i);
                int x0 = Math.max(b[0], (int) c[0] * 16);
                int x1 = Math.min(b[3], (int) c[0] * 16 + 15);
                int z0 = Math.max(b[2], (int) c[1] * 16);
                int z1 = Math.min(b[5], (int) c[1] * 16 + 15);
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        for (int y = b[1]; y <= b[4]; y++) {
                            if (NetherFloorSpireShape.owner(boxes, x, y, z) != i) {
                                continue;
                            }
                            Material m = shape.materialAt(x, y, z);
                            if (m != null) {
                                m = NetherFloorSpireConflicts.dungeonWrite(shape, natural, x, y, z, m);
                            }
                            if (m != null) {
                                world.put(key(x, y, z), NetherFloorSpireRoute.kindOf(m));
                            }
                        }
                    }
                }
            }
        }
        return world;
    }

    private static int roomsUnreachable(NetherFloorSpireShape shape, Map<Long, Kind> world) {
        NetherFloorSpireRoute.Blocks blocks = (x, y, z) -> {
            Kind k = world.get(key(x, y, z));
            return k != null ? k : y > SURFACE ? Kind.AIR : Kind.SOLID;
        };
        NetherFloorSpireRoute.Report report = NetherFloorSpireRoute.check(shape, blocks, NetherFloorSpireRoute.protectedRegion(shape));
        return report.roomsUnreachable();
    }

    private static void writePlanIsChunkOrderIndependent(NetherFloorSpireShape shape, NetherFloorSpireConflicts.NaturalBlocks natural) {
        List<int[]> boxes = shape.pieceBoxes();
        Map<Long, Material> whole = new HashMap<>();
        int[] span = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int[] b : boxes) {
            for (int x = b[0]; x <= b[3]; x++) {
                for (int z = b[2]; z <= b[5]; z++) {
                    for (int y = b[1]; y <= b[4]; y++) {
                        Material m = shape.materialAt(x, y, z);
                        if (m != null && natural != null) {
                            m = NetherFloorSpireConflicts.dungeonWrite(shape, natural, x, y, z, m);
                        }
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
        assertTrue(span[0] <= START_CHUNK_X - 1 && span[2] >= START_CHUNK_X + 1, "the tower crosses both x seams");
        assertTrue(span[1] <= START_CHUNK_Z - 1 && span[3] >= START_CHUNK_Z + 1, "the tower crosses both z seams");
        // The corridors cross chunk seams too.
        boolean corridorCrossesSeam = false;
        for (int[] c : shape.corridorBoxes()) {
            corridorCrossesSeam |= Math.floorDiv(c[0], 16) != Math.floorDiv(c[3], 16) || Math.floorDiv(c[2], 16) != Math.floorDiv(c[5], 16);
        }
        for (int[] c : shape.dungeonBoxes()) {
            corridorCrossesSeam |= Math.floorDiv(c[0], 16) != Math.floorDiv(c[3], 16) || Math.floorDiv(c[2], 16) != Math.floorDiv(c[5], 16);
        }
        assertTrue(corridorCrossesSeam);
        List<int[]> chunks = new ArrayList<>();
        for (int x = span[0]; x <= span[2]; x++) {
            for (int z = span[1]; z <= span[3]; z++) {
                chunks.add(new int[] {x, z});
            }
        }
        Random random = new Random(42);
        for (int run = 0; run < 3; run++) {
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
                            (x, y, z) -> false, natural,
                            (x, y, z, m) -> assertNull(written.put(key(x, y, z), m), "written twice at " + x + "," + y + "," + z));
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

    /** Depth of a dungeon's storey: 0 just under the entrance, 1 at the lowest storey. */
    private static double depth(NetherFloorSpireShape shape, NetherFloorSpireShape.Dungeon d) {
        int e = shape.tower().entranceY();
        return (e - d.floorY()) / (double) (e - shape.lowestFloorY());
    }

    @Test
    void dungeonsAreSmallAndShortHighUpAndGrowWithDepthWithinTheCap() {
        double[] shallow = new double[4];
        double[] deep = new double[4];
        int towersWithDungeons = 0;
        for (int i = 0; i < 40; i++) {
            NetherFloorSpireShape shape = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            List<NetherFloorSpireShape.Dungeon> dungeons = shape.tower().dungeons();
            assertTrue(shape.tower().branches().isEmpty(), "new towers get dungeons, not straight branches");
            assertTrue(dungeons.size() <= NetherFloorSpireTower.MAX_DUNGEONS);
            towersWithDungeons += dungeons.isEmpty() ? 0 : 1;
            java.util.Set<Integer> storeys = new java.util.HashSet<>();
            for (NetherFloorSpireShape.Dungeon d : dungeons) {
                int j = shape.storeyOf(d);
                assertTrue(j < 0 && j >= shape.lowestStorey(), "below the entrance, on a storey");
                assertTrue(storeys.add(j), "one dungeon per storey");
                assertFalse(storeys.contains(j + 1) || storeys.contains(j - 1), "never on the storey right next to another");
                assertTrue(d.rooms() >= 1 && d.rooms() <= NetherFloorSpireTower.MAX_ROOMS, "seed " + i + ": " + d.rooms() + " rooms");
                assertTrue(d.reach() <= NetherFloorSpireShape.DUNGEON_MAX_REACH, "seed " + i + ": reach " + d.reach());
                assertFalse(d.rects().get(0).room(), "it starts with the spur");
                for (int k = 0; k < d.rects().size(); k++) {
                    NetherFloorSpireShape.Rect r = d.rects().get(k);
                    if (r.room()) {
                        assertTrue(Math.max(r.x1() - r.x0(), r.z1() - r.z0()) + 1 <= NetherFloorSpireTower.MAX_ROOM_SIDE);
                    } else {
                        assertTrue(r.x1() - r.x0() + 1 == 3 || r.z1() - r.z0() + 1 == 3, "passages are three wide");
                        if (k > 0) {
                            assertTrue(Math.max(r.x1() - r.x0(), r.z1() - r.z0()) + 1 <= NetherFloorSpireTower.MAX_PASSAGE);
                        }
                    }
                    if (k > 0) {
                        assertFalse(NetherFloorSpireTower.touchesOutline(shape, r, d.floorY()), "seed " + i + ": only the spur crosses the shell");
                    }
                }
                double dep = depth(shape, d);
                double[] bucket = dep < 0.35 ? shallow : dep > 0.65 ? deep : null;
                if (bucket != null) {
                    bucket[0]++;
                    bucket[1] += d.rooms();
                    bucket[2] += d.floorArea();
                    bucket[3] += d.reach();
                }
            }
        }
        assertTrue(towersWithDungeons >= 36, towersWithDungeons + " of 40 towers have a dungeon");
        assertTrue(shallow[0] > 5 && deep[0] > 5, "both shallow and deep dungeons occur");
        String averages = String.format("shallow rooms %.1f area %.0f reach %.1f; deep rooms %.1f area %.0f reach %.1f",
                shallow[1] / shallow[0], shallow[2] / shallow[0], shallow[3] / shallow[0], deep[1] / deep[0], deep[2] / deep[0],
                deep[3] / deep[0]);
        System.out.println("spire dungeons over 40 towers: " + averages);
        assertTrue(deep[1] / deep[0] > shallow[1] / shallow[0] + 1.5, averages);
        assertTrue(deep[2] / deep[0] > 2.5 * (shallow[2] / shallow[0]), averages);
        assertTrue(deep[3] / deep[0] > shallow[3] / shallow[0] + 6, averages);
    }

    @Test
    void dungeonsNeverFillNaturalAirAndAMetCaveStaysAWayIn() {
        int openings = 0;
        int ways = 0;
        int boundaryFluid = 0;
        for (int i = 0; i < 10; i++) {
            NetherFloorSpireShape shape = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            for (NetherFloorSpireShape.Dungeon d : shape.tower().dungeons()) {
                // A cave: a level passage of natural air (floor at the dungeon's floor row) that runs through the
                // last room's far wall and on, plus a pool of fluid inside the first room.
                NetherFloorSpireShape.Rect last = d.rects().get(d.rects().size() - 1);
                NetherFloorSpireShape.Rect firstRoom = d.rects().stream().filter(NetherFloorSpireShape.Rect::room).findFirst().orElseThrow();
                int f = d.floorY();
                int caveX = CX + Math.floorDiv(last.x0() + last.x1(), 2);
                int caveZ0 = CZ + last.z1() - 1;
                int poolX = CX + firstRoom.x0();
                int poolZ = CZ + firstRoom.z0();
                NetherFloorSpireConflicts.NaturalBlocks natural = (x, y, z) -> {
                    if (x >= poolX - 2 && x <= poolX && z == poolZ && y >= f + 1 && y <= f + 2) {
                        return NetherFloorSpireConflicts.Natural.FLUID;
                    }
                    if (Math.abs(x - caveX) <= 1 && z >= caveZ0 && z <= caveZ0 + 12 && y > f && y <= f + 3) {
                        return NetherFloorSpireConflicts.Natural.OPEN;
                    }
                    return NetherFloorSpireConflicts.Natural.SOLID;
                };
                Map<Long, Material> world = new HashMap<>();
                int[] box = shape.dungeonBox(d);
                for (int x = box[0] - 1; x <= box[3] + 1; x++) {
                    for (int z = box[2] - 1; z <= box[5] + 14; z++) {
                        for (int y = f - 1; y <= box[4] + 1; y++) {
                            NetherFloorSpireConflicts.Natural n = natural.at(x, y, z);
                            // MAGMA stands in for a natural fluid so a left fluid can be told from a sealed one.
                            world.put(key(x, y, z), n == NetherFloorSpireConflicts.Natural.OPEN ? Material.AIR
                                    : n == NetherFloorSpireConflicts.Natural.FLUID ? Material.MAGMA : Material.BLACKSTONE);
                        }
                    }
                }
                List<int[]> boxes = shape.pieceBoxes();
                for (int piece = 0; piece < boxes.size(); piece++) {
                    int[] b = boxes.get(piece);
                    int y0 = Math.max(b[1], f - 1);
                    int y1 = Math.min(b[4], box[4] + 1);
                    if (y0 > y1) {
                        continue;
                    }
                    NetherFloorSpireConflicts.plan(shape, null, boxes, piece, Math.max(b[0], box[0]), y0, Math.max(b[2], box[2]),
                            Math.min(b[3], box[3]), y1, Math.min(b[5], box[5]), List.of(), (x, y, z) -> false, natural, (x, y, z, m) -> {
                                if (shape.dungeonOutside(x, y, z)) {
                                    NetherFloorSpireConflicts.Natural n = natural.at(x, y, z);
                                    assertTrue(m == Material.AIR ? n == NetherFloorSpireConflicts.Natural.SOLID
                                            : n != NetherFloorSpireConflicts.Natural.OPEN, "dungeon block " + m + " into " + n);
                                }
                                world.put(key(x, y, z), m);
                            });
                }
                // The fluid in the room is sealed, neither drained into the room nor left open beside its air;
                // the cave's air where the room's far wall would be stays air.
                assertEquals(Material.BLACKSTONE, world.get(key(poolX, f + 1, poolZ)), "a fluid in the room is sealed with blackstone");
                // Deliberate liquid policy at the boundary: a fluid cell where the dungeon has a floor, wall or ceiling
                // block takes that block (it seals the fluid out of the dungeon's air); a fluid cell the dungeon does not
                // draw is left untouched.
                for (int fx = poolX - 2; fx <= poolX; fx++) {
                    for (int fy = f + 1; fy <= f + 2; fy++) {
                        Material drawn = shape.materialAt(fx, fy, poolZ);
                        if (!shape.dungeonOutside(fx, fy, poolZ) || drawn == null) {
                            if (!shape.inDungeon(fx, fy, poolZ) && !shape.insideOutline(fx, fy, poolZ)) {
                                assertEquals(Material.MAGMA, world.get(key(fx, fy, poolZ)), "a fluid outside the dungeon is left");
                            }
                            continue;
                        }
                        if (drawn != Material.AIR) {
                            boundaryFluid++;
                            assertEquals(drawn, world.get(key(fx, fy, poolZ)), "a fluid where the dungeon's wall goes takes the wall");
                        }
                    }
                }
                for (int fx = poolX - 2; fx <= poolX; fx++) {
                    for (int fy = f + 1; fy <= f + 2; fy++) {
                        if (world.get(key(fx, fy, poolZ)) != Material.MAGMA) {
                            continue;
                        }
                        for (int side = 0; side < 6; side++) {
                            int nx = fx + (side == 0 ? 1 : side == 1 ? -1 : 0);
                            int ny = fy + (side == 2 ? 1 : side == 3 ? -1 : 0);
                            int nz = poolZ + (side == 4 ? 1 : side == 5 ? -1 : 0);
                            assertFalse(world.get(key(nx, ny, nz)) == Material.AIR && shape.inDungeon(nx, ny, nz),
                                    "no fluid next to the dungeon's air at " + nx + " " + ny + " " + nz);
                        }
                    }
                }
                for (int z = CZ + last.z1() + 1; z <= CZ + last.z1() + 1; z++) {
                    for (int y = f + 1; y <= f + 3; y++) {
                        if (shape.materialAt(caveX, y, z) != null && shape.materialAt(caveX, y, z) != Material.AIR) {
                            openings++;
                            assertEquals(Material.AIR, world.get(key(caveX, y, z)), "the wall is left open where the cave is");
                        }
                    }
                }
                // Walk from the storey into the cave beyond the wall, on what was written over the natural world.
                NetherFloorSpireRoute.Blocks blocks = (x, y, z) -> {
                    Material m = world.get(key(x, y, z));
                    if (m == null) {
                        m = shape.materialAt(x, y, z);
                    }
                    return NetherFloorSpireRoute.kindOf(m);
                };
                Pos start = NetherFloorSpireRoute.storeyFloor(shape, shape.storeyOf(d));
                Pos inCave = new Pos(caveX, f, CZ + last.z1() + 4);
                if (NetherFloorSpireRoute.walk(blocks, start, inCave, (x, y, z) -> Math.abs(y - f) <= 6, 400_000) != null
                        && NetherFloorSpireRoute.walk(blocks, inCave, start, (x, y, z) -> Math.abs(y - f) <= 6, 400_000) != null) {
                    ways++;
                }
            }
        }
        assertTrue(openings > 0, "some dungeon walls met the cave and were left open");
        assertTrue(ways > 0, "the opening is a usable way between the stairs and the cave, both ways");
        assertTrue(boundaryFluid > 0, "some fluid sat where a dungeon wall goes");
    }

    @Test
    void dungeonsKeepOutOfTheLavaSeaTheLateCarvedSeamAndSeaFloors() {
        FlatTerrain lava = new FlatTerrain(SURFACE, BAND_FLOOR);
        lava.lavaSeaTop = BAND_USABLE_TOP; // native lava on: the sea fills every usable air row of the band
        FlatTerrain seam = new FlatTerrain(SURFACE, BAND_FLOOR);
        seam.lateFrom = -200;
        seam.lateTo = -168;
        FlatTerrain sea = new FlatTerrain(SURFACE, BAND_FLOOR);
        java.util.Arrays.fill(sea.waterSide, true);
        for (FlatTerrain terrain : List.of(lava, seam, sea)) {
            int dungeons = 0;
            for (int i = 0; i < 15; i++) {
                NetherFloorSpireShape shape = plannedTower(seed(i), terrain);
                assertTrue(NetherFloorSpireRoute.check(shape, NetherFloorSpireRoute.ofShape(shape),
                        NetherFloorSpireRoute.protectedRegion(shape)).ok(), "seed " + i + ": the stairs still work both ways");
                for (NetherFloorSpireShape.Dungeon d : shape.tower().dungeons()) {
                    dungeons++;
                    int[] box = shape.dungeonBox(d);
                    for (int x = box[0]; x <= box[3]; x++) {
                        for (int z = box[2]; z <= box[5]; z++) {
                            for (int y = box[1]; y <= box[4]; y++) {
                                if (!shape.dungeonOutside(x, y, z)) {
                                    continue;
                                }
                                assertFalse(terrain.lava(x, y, z), "seed " + i + ": dungeon block in the lava sea at " + x + "," + y + "," + z);
                                assertFalse(terrain.lateCarve(x, y, z), "seed " + i + ": dungeon block in the late-carved seam");
                                assertFalse(terrain.water(x, z) && y >= terrain.floorY(x, z) - 1, "seed " + i + ": right under a sea floor");
                            }
                        }
                    }
                }
            }
            assertTrue(dungeons > 0, "dungeons still fit elsewhere");
        }
    }

    @Test
    void aDungeonEndsWhereTheOverworldPutsAFluidInsteadOfSealingAWayThrough() {
        int trials = 0;
        for (int i = 0; i < 20 && trials < 6; i++) {
            NetherFloorSpireShape dry = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            for (NetherFloorSpireShape.Dungeon d : dry.tower().dungeons()) {
                if (d.rects().size() < 3) {
                    continue;
                }
                // Drown the dungeon's second rect (and everything past it on that side) in aquifer lava.
                NetherFloorSpireShape.Rect drowned = d.rects().get(1);
                FlatTerrain wet = new FlatTerrain(SURFACE, BAND_FLOOR);
                wet.fluidBox = new int[] {CX + drowned.x0(), d.floorY() + 1, CZ + drowned.z0(), CX + drowned.x1(),
                        d.floorY() + drowned.height(), CZ + drowned.z1()};
                NetherFloorSpireShape shape = plannedTower(seed(i), wet);
                trials++;
                NetherFloorSpireRoute.Report report = NetherFloorSpireRoute.check(shape, NetherFloorSpireRoute.ofShape(shape),
                        NetherFloorSpireRoute.protectedRegion(shape));
                assertTrue(report.ok(), "seed " + i + ": the stairs still work both ways: " + report);
                assertEquals(0, report.roomsUnreachable(), "seed " + i + ": every room kept is reachable: " + report.firstRoomUnreachable());
                for (NetherFloorSpireShape.Dungeon kept : shape.tower().dungeons()) {
                    for (NetherFloorSpireShape.Rect r : kept.rects()) {
                        for (int x = CX + r.x0(); x <= CX + r.x1(); x++) {
                            for (int z = CZ + r.z0(); z <= CZ + r.z1(); z++) {
                                for (int y = kept.floorY() + 1; y <= kept.floorY() + r.height(); y++) {
                                    assertFalse(!shape.insideOutline(x, y, z) && wet.fluid(x, y, z),
                                            "seed " + i + ": a dungeon's space planned into the fluid at " + x + "," + y + "," + z);
                                }
                            }
                        }
                    }
                }
                break;
            }
        }
        assertTrue(trials > 0, "some tower had a dungeon of three rects or more to drown");
    }

    /**
     * Generation as each chunk sees it: the references the core chunks hold, with a start's pieces readable only
     * within {@value NetherFloorSpireConflicts#DECORATION_READ_RADIUS} chunks of the chunk decorating, the decision
     * that chunk makes, and the blocks it writes, chunk by chunk in the given order.
     */
    private static Map<Long, Material> generateChunkByChunk(NetherFloorSpireShape shape, List<NetherFloorSpireConflicts.Reference> refs,
            boolean reverse) {
        int[] span = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int[] b : shape.pieceBoxes()) {
            span[0] = Math.min(span[0], Math.floorDiv(b[0], 16));
            span[1] = Math.min(span[1], Math.floorDiv(b[2], 16));
            span[2] = Math.max(span[2], Math.floorDiv(b[3], 16));
            span[3] = Math.max(span[3], Math.floorDiv(b[5], 16));
        }
        List<int[]> chunks = new ArrayList<>();
        for (int x = span[0]; x <= span[2]; x++) {
            for (int z = span[1]; z <= span[3]; z++) {
                chunks.add(new int[] {x, z});
            }
        }
        if (reverse) {
            Collections.reverse(chunks);
        }
        List<int[]> otherBoxes = new ArrayList<>();
        for (NetherFloorSpireConflicts.Reference r : refs) {
            otherBoxes.addAll(r.pieceBoxes());
        }
        Map<Long, Material> written = new HashMap<>();
        for (int[] chunk : chunks) {
            List<NetherFloorSpireConflicts.Reference> seen = new ArrayList<>();
            for (NetherFloorSpireConflicts.Reference r : refs) {
                boolean readable = Math.max(Math.abs(r.startChunkX() - chunk[0]), Math.abs(r.startChunkZ() - chunk[1]))
                        <= NetherFloorSpireConflicts.DECORATION_READ_RADIUS;
                seen.add(new NetherFloorSpireConflicts.Reference(r.structure(), r.startChunkX(), r.startChunkZ(),
                        readable ? r.pieceBoxes() : null));
            }
            NetherFloorSpireConflicts.Decision decision = NetherFloorSpireConflicts.decide(shape, seen);
            NetherFloorSpireShape built = decision.shape();
            List<int[]> boxes = built.pieceBoxes();
            for (int piece = 0; piece < boxes.size(); piece++) {
                int[] b = boxes.get(piece);
                int x0 = Math.max(b[0], chunk[0] * 16);
                int x1 = Math.min(b[3], chunk[0] * 16 + 15);
                int z0 = Math.max(b[2], chunk[1] * 16);
                int z1 = Math.min(b[5], chunk[1] * 16 + 15);
                if (x0 > x1 || z0 > z1) {
                    continue;
                }
                NetherFloorSpireConflicts.plan(built, decision.conflict(), boxes, piece, x0, b[1], z0, x1, b[4], z1, otherBoxes,
                        (x, y, z) -> false, (x, y, z, m) -> assertNull(written.put(key(x, y, z), m), "written twice at " + x + "," + y + "," + z));
            }
        }
        return written;
    }

    @Test
    void aStartOnTheFarSideOfTheTowerLeavesOutWholeTheDungeonsThatCannotReadItInEitherChunkOrder() {
        int trials = 0;
        for (int i = 0; i < 40 && trials < 4; i++) {
            NetherFloorSpireShape shape = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            int limit = NetherFloorSpireConflicts.maxReadStartDistance(shape);
            assertTrue(limit >= 6 && limit <= NetherFloorSpireConflicts.MAX_READ_START_DISTANCE, "seed " + i + ": " + limit);
            assertTrue(NetherFloorSpireConflicts.towerChunkReach(shape) + limit <= NetherFloorSpireConflicts.DECORATION_READ_RADIUS);
            for (NetherFloorSpireShape.Dungeon far : shape.tower().dungeons()) {
                int[] box = shape.dungeonBox(far);
                int west = START_CHUNK_X - Math.floorDiv(box[0], 16);
                int east = Math.floorDiv(box[3], 16) - START_CHUNK_X;
                int north = START_CHUNK_Z - Math.floorDiv(box[2], 16);
                int south = Math.floorDiv(box[5], 16) - START_CHUNK_Z;
                int reach = Math.max(Math.max(west, east), Math.max(north, south));
                if (reach + limit <= NetherFloorSpireConflicts.DECORATION_READ_RADIUS) {
                    continue;
                }
                // An unrelated start as far out on the opposite side as is still read, its one piece nowhere near the spire.
                int rx = START_CHUNK_X + (reach == west ? limit : reach == east ? -limit : 0);
                int rz = START_CHUNK_Z + (reach == west || reach == east ? 0 : reach == north ? limit : -limit);
                List<int[]> farPiece = List.<int[]>of(new int[] {rx * 16 + 2, -40, rz * 16 + 2, rx * 16 + 12, -30, rz * 16 + 12});
                List<NetherFloorSpireConflicts.Reference> refs = List.of(new NetherFloorSpireConflicts.Reference("minecraft:mineshaft", rx, rz, farPiece));
                NetherFloorSpireShape expected = NetherFloorSpireConflicts.readableDungeons(shape, refs);
                assertFalse(expected.tower().dungeons().contains(far), "seed " + i + ": the dungeon that cannot read the start is left out");
                assertEquals(expected.tower().dungeons().size(), (int) shape.tower().dungeons().stream().filter(d -> {
                    int[] b = shape.dungeonBox(d);
                    return NetherFloorSpireConflicts.chunkDistance(rx, rz, b) <= NetherFloorSpireConflicts.DECORATION_READ_RADIUS;
                }).count(), "seed " + i + ": every dungeon that can read it is kept");
                trials++;

                Map<Long, Material> forward = generateChunkByChunk(shape, refs, false);
                Map<Long, Material> backward = generateChunkByChunk(shape, refs, true);
                assertEquals(forward, backward, "seed " + i + ": the same blocks whichever chunk goes first");
                // Exactly the spire without that dungeon: the whole tower, every other dungeon whole, no part of the one left out.
                Map<Long, Material> whole = new HashMap<>();
                List<int[]> boxes = expected.pieceBoxes();
                for (int piece = 0; piece < boxes.size(); piece++) {
                    int[] b = boxes.get(piece);
                    NetherFloorSpireConflicts.plan(expected, null, boxes, piece, b[0], b[1], b[2], b[3], b[4], b[5], farPiece,
                            (x, y, z) -> false, (x, y, z, m) -> whole.put(key(x, y, z), m));
                }
                assertEquals(whole, forward, "seed " + i + ": the tower and the kept dungeons are whole");
                for (int x = box[0]; x <= box[3]; x++) {
                    for (int z = box[2]; z <= box[5]; z++) {
                        for (int y = box[1]; y <= box[4]; y++) {
                            if (shape.dungeonOutside(x, y, z) && !expected.inDungeon(x, y, z)) {
                                assertFalse(forward.containsKey(key(x, y, z)), "seed " + i + ": part of the left-out dungeon built at "
                                        + x + "," + y + "," + z);
                            }
                        }
                    }
                }
                NetherFloorSpireRoute.Report report = NetherFloorSpireRoute.check(expected, NetherFloorSpireRoute.ofShape(expected),
                        NetherFloorSpireRoute.protectedRegion(expected));
                assertTrue(report.ok(), "seed " + i + ": the stairs still work both ways");
                assertEquals(0, report.roomsUnreachable(), "seed " + i + ": every kept room is reachable");

                // The same start on the dungeon's own side is in reach of every chunk: nothing is left out.
                int nx = 2 * START_CHUNK_X - rx;
                int nz = 2 * START_CHUNK_Z - rz;
                List<NetherFloorSpireConflicts.Reference> near = List.of(new NetherFloorSpireConflicts.Reference("minecraft:mineshaft",
                        START_CHUNK_X + Integer.signum(nx - START_CHUNK_X) * 2, START_CHUNK_Z + Integer.signum(nz - START_CHUNK_Z) * 2,
                        List.<int[]>of(new int[] {CX + 200, -40, CZ + 200, CX + 210, -30, CZ + 210})));
                assertEquals(shape.tower(), NetherFloorSpireConflicts.readableDungeons(shape, near).tower(), "seed " + i);
                assertEquals(generateChunkByChunk(shape, near, false).size(), generateChunkByChunk(shape, near, true).size());

                // A start whose piece really crosses the stair core still rejects the whole spire from every chunk.
                int[] core = NetherFloorSpireConflicts.coreBox(shape);
                List<NetherFloorSpireConflicts.Reference> across = List.of(refs.get(0), new NetherFloorSpireConflicts.Reference(
                        "minecraft:trial_chambers", START_CHUNK_X, START_CHUNK_Z, List.<int[]>of(new int[] {core[0] - 3, -60, core[2] - 3,
                                core[3] + 3, -50, core[5] + 3})));
                assertTrue(generateChunkByChunk(shape, across, false).isEmpty(), "seed " + i + ": a real crossing still rejects it");
                assertTrue(generateChunkByChunk(shape, across, true).isEmpty(), "seed " + i);
                // And a start further out than every tower chunk can read rejects it too, from every chunk.
                List<NetherFloorSpireConflicts.Reference> tooFar = List.of(new NetherFloorSpireConflicts.Reference("minecraft:mineshaft",
                        START_CHUNK_X + limit + 1, START_CHUNK_Z, farPiece));
                assertTrue(generateChunkByChunk(shape, tooFar, false).isEmpty(), "seed " + i);
                break;
            }
        }
        assertTrue(trials > 0, "some tower had a dungeon reaching far enough to test");
    }

    @Test
    void anotherStructureAcrossTheEntranceRejectsTheTowerButOneAcrossADungeonOrTheFlankDoesNot() {
        NetherFloorSpireShape shape = plannedTower(seed(1), new FlatTerrain(SURFACE, BAND_FLOOR));
        NetherFloorSpireShape.Dungeon dungeon = shape.tower().dungeons().get(0);
        assertNull(NetherFloorSpireConflicts.conflict(shape, List.of()));
        for (int[] chunk : NetherFloorSpireConflicts.referenceChunks(shape)) {
            assertTrue(Math.abs(chunk[0] - START_CHUNK_X) <= 1 && Math.abs(chunk[1] - START_CHUNK_Z) <= 1);
        }
        int[] in = shape.corridorBoxes().get(0);
        int[] acrossEntrance = {in[3] - 1, in[1], in[5] - 1, in[3] + 6, in[1] + 2, in[5] + 6};
        assertNotNull(NetherFloorSpireConflicts.conflict(shape, List.of(new NetherFloorSpireConflicts.Reference("minecraft:mineshaft",
                Math.floorDiv(in[3], 16), Math.floorDiv(in[5], 16), List.of(acrossEntrance)))));
        NetherFloorSpireShape.Rect room = dungeon.rects().stream().filter(NetherFloorSpireShape.Rect::room).findFirst().orElseThrow();
        Pos centre = NetherFloorSpireRoute.roomCentre(shape, dungeon, room);
        int[] acrossRoom = {centre.x() - 2, centre.y(), centre.z() - 2, centre.x() + 2, centre.y() + 2, centre.z() + 2};
        assertNull(NetherFloorSpireConflicts.conflict(shape, List.of(new NetherFloorSpireConflicts.Reference("minecraft:mineshaft",
                Math.floorDiv(centre.x(), 16), Math.floorDiv(centre.z(), 16), List.of(acrossRoom)))),
                "a dungeon is not protected: the other structure's box is left untouched instead");
        // Inside that other structure's box, the dungeon writes nothing.
        List<int[]> boxes = shape.pieceBoxes();
        for (int piece = 0; piece < boxes.size(); piece++) {
            int[] b = boxes.get(piece);
            NetherFloorSpireConflicts.plan(shape, null, boxes, piece, b[0], b[1], b[2], b[3], b[4], b[5], List.of(acrossRoom),
                    (x, y, z) -> false, (x, y, z) -> NetherFloorSpireConflicts.Natural.SOLID, (x, y, z, m) -> assertFalse(
                            x >= acrossRoom[0] && x <= acrossRoom[3] && y >= acrossRoom[1] && y <= acrossRoom[4] && z >= acrossRoom[2]
                                    && z <= acrossRoom[5], "wrote inside another structure at " + x + "," + y + "," + z));
        }
        int d = (shape.tower().entranceDir() + 1) & 3;
        int x = CX + NetherFloorSpireShape.DX[d] * 9;
        int z = CZ + NetherFloorSpireShape.DZ[d] * 9;
        int[] flank = {x - 1, 0, z - 1, x + 1, 10, z + 1};
        assertNull(NetherFloorSpireConflicts.conflict(shape, List.of(new NetherFloorSpireConflicts.Reference("minecraft:mineshaft",
                START_CHUNK_X, START_CHUNK_Z, List.of(flank)))));
    }

    @Test
    void theSavedLayoutRoundTripsAndTowersSavedByEarlierBuildsStillLoad() {
        for (int i = 0; i < 20; i++) {
            NetherFloorSpireShape.Tower t = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR)).tower();
            int[] saved = t.toArray();
            assertEquals(t, NetherFloorSpireShape.Tower.fromArray(saved));
            if (!t.dungeons().isEmpty()) {
                assertEquals(NetherFloorSpireShape.LAYOUT_V3, saved[0]);
            }
            assertNull(NetherFloorSpireShape.Tower.fromArray(java.util.Arrays.copyOf(saved, saved.length - 1)), "a cut layout reads as none");
        }
        int[] old = {SURFACE, NetherFloorSpireShape.WEST, 9, -244, NetherFloorSpireShape.EAST, 6, -246, 11};
        NetherFloorSpireShape.Tower legacy = NetherFloorSpireShape.Tower.fromArray(old);
        assertNotNull(legacy);
        assertEquals(1, legacy.branches().size());
        NetherFloorSpireShape.Branch exit = legacy.branches().get(0);
        assertTrue(exit.open() && exit.guarded(), "the saved lower exit stays open and protected as it was built");
        assertEquals(-246, exit.landingY());
        assertEquals(11, exit.end());
        assertEquals(legacy, NetherFloorSpireShape.Tower.fromArray(legacy.toArray()));
        // The branch build's layout: entrance, count, six numbers per branch (open dead end flags).
        int[] branchBuild = {SURFACE, NetherFloorSpireShape.WEST, 9, 2,
                SURFACE - 12, NetherFloorSpireShape.SOUTH | 4, 12, SURFACE - 12, 14, 0,
                SURFACE - 30, NetherFloorSpireShape.NORTH, 7, SURFACE - 30, 6, 0};
        NetherFloorSpireShape.Tower branched = NetherFloorSpireShape.Tower.fromArray(branchBuild);
        assertNotNull(branched);
        assertEquals(2, branched.branches().size());
        assertTrue(branched.dungeons().isEmpty());
        assertTrue(branched.branches().get(0).open() && !branched.branches().get(1).open());
        assertEquals(java.util.Arrays.toString(branchBuild), java.util.Arrays.toString(branched.toArray()), "saved the same way again");
        assertNull(NetherFloorSpireShape.Tower.fromArray(new int[] {1, 2, 3}));
        assertNull(NetherFloorSpireShape.Tower.fromArray(new int[] {NetherFloorSpireShape.LAYOUT_V3, 1, 2}));
    }

    @Test
    void theTowerFitsTheReachForEveryShellWidthAndStaysWithinThreeChunksOfItsStart() {
        for (int i = 0; i < 200; i++) {
            NetherFloorSpireShape shape = plannedTower(seed(i), new FlatTerrain(SURFACE, BAND_FLOOR));
            for (int[] box : shape.pieceBoxes()) {
                assertTrue(Math.floorDiv(box[0], 16) >= START_CHUNK_X - 3 && Math.floorDiv(box[3], 16) <= START_CHUNK_X + 3, "seed " + i);
                assertTrue(Math.floorDiv(box[2], 16) >= START_CHUNK_Z - 3 && Math.floorDiv(box[5], 16) <= START_CHUNK_Z + 3, "seed " + i);
            }
            for (int[] box : shape.corridorBoxes()) {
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
