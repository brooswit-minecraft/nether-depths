package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorSpireShape.Material;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks for the Nether Spire's region pick, roll, height cap and shape. */
class NetherFloorSpireMathTest {

    private static final long SEED = 500500500L;
    private static final int SALT = 1630487213;

    @Test
    void topIsHundredAboveSurfaceUnlessCappedByTheExclusiveBuildHeight() {
        assertEquals(170, NetherFloorSpireMath.topY(70, 320));
        assertEquals(319, NetherFloorSpireMath.topY(250, 320), "capped at max build height minus 1");
        assertEquals(319, NetherFloorSpireMath.topY(219, 320), "exactly at the cap");
        assertEquals(318, NetherFloorSpireMath.topY(218, 320));
        // Not vanilla heights: a taller and a shorter dimension.
        assertEquals(511, NetherFloorSpireMath.topY(480, 512));
        assertEquals(164, NetherFloorSpireMath.topY(64, 256));
        assertEquals(255, NetherFloorSpireMath.topY(200, 256));
    }

    @Test
    void separationStaysInsideTheRegion() {
        for (int region = 0; region <= 300; region++) {
            int spacing = NetherFloorSpireMath.spacing(region);
            int separation = NetherFloorSpireMath.separation(region);
            assertTrue(spacing >= 2);
            assertTrue(separation >= 1 && separation < spacing, "region " + region);
        }
        assertEquals(16, NetherFloorSpireMath.separation(64));
    }

    @Test
    void everyRegionHasExactlyOneCandidateChunk() {
        for (int regionChunks : new int[] {2, 3, 8, 16, 64}) {
            for (int rx = -3; rx <= 3; rx++) {
                for (int rz = -3; rz <= 3; rz++) {
                    int count = 0;
                    for (int cx = rx * regionChunks; cx < (rx + 1) * regionChunks; cx++) {
                        for (int cz = rz * regionChunks; cz < (rz + 1) * regionChunks; cz++) {
                            if (NetherFloorSpireMath.isCandidate(SEED, SALT, cx, cz, regionChunks)) {
                                count++;
                                assertEquals(cx, NetherFloorSpireMath.candidateChunkX(SEED, SALT, rx, rz, regionChunks));
                                assertEquals(cz, NetherFloorSpireMath.candidateChunkZ(SEED, SALT, rx, rz, regionChunks));
                            }
                        }
                    }
                    assertEquals(1, count, "region " + rx + "," + rz + " of " + regionChunks);
                }
            }
        }
    }

    @Test
    void candidatesKeepTheSeparationFromTheRegionsFarEdges() {
        int regionChunks = 64;
        int range = NetherFloorSpireMath.spacing(regionChunks) - NetherFloorSpireMath.separation(regionChunks);
        for (int rx = -20; rx <= 20; rx++) {
            for (int rz = -20; rz <= 20; rz++) {
                int ox = NetherFloorSpireMath.candidateChunkX(SEED, SALT, rx, rz, regionChunks) - rx * regionChunks;
                int oz = NetherFloorSpireMath.candidateChunkZ(SEED, SALT, rx, rz, regionChunks) - rz * regionChunks;
                assertTrue(ox >= 0 && ox < range && oz >= 0 && oz < range);
            }
        }
    }

    @Test
    void rollIsStableAndMatchesTheChanceOverManyRegions() {
        assertEquals(NetherFloorSpireMath.roll(SEED, SALT, 3, -7), NetherFloorSpireMath.roll(SEED, SALT, 3, -7));
        int passes = 0;
        int n = 0;
        for (int rx = -60; rx < 60; rx++) {
            for (int rz = -60; rz < 60; rz++) {
                double roll = NetherFloorSpireMath.roll(SEED, SALT, rx, rz);
                assertTrue(roll >= 0 && roll < 1);
                assertTrue(NetherFloorSpireMath.rollPasses(SEED, SALT, rx, rz, 1.0));
                assertFalse(NetherFloorSpireMath.rollPasses(SEED, SALT, rx, rz, 0.0));
                if (NetherFloorSpireMath.rollPasses(SEED, SALT, rx, rz, 0.2)) {
                    passes++;
                }
                n++;
            }
        }
        double fraction = passes / (double) n;
        assertTrue(fraction > 0.18 && fraction < 0.22, "fraction " + fraction);
    }

    @Test
    void theSaltAndTheSeedChangeTheCandidates() {
        int same = 0;
        int sameSeed = 0;
        for (int rx = 0; rx < 50; rx++) {
            if (NetherFloorSpireMath.candidateChunkX(SEED, SALT, rx, 0, 64)
                    == NetherFloorSpireMath.candidateChunkX(SEED, SALT + 1, rx, 0, 64)) {
                same++;
            }
            if (NetherFloorSpireMath.candidateChunkX(SEED, SALT, rx, 0, 64)
                    == NetherFloorSpireMath.candidateChunkX(SEED + 1, SALT, rx, 0, 64)) {
                sameSeed++;
            }
        }
        assertTrue(same < 10, "salt barely matters: " + same);
        assertTrue(sameSeed < 10, "seed barely matters: " + sameSeed);
    }

    private static NetherFloorSpireShape spire(int rootY, int surfaceY, int maxBuildExclusive, long seed) {
        return new NetherFloorSpireShape(8, -24, rootY, surfaceY, NetherFloorSpireMath.topY(surfaceY, maxBuildExclusive), seed);
    }

    @Test
    void theCentreColumnIsSolidFromRootToTopAndNothingIsOutsideThatRange() {
        for (long seed = 0; seed < 20; seed++) {
            NetherFloorSpireShape s = spire(-59, 71, 320, seed * 7919);
            for (int y = s.rootY(); y <= s.topY(); y++) {
                assertNotNull(s.materialAt(s.centerX(), y, s.centerZ()), "gap at " + y);
            }
            for (int dx = -20; dx <= 20; dx++) {
                for (int dz = -20; dz <= 20; dz++) {
                    assertNull(s.materialAt(s.centerX() + dx, s.rootY() - 1, s.centerZ() + dz));
                    assertNull(s.materialAt(s.centerX() + dx, s.topY() + 1, s.centerZ() + dz));
                }
            }
            assertEquals(Material.CRYING_OBSIDIAN, s.materialAt(s.centerX(), s.topY(), s.centerZ()));
        }
    }

    @Test
    void theRadiusNeverGrowsWithHeight() {
        for (long seed = 0; seed < 20; seed++) {
            NetherFloorSpireShape s = spire(-123, 10, 256, seed);
            for (int y = s.rootY(); y < s.topY(); y++) {
                assertTrue(s.maxRadius(y + 1) <= s.maxRadius(y) + 1e-9, "grows at " + y);
            }
            assertTrue(s.coreRadius(s.surfaceY()) > 7.0, "big where it leaves the ground");
            assertTrue(s.coreRadius(s.topY()) < 1.0, "a tip at the top");
        }
    }

    @Test
    void everyBlockIsInsideItsSegmentBoxes() {
        for (long seed = 0; seed < 6; seed++) {
            NetherFloorSpireShape s = spire(-59, 64, 320, seed * 31 + 3);
            List<int[]> boxes = s.segments();
            assertEquals(s.rootY(), boxes.get(0)[1]);
            assertEquals(s.topY(), boxes.get(boxes.size() - 1)[4]);
            for (int i = 1; i < boxes.size(); i++) {
                assertEquals(boxes.get(i - 1)[4] + 1, boxes.get(i)[1], "segments touch");
            }
            for (int y = s.rootY(); y <= s.topY(); y++) {
                for (int x = s.centerX() - 24; x <= s.centerX() + 24; x++) {
                    for (int z = s.centerZ() - 24; z <= s.centerZ() + 24; z++) {
                        if (s.materialAt(x, y, z) == null) {
                            continue;
                        }
                        boolean inside = false;
                        for (int[] b : boxes) {
                            if (x >= b[0] && x <= b[3] && y >= b[1] && y <= b[4] && z >= b[2] && z <= b[5]) {
                                inside = true;
                            }
                        }
                        assertTrue(inside, "outside every box at " + x + "," + y + "," + z);
                    }
                }
            }
        }
    }

    @Test
    void theSameSiteAndSeedGiveTheSameBlocks() {
        NetherFloorSpireShape a = spire(-59, 80, 320, 42);
        NetherFloorSpireShape b = spire(-59, 80, 320, 42);
        NetherFloorSpireShape c = spire(-59, 80, 320, 43);
        int differ = 0;
        for (int y = a.rootY(); y <= a.topY(); y += 3) {
            for (int x = -10; x <= 26; x++) {
                for (int z = -42; z <= -6; z++) {
                    assertEquals(a.materialAt(x, y, z), b.materialAt(x, y, z));
                    if (a.materialAt(x, y, z) != c.materialAt(x, y, z)) {
                        differ++;
                    }
                }
            }
        }
        assertTrue(differ > 100, "a new seed changes the outline and pattern");
    }

    @Test
    void theShapeHasItsLandmarkFeaturesAboveTheSurface() {
        NetherFloorSpireShape s = spire(-59, 70, 320, 12345);
        int above = 0;
        int magma = 0;
        int basalt = 0;
        int wart = 0;
        int obsidian = 0;
        for (int y = s.surfaceY() + 1; y <= s.topY(); y++) {
            for (int x = -20; x <= 36; x++) {
                for (int z = -52; z <= 4; z++) {
                    Material m = s.materialAt(x, y, z);
                    if (m == null) {
                        continue;
                    }
                    above++;
                    switch (m) {
                        case MAGMA -> magma++;
                        case BASALT -> basalt++;
                        case NETHER_WART_BLOCK, WARPED_WART_BLOCK -> wart++;
                        case OBSIDIAN, CRYING_OBSIDIAN -> obsidian++;
                        default -> { }
                    }
                }
            }
        }
        assertTrue(above > 3000, "a large body above ground: " + above);
        assertTrue(magma > 50 && basalt > 200 && wart > 50 && obsidian > 3, magma + " " + basalt + " " + wart + " " + obsidian);
    }

    @Test
    void anInvalidHeightOrderIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new NetherFloorSpireShape(0, 0, 10, 10, 50, 1));
        assertThrows(IllegalArgumentException.class, () -> new NetherFloorSpireShape(0, 0, -59, 70, 70, 1));
    }
}
