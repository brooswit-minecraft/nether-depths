package io.github.brooswitminecraft.netherdepths;

/**
 * The pure layout and site rules for the overlay's complete portal frames
 * ({@link NetherFloorOverlayPortalFrameStructure}): no Minecraft types, so they can be tested alone.
 *
 * <p>A frame is the standard Nether portal frame, {@value #FRAME_WIDTH} wide and {@value #FRAME_HEIGHT} tall
 * with its corners, so {@value #OBSIDIAN_BLOCKS} obsidian around a 2 by 3 interior. It stands on the floor row
 * of a landing pocket. In local coordinates {@code u} runs along the frame, {@code v} up from the floor row and
 * {@code w} across it (the way a player walks through), with the frame's lower corner at {@code (0, 0, 0)}:
 * <ul>
 *   <li>frame: {@code w = 0}, {@code u 0..3}, {@code v 0..4}; the interior {@code u 1..2}, {@code v 1..3} is
 *       portal blocks when lit and air when not;</li>
 *   <li>pocket: {@code u -1..4}, {@code w -2..2}, {@code v 0..5}: the floor row {@code v = 0} is solid, the rest
 *       is air, so there are two clear blocks in front of and behind the frame, one at each side and one above
 *       it, and five blocks of headroom where a player stands;</li>
 *   <li>shell: the one block around the pocket. Fluid there becomes solid, a falling block over the pocket
 *       becomes solid, other solid blocks are written back as they are (which records them, so later passes
 *       leave them alone), and air stays air, so the pocket still opens into the cave it sits in.</li>
 * </ul>
 *
 * <p>Every block the piece can write (the shell's box) lies strictly below Overworld Y {@value #PORTAL_LIMIT_Y},
 * where {@link NetherPortalRestrictionHandler} lets an Overworld portal work, and inside one chunk, so the
 * whole frame is placed by its start chunk.
 */
public final class NetherFloorOverlayPortalFrameFit {

    public static final int FRAME_WIDTH = 4;
    public static final int FRAME_HEIGHT = 5;
    public static final int PORTAL_BLOCKS = (FRAME_WIDTH - 2) * (FRAME_HEIGHT - 2);
    public static final int OBSIDIAN_BLOCKS = FRAME_WIDTH * FRAME_HEIGHT - PORTAL_BLOCKS;
    /** Clear blocks at each side of the frame, along it. */
    public static final int POCKET_SIDE = 1;
    /** Clear blocks in front of and behind the frame. */
    public static final int POCKET_DEPTH = 2;
    /** Clear rows above the frame's top. */
    public static final int POCKET_HEADROOM = 1;
    public static final int SHELL = 1;
    /** The pocket's top row above the floor row. */
    public static final int POCKET_TOP = FRAME_HEIGHT - 1 + POCKET_HEADROOM;
    /** The highest row the piece writes, above the floor row. */
    public static final int WRITE_TOP = POCKET_TOP + SHELL;
    /** The lowest row the piece writes, below the floor row. */
    public static final int WRITE_BELOW = SHELL;
    /** Lengths of the write box along and across the frame. */
    public static final int WRITE_ALONG = FRAME_WIDTH + 2 * (POCKET_SIDE + SHELL);
    public static final int WRITE_ACROSS = 1 + 2 * (POCKET_DEPTH + SHELL);
    /** How far the frame origin can move inside its chunk while the whole write box stays in the chunk. */
    public static final int ALONG_SLACK = 16 - WRITE_ALONG;
    public static final int ACROSS_SLACK = 16 - WRITE_ACROSS;
    /** Overworld portals work only below this Y ({@link NetherPortalRestrictionHandler}); every write stays below. */
    public static final int PORTAL_LIMIT_Y = 0;

    /**
     * Unlit frames: one placement attempt per 16 by 16 chunk region (256 by 256 blocks), at least 4 chunks from
     * the region edge. Was 32 and 8 (one attempt per 512 by 512 blocks) before the rate increase.
     */
    public static final int UNLIT_SPACING = 16;
    public static final int UNLIT_SEPARATION = 4;
    /**
     * Lit portals: one placement attempt per 24 by 24 chunk region (384 by 384 blocks), so 16*16/(24*24), about
     * 0.44 times as many attempts as the unlit frame: less common, not ultra-rare. Was 64 and 16 (one attempt
     * per 1024 by 1024 blocks, a quarter of the old unlit attempts).
     */
    public static final int LIT_SPACING = 24;
    public static final int LIT_SEPARATION = 6;
    /** The placement before the rate increase, kept for the rate comparison and its tests. */
    public static final int OLD_UNLIT_SPACING = 32;
    public static final int OLD_UNLIT_SEPARATION = 8;
    public static final int OLD_LIT_SPACING = 64;
    public static final int OLD_LIT_SEPARATION = 16;
    /** Sites tried in an attempt's chunk, in a fixed order from the structure random, before giving up. Was 1. */
    public static final int SITE_TRIES = 4;
    public static final int OLD_SITE_TRIES = 1;
    public static final int UNLIT_SALT = 1624013387;
    public static final int LIT_SALT = 906452291;

    private NetherFloorOverlayPortalFrameFit() {
    }

    /** What the piece does with one block of its write box. */
    public enum Part {
        OUTSIDE, SHELL, FLOOR, AIR, FRAME, INTERIOR
    }

    /** Which part of the layout local block {@code (u, v, w)} is. */
    public static Part partAt(int u, int v, int w) {
        boolean inPocket = u >= -POCKET_SIDE && u <= FRAME_WIDTH - 1 + POCKET_SIDE
                && w >= -POCKET_DEPTH && w <= POCKET_DEPTH
                && v >= 0 && v <= POCKET_TOP;
        if (!inPocket) {
            boolean inShell = u >= -POCKET_SIDE - SHELL && u <= FRAME_WIDTH - 1 + POCKET_SIDE + SHELL
                    && w >= -POCKET_DEPTH - SHELL && w <= POCKET_DEPTH + SHELL
                    && v >= -WRITE_BELOW && v <= WRITE_TOP;
            return inShell ? Part.SHELL : Part.OUTSIDE;
        }
        if (w == 0 && u >= 0 && u < FRAME_WIDTH && v < FRAME_HEIGHT) {
            boolean interior = u >= 1 && u <= FRAME_WIDTH - 2 && v >= 1 && v <= FRAME_HEIGHT - 2;
            return interior ? Part.INTERIOR : Part.FRAME;
        }
        return v == 0 ? Part.FLOOR : Part.AIR;
    }

    /** Whether shell block {@code (u, v, w)} sits right over pocket air, where a falling block would drop in. */
    public static boolean shellOverPocket(int u, int v, int w) {
        return v == WRITE_TOP && partAt(u, v - 1, w) != Part.SHELL && partAt(u, v - 1, w) != Part.OUTSIDE;
    }

    /** The highest floor row whose whole write box stays below {@link #PORTAL_LIMIT_Y}. */
    public static int highestFloorY() {
        return PORTAL_LIMIT_Y - 1 - WRITE_TOP;
    }

    /**
     * The lowest floor row: the whole write box at or above the first carved row. The floor search walks down
     * from the top, so it takes the highest floor in reach, which is above the band's lava sea level (band Y 32)
     * wherever the column has one there.
     */
    public static int lowestFloorY(int firstCarvedY) {
        return firstCarvedY + WRITE_BELOW;
    }

    /**
     * Where the floor search starts (the first row it probes for air): no higher than {@link #highestFloorY()}
     * allows, and low enough under the raw seam that the write box can clear the blend taper. The exact band
     * rule is checked afterwards on the write box itself.
     */
    public static int floorSearchStart(int rawSeamFloor, int seamTaperBlocks) {
        return Math.min(highestFloorY() + 1, rawSeamFloor - seamTaperBlocks - WRITE_TOP);
    }

    /** One frame and its pocket in world coordinates: frame lower corner {@code (x, y, z)}, {@code y} the floor row. */
    public record Layout(int x, int y, int z, boolean alongX) {

        /**
         * The layout whose write box starts {@code along} and {@code across} blocks into the chunk at
         * {@code (chunkMinX, chunkMinZ)}; with {@code along} in {@code 0..ALONG_SLACK} and {@code across} in
         * {@code 0..ACROSS_SLACK} the whole write box is inside that chunk.
         */
        public static Layout inChunk(int chunkMinX, int chunkMinZ, int along, int across, int floorY, boolean alongX) {
            int originAlong = SHELL + POCKET_SIDE + along;
            int originAcross = SHELL + POCKET_DEPTH + across;
            return alongX
                    ? new Layout(chunkMinX + originAlong, floorY, chunkMinZ + originAcross, true)
                    : new Layout(chunkMinX + originAcross, floorY, chunkMinZ + originAlong, false);
        }

        public Layout atFloor(int floorY) {
            return new Layout(x, floorY, z, alongX);
        }

        public int worldX(int u, int w) {
            return alongX ? x + u : x + w;
        }

        public int worldY(int v) {
            return y + v;
        }

        public int worldZ(int u, int w) {
            return alongX ? z + w : z + u;
        }

        private NetherFloorOverlayFortressFit.Box box(int u0, int v0, int w0, int u1, int v1, int w1) {
            int ax = worldX(u0, w0);
            int bx = worldX(u1, w1);
            int az = worldZ(u0, w0);
            int bz = worldZ(u1, w1);
            return new NetherFloorOverlayFortressFit.Box(Math.min(ax, bx), worldY(v0), Math.min(az, bz),
                    Math.max(ax, bx), worldY(v1), Math.max(az, bz));
        }

        public NetherFloorOverlayFortressFit.Box frameBox() {
            return box(0, 0, 0, FRAME_WIDTH - 1, FRAME_HEIGHT - 1, 0);
        }

        public NetherFloorOverlayFortressFit.Box pocketBox() {
            return box(-POCKET_SIDE, 0, -POCKET_DEPTH, FRAME_WIDTH - 1 + POCKET_SIDE, POCKET_TOP, POCKET_DEPTH);
        }

        /** Every block the piece can write: the pocket and its shell. */
        public NetherFloorOverlayFortressFit.Box writeBox() {
            return box(-POCKET_SIDE - SHELL, -WRITE_BELOW, -POCKET_DEPTH - SHELL,
                    FRAME_WIDTH - 1 + POCKET_SIDE + SHELL, WRITE_TOP, POCKET_DEPTH + SHELL);
        }

        /** Whether every block the piece can write is strictly below {@link #PORTAL_LIMIT_Y}. */
        public boolean belowPortalLimit() {
            return writeBox().maxY() < PORTAL_LIMIT_Y;
        }

        /** Whether every block the piece can write is inside the 16 by 16 chunk at {@code (chunkMinX, chunkMinZ)}. */
        public boolean insideChunk(int chunkMinX, int chunkMinZ) {
            NetherFloorOverlayFortressFit.Box box = writeBox();
            return box.minX() >= chunkMinX && box.maxX() <= chunkMinX + 15
                    && box.minZ() >= chunkMinZ && box.maxZ() <= chunkMinZ + 15;
        }

        /** The column the floor search walks: the middle of the frame's interior, low side. */
        public int floorColumnX() {
            return worldX(1, 0);
        }

        public int floorColumnZ() {
            return worldZ(1, 0);
        }

        /** Where a player stands to walk into the frame from the front, feet height: two blocks out, centred. */
        public int standX() {
            return worldX(1, -POCKET_DEPTH);
        }

        public int standY() {
            return worldY(1);
        }

        public int standZ() {
            return worldZ(1, -POCKET_DEPTH);
        }
    }

    /** Chunk-region area per placement attempt, in chunks. */
    public static long attemptAreaChunks(int spacing) {
        return (long) spacing * spacing;
    }

    /** Placement attempts per 1000 by 1000 block square for a random spread with this spacing (in chunks). */
    public static double attemptsPerSquareKilometre(int spacing) {
        double chunksPerSide = 1000.0 / 16.0;
        return chunksPerSide * chunksPerSide / attemptAreaChunks(spacing);
    }

    /**
     * Expected frames per 1000 by 1000 blocks: attempts there, times the share of attempts left by the fortress
     * exclusion zone, times the chance that at least one of {@code tries} sites passes when each passes with
     * {@code passPerTry} on its own. Sites in one chunk share terrain, so real tries are correlated and this is
     * an upper bound for {@code tries > 1}; the QA probe measures the real count on fixed seeds.
     */
    public static double expectedPerSquareKilometre(int spacing, double keptByExclusion, double passPerTry, int tries) {
        double anyPasses = 1.0 - Math.pow(1.0 - passPerTry, tries);
        return attemptsPerSquareKilometre(spacing) * keptByExclusion * anyPasses;
    }
}
