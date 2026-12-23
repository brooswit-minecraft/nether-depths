package io.github.brooswitminecraft.netherdepths;

/**
 * Pure arithmetic for the overlay's Nether Spire ({@link NetherFloorSpireStructure}): which chunk of a region
 * is the region's one candidate, whether the region's roll passes, and the height cap. Free of Minecraft
 * classes so every rule is checked by plain unit tests, and so the reviewer can work out candidate sites for
 * a seed without a game.
 *
 * <p>Every value comes from the world seed, the structure set's fixed salt and the region's coordinates
 * alone, so a region has exactly one candidate chunk and one roll however many chunks ask: a site that later
 * fails eligibility means no spire in that region, never a retry in another chunk.
 */
public final class NetherFloorSpireMath {

    /** How far the spire's top block is above the local natural surface, before the build-height cap. */
    public static final int TOP_ABOVE_SURFACE = 100;

    /** Stream constants, so the candidate offset, the roll and the shape never reuse one hash. */
    static final int STREAM_OFFSET_X = 0x51A7E1;
    static final int STREAM_OFFSET_Z = 0x2C4F93;
    static final int STREAM_ROLL = 0x6B1D07;
    static final int STREAM_SHAPE = 0x3E9A55;

    private NetherFloorSpireMath() {
    }

    /**
     * The spire's top block Y: {@code min(surfaceY + 100, maxBuildHeightExclusive - 1)}. {@code surfaceY} is
     * the Y of the natural terrain's top block at the site and {@code maxBuildHeightExclusive} is the
     * dimension's own {@code getMaxBuildHeight()}, which is exclusive, so the cap is the highest buildable row.
     */
    public static int topY(int surfaceY, int maxBuildHeightExclusive) {
        return Math.min(surfaceY + TOP_ABOVE_SURFACE, maxBuildHeightExclusive - 1);
    }

    /** The spacing between candidates in chunks, never below 2. */
    public static int spacing(int regionChunks) {
        return Math.max(2, regionChunks);
    }

    /**
     * Chunks kept free at a region's far edges so two neighbouring regions' candidates are at least this far
     * apart: a quarter of the region, at least 1 and less than the region.
     */
    public static int separation(int regionChunks) {
        int spacing = spacing(regionChunks);
        return Math.max(1, Math.min(spacing - 1, spacing / 4));
    }

    /** The region a chunk coordinate belongs to. */
    public static int region(int chunkCoord, int regionChunks) {
        return Math.floorDiv(chunkCoord, spacing(regionChunks));
    }

    /** The candidate chunk X of region ({@code regionX}, {@code regionZ}). */
    public static int candidateChunkX(long seed, int salt, int regionX, int regionZ, int regionChunks) {
        return candidate(seed, salt, regionX, regionZ, regionChunks, STREAM_OFFSET_X) + regionX * spacing(regionChunks);
    }

    /** The candidate chunk Z of region ({@code regionX}, {@code regionZ}). */
    public static int candidateChunkZ(long seed, int salt, int regionX, int regionZ, int regionChunks) {
        return candidate(seed, salt, regionX, regionZ, regionChunks, STREAM_OFFSET_Z) + regionZ * spacing(regionChunks);
    }

    private static int candidate(long seed, int salt, int regionX, int regionZ, int regionChunks, int stream) {
        int range = spacing(regionChunks) - separation(regionChunks);
        return (int) Math.floorMod(mix(seed, salt, regionX, regionZ, stream), (long) range);
    }

    /** Whether a chunk is its region's one candidate chunk. */
    public static boolean isCandidate(long seed, int salt, int chunkX, int chunkZ, int regionChunks) {
        int rx = region(chunkX, regionChunks);
        int rz = region(chunkZ, regionChunks);
        return candidateChunkX(seed, salt, rx, rz, regionChunks) == chunkX
                && candidateChunkZ(seed, salt, rx, rz, regionChunks) == chunkZ;
    }

    /** The region's roll, uniform in [0, 1). */
    public static double roll(long seed, int salt, int regionX, int regionZ) {
        return (mix(seed, salt, regionX, regionZ, STREAM_ROLL) >>> 11) * 0x1.0p-53;
    }

    /** Whether the region's roll passes {@code chance}; a chance of 1 always passes, 0 never does. */
    public static boolean rollPasses(long seed, int salt, int regionX, int regionZ, double chance) {
        if (chance >= 1.0) {
            return true;
        }
        return roll(seed, salt, regionX, regionZ) < chance;
    }

    /** The seed for a spire's shape at a start chunk. */
    public static long shapeSeed(long seed, int chunkX, int chunkZ) {
        return mix(seed, STREAM_SHAPE, chunkX, chunkZ, STREAM_SHAPE);
    }

    /** A well-mixed 64-bit hash of its arguments (SplitMix64 finaliser over each one in turn). */
    public static long mix(long seed, int a, int b, int c, int d) {
        long h = seed;
        h = splitMix(h ^ (a * 0x9E3779B97F4A7C15L));
        h = splitMix(h ^ (b * 0xC2B2AE3D27D4EB4FL));
        h = splitMix(h ^ (c * 0x165667B19E3779F9L));
        h = splitMix(h ^ (d * 0xD6E8FEB86659FD93L));
        return h;
    }

    static long splitMix(long z) {
        z += 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** A hash of its arguments, uniform in [0, 1). */
    public static double hash01(long seed, int a, int b, int c) {
        return (mix(seed, a, b, c, 0x7F4A7C15) >>> 11) * 0x1.0p-53;
    }
}
