package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorTerrainProfiles.Column;
import io.github.brooswitminecraft.netherdepths.NetherFloorTerrainProfiles.Field;
import io.github.brooswitminecraft.netherdepths.NetherFloorTerrainProfiles.NetherSampler;
import io.github.brooswitminecraft.netherdepths.NetherFloorTerrainProfiles.Noise2D;
import io.github.brooswitminecraft.netherdepths.NetherFloorTerrainProfiles.Noise3D;
import io.github.brooswitminecraft.netherdepths.NetherFloorTerrainProfiles.Profile;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;
import java.util.function.IntBinaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks of the per-biome terrain profiles and their blending (no Minecraft types involved). */
class NetherFloorTerrainProfilesTest {

    private static final double LOWER_Y = -64.0;

    /** A deterministic stand-in for Nether final_density: varies in X, Y and Z, never constant. */
    private static final NetherSampler SAMPLER = (x, netherY, z) ->
            Math.sin(x * 0.173 + netherY * 0.311) * Math.cos(z * 0.127 - netherY * 0.071) + netherY * 0.0137;

    private static final Noise2D ROLL = (x, z) -> Math.sin(x * 0.02) * Math.cos(z * 0.017);
    private static final Noise2D PILLAR = (x, z) -> Math.sin(x * 0.4 + z * 0.3);
    private static final Noise3D ROUGH = (x, y, z) -> Math.sin(x * 0.3 + y * 0.5) * Math.cos(z * 0.21);
    private static final int P = NetherFloorTerrainProfiles.PARAM_COUNT;

    /** The band's density exactly as NetherFloorOverlayTerrain#netherDensityAt computed it before profiles. */
    private static double oldDensity(int x, int y, int z) {
        int netherY = (int) Math.round(y - LOWER_Y);
        return SAMPLER.at(x, netherY, z);
    }

    /**
     * Large biome regions like the Nether's: each 24x24-quart block of the world gets one profile from a hash of
     * its coordinates, with every one of the five profiles present in the tested area.
     */
    private static final IntBinaryOperator REGIONS = (qx, qz) -> {
        int rx = Math.floorDiv(qx, 24);
        int rz = Math.floorDiv(qz, 24);
        int h = rx * 0x9E3779B1 + rz * 0x85EBCA77;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        return Math.floorMod(h, Profile.values().length);
    };

    private static Column column(Field field, int x, int z) {
        return Column.of(field.paramsAt(x, z, new double[NetherFloorTerrainProfiles.PARAM_COUNT]), ROLL, PILLAR, x, z);
    }

    private static Profile cellProfile(int x, int z) {
        return Profile.byOrdinal(REGIONS.applyAsInt(Math.floorDiv(x, 4), Math.floorDiv(z, 4)));
    }

    @Test
    void identityColumnIsTheOldDensityBitForBit() {
        for (int x = -40; x <= 40; x += 7) {
            for (int z = -33; z <= 50; z += 9) {
                for (int y = -64; y < 0; y++) {
                    assertEquals(Double.doubleToRawLongBits(oldDensity(x, y, z)),
                            Double.doubleToRawLongBits(Column.IDENTITY.density(SAMPLER, ROUGH, x, y, z, LOWER_Y)));
                    assertEquals(Double.doubleToRawLongBits(oldDensity(x, y, z)),
                            Double.doubleToRawLongBits(NetherFloorTerrainProfiles.referenceDensity(SAMPLER, x, y, z, LOWER_Y)));
                }
            }
        }
    }

    @Test
    void basaltDeltasColumnsKeepTheOldDensityBitForBit() {
        int checkedColumns = 0;
        Set<Profile> seen = EnumSet.noneOf(Profile.class);
        for (int cx = -12; cx < 12; cx++) {
            for (int cz = -12; cz < 12; cz++) {
                Field field = NetherFloorTerrainProfiles.forChunk(cx << 4, cz << 4, REGIONS);
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        int x = (cx << 4) + dx;
                        int z = (cz << 4) + dz;
                        Profile profile = cellProfile(x, z);
                        seen.add(profile);
                        if (profile != Profile.BASALT_DELTAS) {
                            continue;
                        }
                        assertTrue(field.isIdentityAt(x, z), "Basalt Deltas column " + x + "," + z + " is blended");
                        Column column = column(field, x, z);
                        assertTrue(column.identity());
                        for (int y = -64; y < 0; y += 3) {
                            assertEquals(Double.doubleToRawLongBits(oldDensity(x, y, z)),
                                    Double.doubleToRawLongBits(column.density(SAMPLER, ROUGH, x, y, z, LOWER_Y)));
                        }
                        checkedColumns++;
                    }
                }
            }
        }
        assertEquals(EnumSet.allOf(Profile.class), seen, "test layout should hold all five profiles");
        assertTrue(checkedColumns > 10_000, "checked " + checkedColumns);
    }

    @Test
    void allBasaltDeltasFieldIsIdentityEverywhere() {
        Field field = NetherFloorTerrainProfiles.forChunk(32, -48, (qx, qz) -> Profile.BASALT_DELTAS.ordinal());
        assertTrue(field.allIdentity());
        // Unknown biomes (modded) fall back to the reference too.
        Field unknown = NetherFloorTerrainProfiles.forChunk(32, -48, (qx, qz) -> 99);
        assertTrue(unknown.allIdentity());
    }

    @Test
    void interiorOfEachOtherBiomeGetsItsOwnProfile() {
        for (Profile profile : Profile.values()) {
            Field field = NetherFloorTerrainProfiles.forChunk(0, 0, (qx, qz) -> profile.ordinal());
            double[] params = field.paramsAt(7, 9, new double[NetherFloorTerrainProfiles.PARAM_COUNT]);
            for (int k = 0; k < NetherFloorTerrainProfiles.PARAM_COUNT; k++) {
                assertEquals(profile.param(k), params[k], 1e-12, profile + " param " + k);
            }
        }
    }

    @Test
    void profilesAreDistinct() {
        Profile[] values = Profile.values();
        for (int i = 0; i < values.length; i++) {
            for (int j = i + 1; j < values.length; j++) {
                boolean differs = false;
                for (int k = 0; k < NetherFloorTerrainProfiles.PARAM_COUNT; k++) {
                    differs |= values[i].param(k) != values[j].param(k);
                }
                assertTrue(differs, values[i] + " and " + values[j] + " share a profile");
            }
        }
    }

    @Test
    void neighbouringChunksAgreeExactlyWhereTheirFieldsOverlap() {
        for (int cx = -6; cx < 6; cx++) {
            for (int cz = -6; cz < 6; cz++) {
                Field a = NetherFloorTerrainProfiles.forChunk(cx << 4, cz << 4, REGIONS);
                Field east = NetherFloorTerrainProfiles.forChunk((cx + 1) << 4, cz << 4, REGIONS);
                Field south = NetherFloorTerrainProfiles.forChunk(cx << 4, (cz + 1) << 4, REGIONS);
                // A field over a much larger, differently aligned area: values depend only on world position.
                Field wide = NetherFloorTerrainProfiles.build(
                        NetherFloorTerrainProfiles.firstNode(cx << 4) - 7, NetherFloorTerrainProfiles.firstNode(cz << 4) - 5,
                        24, REGIONS);
                for (int x = (cx << 4) - 4; x < (cx << 4) + 24; x++) {
                    for (int z = (cz << 4) - 4; z < (cz << 4) + 24; z++) {
                        double[] pa = a.covers(x, z) ? a.paramsAt(x, z, new double[P]) : null;
                        for (Field other : new Field[] {east, south, wide}) {
                            if (pa == null || !other.covers(x, z)) {
                                continue;
                            }
                            double[] po = other.paramsAt(x, z, new double[P]);
                            for (int k = 0; k < P; k++) {
                                assertEquals(Double.doubleToRawLongBits(pa[k] + 0.0), Double.doubleToRawLongBits(po[k] + 0.0),
                                        "param " + k + " at " + x + "," + z);
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void chunkFieldCoversItsWholeChunk() {
        for (int cx = -3; cx <= 3; cx++) {
            Field field = NetherFloorTerrainProfiles.forChunk(cx << 4, -cx << 4, REGIONS);
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    assertTrue(field.covers((cx << 4) + dx, (-cx << 4) + dz));
                }
            }
        }
    }

    /**
     * Across every pair of neighbouring columns (including every chunk border in a 384x384 area), the sample
     * height and bias change by at most small, fixed amounts per block: the blend has no steps.
     */
    @Test
    void adjacentColumnsNeverJump() {
        int n = 24 * 16;
        int base = -12 * 16;
        double[][] top = new double[n][n];
        double[][] bias = new double[n][n];
        double[][] rough = new double[n][n];
        double[][] roof = new double[n][n];
        Noise2D noRoll = (x, z) -> 0.0;
        Noise2D noPillar = (x, z) -> 0.0;
        for (int cx = 0; cx < 24; cx++) {
            for (int cz = 0; cz < 24; cz++) {
                Field field = NetherFloorTerrainProfiles.forChunk(base + (cx << 4), base + (cz << 4), REGIONS);
                for (int dx = 0; dx < 16; dx++) {
                    for (int dz = 0; dz < 16; dz++) {
                        int x = base + (cx << 4) + dx;
                        int z = base + (cz << 4) + dz;
                        Column c = Column.of(field.paramsAt(x, z, new double[P]), noRoll, noPillar, x, z);
                        int ix = (cx << 4) + dx;
                        int iz = (cz << 4) + dz;
                        top[ix][iz] = NetherFloorTerrainProfiles.sampleHeight(64.0, c.stretch());
                        bias[ix][iz] = c.bias();
                        rough[ix][iz] = c.rough();
                        roof[ix][iz] = c.roof();
                    }
                }
            }
        }
        double maxTop = 0;
        double maxBias = 0;
        double maxRough = 0;
        double maxRoof = 0;
        for (int ix = 0; ix < n; ix++) {
            for (int iz = 0; iz < n; iz++) {
                for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                    int jx = ix + d[0];
                    int jz = iz + d[1];
                    if (jx >= n || jz >= n) {
                        continue;
                    }
                    maxTop = Math.max(maxTop, Math.abs(top[jx][jz] - top[ix][iz]));
                    maxBias = Math.max(maxBias, Math.abs(bias[jx][jz] - bias[ix][iz]));
                    maxRough = Math.max(maxRough, Math.abs(rough[jx][jz] - rough[ix][iz]));
                    maxRoof = Math.max(maxRoof, Math.abs(roof[jx][jz] - roof[ix][iz]));
                }
            }
        }
        assertTrue(maxTop <= 1.5, "band-top sample height jumps " + maxTop + " between neighbouring columns");
        // The valley banks are the steepest blend: at most about one block of floor per block.
        assertTrue(maxBias <= 0.02, "bias jumps " + maxBias + " between neighbouring columns");
        assertTrue(maxRough <= 0.01, "roughness jumps " + maxRough + " between neighbouring columns");
        assertTrue(maxRoof <= 0.04, "roof jumps " + maxRoof + " between neighbouring columns");
    }

    /** A floor ramp like the band's reference: solid up to about 7 blocks, more and more open above. */
    private static final NetherSampler RAMP = (x, netherY, z) -> 0.39 + 0.015 * (7 - netherY);

    private static int ceiling(Profile profile, Noise2D roll) {
        Field field = NetherFloorTerrainProfiles.forChunk(0, 0, (qx, qz) -> profile.ordinal());
        Column c = Column.of(field.paramsAt(8, 8, new double[P]), roll, PILLAR, 8, 8);
        boolean open = false;
        for (int t = 5; t < 64; t++) {
            boolean solid = c.density(RAMP, ROUGH, 8, (int) LOWER_Y + t, 8, LOWER_Y) > 0.390625;
            if (open && solid) {
                return t;
            }
            open |= !solid;
        }
        return 64;
    }

    @Test
    void warpedForestGetsADomedCeilingAndTheOthersStayOpen() {
        Noise2D flat = (x, z) -> 0.0;
        int warped = ceiling(Profile.WARPED_FOREST, flat);
        assertTrue(warped >= 26 && warped <= 36, "warped ceiling at " + warped);
        assertTrue(ceiling(Profile.WARPED_FOREST, (x, z) -> 1.0) > warped, "the roll noise raises the dome");
        assertTrue(ceiling(Profile.WARPED_FOREST, (x, z) -> -1.0) < warped, "and lowers it");
        for (Profile open : new Profile[] {Profile.BASALT_DELTAS, Profile.SOUL_SAND_VALLEY, Profile.CRIMSON_FOREST}) {
            assertEquals(64, ceiling(open, flat), open + " stays open to the band top");
        }
        assertEquals(0.0, NetherFloorTerrainProfiles.roofTerm(0.7, 24.0, 20.0), 0.0);
        assertEquals(0.7, NetherFloorTerrainProfiles.roofTerm(0.7, 24.0, 40.0), 1e-12);
        assertEquals(0.0, NetherFloorTerrainProfiles.roofTerm(0.0, 24.0, 40.0), 0.0);
    }

    @Test
    void soulSandValleyHasBanksAtItsEdgesAndALowFloorInside() {
        assertEquals(0.0, NetherFloorTerrainProfiles.rimBias(0.0), 0.0);
        assertEquals(0.0, NetherFloorTerrainProfiles.rimBias(1.0), 0.0);
        assertEquals(NetherFloorTerrainProfiles.RIM_AMPLITUDE, NetherFloorTerrainProfiles.rimBias(0.5), 1e-12);
        // A valley next to nether wastes: walk from deep in the wastes into the valley.
        IntBinaryOperator halves = (qx, qz) -> qx < 0 ? Profile.NETHER_WASTES.ordinal() : Profile.SOUL_SAND_VALLEY.ordinal();
        Noise2D zero = (x, z) -> 0.0;
        double maxBank = 0;
        int bankX = 0;
        for (int x = -64; x < 64; x++) {
            Field f = NetherFloorTerrainProfiles.forChunk(x & ~15, 0, halves);
            double[] params = f.paramsAt(x, 8, new double[P]);
            double rimPart = NetherFloorTerrainProfiles.rimBias(params[NetherFloorTerrainProfiles.RIM]);
            if (rimPart > maxBank) {
                maxBank = rimPart;
                bankX = x;
            }
            if (x >= 40) {
                Column c = Column.of(params, zero, zero, x, 8);
                assertEquals(Profile.SOUL_SAND_VALLEY.floorBias, c.bias(), 1e-12, "valley floor inside at x " + x);
            }
        }
        assertTrue(maxBank > 0.9 * NetherFloorTerrainProfiles.RIM_AMPLITUDE, "bank height " + maxBank);
        assertTrue(Math.abs(bankX) <= 8, "bank at the biome edge, found at x " + bankX);
    }

    @Test
    void sampleHeightIsContinuousAndIdentityAtZero() {
        for (double t = 0; t < 80; t += 0.25) {
            assertEquals(t, NetherFloorTerrainProfiles.sampleHeight(t, 0.0), 0.0);
        }
        double below = NetherFloorTerrainProfiles.sampleHeight(NetherFloorTerrainProfiles.PIVOT - 1e-9, -0.4);
        double at = NetherFloorTerrainProfiles.sampleHeight(NetherFloorTerrainProfiles.PIVOT, -0.4);
        assertEquals(below, at, 1e-6);
        // Taller caverns: a negative stretch samples less of the Nether above the pivot.
        assertTrue(NetherFloorTerrainProfiles.sampleHeight(64, -0.45) < 64);
        assertTrue(NetherFloorTerrainProfiles.sampleHeight(64, 0.40) > 64);
        // The floor ramp itself is never moved by stretch.
        assertEquals(10.0, NetherFloorTerrainProfiles.sampleHeight(10.0, 0.4), 0.0);
    }

    @Test
    void columnBiasAddsFloorRollAndPillars() {
        assertEquals(0.03, NetherFloorTerrainProfiles.columnBias(0.03, 0.0, 0.7, 0.0, 0.9), 1e-12);
        assertEquals(0.03 + 0.1, NetherFloorTerrainProfiles.columnBias(0.03, 0.1, 5.0, 0.0, 0.0), 1e-12);
        assertEquals(0.95, NetherFloorTerrainProfiles.columnBias(0.0, 0.0, 0.0, 0.95, 0.9), 1e-12);
        assertEquals(0.0, NetherFloorTerrainProfiles.pillarMask(0.5), 0.0);
        assertEquals(1.0, NetherFloorTerrainProfiles.pillarMask(0.9), 0.0);
        double previous = NetherFloorTerrainProfiles.pillarMask(0.0);
        for (double v = 0.0; v < 1.2; v += 0.001) {
            double m = NetherFloorTerrainProfiles.pillarMask(v);
            assertTrue(m >= previous && m - previous < 0.01);
            previous = m;
        }
    }

    @Test
    void roughnessOnlyReadsTheNoiseWhereItHasAmplitude() {
        Noise3D exploding = (x, y, z) -> {
            throw new AssertionError("rough noise read with zero amplitude");
        };
        double d = NetherFloorTerrainProfiles.profiledDensity(SAMPLER, exploding, 3, -40, 5, LOWER_Y, 0.2, 0.01, 0.0);
        assertEquals(SAMPLER.at(3, 24, 5) + 0.01, d, 0.0);
    }

    @Test
    void profiledDensityDiffersFromTheReferenceInEveryOtherBiome() {
        for (Profile profile : Profile.values()) {
            Field field = NetherFloorTerrainProfiles.forChunk(0, 0, (qx, qz) -> profile.ordinal());
            Column column = column(field, 8, 8);
            assertEquals(profile == Profile.BASALT_DELTAS, column.identity(), profile.name());
            if (profile == Profile.BASALT_DELTAS) {
                continue;
            }
            int differing = 0;
            for (int y = -59; y < 0; y++) {
                if (column.density(SAMPLER, ROUGH, 8, y, 8, LOWER_Y) != oldDensity(8, y, 8)) {
                    differing++;
                }
            }
            assertTrue(differing > 30, profile + " changes only " + differing + " rows");
        }
    }

    @Test
    void sameInputsGiveSameField() {
        Field a = NetherFloorTerrainProfiles.forChunk(160, -320, REGIONS);
        Field b = NetherFloorTerrainProfiles.forChunk(160, -320, REGIONS);
        for (int x = 160; x < 176; x++) {
            for (int z = -320; z < -304; z++) {
                double[] pa = a.paramsAt(x, z, new double[P]);
                double[] pb = b.paramsAt(x, z, new double[P]);
                for (int k = 0; k < P; k++) {
                    assertEquals(pa[k], pb[k], 0.0);
                }
            }
        }
    }

    /** The shortcut test that skips noise samples gives the full density's answer for every block. */
    @Test
    void solidShortcutMatchesFullDensityEverywhere() {
        double threshold = 0.390625;
        int solid = 0;
        int open = 0;
        int blocks = 0;
        int[] roughSamples = {0};
        Noise3D countingRough = (x, y, z) -> {
            roughSamples[0]++;
            // Past the clamp at times, as nothing promises the real noise stays within one.
            return 1.4 * ROUGH.at(x, y, z);
        };
        for (int chunkX = -8; chunkX < 8; chunkX++) {
            for (int chunkZ = -8; chunkZ < 8; chunkZ++) {
                Field field = NetherFloorTerrainProfiles.forChunk(chunkX * 16, chunkZ * 16, REGIONS);
                for (int dx = 0; dx < 16; dx += 3) {
                    for (int dz = 0; dz < 16; dz += 3) {
                        int x = chunkX * 16 + dx;
                        int z = chunkZ * 16 + dz;
                        Column column = column(field, x, z);
                        NetherSampler keeping = NetherFloorProfiledDensity.keepingLast(SAMPLER);
                        for (int y = -64; y < 64; y++) {
                            boolean full = column.density(SAMPLER, (a, b, c) -> 1.4 * ROUGH.at(a, b, c), x, y, z, LOWER_Y) > threshold;
                            assertEquals(full, column.solid(keeping, countingRough, x, y, z, LOWER_Y, threshold), x + ", " + y + ", " + z);
                            blocks++;
                            if (full) {
                                solid++;
                            } else {
                                open++;
                            }
                        }
                    }
                }
            }
        }
        assertTrue(solid > 1000 && open > 1000, "both answers must occur: " + solid + " solid, " + open + " open");
        assertTrue(roughSamples[0] > 0 && roughSamples[0] < blocks / 2, "samples read: " + roughSamples[0] + " of " + blocks);
    }

    /** Exactly at the threshold, and with either sign of roughness, the shortcut and the full sum still agree. */
    @Test
    void solidShortcutAgreesAtTheThreshold() {
        double threshold = 0.390625;
        double[] steps = {-0.3, -0.1, -Math.ulp(threshold), 0.0, Math.ulp(threshold), 0.1, 0.3};
        for (double base : steps) {
            for (double rough : new double[] {-0.3, -0.1, 0.0, 0.1, 0.3}) {
                for (double noise : new double[] {-2.0, -1.0, -0.5, 0.0, 0.5, 1.0, 2.0}) {
                    for (double roof : new double[] {0.0, 0.2}) {
                        for (int y = -64; y < 0; y++) {
                            NetherSampler sampler = (x, netherY, z) -> threshold + base;
                            boolean full = NetherFloorTerrainProfiles.profiledDensity(
                                    sampler, (a, b, c) -> noise, 0, y, 0, LOWER_Y, 0.5, 0.0, rough, roof, 40.0) > threshold;
                            assertEquals(full, NetherFloorTerrainProfiles.profiledSolid(
                                    sampler, (a, b, c) -> noise, 0, y, 0, LOWER_Y, 0.5, 0.0, rough, roof, 40.0, threshold));
                        }
                    }
                }
            }
        }
    }

    @Test
    void keepingLastAsksOncePerPositionInARow() {
        int[] asked = {0};
        NetherSampler keeping = NetherFloorProfiledDensity.keepingLast((x, netherY, z) -> {
            asked[0]++;
            return SAMPLER.at(x, netherY, z);
        });
        int[][] positions = {{0, 0, 0}, {0, 0, 0}, {0, 1, 0}, {0, 1, 0}, {1, 1, 0}, {1, 1, 1}, {1, 1, 1}, {0, 0, 0}};
        for (int[] p : positions) {
            assertEquals(SAMPLER.at(p[0], p[1], p[2]), keeping.at(p[0], p[1], p[2]), 0.0);
        }
        assertEquals(5, asked[0]);
    }
}
