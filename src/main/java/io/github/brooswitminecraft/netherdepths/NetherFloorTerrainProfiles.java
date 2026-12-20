package io.github.brooswitminecraft.netherdepths;

import java.util.function.IntBinaryOperator;

/**
 * Per-biome terrain shapes for the overlay band (no Minecraft imports, so the math is unit-testable).
 *
 * <p>The band's terrain is vanilla Nether {@code final_density} sampled at a band-relative height
 * {@code t = y - bandLowerY} and thresholded at {@link NetherFloorOverlayTerrain#SOLID_THRESHOLD}. Before this
 * change every biome got that same shape. Now each of the five Nether biomes has a {@link Profile} that changes
 * where the density is sampled and adds a small bias:
 *
 * <ul>
 *   <li>{@code floorShift} and {@code roll}: blocks added to the sample height (a positive shift samples higher
 *       in the Nether's floor ramp, so the floor sits lower; {@code roll} is a slow noise of that amplitude,
 *       which makes rolling floors). The total shift is clamped to {@code [MIN_SHIFT, MAX_SHIFT]} so floors never
 *       sink into the preserved bottom rows.</li>
 *   <li>{@code stretch}: above {@link #PIVOT} (the top of the Nether's floor ramp) the sample height grows by
 *       {@code 1 + stretch} per block: below 0 the caverns are taller and more open, above 0 more layered.</li>
 *   <li>{@code openBias}: added to the density everywhere (negative is more open).</li>
 *   <li>{@code pillar}: added to the density where a pillar noise is high, which makes floor-to-ceiling
 *       columns.</li>
 *   <li>{@code flatten}: pushes the density up just below and down just above the floor line
 *       ({@link #FLOOR_LINE}), which makes floors flatter and wider.</li>
 * </ul>
 *
 * <p><b>Basalt Deltas is the reference.</b> Its profile is all zeros, and {@link #build} keeps every block in a
 * Basalt Deltas cell at exactly zero (see {@link Field#isIdentityAt}): the transition to a neighbouring biome's
 * profile lies entirely on the neighbour's side. Callers then use the old density call unchanged for those
 * columns, so Basalt Deltas output is the same, bit for bit, as before this change.
 *
 * <p><b>Blending.</b> Biomes in the Nether depend only on X and Z (its temperature and vegetation noises have
 * {@code y_scale} 0), so profiles are blended in 2D, per quart column: the parameters are a box blur of the
 * biome profiles over {@code 2 * BLUR_CELLS + 1} quart cells, read back per block by bilinear interpolation.
 * Each node's value depends only on the biomes of world-aligned quart cells around it, and those depend only on
 * the seed, so neighbouring chunks compute identical values at their shared edge and nothing depends on which
 * chunk asked first.
 */
public final class NetherFloorTerrainProfiles {

    /** Top of vanilla Nether's floor ramp ({@code y_clamped_gradient} from -8 to 24) in band-relative blocks. */
    public static final double PIVOT = 24.0;
    /** Band-relative sample height around which the reference floor is half solid. */
    public static final double FLOOR_LINE = 9.0;
    /** Half-width, in sample blocks, of the {@code flatten} push around {@link #FLOOR_LINE}. */
    public static final double FLATTEN_HALF_WIDTH = 4.0;
    /** Lowest total shift (floors raised by at most this much). */
    public static final double MIN_SHIFT = -8.0;
    /** Highest total shift, so a shifted floor stays above the five preserved bottom rows. */
    public static final double MAX_SHIFT = 3.0;
    /** Box-blur radius in quart cells (12 blocks each side). */
    public static final int BLUR_CELLS = 3;
    /** Basalt Deltas is dilated by this many cells before blurring, which keeps the blend off its cells. */
    public static final int DILATE_CELLS = BLUR_CELLS + 1;
    /** Number of blended parameters. */
    static final int PARAM_COUNT = 6;
    static final int FLOOR_SHIFT = 0;
    static final int STRETCH = 1;
    static final int OPEN_BIAS = 2;
    static final int PILLAR = 3;
    static final int ROLL = 4;
    static final int FLATTEN = 5;

    private NetherFloorTerrainProfiles() {
    }

    /**
     * One biome's terrain shape, as offsets from the reference (Basalt Deltas). Ordinals are what a classifier
     * returns; any biome that is not one of the five vanilla Nether biomes uses {@link #BASALT_DELTAS}, i.e. the
     * shape the band had before.
     */
    public enum Profile {
        /** The reference: the overlay's shape before per-biome profiles. */
        BASALT_DELTAS(0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
        /** Rugged and layered: compressed vertically, slightly more solid, thicker floors, many pillars. */
        NETHER_WASTES(-1.0, 0.40, 0.04, 0.95, 2.0, 0.0),
        /** Tall canopy room over strongly rolling floors. */
        CRIMSON_FOREST(-2.0, -0.20, -0.01, 0.0, 5.0, 0.0),
        /** The tallest forest room, more open, over gently rolling, flatter floors. */
        WARPED_FOREST(0.0, -0.35, -0.015, 0.0, 3.0, 0.10),
        /** Low, wide, flat floors under tall open space. */
        SOUL_SAND_VALLEY(2.0, -0.45, -0.02, 0.0, 0.5, 0.25);

        final double floorShift;
        final double stretch;
        final double openBias;
        final double pillar;
        final double roll;
        final double flatten;

        Profile(double floorShift, double stretch, double openBias, double pillar, double roll, double flatten) {
            this.floorShift = floorShift;
            this.stretch = stretch;
            this.openBias = openBias;
            this.pillar = pillar;
            this.roll = roll;
            this.flatten = flatten;
        }

        double param(int index) {
            return switch (index) {
                case FLOOR_SHIFT -> floorShift;
                case STRETCH -> stretch;
                case OPEN_BIAS -> openBias;
                case PILLAR -> pillar;
                case ROLL -> roll;
                case FLATTEN -> flatten;
                default -> throw new IllegalArgumentException("param " + index);
            };
        }

        boolean isReference() {
            return this == BASALT_DELTAS;
        }

        static Profile byOrdinal(int ordinal) {
            Profile[] values = values();
            return ordinal >= 0 && ordinal < values.length ? values[ordinal] : BASALT_DELTAS;
        }
    }

    /** Nether {@code final_density} at a block X/Z and a band-relative (Nether) Y. */
    @FunctionalInterface
    public interface NetherSampler {
        double at(int x, int netherY, int z);
    }

    /** A 2D noise in roughly {@code [-1, 1]}. */
    @FunctionalInterface
    public interface Noise2D {
        double at(int x, int z);
    }

    /**
     * The band's density before per-biome profiles, exactly as {@code NetherFloorOverlayTerrain#netherDensityAt}
     * always computed it: the Nether density at the rounded band-relative height.
     */
    public static double referenceDensity(NetherSampler sampler, int x, int y, int z, double bandLowerY) {
        return sampler.at(x, (int) Math.round(y - bandLowerY), z);
    }

    /**
     * Band-relative height at which the Nether density is sampled for a block at band-relative height {@code t},
     * given the column's total shift and stretch. Continuous in all arguments; identity for shift 0, stretch 0.
     */
    public static double sampleHeight(double t, double shift, double stretch) {
        if (t < PIVOT) {
            return t + shift;
        }
        return PIVOT + shift + (1.0 + stretch) * (t - PIVOT);
    }

    /** The total shift for a column: blended floor shift plus blended roll amplitude times the roll noise. */
    public static double totalShift(double floorShift, double rollAmplitude, double rollNoise) {
        double shift = floorShift + rollAmplitude * clamp(rollNoise, -1.0, 1.0);
        return clamp(shift, MIN_SHIFT, MAX_SHIFT);
    }

    /** The density bias for a column: open bias plus pillar amplitude where the pillar noise is high. */
    public static double columnBias(double openBias, double pillarAmplitude, double pillarNoise) {
        return openBias + pillarAmplitude * pillarMask(pillarNoise);
    }

    /** 0 below 0.55, 1 above 0.8, smooth between: where pillars stand. */
    public static double pillarMask(double pillarNoise) {
        return smoothstep((pillarNoise - 0.55) / 0.25);
    }

    /**
     * The {@code flatten} push at a sample height: +1 just below the floor line, -1 just above it, 0 farther than
     * {@link #FLATTEN_HALF_WIDTH} away. Continuous.
     */
    public static double flattenShape(double sampleHeight) {
        double u = (sampleHeight - FLOOR_LINE) / FLATTEN_HALF_WIDTH;
        if (u <= -1.0 || u >= 1.0) {
            return 0.0;
        }
        return -Math.sin(Math.PI * u);
    }

    /**
     * Profiled density for one block of a non-reference column. {@code shift}, {@code stretch}, {@code bias} and
     * {@code flatten} come from {@link Field#paramsAt} and the noises; see {@link Column}.
     */
    public static double profiledDensity(
            NetherSampler sampler, int x, int y, int z, double bandLowerY,
            double shift, double stretch, double bias, double flatten) {
        double sample = sampleHeight(y - bandLowerY, shift, stretch);
        double density = sampler.at(x, (int) Math.round(sample), z);
        return density + bias + flatten * flattenShape(sample);
    }

    /** One column's resolved profile. {@link #identity()} columns must use {@link #referenceDensity}. */
    public record Column(boolean identity, double shift, double stretch, double bias, double flatten) {

        static final Column IDENTITY = new Column(true, 0.0, 0.0, 0.0, 0.0);

        /** Density at {@code y} in this column. */
        public double density(NetherSampler sampler, int x, int y, int z, double bandLowerY) {
            if (identity) {
                return referenceDensity(sampler, x, y, z, bandLowerY);
            }
            return profiledDensity(sampler, x, y, z, bandLowerY, shift, stretch, bias, flatten);
        }

        /**
         * Resolves column (x, z) from its blended parameters and the two noises. The noises are only read for a
         * non-reference column, and only when their amplitude is non-zero.
         */
        public static Column of(double[] params, Noise2D roll, Noise2D pillar, int x, int z) {
            if (allZero(params)) {
                return IDENTITY;
            }
            double rollNoise = params[ROLL] != 0.0 ? roll.at(x, z) : 0.0;
            double pillarNoise = params[PILLAR] != 0.0 ? pillar.at(x, z) : 0.0;
            return new Column(false,
                    totalShift(params[FLOOR_SHIFT], params[ROLL], rollNoise),
                    params[STRETCH],
                    columnBias(params[OPEN_BIAS], params[PILLAR], pillarNoise),
                    params[FLATTEN]);
        }
    }

    /**
     * Blended parameters over a square of quart-column nodes. Node {@code (qx, qz)} sits at the centre of quart
     * cell {@code (qx, qz)}, i.e. block {@code 4 * qx + 1.5}.
     */
    public static final class Field {
        private final int originQx;
        private final int originQz;
        private final int n;
        private final double[][] params;
        private final boolean allIdentity;

        private Field(int originQx, int originQz, int n, double[][] params, boolean allIdentity) {
            this.originQx = originQx;
            this.originQz = originQz;
            this.n = n;
            this.params = params;
            this.allIdentity = allIdentity;
        }

        /** True when every node is the reference, so every column of the field is identity. */
        public boolean allIdentity() {
            return allIdentity;
        }

        /** Lowest node quart X (and Z) and node count per axis, for coverage checks. */
        public int originQx() {
            return originQx;
        }

        public int originQz() {
            return originQz;
        }

        public int nodes() {
            return n;
        }

        /** True when block (x, z) can be read from this field's nodes. */
        public boolean covers(int x, int z) {
            double gx = gridCoord(x) - originQx;
            double gz = gridCoord(z) - originQz;
            return gx >= 0.0 && gz >= 0.0 && gx <= n - 1 && gz <= n - 1;
        }

        /** Blended parameters at block (x, z), written into {@code out} (length {@link #PARAM_COUNT}). */
        public double[] paramsAt(int x, int z, double[] out) {
            if (allIdentity) {
                java.util.Arrays.fill(out, 0.0);
                return out;
            }
            double gx = gridCoord(x) - originQx;
            double gz = gridCoord(z) - originQz;
            for (int k = 0; k < PARAM_COUNT; k++) {
                out[k] = NetherFloorBoundarySmoothing.bilinear(params[k], n, n, gx, gz);
            }
            return out;
        }

        /** True when block (x, z) gets exactly the reference shape. */
        public boolean isIdentityAt(int x, int z) {
            return allZero(paramsAt(x, z, new double[PARAM_COUNT]));
        }
    }

    /** Fractional node coordinate of a block coordinate. */
    static double gridCoord(int block) {
        return (block - 1.5) / 4.0;
    }

    /** First node quart coordinate needed for blocks starting at {@code minBlock}. */
    public static int firstNode(int minBlock) {
        return (int) Math.floor(gridCoord(minBlock));
    }

    /** Node count needed for {@code blocks} blocks starting at {@code minBlock}. */
    public static int nodeCount(int minBlock, int blocks) {
        return (int) Math.floor(gridCoord(minBlock + blocks - 1)) + 2 - firstNode(minBlock);
    }

    /** The field covering one 16x16 chunk whose lowest block coordinates are (minX, minZ). */
    public static Field forChunk(int minX, int minZ, IntBinaryOperator profileAtQuart) {
        int nodes = Math.max(nodeCount(minX, 16), nodeCount(minZ, 16));
        return build(firstNode(minX), firstNode(minZ), nodes, profileAtQuart);
    }

    /**
     * Builds the blended field for nodes {@code [originQx, originQx + nodes)} by {@code [originQz, ...)}.
     * {@code profileAtQuart} returns a {@link Profile} ordinal for a quart column; it is called once per quart
     * column of the padded grid, and the result depends only on those world-aligned cells.
     */
    public static Field build(int originQx, int originQz, int nodes, IntBinaryOperator profileAtQuart) {
        int pad = BLUR_CELLS + DILATE_CELLS;
        int g = nodes + 2 * pad;
        Profile[] cls = new Profile[g * g];
        boolean anyNonReference = false;
        for (int iz = 0; iz < g; iz++) {
            for (int ix = 0; ix < g; ix++) {
                Profile p = Profile.byOrdinal(profileAtQuart.applyAsInt(originQx - pad + ix, originQz - pad + iz));
                cls[iz * g + ix] = p;
                anyNonReference |= !p.isReference();
            }
        }
        double[][] params = new double[PARAM_COUNT][nodes * nodes];
        if (!anyNonReference) {
            return new Field(originQx, originQz, nodes, params, true);
        }
        // Basalt Deltas dilated by DILATE_CELLS, on the grid that the node blur windows need.
        int mg = nodes + 2 * BLUR_CELLS;
        boolean[] dilated = new boolean[mg * mg];
        for (int iz = 0; iz < mg; iz++) {
            for (int ix = 0; ix < mg; ix++) {
                boolean near = false;
                for (int dz = -DILATE_CELLS; dz <= DILATE_CELLS && !near; dz++) {
                    for (int dx = -DILATE_CELLS; dx <= DILATE_CELLS; dx++) {
                        if (cls[(iz + DILATE_CELLS + dz) * g + ix + DILATE_CELLS + dx].isReference()) {
                            near = true;
                            break;
                        }
                    }
                }
                dilated[iz * mg + ix] = near;
            }
        }
        Profile[] values = Profile.values();
        int window = (2 * BLUR_CELLS + 1) * (2 * BLUR_CELLS + 1);
        boolean allIdentity = true;
        for (int nz = 0; nz < nodes; nz++) {
            for (int nx = 0; nx < nodes; nx++) {
                int referenceCount = 0;
                int[] counts = new int[values.length];
                int nonReference = 0;
                for (int dz = -BLUR_CELLS; dz <= BLUR_CELLS; dz++) {
                    for (int dx = -BLUR_CELLS; dx <= BLUR_CELLS; dx++) {
                        if (dilated[(nz + BLUR_CELLS + dz) * mg + nx + BLUR_CELLS + dx]) {
                            referenceCount++;
                        }
                        Profile p = cls[(nz + pad + dz) * g + nx + pad + dx];
                        if (!p.isReference()) {
                            counts[p.ordinal()]++;
                            nonReference++;
                        }
                    }
                }
                if (referenceCount == window || nonReference == 0) {
                    continue; // exactly the reference
                }
                double own = 1.0 - referenceCount / (double) window;
                for (int k = 0; k < PARAM_COUNT; k++) {
                    double sum = 0.0;
                    for (Profile p : values) {
                        if (counts[p.ordinal()] != 0) {
                            sum += counts[p.ordinal()] * p.param(k);
                        }
                    }
                    double value = own * sum / nonReference;
                    params[k][nz * nodes + nx] = value;
                    allIdentity &= value == 0.0;
                }
            }
        }
        return new Field(originQx, originQz, nodes, params, allIdentity);
    }

    static boolean allZero(double[] params) {
        for (double p : params) {
            if (p != 0.0) {
                return false;
            }
        }
        return true;
    }

    static double clamp(double value, double min, double max) {
        return value < min ? min : Math.min(value, max);
    }

    static double smoothstep(double t) {
        double c = clamp(t, 0.0, 1.0);
        return c * c * (3.0 - 2.0 * c);
    }
}
