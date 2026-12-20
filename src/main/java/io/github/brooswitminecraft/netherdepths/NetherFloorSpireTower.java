package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Plans a Nether Spire tower's layout ({@link NetherFloorSpireShape.Tower}): its surface entrance and its side
 * branches, from terrain read as noise only, so the plan is made once when the structure starts and every chunk
 * builds from the same numbers. Free of Minecraft classes, so the rules are checked by plain unit tests with
 * made-up terrain.
 *
 * <p><b>Entrance.</b> For each of the four sides, the natural surface (the generator's own height, top block)
 * just outside the shell, {@code halfWidth(surface - 8) + 2} blocks out from the centre, is the candidate
 * entrance floor. The side whose ground there is nearest the surface at the centre wins, ties going to the
 * first side in east, south, west, north order; a side over water only wins when every side is. The floor of
 * the tower's storeys is anchored on that row, so the entrance floor is a storey floor, and the doorway
 * corridor runs level from the walkway round the stair out through the shell to that column, with three rows
 * cleared above it. No side fits means no tower.
 *
 * <p><b>Side branches.</b> Optional, and never a reason to reject a tower. Each storey below the entrance gets
 * at most one, chosen from the spire's seed in a fixed order (lowest storey first, then the four sides starting
 * from a seeded side), so the same site always gets the same branches:
 * <ul>
 *   <li><b>Open</b>, with chance {@value #OPEN_CHANCE} when it fits: a corridor out from the walkway through the
 *       shell, then at most {@value #BRANCH_MAX_STEPS} stairs, onto a landing where the carved band (worked out
 *       from the real Nether's noise exactly as the carve works it out) already has solid floor with three rows
 *       of air above it, and the same one column further on. The landing is at most {@value #BRANCH_MAX_DIG}
 *       columns past the shell's widest extent, so the branch never tunnels far to force a way out. Only rows the
 *       carve fills with pure Nether terrain count (not the blend under the band's top, not below its first
 *       carved row), and with native lava on, no block of the corridor, its walls or its ceiling may be in the
 *       lava sea, so a branch never opens into fluid.</li>
 *   <li><b>Dead end</b>, otherwise with chance {@value #DEAD_END_CHANCE}: a level corridor from the walkway into
 *       the shell that stops while the shell still stands in front of it and on both sides, closed by a gilded
 *       blackstone door block, so it digs nothing outside the spire.</li>
 * </ul>
 * A branch whose box would touch another branch's or the entrance's (counting the rows between) is skipped.
 */
public final class NetherFloorSpireTower {

    /** How far below the centre's surface the shell's width is measured for the entrance apron. */
    static final int ENTRANCE_WIDTH_ROWS_BELOW_SURFACE = 8;
    /** Blocks from the shell's widest point near the surface to the apron's end. */
    static final int APRON = 2;
    /** Water at the entrance only wins when every side is water. */
    static final int WATER_PENALTY = 100000;
    /** Most columns past the shell's widest extent an open branch's landing may be. */
    public static final int BRANCH_MAX_DIG = 4;
    /** Most stairs an open branch may take to reach its landing. */
    public static final int BRANCH_MAX_STEPS = 3;
    /** Chance a storey whose branch fits gets it open. */
    public static final double OPEN_CHANCE = 0.6;
    /** Chance a storey with no open branch gets a dead end instead. */
    public static final double DEAD_END_CHANCE = 0.35;

    private NetherFloorSpireTower() {
    }

    /** The terrain the plan reads, all from noise. */
    public interface Terrain {
        /** The natural surface's top block row at a column (water's surface over water). */
        int surfaceY(int x, int z);

        /** Whether the column's surface is water. */
        boolean water(int x, int z);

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
        NetherFloorSpireShape.Tower bare = new NetherFloorSpireShape.Tower(entranceY, entranceDir, apron, List.of());
        List<int[]> taken = new ArrayList<>();
        taken.add(profile.withTower(bare).entranceBox());
        List<NetherFloorSpireShape.Branch> branches = new ArrayList<>();
        Map<Long, Boolean> solid = new HashMap<>();
        int[] storeys = profile.storeyRange(entranceY);
        long seed = profile.seed();
        for (int j = storeys[0]; j < 0; j++) {
            int floor = entranceY + j * NetherFloorSpireShape.STOREY_HEIGHT;
            int first = (int) Math.floor(NetherFloorSpireMath.hash01(seed, 0x601, j, 0) * 4) & 3;
            NetherFloorSpireShape.Branch branch = null;
            if (NetherFloorSpireMath.hash01(seed, 0x602, j, 0) < OPEN_CHANCE) {
                for (int i = 0; i < 4 && branch == null; i++) {
                    branch = openBranch(profile, terrain, solid, floor, (first + i) & 3, taken);
                }
            }
            if (branch == null && NetherFloorSpireMath.hash01(seed, 0x603, j, 0) < DEAD_END_CHANCE) {
                branch = deadEnd(profile, floor, first, taken);
            }
            if (branch != null) {
                branches.add(branch);
                taken.add(NetherFloorSpireShape.branchBox(cx, cz, branch));
            }
        }
        return new Plan(new NetherFloorSpireShape.Tower(entranceY, entranceDir, apron, branches), false, "");
    }

    /** The nearest open branch from storey floor {@code floor} along {@code dir}, or {@code null}. */
    static NetherFloorSpireShape.Branch openBranch(NetherFloorSpireShape profile, Terrain terrain, Map<Long, Boolean> solid,
            int floor, int dir, List<int[]> taken) {
        int cx = profile.centerX();
        int cz = profile.centerZ();
        int start = 0;
        for (int y = floor - BRANCH_MAX_STEPS; y <= floor + NetherFloorSpireShape.HEADROOM + BRANCH_MAX_STEPS; y++) {
            start = Math.max(start, profile.halfWidth(y) + 1);
        }
        for (int c = start; c <= Math.min(start + BRANCH_MAX_DIG, NetherFloorSpireShape.MAX_REACH); c++) {
            for (int n = 0; n <= Math.min(BRANCH_MAX_STEPS, c - start); n++) {
                for (int sign = -1; sign <= 1; sign += 2) {
                    if (n == 0 && sign > 0) {
                        continue;
                    }
                    int landing = floor + sign * n;
                    if (landing < profile.rootY() || !landingOpen(terrain, solid, cx, cz, dir, c, landing)) {
                        continue;
                    }
                    NetherFloorSpireShape.Branch branch = new NetherFloorSpireShape.Branch(floor, dir, start, landing, c, true, false);
                    if (!clearOf(NetherFloorSpireShape.branchBox(cx, cz, branch), taken) || !fluidSafe(profile, terrain, solid, branch)) {
                        continue;
                    }
                    return branch;
                }
            }
        }
        return null;
    }

    /**
     * The dead end from storey floor {@code floor} along {@code dir}: as deep into the shell as it goes while the
     * next column (its door) and the cells beside the corridor are still inside the outline on every row it
     * clears; {@code null} when that does not reach past the storey into the shell.
     */
    static NetherFloorSpireShape.Branch deadEnd(NetherFloorSpireShape profile, int floor, int dir, List<int[]> taken) {
        int cx = profile.centerX();
        int cz = profile.centerZ();
        int side = (dir + 1) & 3;
        int end = NetherFloorSpireShape.TOWER_CORE_HALF_WIDTH - 1;
        for (int c = NetherFloorSpireShape.TOWER_CORE_HALF_WIDTH; c <= NetherFloorSpireShape.MAX_REACH; c++) {
            boolean shellAhead = true;
            for (int m = -NetherFloorSpireShape.CORRIDOR_HALF_WIDTH - 1; m <= NetherFloorSpireShape.CORRIDOR_HALF_WIDTH + 1 && shellAhead; m++) {
                for (int y = floor - 1; y <= floor + NetherFloorSpireShape.HEADROOM + 1 && shellAhead; y++) {
                    int x = cx + NetherFloorSpireShape.DX[dir] * (c + 1) + NetherFloorSpireShape.DX[side] * m;
                    int z = cz + NetherFloorSpireShape.DZ[dir] * (c + 1) + NetherFloorSpireShape.DZ[side] * m;
                    int xs = cx + NetherFloorSpireShape.DX[dir] * c + NetherFloorSpireShape.DX[side] * m;
                    int zs = cz + NetherFloorSpireShape.DZ[dir] * c + NetherFloorSpireShape.DZ[side] * m;
                    shellAhead = profile.insideOutline(x, y, z) && profile.insideOutline(xs, y, zs);
                }
            }
            if (!shellAhead) {
                break;
            }
            end = c;
        }
        double room = profile.minInteriorRadius(floor, floor + NetherFloorSpireShape.STOREY_HEIGHT);
        if (end < (int) Math.ceil(room)) {
            return null;
        }
        NetherFloorSpireShape.Branch branch = new NetherFloorSpireShape.Branch(floor, dir, end + 1, floor, end, false, false);
        return clearOf(NetherFloorSpireShape.branchBox(cx, cz, branch), taken) ? branch : null;
    }

    /** Whether {@code box}, grown by one block each way, touches none of {@code taken}. */
    static boolean clearOf(int[] box, List<int[]> taken) {
        int[] grown = {box[0] - 1, box[1] - 1, box[2] - 1, box[3] + 1, box[4] + 1, box[5] + 1};
        for (int[] other : taken) {
            if (NetherFloorSpireConflicts.intersects(grown, other)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether no cell of an open branch outside the shell's outline, its walls (one block either side), its
     * ceiling, the row under its treads or the column past its end is a band block the carve leaves as lava sea.
     */
    static boolean fluidSafe(NetherFloorSpireShape profile, Terrain terrain, Map<Long, Boolean> memo, NetherFloorSpireShape.Branch branch) {
        int cx = profile.centerX();
        int cz = profile.centerZ();
        int dir = branch.dir();
        int side = (dir + 1) & 3;
        for (int major = NetherFloorSpireShape.TOWER_CORE_HALF_WIDTH; major <= branch.end() + 1; major++) {
            int[] tread = NetherFloorSpireShape.branchTread(branch, Math.min(major, branch.end()));
            for (int m = -NetherFloorSpireShape.CORRIDOR_HALF_WIDTH - 1; m <= NetherFloorSpireShape.CORRIDOR_HALF_WIDTH + 1; m++) {
                for (int y = tread[0] - 1; y <= tread[0] + NetherFloorSpireShape.HEADROOM + 1; y++) {
                    int x = cx + NetherFloorSpireShape.DX[dir] * major + NetherFloorSpireShape.DX[side] * m;
                    int z = cz + NetherFloorSpireShape.DZ[dir] * major + NetherFloorSpireShape.DZ[side] * m;
                    if (!profile.insideOutline(x, y, z) && terrain.bandUsable(x, y, z, false) && !solid(terrain, memo, x, y, z)
                            && !terrain.bandUsable(x, y, z, true)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    /** Whether column {@code c} out along {@code dir}, and the next one, have band floor at {@code y} and air above. */
    static boolean landingOpen(Terrain terrain, Map<Long, Boolean> memo, int cx, int cz, int dir, int c, int y) {
        for (int k = 0; k <= 1; k++) {
            int x = cx + NetherFloorSpireShape.DX[dir] * (c + k);
            int z = cz + NetherFloorSpireShape.DZ[dir] * (c + k);
            if (!terrain.bandUsable(x, y, z, false) || !solid(terrain, memo, x, y, z)) {
                return false;
            }
            for (int dy = 1; dy <= NetherFloorSpireShape.HEADROOM; dy++) {
                if (!terrain.bandUsable(x, y + dy, z, true) || solid(terrain, memo, x, y + dy, z)) {
                    return false;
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
