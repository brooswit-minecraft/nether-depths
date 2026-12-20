package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Walks a Nether Spire tower the way a player does, on any block source: the shape's own blocks in unit tests,
 * or the world's actual blocks in the read-only command and the QA probe. Free of Minecraft classes.
 *
 * <p>A player can stand on a block when it is a full block or a bottom stair and the {@link #HEADROOM} blocks
 * above it are air, so every standing place on the route has at least three clear rows. A step goes to the
 * standing place next to it (north, south, east or west, the same row or one up or down) when the walking
 * surfaces where the two meet differ by at most half a block: a full block's surface is its top, and a stair's
 * is its top on its back half and half a block lower on its front half. That is exactly what a player walks
 * without jumping (vanilla steps up 0.6 blocks), and it is the same both ways, so a route found one way can be
 * walked back. No jump, no mining, no flight, no ladders.
 */
public final class NetherFloorSpireRoute {

    /** Clear rows needed above every standing place. */
    public static final int HEADROOM = NetherFloorSpireShape.HEADROOM;

    /** What a block is to a walking player. */
    public enum Kind {
        AIR,
        SOLID,
        STAIR_EAST,
        STAIR_SOUTH,
        STAIR_WEST,
        STAIR_NORTH,
        /** Neither air nor something to stand on (fluid, plant, slab, fence...): blocks headroom. */
        OTHER;

        /** The stair's uphill direction, or {@code -1}. */
        int stairDir() {
            return switch (this) {
                case STAIR_EAST -> NetherFloorSpireShape.EAST;
                case STAIR_SOUTH -> NetherFloorSpireShape.SOUTH;
                case STAIR_WEST -> NetherFloorSpireShape.WEST;
                case STAIR_NORTH -> NetherFloorSpireShape.NORTH;
                default -> -1;
            };
        }

        boolean support() {
            return this == SOLID || stairDir() >= 0;
        }

        /** The stair walked up towards {@code dir}. */
        static Kind stair(int dir) {
            return switch (dir & 3) {
                case NetherFloorSpireShape.EAST -> STAIR_EAST;
                case NetherFloorSpireShape.SOUTH -> STAIR_SOUTH;
                case NetherFloorSpireShape.WEST -> STAIR_WEST;
                default -> STAIR_NORTH;
            };
        }
    }

    /** A block source. */
    @FunctionalInterface
    public interface Blocks {
        Kind at(int x, int y, int z);
    }

    /** A standing place: the support block's position. */
    public record Pos(int x, int y, int z) {
    }

    /** Which standing places a walk may use. */
    @FunctionalInterface
    public interface Region {
        boolean contains(int x, int y, int z);
    }

    private NetherFloorSpireRoute() {
    }

    /** A spire material as a walking player sees it; {@code null} (the spire writes nothing) counts as solid. */
    public static Kind kindOf(NetherFloorSpireShape.Material material) {
        if (material == null) {
            return Kind.SOLID;
        }
        if (material == NetherFloorSpireShape.Material.AIR) {
            return Kind.AIR;
        }
        if (material.isStair()) {
            return Kind.stair(material.stairDir());
        }
        return Kind.SOLID;
    }

    /** The shape's own blocks, cached. */
    public static Blocks ofShape(NetherFloorSpireShape shape) {
        Map<Long, Kind> cache = new HashMap<>();
        return (x, y, z) -> cache.computeIfAbsent(key(x, y, z), k -> kindOf(shape.materialAt(x, y, z)));
    }

    static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFF) << 42) | ((long) (z & 0x3FFFFF) << 20) | (y & 0xFFFFF);
    }

    /** Whether a player can stand on the block at {@code p}. */
    public static boolean standable(Blocks blocks, int x, int y, int z) {
        if (!blocks.at(x, y, z).support()) {
            return false;
        }
        for (int dy = 1; dy <= HEADROOM; dy++) {
            if (blocks.at(x, y + dy, z) != Kind.AIR) {
                return false;
            }
        }
        return true;
    }

    /** Clear rows above a standing place, counted up to {@code limit}. */
    public static int headroom(Blocks blocks, Pos p, int limit) {
        int n = 0;
        while (n < limit && blocks.at(p.x(), p.y() + n + 1, p.z()) == Kind.AIR) {
            n++;
        }
        return n;
    }

    /** Walking surface heights (in half blocks above the support's row) on the side of a block facing {@code dir}. */
    static int[] edge(Kind kind, int dir) {
        int f = kind.stairDir();
        if (f < 0) {
            return new int[] {2};
        }
        if (dir == f) {
            return new int[] {2};
        }
        if (dir == ((f + 2) & 3)) {
            return new int[] {1};
        }
        return new int[] {1, 2};
    }

    /** Whether a player walks from standing place {@code a} to the next one {@code b} (and back) without jumping. */
    public static boolean step(Blocks blocks, Pos a, Pos b) {
        int dir = direction(b.x() - a.x(), b.z() - a.z());
        if (dir < 0 || Math.abs(b.y() - a.y()) > 1) {
            return false;
        }
        int[] ea = edge(blocks.at(a.x(), a.y(), a.z()), dir);
        int[] eb = edge(blocks.at(b.x(), b.y(), b.z()), (dir + 2) & 3);
        for (int u : ea) {
            for (int v : eb) {
                if (Math.abs((2 * a.y() + u) - (2 * b.y() + v)) <= 1) {
                    return true;
                }
            }
        }
        return false;
    }

    static int direction(int dx, int dz) {
        for (int d = 0; d < 4; d++) {
            if (NetherFloorSpireShape.DX[d] == dx && NetherFloorSpireShape.DZ[d] == dz) {
                return d;
            }
        }
        return -1;
    }

    /** Standing places one step from {@code p}. */
    public static List<Pos> next(Blocks blocks, Pos p, Region region) {
        List<Pos> out = new ArrayList<>();
        for (int d = 0; d < 4; d++) {
            for (int dy = -1; dy <= 1; dy++) {
                Pos q = new Pos(p.x() + NetherFloorSpireShape.DX[d], p.y() + dy, p.z() + NetherFloorSpireShape.DZ[d]);
                if (region.contains(q.x(), q.y(), q.z()) && standable(blocks, q.x(), q.y(), q.z()) && step(blocks, p, q)) {
                    out.add(q);
                }
            }
        }
        return out;
    }

    /**
     * The shortest walk from {@code from} to the first standing place {@code goal} accepts, inside
     * {@code region}, at most {@code limit} places explored; {@code null} when there is none.
     */
    public static List<Pos> walk(Blocks blocks, Pos from, Region region, java.util.function.Predicate<Pos> goal, int limit) {
        if (!standable(blocks, from.x(), from.y(), from.z())) {
            return null;
        }
        Map<Pos, Pos> previous = new HashMap<>();
        ArrayDeque<Pos> queue = new ArrayDeque<>();
        previous.put(from, from);
        queue.add(from);
        while (!queue.isEmpty() && previous.size() <= limit) {
            Pos p = queue.poll();
            if (goal.test(p)) {
                List<Pos> path = new ArrayList<>();
                for (Pos q = p; ; q = previous.get(q)) {
                    path.add(q);
                    if (q.equals(from)) {
                        break;
                    }
                }
                Collections.reverse(path);
                return path;
            }
            for (Pos q : next(blocks, p, region)) {
                if (previous.putIfAbsent(q, p) == null) {
                    queue.add(q);
                }
            }
        }
        return null;
    }

    /** The shortest walk from {@code from} to {@code to}. */
    public static List<Pos> walk(Blocks blocks, Pos from, Pos to, Region region, int limit) {
        return walk(blocks, from, region, to::equals, limit);
    }

    /** The standing place at the outer end of the entrance apron (needs a layout). */
    public static Pos entrance(NetherFloorSpireShape shape) {
        NetherFloorSpireShape.Tower t = shape.tower();
        return new Pos(shape.centerX() + NetherFloorSpireShape.DX[t.entranceDir()] * t.entranceEnd(), t.entranceY(),
                shape.centerZ() + NetherFloorSpireShape.DZ[t.entranceDir()] * t.entranceEnd());
    }

    /** The standing place at the end of a branch: its landing for an open branch (needs a layout). */
    public static Pos branchEnd(NetherFloorSpireShape shape, NetherFloorSpireShape.Branch branch) {
        return new Pos(shape.centerX() + NetherFloorSpireShape.DX[branch.dir()] * branch.end(), branch.landingY(),
                shape.centerZ() + NetherFloorSpireShape.DZ[branch.dir()] * branch.end());
    }

    /** A walkway place on the lowest storey's floor (needs a layout). */
    public static Pos bottom(NetherFloorSpireShape shape) {
        return storeyFloor(shape, shape.lowestStorey());
    }

    /** A walkway place on storey {@code j}'s floor, two blocks east of the newel. */
    public static Pos storeyFloor(NetherFloorSpireShape shape, int j) {
        return new Pos(shape.centerX() + 2, shape.storeyFloor(j), shape.centerZ());
    }

    /** The protected boxes as a region: the core and the entrance corridor. */
    public static Region protectedRegion(NetherFloorSpireShape shape) {
        return shape::isProtected;
    }

    /** The core plus every corridor and dungeon: the entrance, any side branches and the side dungeons. */
    public static Region corridorRegion(NetherFloorSpireShape shape) {
        return (x, y, z) -> shape.isProtected(x, y, z) || shape.inCorridor(x, y, z) || shape.inDungeon(x, y, z);
    }

    /** The standing place in the middle of a dungeon room: its floor block. */
    public static Pos roomCentre(NetherFloorSpireShape shape, NetherFloorSpireShape.Dungeon dungeon, NetherFloorSpireShape.Rect room) {
        return new Pos(shape.centerX() + Math.floorDiv(room.x0() + room.x1(), 2), dungeon.floorY(),
                shape.centerZ() + Math.floorDiv(room.z0() + room.z1(), 2));
    }

    /** What a check of the whole route found. */
    public record Report(List<Pos> down, List<Pos> up, int minHeadroom, int storeysChecked, int storeysWithoutUp,
            int storeysWithoutDown, int firstStoreyFailing, List<Pos> top, int branchesChecked, int branchesBlocked,
            Pos firstBranchBlocked, int dungeonsChecked, int roomsChecked, int roomsUnreachable, Pos firstRoomUnreachable) {

        /** Whether the main route is walkable end to end both ways and every storey connects up and down. */
        public boolean ok() {
            return down != null && up != null && top != null && minHeadroom >= HEADROOM && storeysWithoutUp == 0
                    && storeysWithoutDown == 0;
        }
    }

    /**
     * Checks a tower on {@code blocks}, inside {@code region}: the walk from the entrance apron down the stair to
     * the lowest storey's floor and back, the walk from the entrance up to the top storey's floor, the clear rows
     * over every place on those walks, and for every storey whether its floor reaches the next floor up and the
     * next floor down within one storey's rows. Then, inside {@code region} plus the branches' boxes, whether
     * each branch's end (an open branch's landing, a dead end's last column) is walkable from its storey's
     * walkway and back, and inside {@code region} plus the dungeons' boxes, whether the middle of every dungeon
     * room is walkable from its storey's walkway and back.
     */
    public static Report check(NetherFloorSpireShape shape, Blocks blocks, Region region) {
        int limit = 2_000_000;
        Pos entrance = entrance(shape);
        Pos bottom = bottom(shape);
        List<Pos> down = walk(blocks, entrance, bottom, region, limit);
        List<Pos> up = down == null ? null : walk(blocks, bottom, entrance, region, limit);
        int topFloor = shape.storeyFloor(shape.highestStorey());
        List<Pos> top = walk(blocks, entrance, region, p -> p.y() == topFloor
                && Math.max(Math.abs(p.x() - shape.centerX()), Math.abs(p.z() - shape.centerZ())) >= 2, limit);
        int minHeadroom = Integer.MAX_VALUE;
        for (List<Pos> path : java.util.Arrays.asList(down, up, top)) {
            if (path != null) {
                for (Pos p : path) {
                    minHeadroom = Math.min(minHeadroom, headroom(blocks, p, 8));
                }
            }
        }
        int checked = 0;
        int noUp = 0;
        int noDown = 0;
        int firstFailing = Integer.MIN_VALUE;
        int h = NetherFloorSpireShape.STOREY_HEIGHT;
        for (int j = shape.lowestStorey(); j <= shape.highestStorey(); j++) {
            checked++;
            Pos start = storeyFloor(shape, j);
            int floor = start.y();
            Region storey = (x, y, z) -> y >= floor - h && y <= floor + h && region.contains(x, y, z);
            boolean upOk = j == shape.highestStorey() || walk(blocks, start, storey, p -> p.y() == floor + h, limit) != null;
            boolean downOk = j == shape.lowestStorey() || walk(blocks, start, storey, p -> p.y() == floor - h, limit) != null;
            if (!upOk) {
                noUp++;
            }
            if (!downOk) {
                noDown++;
            }
            if ((!upOk || !downOk) && firstFailing == Integer.MIN_VALUE) {
                firstFailing = floor;
            }
        }
        int branchesBlocked = 0;
        Pos firstBlocked = null;
        Region withBranches = (x, y, z) -> region.contains(x, y, z) || shape.inCorridor(x, y, z);
        for (NetherFloorSpireShape.Branch branch : shape.tower().branches()) {
            Pos start = storeyFloor(shape, shape.storeyOf(branch));
            Pos end = branchEnd(shape, branch);
            int floor = start.y();
            Region near = (x, y, z) -> y >= floor - h && y <= floor + h && withBranches.contains(x, y, z);
            if (walk(blocks, start, end, near, limit) == null || walk(blocks, end, start, near, limit) == null) {
                branchesBlocked++;
                if (firstBlocked == null) {
                    firstBlocked = end;
                }
            }
        }
        int rooms = 0;
        int roomsBlocked = 0;
        Pos firstRoomBlocked = null;
        Region withDungeons = (x, y, z) -> region.contains(x, y, z) || shape.inDungeon(x, y, z);
        for (NetherFloorSpireShape.Dungeon dungeon : shape.tower().dungeons()) {
            Pos start = storeyFloor(shape, shape.storeyOf(dungeon));
            int floor = start.y();
            Region near = (x, y, z) -> y >= floor - h && y <= floor + h && withDungeons.contains(x, y, z);
            for (NetherFloorSpireShape.Rect rect : dungeon.rects()) {
                if (!rect.room()) {
                    continue;
                }
                rooms++;
                Pos centre = roomCentre(shape, dungeon, rect);
                if (walk(blocks, start, centre, near, limit) == null || walk(blocks, centre, start, near, limit) == null) {
                    roomsBlocked++;
                    if (firstRoomBlocked == null) {
                        firstRoomBlocked = centre;
                    }
                }
            }
        }
        return new Report(down, up, minHeadroom == Integer.MAX_VALUE ? 0 : minHeadroom, checked, noUp, noDown, firstFailing, top,
                shape.tower().branches().size(), branchesBlocked, firstBlocked, shape.tower().dungeons().size(), rooms, roomsBlocked,
                firstRoomBlocked);
    }
}
