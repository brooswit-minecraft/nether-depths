package io.github.brooswitminecraft.netherdepths;

import java.util.function.IntBinaryOperator;

/**
 * Per-biome terrain shapes for the overlay band (no Minecraft imports, so the math is unit-testable).
 *
 * <p>The band's terrain is vanilla Nether {@code final_density} sampled at a band-relative height
 * {@code t = y - bandLowerY} and called solid above {@link NetherFloorOverlayTerrain#SOLID_THRESHOLD}. With that
 * threshold the reference shape is a flat floor where the Nether's floor ramp crosses it (about 7 blocks up) and
 * mostly open space above, up to the seam's taper. Before this change every biome got that shape. Now each of
 * the five Nether biomes has a {@link Profile} that adds to the density and stretches where it is sampled:
 *
 * <ul>
 *   <li>{@code floorBias}: added everywhere. Near the floor ramp this moves the floor: roughly +3 blocks per
 *       +0.05, down to the preserved bottom rows for negative values.</li>
 *   <li>{@code roll}: amplitude of a slow seeded 2D noise (wavelength about 64 blocks) added like
 *       {@code floorBias}, which makes rolling floors.</li>
 *   <li>{@code stretch}: above {@link #PIVOT} (the top of the Nether's floor ramp) the sample height grows by
 *       {@code 1 + stretch} per block: below 0 the Nether's caverns are taller and more open, above 0 more
 *       layered. Only reaches bands whose seam is high.</li>
 *   <li>{@code pillar}: added where a seeded pillar noise is high, which makes floor-to-ceiling columns.</li>
 *   <li>{@code rough}: amplitude of a seeded 3D noise (wavelength about 16 blocks) added to the density, which
 *       makes rugged floors with pockets, ledges and overhangs and a few blobs above them.</li>
 *   <li>{@code roof}: added above a domed ceiling line (from {@link #ROOF_START} blocks up, give or take
 *       {@link #ROOF_WOBBLE} with the roll noise, ramping in over {@link #ROOF_SPAN} blocks), which closes the
 *       space above the floor into a lower cavern ceiling (negative: keeps the space above clear). Only reaches
 *       bands whose seam is above that line.</li>
 *   <li>{@code rim}: the biome's own share of the blend, {@code r} from 0 outside to 1 deep inside. The floor is
 *       raised by {@link #RIM_AMPLITUDE}{@code * 4r(1 - r)}: banks where the biome meets its neighbours and a
 *       low floor inside, i.e. a valley. Nothing changes outside the biome or deep inside it.</li>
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
    /** Box-blur radius in quart cells (12 blocks each side). */
    public static final int BLUR_CELLS = 3;
    /** Basalt Deltas is dilated by this many cells before blurring, which keeps the blend off its cells. */
    public static final int DILATE_CELLS = BLUR_CELLS + 1;
    /** Band-relative height where the roof term starts, before the roll noise moves it. */
    public static final double ROOF_START = 24.0;
    /** Blocks over which the roof term ramps from nothing to its full amount. */
    public static final double ROOF_SPAN = 12.0;
    /** How far the roll noise raises or lowers the roof line, in blocks. */
    public static final double ROOF_WOBBLE = 6.0;
    /** Density added at the middle of a {@code rim} bank (about 7 blocks of floor). */
    public static final double RIM_AMPLITUDE = 0.12;
    /** Number of blended parameters. */
    static final int PARAM_COUNT = 7;
    static final int FLOOR_BIAS = 0;
    static final int ROLL = 1;
    static final int STRETCH = 2;
    static final int PILLAR = 3;
    static final int ROUGH = 4;
    static final int ROOF = 5;
    static final int RIM = 6;

    private NetherFloorTerrainProfiles() {
    }

    /**
     * One biome's terrain shape, as offsets from the reference (Basalt Deltas). Ordinals are what a classifier
     * returns; any biome that is not one of the five vanilla Nether biomes uses {@link #BASALT_DELTAS}, i.e. the
     * shape the band had before.
     */
    public enum Profile {
        /** The reference: the overlay's shape before per-biome profiles (flat floor, open above). */
        BASALT_DELTAS(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0),
        /** Rugged and raised: uneven floors with pockets and overhangs, many pillars, layered when deep. */
        NETHER_WASTES(0.03, 0.06, 0.40, 0.95, 0.22, 0.0, 0.0),
        /** Rolling hills: the floor rises and falls by several blocks over tens of blocks. */
        CRIMSON_FOREST(0.04, 0.28, 0.0, 0.0, 0.03, 0.0, 0.0),
        /** A forest cavern: a level floor under a lower, domed ceiling with room for the fungi. */
        WARPED_FOREST(0.0, 0.04, 0.0, 0.0, 0.02, 0.7, 0.0),
        /** A valley: raised banks where it meets other biomes, a flat low floor inside, clear space above. */
        SOUL_SAND_VALLEY(-0.01, 0.0, -0.45, 0.0, 0.0, -0.3, 1.0);

        final double floorBias;
        final double roll;
        final double stretch;
        final double pillar;
        final double rough;
        final double roof;
        final double rim;

        Profile(double floorBias, double roll, double stretch, double pillar, double rough, double roof, double rim) {
            this.floorBias = floorBias;
            this.roll = roll;
            this.stretch = stretch;
            this.pillar = pillar;
            this.rough = rough;
            this.roof = roof;
            this.rim = rim;
        }

        double param(int index) {
            return switch (index) {
                case FLOOR_BIAS -> floorBias;
                case ROLL -> roll;
                case STRETCH -> stretch;
                case PILLAR -> pillar;
                case ROUGH -> rough;
                case ROOF -> roof;
                case RIM -> rim;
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

    /** A 3D noise in roughly {@code [-1, 1]}. */
    @FunctionalInterface
    public interface Noise3D {
        double at(int x, int y, int z);
    }

    /**
     * The band's density before per-biome profiles, exactly as {@code NetherFloorOverlayTerrain#netherDensityAt}
     * always computed it: the Nether density at the rounded band-relative height.
     */
    public static double referenceDensity(NetherSampler sampler, int x, int y, int z, double bandLowerY) {
        return sampler.at(x, (int) Math.round(y - bandLowerY), z);
    }

    /**
     * Band-relative height at which the Nether density is sampled for a block at band-relative height {@code t}.
     * Continuous; identity for stretch 0.
     */
    public static double sampleHeight(double t, double stretch) {
        if (t < PIVOT) {
            return t;
        }
        return PIVOT + (1.0 + stretch) * (t - PIVOT);
    }

    /** The 2D density bias for a column: floor bias, roll amplitude times the roll noise, pillars. */
    public static double columnBias(double floorBias, double rollAmplitude, double rollNoise, double pillarAmplitude,
            double pillarNoise) {
        return floorBias + rollAmplitude * clamp(rollNoise, -1.0, 1.0) + pillarAmplitude * pillarMask(pillarNoise);
    }

    /** 0 below 0.55, 1 above 0.8, smooth between: where pillars stand. */
    public static double pillarMask(double pillarNoise) {
        return smoothstep((pillarNoise - 0.55) / 0.25);
    }

    /** Floor bias of a {@code rim} bank for a blended rim share {@code r}: 0 at 0 and 1, the full amount at 0.5. */
    public static double rimBias(double r) {
        double c = clamp(r, 0.0, 1.0);
        return RIM_AMPLITUDE * 4.0 * c * (1.0 - c);
    }

    /** Band-relative height where a column's roof term starts: {@link #ROOF_START} moved by the roll noise. */
    public static double roofBase(double rollNoise) {
        return ROOF_START + ROOF_WOBBLE * clamp(rollNoise, -1.0, 1.0);
    }

    /** The roof term at band-relative height {@code t}: 0 below {@code roofBase}, {@code roof} from a span above. */
    public static double roofTerm(double roof, double roofBase, double t) {
        return roof == 0.0 ? 0.0 : roof * smoothstep((t - roofBase) / ROOF_SPAN);
    }

    /** Profiled density for one block of a non-reference column without a roof (see {@link Column}). */
    public static double profiledDensity(
            NetherSampler sampler, Noise3D roughNoise, int x, int y, int z, double bandLowerY,
            double stretch, double bias, double rough) {
        return profiledDensity(sampler, roughNoise, x, y, z, bandLowerY, stretch, bias, rough, 0.0, ROOF_START);
    }

    /** Profiled density for one block of a non-reference column (see {@link Column}). */
    public static double profiledDensity(
            NetherSampler sampler, Noise3D roughNoise, int x, int y, int z, double bandLowerY,
            double stretch, double bias, double rough, double roof, double roofBase) {
        double t = y - bandLowerY;
        double sample = sampleHeight(t, stretch);
        double density = sampler.at(x, (int) Math.round(sample), z) + bias;
        if (rough != 0.0) {
            density += rough * clamp(roughNoise.at(x, y, z), -1.0, 1.0);
        }
        if (roof != 0.0) {
            density += roofTerm(roof, roofBase, t);
        }
        return density;
    }

    /**
     * {@link #profiledDensity} {@code > threshold}, reading the 3D noise only where it can decide: the noise moves
     * the density by at most {@code |rough|}, so a block that is solid (or open) at both ends of that range needs no
     * sample. The two ends go through the same additions in the same order, and those never reverse an order, so the
     * answer is the same bit for bit.
     */
    static boolean profiledSolid(
            NetherSampler sampler, Noise3D roughNoise, int x, int y, int z, double bandLowerY,
            double stretch, double bias, double rough, double roof, double roofBase, double threshold) {
        double t = y - bandLowerY;
        double density = sampler.at(x, (int) Math.round(sampleHeight(t, stretch)), z) + bias;
        double roofPart = roof != 0.0 ? roofTerm(roof, roofBase, t) : 0.0;
        if (rough != 0.0) {
            double most = Math.abs(rough);
            if (!(density + most + roofPart > threshold)) {
                return false;
            }
            if (density - most + roofPart > threshold) {
                return true;
            }
            density += rough * clamp(roughNoise.at(x, y, z), -1.0, 1.0);
        }
        return density + roofPart > threshold;
    }

    /** One column's resolved profile. {@link #identity()} columns use {@link #referenceDensity}. */
    public record Column(boolean identity, double stretch, double bias, double rough, double roof, double roofBase) {

        static final Column IDENTITY = new Column(true, 0.0, 0.0, 0.0, 0.0, ROOF_START);

        /** Density at {@code y} in this column. */
        public double density(NetherSampler sampler, Noise3D roughNoise, int x, int y, int z, double bandLowerY) {
            if (identity) {
                return referenceDensity(sampler, x, y, z, bandLowerY);
            }
            return profiledDensity(sampler, roughNoise, x, y, z, bandLowerY, stretch, bias, rough, roof, roofBase);
        }

        /** {@link #density} {@code > threshold}, without the samples that cannot change the answer. */
        public boolean solid(NetherSampler sampler, Noise3D roughNoise, int x, int y, int z, double bandLowerY, double threshold) {
            if (identity) {
                return referenceDensity(sampler, x, y, z, bandLowerY) > threshold;
            }
            return profiledSolid(sampler, roughNoise, x, y, z, bandLowerY, stretch, bias, rough, roof, roofBase, threshold);
        }

        /**
         * Resolves column (x, z) from its blended parameters and the 2D noises. A noise is only read when its
         * amplitude is non-zero, and none is read for a reference column.
         */
        public static Column of(double[] params, Noise2D roll, Noise2D pillar, int x, int z) {
            if (allZero(params)) {
                return IDENTITY;
            }
            double rollNoise = params[ROLL] != 0.0 || params[ROOF] != 0.0 ? roll.at(x, z) : 0.0;
            double pillarNoise = params[PILLAR] != 0.0 ? pillar.at(x, z) : 0.0;
            return new Column(false, params[STRETCH],
                    columnBias(params[FLOOR_BIAS], params[ROLL], rollNoise, params[PILLAR], pillarNoise)
                            + rimBias(params[RIM]),
                    params[ROUGH], params[ROOF], NetherFloorTerrainProfiles.roofBase(rollNoise));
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
