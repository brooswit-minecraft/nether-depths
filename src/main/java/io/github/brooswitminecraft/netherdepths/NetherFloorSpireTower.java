package io.github.brooswitminecraft.netherdepths;

import java.util.HashMap;
import java.util.Map;

/**
 * Plans where a Nether Spire tower's two openings go ({@link NetherFloorSpireShape.Tower}), from terrain read as
 * noise only, so the plan is made once when the structure starts and every chunk builds from the same numbers.
 * Free of Minecraft classes, so the rules are checked by plain unit tests with made-up terrain.
 *
 * <p><b>Entrance.</b> For each of the four sides, the natural surface (the generator's own height, top block)
 * just outside the shell, {@code halfWidth(surface - 8) + 2} blocks out from the centre, is the candidate
 * entrance floor. The side whose ground there is nearest the surface at the centre wins, ties going to the
 * first side in east, south, west, north order; a side over water only wins when every side is. The floor of
 * the tower's storeys is anchored on that row, so the entrance floor is a storey floor, and the doorway
 * corridor runs level from the walkway round the stair out through the shell to that column, with three rows
 * cleared above it.
 *
 * <p><b>Lower exit.</b> From a storey floor {@code X} below the entrance, a corridor runs out level through the
 * shell to the first column clear of it ({@code halfWidth(X) + 1}), then climbs or descends by one row per
 * column (stair blocks) to a landing row {@code L}, then runs level to the landing column. The landing is
 * where the overlay's carved band, worked out from the real Nether's noise exactly as the carve works it out,
 * has solid ground at {@code L} with three rows of air above it, and the same again one column further on, so
 * the corridor opens onto open band floor. Only rows the carve fills with pure Nether terrain count (not the
 * blend under the band's top, not below its first carved row, and with native lava on not the lava sea). The
 * nearest landing wins: fewest columns out, then fewest stairs, then the lowest storey, then the side order,
 * then the lower landing. No landing within {@link NetherFloorSpireShape#MAX_REACH} columns means no tower.
 */
public final class NetherFloorSpireTower {

    /** How far below the centre's surface the shell's width is measured for the entrance apron. */
    static final int ENTRANCE_WIDTH_ROWS_BELOW_SURFACE = 8;
    /** Blocks from the shell's widest point near the surface to the apron's end. */
    static final int APRON = 2;
    /** Water at the entrance only wins when every side is water. */
    static final int WATER_PENALTY = 100000;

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

    /** The outcome: a layout, or why there is none ({@code entranceFailed} tells which opening failed). */
    public record Plan(NetherFloorSpireShape.Tower tower, boolean entranceFailed, String detail) {
    }

    /** Plans the openings for a tower with this outline ({@link NetherFloorSpireShape#towerProfile}). */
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
        int[] storeys = profile.storeyRange(entranceY);
        Map<Long, Boolean> solid = new HashMap<>();
        int nearestStart = Integer.MAX_VALUE;
        for (int j = storeys[0]; j < 0; j++) {
            nearestStart = Math.min(nearestStart, profile.halfWidth(entranceY + j * NetherFloorSpireShape.STOREY_HEIGHT) + 1);
        }
        for (int c = nearestStart; c <= NetherFloorSpireShape.MAX_REACH; c++) {
            for (int n = 0; n <= NetherFloorSpireShape.MAX_REACH; n++) {
                for (int j = storeys[0]; j < 0; j++) {
                    int floor = entranceY + j * NetherFloorSpireShape.STOREY_HEIGHT;
                    int start = profile.halfWidth(floor) + 1;
                    if (c - start < n) {
                        continue;
                    }
                    for (int e = 0; e < 4; e++) {
                        for (int sign = -1; sign <= 1; sign += 2) {
                            if (n == 0 && sign > 0) {
                                continue;
                            }
                            int landing = floor + sign * n;
                            if (landing < profile.rootY()) {
                                continue;
                            }
                            if (landingOpen(terrain, solid, cx, cz, e, c, landing)) {
                                return new Plan(new NetherFloorSpireShape.Tower(entranceY, entranceDir, apron, floor, e, start,
                                        landing, c), false, "");
                            }
                        }
                    }
                }
            }
        }
        return new Plan(null, false, "no open band floor within " + NetherFloorSpireShape.MAX_REACH
                + " blocks of a storey (entrance y " + entranceY + ", storeys from y "
                + (entranceY + storeys[0] * NetherFloorSpireShape.STOREY_HEIGHT) + ")");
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
