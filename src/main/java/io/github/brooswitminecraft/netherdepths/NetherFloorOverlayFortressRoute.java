package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.Box;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayPortalFrameFit.Layout;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayPortalFrameFit.Part;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Whether a player standing in an overlay fortress can walk to a frame on a landing outside it
 * ({@link NetherFloorOverlayFortressPortal}). Pure rules, no Minecraft types, so every case is checked by plain unit
 * tests; the terrain comes in through {@link Terrain}.
 *
 * <p>The route starts on the start bridge crossing's walkway, the one fortress walkway whose blocks are known exactly
 * at generation time (vanilla's crossing: a plus-shaped bridge with brick floor at piece rows 3 and 4, walkway air at
 * rows 5 to 7 over its middle three columns, a one-block brick railing at row 5 on the arms' outer columns, and open
 * corners the fortress does not write). Every other fortress piece connects to it, so a route from it is a route from
 * the fortress. The crossing's openings to the cave are its unconnected arm ends and its railings, which a player can
 * hop (one block up) into an open corner. Everything is modelled at block level, in this priority:
 * <ol>
 *   <li>inside the frame's write box, what the frame piece leaves: blackstone floor and obsidian solid, pocket air,
 *       a lit portal's blocks impassable, and a shell that keeps cave air as air and turns everything else solid;</li>
 *   <li>inside the start crossing's box, the crossing as above; its support rows (0 to 2) under the arms are not
 *       known exactly, so they are impassable and no floor;</li>
 *   <li>inside any other fortress piece's box, or under any piece's footprint (where its pillars drop), impassable
 *       and no floor: the route never claims a way through or under a piece it does not model;</li>
 *   <li>everywhere else, the band's terrain as {@link Terrain} reports it.</li>
 * </ol>
 *
 * <p>A player stands at a block when the block under it is solid and its feet and head blocks are clear. A step goes
 * to one of the four horizontal neighbours, level, one block up (with a clear block over the head before the jump) or
 * one block down (with the neighbour's block at head height clear), so every route can be walked back the same way.
 * The search is a breadth-first search in a fixed order, kept inside a box around the crossing and the frame
 * ({@value #SEARCH_MARGIN} blocks of margin, {@value #ROWS_BELOW} rows below and {@value #ROWS_ABOVE} above the lower
 * and higher of the two standing heights) and stopped after {@value #MAX_STANDS} standing places, so it is bounded and
 * the same every time.
 */
public final class NetherFloorOverlayFortressRoute {

    /** Horizontal blocks the search may go beyond the crossing and the frame's write box. */
    public static final int SEARCH_MARGIN = 8;
    /** Rows the search may stand below the lower of the walkway and the frame pocket. */
    public static final int ROWS_BELOW = 4;
    /** Rows the search may stand above the higher of the walkway and the frame pocket. */
    public static final int ROWS_ABOVE = 6;
    /** Standing places the search visits at most before it gives up. */
    public static final int MAX_STANDS = 4096;

    /** The crossing's walkway air rows, above the piece's lowest row. */
    public static final int WALKWAY_AIR_LOW = NetherFloorOverlayFortressPortal.WALKWAY_FLOOR + 1;
    public static final int WALKWAY_AIR_HIGH = WALKWAY_AIR_LOW + 2;
    /** The crossing's brick floor rows. */
    public static final int FLOOR_LOW = NetherFloorOverlayFortressPortal.WALKWAY_FLOOR - 1;

    private static final int[][] STEPS = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
    private static final int[] RISES = {0, 1, -1};

    private NetherFloorOverlayFortressRoute() {
    }

    /** What a block is for walking. */
    public enum Cell {
        /** Clear: a player's feet or head can be in it. Never a fluid. */
        AIR,
        /** Solid: a floor a player can stand on. */
        SOLID,
        /** Neither: fluid, or not known at generation time. Never walked through, never stood on. */
        BLOCKED
    }

    /**
     * The band's terrain outside the fortress: {@link Cell#SOLID} where the pure Nether terrain is solid,
     * {@link Cell#AIR} where it is open and dry, {@link Cell#BLOCKED} where it may hold fluid or is not the pure
     * Nether terrain (near the seam, near Deep Dark, outside the band).
     */
    @FunctionalInterface
    public interface Terrain {
        Cell at(int x, int y, int z);
    }

    /**
     * A route that was found: its length in steps, how many standing places were visited, and where it leaves the
     * start crossing's box (the first standing place outside it), as x, y, z.
     */
    public record Route(int steps, int visited, int exitX, int exitY, int exitZ) {
    }

    /** The feet row of a player on the crossing's walkway. */
    public static int walkwayFeetY(Box start) {
        return start.minY() + WALKWAY_AIR_LOW;
    }

    /**
     * The shortest route from the start crossing's walkway to a standing place in {@code landing}'s pocket, or empty
     * when there is none inside the search box and the standing-place limit.
     *
     * @param pieces  the fortress's placed piece boxes, the start among them, the frame not among them
     * @param start   the start piece's box (the bridge crossing)
     * @param landing the frame on its floor
     * @param lit     whether the frame's interior is portal blocks
     */
    public static Optional<Route> find(List<Box> pieces, Box start, Layout landing, boolean lit, Terrain terrain) {
        World world = new World(pieces, start, landing, lit, terrain);
        Box write = landing.writeBox();
        Box pocket = landing.pocketBox();
        int walkFeet = walkwayFeetY(start);
        int pocketFeet = landing.worldY(1);
        int minX = Math.min(start.minX(), write.minX()) - SEARCH_MARGIN;
        int maxX = Math.max(start.maxX(), write.maxX()) + SEARCH_MARGIN;
        int minZ = Math.min(start.minZ(), write.minZ()) - SEARCH_MARGIN;
        int maxZ = Math.max(start.maxZ(), write.maxZ()) + SEARCH_MARGIN;
        int minY = Math.min(walkFeet, pocketFeet) - ROWS_BELOW;
        int maxY = Math.max(walkFeet, pocketFeet) + ROWS_ABOVE;

        Map<Long, Long> parent = new HashMap<>();
        Map<Long, Integer> steps = new HashMap<>();
        ArrayDeque<long[]> queue = new ArrayDeque<>();
        for (int px = 0; px <= start.maxX() - start.minX(); px++) {
            for (int pz = 0; pz <= start.maxZ() - start.minZ(); pz++) {
                if (!inWalkwayAir(px, pz)) {
                    continue;
                }
                int x = start.minX() + px;
                int z = start.minZ() + pz;
                if (world.stand(x, walkFeet, z)) {
                    long key = key(x, walkFeet, z);
                    parent.put(key, key);
                    steps.put(key, 0);
                    queue.add(new long[] {x, walkFeet, z});
                }
            }
        }
        int visited = 0;
        while (!queue.isEmpty() && visited < MAX_STANDS) {
            long[] at = queue.poll();
            visited++;
            int x = (int) at[0];
            int y = (int) at[1];
            int z = (int) at[2];
            long here = key(x, y, z);
            if (y == pocketFeet && contains(pocket, x, y, z)) {
                return Optional.of(route(parent, steps.get(here), visited, here, start));
            }
            for (int[] step : STEPS) {
                int nx = x + step[0];
                int nz = z + step[1];
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) {
                    continue;
                }
                for (int dy : RISES) {
                    int ny = y + dy;
                    if (ny < minY || ny > maxY || !world.stand(nx, ny, nz)) {
                        continue;
                    }
                    if (dy == 1 && world.at(x, y + 2, z) != Cell.AIR) {
                        continue; // no room to jump up
                    }
                    if (dy == -1 && world.at(nx, y + 1, nz) != Cell.AIR) {
                        continue; // no room to walk forward before stepping down
                    }
                    long next = key(nx, ny, nz);
                    if (parent.putIfAbsent(next, here) == null) {
                        steps.put(next, steps.get(here) + 1);
                        queue.add(new long[] {nx, ny, nz});
                    }
                }
            }
        }
        return Optional.empty();
    }

    private static Route route(Map<Long, Long> parent, int length, int visited, long target, Box start) {
        long exit = target;
        long at = target;
        while (true) {
            if (!contains(start, unpackX(at), unpackY(at), unpackZ(at))) {
                exit = at;
            }
            long up = parent.get(at);
            if (up == at) {
                break;
            }
            at = up;
        }
        return new Route(length, visited, unpackX(exit), unpackY(exit), unpackZ(exit));
    }

    /** Whether crossing column {@code (px, pz)} (from the piece's corner) has walkway air over it. */
    public static boolean inWalkwayAir(int px, int pz) {
        int low = NetherFloorOverlayFortressPortal.ARM_LOW + 1;
        int high = NetherFloorOverlayFortressPortal.ARM_HIGH - 1;
        return (px >= low && px <= high) || (pz >= low && pz <= high);
    }

    /** Whether crossing column {@code (px, pz)} is under one of its arms (brick floor, railing or walkway). */
    public static boolean inArm(int px, int pz) {
        int low = NetherFloorOverlayFortressPortal.ARM_LOW;
        int high = NetherFloorOverlayFortressPortal.ARM_HIGH;
        return (px >= low && px <= high) || (pz >= low && pz <= high);
    }

    /**
     * The crossing's own block at piece-local {@code (px, py, pz)}, or {@code null} where the crossing leaves the
     * terrain as it is (its open corners, and above its walkway air).
     */
    public static Cell crossingAt(int px, int py, int pz) {
        if (!inArm(px, pz)) {
            return null;
        }
        if (py >= WALKWAY_AIR_LOW && py <= WALKWAY_AIR_HIGH && inWalkwayAir(px, pz)) {
            return Cell.AIR;
        }
        if (py == WALKWAY_AIR_LOW || (py >= FLOOR_LOW && py < WALKWAY_AIR_LOW)) {
            return Cell.SOLID; // railing, or the brick floor
        }
        if (py < FLOOR_LOW) {
            return Cell.BLOCKED; // supports: not modelled block by block
        }
        return null;
    }

    /** The block model the search walks in. */
    static final class World {
        private final List<Box> pieces;
        private final Box start;
        private final Layout landing;
        private final Box write;
        private final boolean lit;
        private final Terrain terrain;

        World(List<Box> pieces, Box start, Layout landing, boolean lit, Terrain terrain) {
            this.pieces = pieces;
            this.start = start;
            this.landing = landing;
            this.write = landing.writeBox();
            this.lit = lit;
            this.terrain = terrain;
        }

        boolean stand(int x, int y, int z) {
            return at(x, y - 1, z) == Cell.SOLID && at(x, y, z) == Cell.AIR && at(x, y + 1, z) == Cell.AIR;
        }

        Cell at(int x, int y, int z) {
            if (contains(write, x, y, z)) {
                return frameAt(x, y, z);
            }
            if (contains(start, x, y, z)) {
                Cell crossing = crossingAt(x - start.minX(), y - start.minY(), z - start.minZ());
                return crossing != null ? crossing : terrain.at(x, y, z);
            }
            for (Box piece : pieces) {
                if (x >= piece.minX() && x <= piece.maxX() && z >= piece.minZ() && z <= piece.maxZ() && y <= piece.maxY()) {
                    return Cell.BLOCKED; // inside another piece, or under a piece where its pillars drop
                }
            }
            return terrain.at(x, y, z);
        }

        private Cell frameAt(int x, int y, int z) {
            int u = landing.alongX() ? x - landing.x() : z - landing.z();
            int w = landing.alongX() ? z - landing.z() : x - landing.x();
            int v = y - landing.y();
            Part part = NetherFloorOverlayPortalFrameFit.partAt(u, v, w);
            return switch (part) {
                case FLOOR, FRAME -> Cell.SOLID;
                case AIR -> Cell.AIR;
                case INTERIOR -> lit ? Cell.BLOCKED : Cell.AIR;
                case SHELL -> terrain.at(x, y, z) == Cell.AIR ? Cell.AIR : Cell.SOLID;
                case OUTSIDE -> terrain.at(x, y, z);
            };
        }
    }

    static boolean contains(Box box, int x, int y, int z) {
        return x >= box.minX() && x <= box.maxX() && y >= box.minY() && y <= box.maxY() && z >= box.minZ() && z <= box.maxZ();
    }

    /** One long per block, for x and z within 2^25 of the origin and any build height. */
    public static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF);
    }

    private static int unpackX(long key) {
        return (int) (key >> 38) << 6 >> 6;
    }

    private static int unpackZ(long key) {
        return (int) ((key >> 12) & 0x3FFFFFF) << 6 >> 6;
    }

    private static int unpackY(long key) {
        return (int) (key & 0xFFF) << 20 >> 20;
    }
}
