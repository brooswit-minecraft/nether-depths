package io.github.brooswitminecraft.netherdepths;

/**
 * Pure, no-boot math for smoothing the overlay's two hard boundaries:
 * preserved Deep Dark cells and the seam.
 *
 * <p>Both boundaries used to be binary: a block was either carved Nether
 * terrain or untouched original terrain. Deep Dark cells are 4x4x4 biome
 * cells, so their faces are flat and grid-aligned; the seam can jump by many
 * blocks between neighbouring columns. Both produce straight walls.
 *
 * <p>The fix blends the two terrains near each boundary instead. With a
 * blend weight {@code w} (0 = pure Nether, 1 = original terrain), a block is
 * solid when {@code (1 - w) * (netherDensity - threshold) + w * originalSignal > 0},
 * where {@code originalSignal} is {@code +}{@link #ORIGINAL_SOLIDITY} if the
 * original block there is solid and {@code -}{@link #ORIGINAL_SOLIDITY} if
 * not. At {@code w = 1} this is exactly the original block, caves included,
 * so the blend meets the preserved terrain without a step; in between,
 * Nether terrain needs a stronger density the closer it gets to override the
 * original.
 *
 * <ul>
 *   <li>Deep Dark weight: the Deep Dark indicator on the quart-cell grid is
 *       box-blurred, read back per block by trilinear interpolation, and
 *       remapped so it reaches 1 at a Deep Dark cell's face
 *       ({@link #deepDarkBlendWeight}).</li>
 *   <li>Seam: the carve's top is a smoothed seam that never rises above the
 *       real seam ({@link #minFilter2D} then {@link #boxBlur2D}), and blocks
 *       just below it blend toward the original terrain
 *       ({@link #seamBlendWeight}).</li>
 * </ul>
 *
 * <p>No Minecraft imports, so all of this is unit tested without booting.
 */
public final class NetherFloorBoundarySmoothing {

    /** Box-blur radius, in quart cells, applied to the Deep Dark indicator. */
    public static final int DEEP_DARK_BLUR_CELLS = 2;

    /** Radius, in samples of {@link #SEAM_GRID_STEP} blocks, of the seam's min filter and blur. */
    public static final int SEAM_SMOOTH_SAMPLES = 3;

    /** Spacing, in blocks, of the seam sample grid. */
    public static final int SEAM_GRID_STEP = 4;

    /** Height, in blocks, of the blend just below the carve's top. */
    public static final int SEAM_TAPER_BLOCKS = 8;

    /**
     * Magnitude of the original terrain's signal in the blend, in Nether
     * density units: about how far Nether's density moves over a couple of
     * blocks near its surface.
     */
    public static final double ORIGINAL_SOLIDITY = 0.5;

    /**
     * Rows above the world's floor left exactly as the original generator
     * makes them, so its own bedrock gradient (5 rows in vanilla) survives.
     */
    public static final int FLOOR_PRESERVE_ROWS = 5;

    private NetherFloorBoundarySmoothing() {
    }

    public static double clamp01(double value) {
        return value < 0.0 ? 0.0 : (value > 1.0 ? 1.0 : value);
    }

    /** Cubic smoothstep on [0, 1]. */
    public static double smoothstep(double t) {
        double c = clamp01(t);
        return c * c * (3.0 - 2.0 * c);
    }

    /**
     * Turns a blurred, interpolated Deep Dark indicator at a block outside
     * any Deep Dark cell into a blend weight. The interpolated value is 0.5
     * on a straight Deep Dark face and falls to 0 a few cells away, so it is
     * doubled to reach 1 at the face, then eased.
     */
    public static double deepDarkBlendWeight(double blurredIndicator) {
        return smoothstep(2.0 * blurredIndicator);
    }

    /**
     * Blend weight from the carve's top: 0 at {@link #SEAM_TAPER_BLOCKS} or
     * more below {@code carveTop}, rising to 1 at the top.
     */
    public static double seamBlendWeight(int y, double carveTop) {
        double depthBelowTop = carveTop - (y + 0.5);
        return smoothstep(1.0 - depthBelowTop / SEAM_TAPER_BLOCKS);
    }

    /** Whether the blended terrain is solid. {@code netherThreshold} is Nether's own solid threshold. */
    public static boolean blendedSolid(double netherDensity, double netherThreshold, boolean originalSolid, double weight) {
        double w = clamp01(weight);
        double originalSignal = originalSolid ? ORIGINAL_SOLIDITY : -ORIGINAL_SOLIDITY;
        return (1.0 - w) * (netherDensity - netherThreshold) + w * originalSignal > 0.0;
    }

    /**
     * Whether a blended block should simply keep the original block: when
     * the original side dominates ({@code weight >= 0.5}) and the blend
     * agrees with the original's solidity. This keeps original rock, caves
     * and fluids next to preserved terrain instead of swapping in netherrack
     * or air of the same shape.
     */
    public static boolean keepOriginal(boolean blendedSolid, boolean originalSolid, double weight) {
        return weight >= 0.5 && blendedSolid == originalSolid;
    }

    /** First Y the carve may write: above the preserved floor rows, and never below {@code firstOverlayY}. */
    public static int firstCarvedY(int minBuildHeight, int firstOverlayY) {
        return Math.max(firstOverlayY, minBuildHeight + FLOOR_PRESERVE_ROWS);
    }

    /** Deep Dark test for one quart cell, by quart coordinates. */
    @FunctionalInterface
    public interface QuartPredicate {
        boolean test(int qx, int qy, int qz);
    }

    /**
     * The blurred Deep Dark field over a world-aligned quart grid, or {@code null} when no cell in the grid is
     * Deep Dark. Every cell is tested, so a Deep Dark cell of any size inside the grid is always found: a
     * coarser probe could find one chunk's cell and miss the same cell from the next chunk's grid, which then
     * disagree at their shared edge.
     */
    public static double[] deepDarkField(QuartPredicate isDeepDark, int ox, int oy, int oz, int nx, int ny, int nz, int r) {
        double[] indicator = null;
        for (int z = 0; z < nz; z++) {
            for (int y = 0; y < ny; y++) {
                for (int x = 0; x < nx; x++) {
                    if (isDeepDark.test(ox + x, oy + y, oz + z)) {
                        if (indicator == null) {
                            indicator = new double[nx * ny * nz];
                        }
                        indicator[index3(x, y, z, nx, ny)] = 1.0;
                    }
                }
            }
        }
        return indicator == null ? null : boxBlur3D(indicator, nx, ny, nz, r);
    }

    /** Blend weight near Deep Dark for block {@code (x, y, z)}, read from a {@link #deepDarkField} grid. */
    public static double deepDarkWeightAt(double[] field, int ox, int oy, int oz, int nx, int ny, int nz, int x, int y, int z) {
        if (field == null) {
            return 0.0;
        }
        // Cell centres sit at quart * 4 + 2.
        double gx = (x - 2) / 4.0 - ox;
        double gy = (y - 2) / 4.0 - oy;
        double gz = (z - 2) / 4.0 - oz;
        return deepDarkBlendWeight(trilinear(field, nx, ny, nz, gx, gy, gz));
    }

    /** Index into a flat x-fastest grid. */
    public static int index3(int x, int y, int z, int nx, int ny) {
        return (z * ny + y) * nx + x;
    }

    /** Separable box blur with radius {@code r}, clamping at the edges. Returns a new array. */
    public static double[] boxBlur3D(double[] grid, int nx, int ny, int nz, int r) {
        double[] a = grid.clone();
        double[] b = new double[grid.length];
        for (int axis = 0; axis < 3; axis++) {
            for (int z = 0; z < nz; z++) {
                for (int y = 0; y < ny; y++) {
                    for (int x = 0; x < nx; x++) {
                        double sum = 0.0;
                        for (int d = -r; d <= r; d++) {
                            int sx = axis == 0 ? clampIndex(x + d, nx) : x;
                            int sy = axis == 1 ? clampIndex(y + d, ny) : y;
                            int sz = axis == 2 ? clampIndex(z + d, nz) : z;
                            sum += a[index3(sx, sy, sz, nx, ny)];
                        }
                        b[index3(x, y, z, nx, ny)] = sum / (2 * r + 1);
                    }
                }
            }
            double[] t = a;
            a = b;
            b = t;
        }
        return a;
    }

    /** Trilinear sample at fractional grid coordinates, clamped to the grid. */
    public static double trilinear(double[] grid, int nx, int ny, int nz, double gx, double gy, double gz) {
        double cx = clampCoord(gx, nx);
        double cy = clampCoord(gy, ny);
        double cz = clampCoord(gz, nz);
        int x0 = Math.min((int) Math.floor(cx), nx - 1);
        int y0 = Math.min((int) Math.floor(cy), ny - 1);
        int z0 = Math.min((int) Math.floor(cz), nz - 1);
        int x1 = Math.min(x0 + 1, nx - 1);
        int y1 = Math.min(y0 + 1, ny - 1);
        int z1 = Math.min(z0 + 1, nz - 1);
        double fx = cx - x0;
        double fy = cy - y0;
        double fz = cz - z0;
        double c00 = lerp(fx, grid[index3(x0, y0, z0, nx, ny)], grid[index3(x1, y0, z0, nx, ny)]);
        double c10 = lerp(fx, grid[index3(x0, y1, z0, nx, ny)], grid[index3(x1, y1, z0, nx, ny)]);
        double c01 = lerp(fx, grid[index3(x0, y0, z1, nx, ny)], grid[index3(x1, y0, z1, nx, ny)]);
        double c11 = lerp(fx, grid[index3(x0, y1, z1, nx, ny)], grid[index3(x1, y1, z1, nx, ny)]);
        return lerp(fz, lerp(fy, c00, c10), lerp(fy, c01, c11));
    }

    /** Square min filter of radius {@code r} on an x-fastest 2D grid, clamping at the edges. */
    public static double[] minFilter2D(double[] grid, int nx, int nz, int r) {
        double[] out = new double[grid.length];
        for (int z = 0; z < nz; z++) {
            for (int x = 0; x < nx; x++) {
                double min = Double.POSITIVE_INFINITY;
                for (int dz = -r; dz <= r; dz++) {
                    for (int dx = -r; dx <= r; dx++) {
                        min = Math.min(min, grid[clampIndex(z + dz, nz) * nx + clampIndex(x + dx, nx)]);
                    }
                }
                out[z * nx + x] = min;
            }
        }
        return out;
    }

    /** Square box blur of radius {@code r} on an x-fastest 2D grid, clamping at the edges. */
    public static double[] boxBlur2D(double[] grid, int nx, int nz, int r) {
        double[] out = new double[grid.length];
        int n = (2 * r + 1) * (2 * r + 1);
        for (int z = 0; z < nz; z++) {
            for (int x = 0; x < nx; x++) {
                double sum = 0.0;
                for (int dz = -r; dz <= r; dz++) {
                    for (int dx = -r; dx <= r; dx++) {
                        sum += grid[clampIndex(z + dz, nz) * nx + clampIndex(x + dx, nx)];
                    }
                }
                out[z * nx + x] = sum / n;
            }
        }
        return out;
    }

    /** Bilinear sample at fractional grid coordinates, clamped to the grid. */
    public static double bilinear(double[] grid, int nx, int nz, double gx, double gz) {
        double cx = clampCoord(gx, nx);
        double cz = clampCoord(gz, nz);
        int x0 = Math.min((int) Math.floor(cx), nx - 1);
        int z0 = Math.min((int) Math.floor(cz), nz - 1);
        int x1 = Math.min(x0 + 1, nx - 1);
        int z1 = Math.min(z0 + 1, nz - 1);
        double fx = cx - x0;
        double fz = cz - z0;
        return lerp(fz,
                lerp(fx, grid[z0 * nx + x0], grid[z0 * nx + x1]),
                lerp(fx, grid[z1 * nx + x0], grid[z1 * nx + x1]));
    }

    private static double lerp(double t, double a, double b) {
        return a + (b - a) * t;
    }

    private static int clampIndex(int i, int n) {
        return i < 0 ? 0 : (i >= n ? n - 1 : i);
    }

    private static double clampCoord(double c, int n) {
        return c < 0.0 ? 0.0 : (c > n - 1 ? n - 1 : c);
    }
}
