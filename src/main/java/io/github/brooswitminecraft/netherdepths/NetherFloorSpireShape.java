package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.List;

/**
 * The Nether Spire's shape and block pattern, as a pure function of the site and a seed, so every chunk the
 * spire crosses works out exactly the same blocks for its own columns without reading its neighbours.
 *
 * <p>Silhouette, bottom to top:
 * <ul>
 *   <li>a basalt and magma footing that flares out over the band's floor, from the band's first carved row;</li>
 *   <li>a thick, slightly tapering shaft through the rest of the band and the Overworld rock up to the natural
 *       surface;</li>
 *   <li>above the surface, a concave cone up to a single-block crying obsidian tip at the top Y, with an
 *       obsidian and crying obsidian crown on its last rows.</li>
 * </ul>
 * The outline carries twisting ribs (polished basalt crests, blackstone between them), two glowing magma
 * spirals winding opposite ways, crimson and warped wart bands every 12 rows, and the odd shroomlight in the
 * grooves. The rest of the shell is polished blackstone bricks with blackstone, cracked bricks and gilded
 * blackstone; the inside is solid blackstone.
 *
 * <p>The body is continuous by construction: the centre column is part of the spire on every row from the
 * root to the top, and the radius never grows with height, so each vertical segment's box (its widest row
 * is its lowest) bounds everything above it in that segment. Every trigonometric call uses {@link StrictMath}
 * so the result is bit-identical whichever chunk, thread or JIT state evaluates it.
 */
public final class NetherFloorSpireShape {

    /** The blocks the spire is made of; the piece maps each to a block state. */
    public enum Material {
        BLACKSTONE,
        POLISHED_BLACKSTONE,
        POLISHED_BLACKSTONE_BRICKS,
        CRACKED_POLISHED_BLACKSTONE_BRICKS,
        GILDED_BLACKSTONE,
        BASALT,
        MAGMA,
        SHROOMLIGHT,
        NETHER_WART_BLOCK,
        WARPED_WART_BLOCK,
        OBSIDIAN,
        CRYING_OBSIDIAN
    }

    /** Rows per piece; each piece's box is as wide as its lowest row. */
    public static final int SEGMENT_HEIGHT = 24;
    /** Rows at the top built as the obsidian crown. */
    public static final int CROWN_ROWS = 8;
    /** Rows at the root that flare out into the footing. */
    public static final int FLARE_ROWS = 8;
    static final double FLARE_EXTRA = 4.0;
    static final double TIP_RADIUS = 0.75;
    static final double TAPER_EXPONENT = 1.4;
    static final double SURFACE_RADIUS_FRACTION = 0.8;
    static final double RIB_FRACTION = 0.22;
    static final double RIB_MAX = 2.5;
    static final double NOISE_AMPLITUDE = 0.7;
    static final int NOISE_ANGLE_CELLS = 12;
    static final int NOISE_ROW_CELL = 3;
    static final int BAND_SPACING = 12;
    static final double SHELL_DEPTH = 1.6;
    static final double HELIX_HALF_WIDTH_BLOCKS = 0.9;

    private final int centerX;
    private final int centerZ;
    private final int rootY;
    private final int surfaceY;
    private final int topY;
    private final long seed;
    private final double baseRadius;
    private final double surfaceRadius;
    private final int ribs;
    private final double twistPerRow;
    private final double ribPhase;
    private final double helixPerRow;
    private final double helixPhase;

    /**
     * A spire whose centre column is ({@code centerX}, {@code centerZ}), rooted at {@code rootY}, crossing
     * the natural surface at {@code surfaceY} and topped at {@code topY}; requires
     * {@code rootY < surfaceY < topY}.
     */
    public NetherFloorSpireShape(int centerX, int centerZ, int rootY, int surfaceY, int topY, long seed) {
        if (!(rootY < surfaceY && surfaceY < topY)) {
            throw new IllegalArgumentException("spire needs rootY < surfaceY < topY: " + rootY + ", " + surfaceY + ", " + topY);
        }
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.rootY = rootY;
        this.surfaceY = surfaceY;
        this.topY = topY;
        this.seed = seed;
        this.baseRadius = 10.0 + 3.0 * NetherFloorSpireMath.hash01(seed, 1, 0, 0);
        this.surfaceRadius = baseRadius * SURFACE_RADIUS_FRACTION;
        this.ribs = 5 + (int) (3 * NetherFloorSpireMath.hash01(seed, 2, 0, 0));
        double twistPeriod = 80.0 + 60.0 * NetherFloorSpireMath.hash01(seed, 3, 0, 0);
        this.twistPerRow = (NetherFloorSpireMath.hash01(seed, 4, 0, 0) < 0.5 ? -1 : 1) * 2 * Math.PI / twistPeriod;
        this.ribPhase = 2 * Math.PI * NetherFloorSpireMath.hash01(seed, 5, 0, 0);
        double helixPeriod = 40.0 + 30.0 * NetherFloorSpireMath.hash01(seed, 6, 0, 0);
        this.helixPerRow = -Math.signum(twistPerRow) * 2 * Math.PI / helixPeriod;
        this.helixPhase = 2 * Math.PI * NetherFloorSpireMath.hash01(seed, 7, 0, 0);
    }

    public int centerX() {
        return centerX;
    }

    public int centerZ() {
        return centerZ;
    }

    public int rootY() {
        return rootY;
    }

    public int surfaceY() {
        return surfaceY;
    }

    public int topY() {
        return topY;
    }

    public long seed() {
        return seed;
    }

    /** The core radius at row {@code y}, before ribs and noise; negative outside {@code [rootY, topY]}. */
    public double coreRadius(int y) {
        if (y < rootY || y > topY) {
            return -1.0;
        }
        if (y <= surfaceY) {
            double u = (y - rootY) / (double) (surfaceY - rootY);
            double r = surfaceRadius + (baseRadius - surfaceRadius) * (1.0 - u);
            int k = y - rootY;
            if (k < FLARE_ROWS) {
                double f = 1.0 - k / (double) FLARE_ROWS;
                r += FLARE_EXTRA * f * f;
            }
            return r;
        }
        double v = (y - surfaceY) / (double) (topY - surfaceY);
        return TIP_RADIUS + (surfaceRadius - TIP_RADIUS) * StrictMath.pow(1.0 - v, TAPER_EXPONENT);
    }

    private static double ribAmplitude(double coreRadius) {
        return Math.min(RIB_MAX, RIB_FRACTION * coreRadius);
    }

    /** The furthest any block of row {@code y} can be from the centre column; negative outside the spire. */
    public double maxRadius(int y) {
        double r = coreRadius(y);
        return r < 0 ? r : r + ribAmplitude(r) + NOISE_AMPLITUDE;
    }

    /** The whole-block half-width a box needs to hold row {@code y}. */
    public int halfWidth(int y) {
        return Math.max(0, (int) Math.ceil(maxRadius(y)));
    }

    /**
     * The pieces' boxes, bottom to top, each {@code {minX, minY, minZ, maxX, maxY, maxZ}} inclusive: one per
     * {@link #SEGMENT_HEIGHT} rows, as wide as its lowest row.
     */
    public List<int[]> segments() {
        List<int[]> boxes = new ArrayList<>();
        for (int y0 = rootY; y0 <= topY; y0 += SEGMENT_HEIGHT) {
            int y1 = Math.min(topY, y0 + SEGMENT_HEIGHT - 1);
            int h = halfWidth(y0);
            boxes.add(new int[] {centerX - h, y0, centerZ - h, centerX + h, y1, centerZ + h});
        }
        return boxes;
    }

    /** The material at a block, or {@code null} where the spire has no block. */
    public Material materialAt(int x, int y, int z) {
        if (y < rootY || y > topY) {
            return null;
        }
        int dx = x - centerX;
        int dz = z - centerZ;
        boolean center = dx == 0 && dz == 0;
        double r = coreRadius(y);
        double distSq = (double) dx * dx + (double) dz * dz;
        double max = r + ribAmplitude(r) + NOISE_AMPLITUDE;
        if (!center && distSq > max * max) {
            return null;
        }
        double dist = Math.sqrt(distSq);
        double theta = center ? 0.0 : StrictMath.atan2(dz, dx);
        int k = y - rootY;
        double wave = StrictMath.cos(ribs * theta + twistPerRow * k + ribPhase);
        double boundary = r + ribAmplitude(r) * wave + noise(theta, y);
        if (!center && dist > boundary) {
            return null;
        }
        double h = NetherFloorSpireMath.hash01(seed, x, y, z);
        if (y == topY) {
            return Material.CRYING_OBSIDIAN;
        }
        if (y > topY - CROWN_ROWS) {
            return wave > 0.3 || h < 0.25 ? Material.CRYING_OBSIDIAN : Material.OBSIDIAN;
        }
        boolean shell = boundary - dist < SHELL_DEPTH;
        if (!shell) {
            return Material.BLACKSTONE;
        }
        if (k < FLARE_ROWS) {
            return h < 0.2 ? Material.MAGMA : Material.BASALT;
        }
        if (k % BAND_SPACING == 0) {
            return (k / BAND_SPACING) % 2 == 0 ? Material.NETHER_WART_BLOCK : Material.WARPED_WART_BLOCK;
        }
        if (!center && onHelix(theta, k, dist)) {
            return Material.MAGMA;
        }
        if (wave > 0.6) {
            return Material.BASALT;
        }
        if (wave < -0.75 && h < 0.10) {
            return Material.SHROOMLIGHT;
        }
        if (h < 0.55) {
            return Material.POLISHED_BLACKSTONE_BRICKS;
        }
        if (h < 0.75) {
            return Material.BLACKSTONE;
        }
        if (h < 0.88) {
            return Material.CRACKED_POLISHED_BLACKSTONE_BRICKS;
        }
        if (h < 0.95) {
            return Material.POLISHED_BLACKSTONE;
        }
        return Material.GILDED_BLACKSTONE;
    }

    /** Whether a shell block lies on one of the two magma spirals (half a turn apart). */
    private boolean onHelix(double theta, int k, double dist) {
        double a = theta - (helixPhase + helixPerRow * k);
        double d = Math.abs(a - Math.PI * Math.floor(a / Math.PI + 0.5)); // distance to the nearest multiple of pi
        return d * dist < HELIX_HALF_WIDTH_BLOCKS;
    }

    /** Smooth outline noise in [-NOISE_AMPLITUDE, NOISE_AMPLITUDE], wrapped around the spire. */
    double noise(double theta, int y) {
        double a = (theta / (2 * Math.PI) + 1.0) * NOISE_ANGLE_CELLS;
        int a0 = (int) Math.floor(a);
        double fa = a - a0;
        int cy = Math.floorDiv(y, NOISE_ROW_CELL);
        double fy = (y - cy * NOISE_ROW_CELL) / (double) NOISE_ROW_CELL;
        double n00 = cell(a0, cy);
        double n10 = cell(a0 + 1, cy);
        double n01 = cell(a0, cy + 1);
        double n11 = cell(a0 + 1, cy + 1);
        double n0 = n00 + (n10 - n00) * fa;
        double n1 = n01 + (n11 - n01) * fa;
        return (n0 + (n1 - n0) * fy) * NOISE_AMPLITUDE;
    }

    private double cell(int angleCell, int rowCell) {
        return 2.0 * NetherFloorSpireMath.hash01(seed, 0x5EED, Math.floorMod(angleCell, NOISE_ANGLE_CELLS), rowCell) - 1.0;
    }
}
