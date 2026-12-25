package io.github.brooswitminecraft.netherdepths;

import java.util.List;

/**
 * Pure placement rules shared by the overlay's template structures (the Nether fossil and the Nether ruined
 * portal, {@link NetherFloorOverlayNetherFossilStructure} and {@link NetherFloorOverlayRuinedPortalStructure}),
 * kept free of Minecraft classes so every rule is checked by plain unit tests.
 *
 * <p>Vanilla places structures during decoration, before the overlay's near-seam carve. Below the carve top's
 * blend taper ({@link NetherFloorBoundarySmoothing#SEAM_TAPER_BLOCKS}) the overlay writes the pure Nether
 * terrain whichever pass carves it, so a structure that reads terrain (a fossil looking for its floor, a ruined
 * portal looking for ground and spreading netherrack) sees exactly the terrain it will end up in only when
 * its terrain-reading root lies in the unblended part of the band: from the band's first carved row up to,
 * but not including, {@link #unblendedTop}. Upper template geometry may now extend beyond the band while
 * the complete box remains in world bounds. The full-box fit remains for standalone portal frame sites.
 */
public final class NetherFloorOverlayStructureFit {

    /** Vanilla Nether sea level: a Nether fossil's floor must lie above it. */
    public static final int NETHER_SEA_LEVEL = 32;
    /** Vanilla nether_fossil height: uniform from absolute 32 to 2 below the Nether's top (Nether Y 125). */
    public static final int FOSSIL_MIN_NETHER_Y = 32;
    public static final int FOSSIL_MAX_NETHER_Y = 125;
    /** Vanilla RuinedPortalStructure's lowest search row above the dimension's floor (MIN_Y_INDEX). */
    public static final int RUINED_PORTAL_MIN_Y_INDEX = 15;
    /** How far below its box a ruined portal can write: netherrack spread up to 3 below, then a drip of up to 9. */
    public static final int RUINED_PORTAL_WRITES_BELOW = 12;
    /** Horizontal reach of a ruined portal's netherrack spread from its box centre (Manhattan distance below 14). */
    public static final int RUINED_PORTAL_SPREAD_REACH = 13;

    private NetherFloorOverlayStructureFit() {
    }

    /** Whether a block of the overlay's pure Nether terrain is solid. */
    @FunctionalInterface
    public interface SolidAt {
        boolean solid(int x, int y, int z);
    }

    /**
     * The first row, for a column, at or above which the overlay may blend toward the original terrain near
     * the carve top: rows below it hold the pure Nether terrain once carved.
     */
    public static int unblendedTop(NetherFloorOverlayFortressFit.CarveTops tops, int x, int z) {
        return tops.carveTopFloor(x, z) - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS;
    }

    /** Whether one box lies in the unblended carved rows of every column it covers. */
    public static boolean insideUnblended(NetherFloorOverlayFortressFit.Box box,
            NetherFloorOverlayFortressFit.CarveTops tops, int firstCarvedY) {
        if (box.minY() < firstCarvedY) {
            return false;
        }
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (box.maxY() >= unblendedTop(tops, x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether every box lies in the unblended carved rows of every column it covers. */
    public static boolean everyInsideUnblended(List<NetherFloorOverlayFortressFit.Box> boxes,
            NetherFloorOverlayFortressFit.CarveTops tops, int firstCarvedY) {
        for (NetherFloorOverlayFortressFit.Box box : boxes) {
            if (!insideUnblended(box, tops, firstCarvedY)) {
                return false;
            }
        }
        return true;
    }

    /**
     * A ground-reading template must be anchored in the unblended band, but its top can span the seam.
     * The caller keeps any downward/spreading write extent in the box, and specifies the terrain-read root row
     * explicitly (for example the ruined portal's floor rather than the bottom of its netherrack drips).
     */
    public static boolean rootedTemplate(NetherFloorOverlayFortressFit.Box box,
            NetherFloorOverlayFortressFit.CarveTops tops, int firstCarvedY, int rootY, int worldMaxY) {
        if (box.minY() < firstCarvedY || box.maxY() >= worldMaxY || rootY < firstCarvedY) {
            return false;
        }
        for (int x = box.minX(); x <= box.maxX(); x++) {
            for (int z = box.minZ(); z <= box.maxZ(); z++) {
                if (rootY >= unblendedTop(tops, x, z)) {
                    return false;
                }
            }
        }
        return true;
    }

    /**
     * Vanilla {@code NetherFossilStructure}'s floor search on the overlay's pure Nether terrain: walk down from
     * {@code startY} until an air block sits on a solid one, and return that solid block's Y, which is where the
     * fossil is placed. Returns {@link Integer#MIN_VALUE} when the walk reaches {@code exclusiveLowest} (vanilla's
     * sea level) without finding one.
     */
    public static int fossilFloor(int x, int z, int startY, int exclusiveLowest, SolidAt terrain) {
        int y = startY;
        while (y > exclusiveLowest) {
            boolean air = !terrain.solid(x, y, z);
            boolean below = terrain.solid(x, --y, z);
            if (air && below) {
                break;
            }
        }
        return y > exclusiveLowest ? y : Integer.MIN_VALUE;
    }

    /**
     * Vanilla {@code RuinedPortalStructure.findSuitableY}'s descent on the overlay's pure Nether terrain: from
     * {@code startY} down to just above {@code lowest}, the first row where at least three of the four box
     * corner columns ({@code cornersXZ}, pairs of x and z) are solid. Returns {@link Integer#MIN_VALUE} when no
     * tested row has three solid corners (for example a tall cavern, or a start at or below {@code lowest}).
     *
     * <p>Unlike vanilla, which then falls back to its lowest row (the Nether's lava sea level), the overlay
     * requires ground contact: the caller rejects the start, so a ruined portal never hangs in the air.
     */
    public static int ruinedPortalY(int[][] cornersXZ, int startY, int lowest, SolidAt terrain) {
        for (int y = startY; y > lowest; y--) {
            int solid = 0;
            for (int[] corner : cornersXZ) {
                if (terrain.solid(corner[0], y, corner[1]) && ++solid == 3) {
                    return y;
                }
            }
        }
        return Integer.MIN_VALUE;
    }

    /**
     * Every block a vanilla Nether ruined portal piece can write, for a template box: the box itself, the
     * netherrack it spreads around its centre (vanilla {@code BoundingBox#getCenter}) at about its floor, and the
     * netherrack drips under both.
     */
    public static NetherFloorOverlayFortressFit.Box ruinedPortalWriteBox(NetherFloorOverlayFortressFit.Box box) {
        int centerX = box.minX() + (box.maxX() - box.minX() + 1) / 2;
        int centerZ = box.minZ() + (box.maxZ() - box.minZ() + 1) / 2;
        return new NetherFloorOverlayFortressFit.Box(
                Math.min(box.minX(), centerX - RUINED_PORTAL_SPREAD_REACH),
                box.minY() - RUINED_PORTAL_WRITES_BELOW,
                Math.min(box.minZ(), centerZ - RUINED_PORTAL_SPREAD_REACH),
                Math.max(box.maxX(), centerX + RUINED_PORTAL_SPREAD_REACH),
                box.maxY(),
                Math.max(box.maxZ(), centerZ + RUINED_PORTAL_SPREAD_REACH));
    }

    /**
     * A vanilla Nether Y mapped into the overlay band, whose lowest row lines up with the Nether's Y 0, the same
     * mapping the terrain uses.
     */
    public static int bandY(int netherY, double bandLowerY) {
        return (int) Math.floor(bandLowerY) + netherY;
    }
}
