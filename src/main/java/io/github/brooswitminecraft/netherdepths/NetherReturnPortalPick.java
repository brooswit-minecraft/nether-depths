package io.github.brooswitminecraft.netherdepths;

import java.util.List;

/**
 * Pure copy of the return trip's choice ({@link NetherToOverworldReturnResolver}), for the read-only check and
 * tests: among the registered Overworld portal positions within {@link #SEARCH_RADIUS} blocks of the target on
 * X and on Z (vanilla's Overworld portal search square), take the closest to the target in 3D, the lower one on
 * a tie (vanilla's own order); use it only if it is below Y 0, otherwise carve a new portal at the target.
 * Nothing here changes how a portal is chosen.
 */
public final class NetherReturnPortalPick {

    /** Vanilla's Overworld portal search half-width, in blocks. */
    public static final int SEARCH_RADIUS = 128;

    private NetherReturnPortalPick() {
    }

    /** What the return trip does: land at an existing portal block, or carve a new portal at the target. */
    public record Outcome(int[] existing, int[] closest, String why) {
        public boolean carvesNew() {
            return existing == null;
        }
    }

    /** The return trip's outcome from {@code target} ({@code {x, y, z}}) given the registered portal positions. */
    public static Outcome pick(int[] target, List<int[]> portals) {
        int[] best = null;
        long bestDist = Long.MAX_VALUE;
        for (int[] p : portals) {
            if (Math.abs(p[0] - target[0]) > SEARCH_RADIUS || Math.abs(p[2] - target[2]) > SEARCH_RADIUS) {
                continue;
            }
            long d = distSq(p, target);
            if (best == null || d < bestDist || (d == bestDist && p[1] < best[1])) {
                best = p;
                bestDist = d;
            }
        }
        if (best == null) {
            return new Outcome(null, null, "no registered portal within " + SEARCH_RADIUS + " blocks, so a new one is carved at the target");
        }
        if (best[1] >= 0) {
            return new Outcome(null, best, "the closest portal is at or above Y 0, so a new one is carved at the target");
        }
        return new Outcome(best, best, "the closest portal is below Y 0, so the player lands there");
    }

    /** Squared 3D distance between block positions, as vanilla's {@code distSqr}. */
    public static long distSq(int[] a, int[] b) {
        long dx = a[0] - b[0];
        long dy = a[1] - b[1];
        long dz = a[2] - b[2];
        return dx * dx + dy * dy + dz * dz;
    }
}
