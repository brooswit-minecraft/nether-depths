package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Plans a Nether Spire tower's layout ({@link NetherFloorSpireShape.Tower}): its surface entrance and its side
 * mini-dungeons, from terrain read as noise only, so the plan is made once when the structure starts and every
 * chunk builds from the same numbers. Free of Minecraft classes, so the rules are checked by plain unit tests
 * with made-up terrain.
 *
 * <p><b>Entrance.</b> For each of the four sides, the natural surface (the generator's own height, top block)
 * just outside the shell, {@code halfWidth(surface - 8) + 2} blocks out from the centre, is the candidate
 * entrance floor. The side whose ground there is nearest the surface at the centre wins, ties going to the
 * first side in east, south, west, north order; a side over water only wins when every side is. The floor of
 * the tower's storeys is anchored on that row, so the entrance floor is a storey floor, and the doorway
 * corridor runs level from the walkway round the stair out through the shell to that column, with three rows
 * cleared above it. No side fits means no tower.
 *
 * <p><b>Side dungeons.</b> Optional, and never a reason to reject a tower. Going down from the storey under the
 * entrance, a storey gets a dungeon with chance {@value #DUNGEON_CHANCE}, never on the storey right under
 * another one, at most {@value #MAX_DUNGEONS} in all. Each is grown from its own seeded random stream, so the
 * same site always gets the same dungeons whatever order chunks generate in:
 * <ul>
 *   <li>a spur, a passage three blocks wide from the walkway out through the shell on the first side (from a
 *       seeded side) where it fits;</li>
 *   <li>then rooms, each joined to the spur or to an earlier room by a passage three blocks wide, all level
 *       with the storey's floor. How many rooms, how big and how long the passages are all grow with depth
 *       ({@code d}, 0 just under the entrance to 1 at the lowest storey): {@code 1 + 4d} rooms (plus one at
 *       random) up to {@value #MAX_ROOMS}, sides of {@code 3 + 4d} (plus one) up to {@value #MAX_ROOM_SIDE},
 *       passages of {@code 2 + 4d} (plus up to two) up to {@value #MAX_PASSAGE}, and the whole dungeon within
 *       {@code 6 + 22d} columns past the shell, never past {@link NetherFloorSpireShape#DUNGEON_MAX_REACH}.</li>
 * </ul>
 * A room or passage is left out if it would touch the tower's outline, come within a wall of another one of the
 * same dungeon, reach past that cap, have any of its sampled blocks in the band's lava sea (with native lava
 * on) or in the slice just under the band's seam that the overlay carves only after structures, sit right
 * under the floor of a sea or lake, or have its space (sampled every other column, every row) in a fluid the
 * Overworld's noise puts there, such as an aquifer's lava. The dungeon ends there instead: a fluid the samples
 * miss is sealed by the piece, never opened. A dungeon with no room is dropped. Caves, the band's open
 * air and the open surface are not avoided: where a dungeon meets them the piece writes no block into that air,
 * so the opening stays.
 */
public final class NetherFloorSpireTower {

    /** How far below the centre's surface the shell's width is measured for the entrance apron. */
    static final int ENTRANCE_WIDTH_ROWS_BELOW_SURFACE = 8;
    /** Blocks from the shell's widest point near the surface to the apron's end. */
    static final int APRON = 2;
    /** Water at the entrance only wins when every side is water. */
    static final int WATER_PENALTY = 100000;
    /** Chance a storey below the entrance gets a dungeon (not the storey right under another one). */
    public static final double DUNGEON_CHANCE = 0.3;
    /** Most dungeons a tower gets. */
    public static final int MAX_DUNGEONS = 14;
    /** Most rooms in one dungeon. */
    public static final int MAX_ROOMS = 6;
    /** Longest side of a room, in columns. */
    public static final int MAX_ROOM_SIDE = 7;
    /** Longest passage between two rooms, in columns. */
    public static final int MAX_PASSAGE = 8;
    /** Tries at growing one more room. */
    static final int GROW_TRIES = 40;

    private NetherFloorSpireTower() {
    }

    /** The terrain the plan reads, all from noise. */
    public interface Terrain {
        /** The natural surface's top block row at a column (water's surface over water). */
        int surfaceY(int x, int z);

        /** Whether the column's surface is water. */
        boolean water(int x, int z);

        /** The top solid block row at a column: under water, the sea or lake floor. */
        default int floorY(int x, int z) {
            return surfaceY(x, z);
        }

        /**
         * Whether the overlay carves this block only after structures are placed (the thin slice just under the
         * seam), so what is there when a dungeon is written is not yet what will be there.
         */
        default boolean lateCarve(int x, int y, int z) {
            return false;
        }

        /**
         * Whether the terrain's own noise puts a fluid at this block outside the band's carve (an aquifer's water
         * or lava in the Overworld rock). A dungeon never opens into one: the piece would seal it, cutting off
         * whatever lies beyond, so the planner keeps rooms and passages out of it instead.
         */
        default boolean fluid(int x, int y, int z) {
            return false;
        }

        /** Whether the carve leaves this band block solid (netherrack before surface rules). */
        boolean bandSolid(int x, int y, int z);

        /**
         * Whether the carve fills this block with pure Nether terrain, so {@link #bandSolid} tells what is there;
         * {@code air} asks for an air block (the lava sea, when on, fills air below its top).
         */
        boolean bandUsable(int x, int y, int z, boolean air);
    }

    /** The outcome: a layout, or why there is none (only the entrance can fail). */
    public record Plan(NetherFloorSpireShape.Tower tower, boolean entranceFailed, String detail) {
    }

    /** Plans the layout for a tower with this outline ({@link NetherFloorSpireShape#towerProfile}). */
    public static Plan plan(NetherFloorSpireShape profile, Terrain terrain) {
        int cx = profile.centerX();
        int cz = profile.centerZ();
        int apron = profile.halfWidth(profile.surfaceY() - ENTRANCE_WIDTH_ROWS_BELOW_SURFACE) + APRON;
        if (apron > NetherFloorSpireShape.MAX_REACH) {
            return new Plan(null, true, "the shell is " + apron + " blocks wide, past the reach " + NetherFloorSpireShape.MAX_REACH);
        }
        int entranceDir = -1;
        int entranceY = 0;
        long best = Long.MAX_VALUE;
        StringBuilder sides = new StringBuilder();
        for (int d = 0; d < 4; d++) {
            int x = cx + NetherFloorSpireShape.DX[d] * apron;
            int z = cz + NetherFloorSpireShape.DZ[d] * apron;
            int ground = terrain.surfaceY(x, z);
            boolean water = terrain.water(x, z);
            sides.append(' ').append(d).append(':').append(ground).append(water ? "w" : "");
            if (profile.halfWidth(ground) + 1 > apron || profile.storeyRange(ground) == null) {
                continue;
            }
            long score = Math.abs(ground - profile.surfaceY()) + (water ? WATER_PENALTY : 0);
            if (score < best) {
                best = score;
                entranceDir = d;
                entranceY = ground;
            }
        }
        if (entranceDir < 0) {
            return new Plan(null, true, "no side has ground outside the shell with a climbable storey (side:ground" + sides + ")");
        }
        Map<Long, Boolean> solid = new HashMap<>();
        int[] storeys = profile.storeyRange(entranceY);
        long seed = profile.seed();
        int lowestFloor = entranceY + storeys[0] * NetherFloorSpireShape.STOREY_HEIGHT;
        List<NetherFloorSpireShape.Dungeon> dungeons = new ArrayList<>();
        int last = 0;
        for (int j = -1; j >= storeys[0] && dungeons.size() < MAX_DUNGEONS; j--) {
            if (j == last - 1 || NetherFloorSpireMath.hash01(seed, 0x610, j, 0) >= DUNGEON_CHANCE) {
                continue;
            }
            int floor = entranceY + j * NetherFloorSpireShape.STOREY_HEIGHT;
            double depth = entranceY == lowestFloor ? 1.0 : (entranceY - floor) / (double) (entranceY - lowestFloor);
            NetherFloorSpireShape.Dungeon dungeon = dungeon(profile, terrain, solid, floor, j, depth);
            if (dungeon != null) {
                dungeons.add(dungeon);
                last = j;
            }
        }
        java.util.Collections.reverse(dungeons);
        return new Plan(new NetherFloorSpireShape.Tower(entranceY, entranceDir, apron, List.of(), dungeons), false, "");
    }

    /**
     * Grows the dungeon off storey floor {@code floor} (storey {@code j}, {@code depth} 0 just under the entrance
     * to 1 at the lowest storey), or {@code null} when no spur and first room fit.
     */
    static NetherFloorSpireShape.Dungeon dungeon(NetherFloorSpireShape profile, Terrain terrain, Map<Long, Boolean> solid,
            int floor, int j, double depth) {
        java.util.SplittableRandom rng = new java.util.SplittableRandom(NetherFloorSpireMath.mix(profile.seed(), 0x611, j, 0, 0));
        int top = floor + NetherFloorSpireShape.DUNGEON_ROOM_HEIGHT + 1;
        int shell = 0;
        for (int y = floor - 1; y <= top; y++) {
            shell = Math.max(shell, profile.halfWidth(y) + 1);
        }
        int cap = Math.min(NetherFloorSpireShape.DUNGEON_MAX_REACH, shell + 6 + (int) Math.round(depth * 22));
        int rooms = Math.min(MAX_ROOMS, 1 + (int) Math.floor(depth * 4) + rng.nextInt(2));
        int first = rng.nextInt(4);
        for (int k = 0; k < 4; k++) {
            int dir = (first + k) & 3;
            NetherFloorSpireShape.Rect spur = along(dir, NetherFloorSpireShape.TOWER_CORE_HALF_WIDTH, shell + 1, -1, 1, false);
            if (!terrainOk(profile, terrain, solid, spur, floor)) {
                continue;
            }
            List<NetherFloorSpireShape.Rect> rects = new ArrayList<>();
            rects.add(spur);
            int made = 0;
            for (int t = 0; t < GROW_TRIES && made < rooms; t++) {
                int parentIndex;
                int side;
                if (made == 0) {
                    parentIndex = 0;
                    side = dir;
                } else {
                    // Grow from a room, any side but straight back towards the tower's centre.
                    int pick = rng.nextInt(made);
                    parentIndex = roomIndex(rects, pick);
                    side = rng.nextInt(4);
                }
                NetherFloorSpireShape.Rect parent = rects.get(parentIndex);
                int passage = Math.min(MAX_PASSAGE, 2 + (int) Math.floor(depth * 4) + rng.nextInt(3));
                int length = Math.min(MAX_ROOM_SIDE, 3 + (int) Math.floor(depth * 4) + rng.nextInt(2));
                int width = Math.min(MAX_ROOM_SIDE, 3 + (int) Math.floor(depth * 4) + rng.nextInt(2));
                int edge = project(parent, side)[1];
                int[] across = project(parent, (side + 1) & 3);
                int axis;
                if (made == 0) {
                    axis = 0;
                    passage = Math.max(0, passage - 2);
                } else {
                    if (across[1] - across[0] < 2) {
                        continue;
                    }
                    axis = across[0] + 1 + rng.nextInt(across[1] - across[0] - 1);
                }
                int lo = axis - width + 2 + rng.nextInt(Math.max(1, width - 2));
                NetherFloorSpireShape.Rect hall = passage == 0 ? null
                        : along(side, edge + 1, edge + passage, axis - 1, axis + 1, false);
                NetherFloorSpireShape.Rect room = along(side, edge + passage + 1, edge + passage + length, lo, lo + width - 1, true);
                if (!fits(profile, terrain, solid, rects, parentIndex, hall, room, floor, cap)) {
                    continue;
                }
                if (hall != null) {
                    rects.add(hall);
                }
                rects.add(room);
                made++;
            }
            if (made > 0) {
                return new NetherFloorSpireShape.Dungeon(floor, dir, rects);
            }
        }
        return null;
    }

    private static int roomIndex(List<NetherFloorSpireShape.Rect> rects, int pick) {
        int n = 0;
        for (int i = 0; i < rects.size(); i++) {
            if (rects.get(i).room()) {
                if (n == pick) {
                    return i;
                }
                n++;
            }
        }
        throw new IllegalStateException("no room " + pick);
    }

    /** The rect covering columns {@code a..b} along {@code dir} and {@code p..q} across it (offsets from the centre). */
    static NetherFloorSpireShape.Rect along(int dir, int a, int b, int p, int q, boolean room) {
        int side = (dir + 1) & 3;
        int x0 = Integer.MAX_VALUE;
        int z0 = Integer.MAX_VALUE;
        int x1 = Integer.MIN_VALUE;
        int z1 = Integer.MIN_VALUE;
        for (int major : new int[] {a, b}) {
            for (int minor : new int[] {p, q}) {
                int x = NetherFloorSpireShape.DX[dir] * major + NetherFloorSpireShape.DX[side] * minor;
                int z = NetherFloorSpireShape.DZ[dir] * major + NetherFloorSpireShape.DZ[side] * minor;
                x0 = Math.min(x0, x);
                z0 = Math.min(z0, z);
                x1 = Math.max(x1, x);
                z1 = Math.max(z1, z);
            }
        }
        return new NetherFloorSpireShape.Rect(x0, z0, x1, z1, room);
    }

    /** The lowest and highest distance a rect's columns reach along {@code dir}. */
    static int[] project(NetherFloorSpireShape.Rect r, int dir) {
        int a = NetherFloorSpireShape.DX[dir] * r.x0() + NetherFloorSpireShape.DZ[dir] * r.z0();
        int b = NetherFloorSpireShape.DX[dir] * r.x1() + NetherFloorSpireShape.DZ[dir] * r.z1();
        return new int[] {Math.min(a, b), Math.max(a, b)};
    }

    /** Whether a new passage (may be {@code null}) and room can join the dungeon. */
    static boolean fits(NetherFloorSpireShape profile, Terrain terrain, Map<Long, Boolean> solid,
            List<NetherFloorSpireShape.Rect> rects, int parentIndex, NetherFloorSpireShape.Rect hall,
            NetherFloorSpireShape.Rect room, int floor, int cap) {
        for (int i = 0; i < rects.size(); i++) {
            NetherFloorSpireShape.Rect other = rects.get(i);
            boolean joins = i == parentIndex;
            if ((room.overlaps(other, 1) && !(joins && hall == null)) || (hall != null && !joins && hall.overlaps(other, 1))) {
                return false;
            }
        }
        for (NetherFloorSpireShape.Rect r : hall == null ? List.of(room) : List.of(hall, room)) {
            if (Math.max(Math.max(Math.abs(r.x0()), Math.abs(r.x1())), Math.max(Math.abs(r.z0()), Math.abs(r.z1()))) > cap
                    || touchesOutline(profile, r, floor) || !terrainOk(profile, terrain, solid, r, floor)) {
                return false;
            }
        }
        return true;
    }

    /** Whether a rect, with its walls, floor and ceiling, touches the tower's outline. */
    static boolean touchesOutline(NetherFloorSpireShape profile, NetherFloorSpireShape.Rect r, int floor) {
        int cx = profile.centerX();
        int cz = profile.centerZ();
        int top = floor + r.height() + 1;
        for (int y = floor - 1; y <= top; y++) {
            int h = profile.halfWidth(y);
            for (int dx = r.x0() - 1; dx <= r.x1() + 1; dx++) {
                for (int dz = r.z0() - 1; dz <= r.z1() + 1; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) <= h && profile.insideOutline(cx + dx, y, cz + dz)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * Whether no sampled block of a rect's walls, floor or ceiling (its corners and centre, grown by one, on the
     * floor row, the middle row and the ceiling row) is in the band's lava sea or right under a sea or lake floor.
     */
    static boolean terrainOk(NetherFloorSpireShape profile, Terrain terrain, Map<Long, Boolean> solid,
            NetherFloorSpireShape.Rect r, int floor) {
        int cx = profile.centerX();
        int cz = profile.centerZ();
        int top = floor + r.height() + 1;
        int[] xs = {r.x0() - 1, Math.floorDiv(r.x0() + r.x1(), 2), r.x1() + 1};
        int[] zs = {r.z0() - 1, Math.floorDiv(r.z0() + r.z1(), 2), r.z1() + 1};
        for (int dx : xs) {
            for (int dz : zs) {
                int x = cx + dx;
                int z = cz + dz;
                if (profile.insideOutline(x, floor + 1, z)) {
                    continue;
                }
                if (terrain.water(x, z) && top >= terrain.floorY(x, z) - 1) {
                    return false;
                }
                for (int y : new int[] {floor, floor + 2, top}) {
                    if (terrain.lateCarve(x, y, z)) {
                        return false;
                    }
                    if (terrain.bandUsable(x, y, z, false) && !solid(terrain, solid, x, y, z) && !terrain.bandUsable(x, y, z, true)) {
                        return false;
                    }
                }
            }
        }
        // The space the dungeon carves: no fluid in it, sampled on every other column (and the far edges).
        for (int dx = r.x0(); dx <= r.x1(); dx = dx == r.x1() ? dx + 1 : Math.min(dx + 2, r.x1())) {
            for (int dz = r.z0(); dz <= r.z1(); dz = dz == r.z1() ? dz + 1 : Math.min(dz + 2, r.z1())) {
                int x = cx + dx;
                int z = cz + dz;
                for (int y = floor + 1; y <= floor + r.height(); y++) {
                    if (!profile.insideOutline(x, y, z) && terrain.fluid(x, y, z)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static boolean solid(Terrain terrain, Map<Long, Boolean> memo, int x, int y, int z) {
        long key = ((long) (x & 0x3FFFFF) << 42) | ((long) (z & 0x3FFFFF) << 20) | (y & 0xFFFFF);
        return memo.computeIfAbsent(key, k -> terrain.bandSolid(x, y, z));
    }
}
