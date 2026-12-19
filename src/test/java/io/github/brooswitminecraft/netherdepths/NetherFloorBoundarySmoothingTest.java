package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static io.github.brooswitminecraft.netherdepths.NetherFloorBoundarySmoothing.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks of the boundary-smoothing math (no Minecraft imports in the class under test). */
class NetherFloorBoundarySmoothingTest {

    private static final double T = 0.390625;

    @Test
    void fullOriginalWeightReproducesTheOriginalBlock() {
        // Strong Nether solid vs original air, and strong Nether air vs original solid: the original wins at w = 1.
        assertFalse(blendedSolid(5.0, T, false, 1.0));
        assertTrue(blendedSolid(-5.0, T, true, 1.0));
        assertTrue(keepOriginal(blendedSolid(5.0, T, true, 1.0), true, 1.0));
        assertTrue(keepOriginal(blendedSolid(-5.0, T, false, 1.0), false, 1.0));
    }

    @Test
    void zeroWeightIsPlainNetherThresholding() {
        assertTrue(blendedSolid(T + 0.01, T, false, 0.0));
        assertFalse(blendedSolid(T - 0.01, T, true, 0.0));
        assertFalse(keepOriginal(true, true, 0.0));
    }

    @Test
    void netherNeedsStrongerDensityToOverrideTheOriginalAsWeightRises() {
        // Original air; a modest Nether solid wins at low weight but not at high weight.
        assertTrue(blendedSolid(T + 0.3, T, false, 0.2));
        assertFalse(blendedSolid(T + 0.3, T, false, 0.8));
    }

    @Test
    void deepDarkWeightReachesOneAtAFaceAndZeroFarAway() {
        assertEquals(1.0, deepDarkBlendWeight(0.5), 1e-9);
        assertEquals(0.0, deepDarkBlendWeight(0.0), 1e-9);
        assertTrue(deepDarkBlendWeight(0.25) > 0.0 && deepDarkBlendWeight(0.25) < 1.0);
    }

    @Test
    void seamWeightRampsOverTheTaperBelowTheCarveTop() {
        double top = -10.0;
        assertTrue(seamBlendWeight(-11, top) > 0.9);
        assertEquals(0.0, seamBlendWeight(-10 - SEAM_TAPER_BLOCKS - 1, top), 1e-9);
        double previous = -1;
        for (int y = -10 - SEAM_TAPER_BLOCKS; y < -10; y++) {
            double w = seamBlendWeight(y, top);
            assertTrue(w >= previous, "weight rises toward the top");
            previous = w;
        }
    }

    @Test
    void blurredStraightFaceInterpolatesToOneHalfOnTheFace() {
        // 12 cells along x: 0..5 not Deep Dark, 6..11 Deep Dark.
        int nx = 12;
        double[] grid = new double[nx];
        for (int x = 6; x < nx; x++) {
            grid[x] = 1.0;
        }
        double[] blurred = boxBlur3D(grid, nx, 1, 1, DEEP_DARK_BLUR_CELLS);
        // The face lies halfway between cell centres 5 and 6.
        assertEquals(0.5, trilinear(blurred, nx, 1, 1, 5.5, 0, 0), 1e-9);
        assertEquals(0.0, blurred[2], 1e-9);
        assertEquals(1.0, blurred[9], 1e-9);
    }

    @Test
    void smoothedSeamNeverRisesAboveTheRawSeamAndIsContinuousAcrossAStep() {
        int n = 17;
        double[] raw = new double[n * n];
        for (int z = 0; z < n; z++) {
            for (int x = 0; x < n; x++) {
                raw[z * n + x] = x < 8 ? -40.0 : -10.0;
            }
        }
        int r = SEAM_SMOOTH_SAMPLES;
        double[] smooth = boxBlur2D(minFilter2D(raw, n, n, r), n, n, r);
        for (int z = r * 2; z < n - r * 2; z++) {
            for (int x = r * 2; x < n - r * 2; x++) {
                assertTrue(smooth[z * n + x] <= raw[z * n + x] + 1e-9, "never above the raw seam");
            }
        }
        // Across the step the smoothed seam moves by at most one blur step per sample.
        double maxJump = 0;
        for (int x = r * 2; x < n - r * 2 - 1; x++) {
            maxJump = Math.max(maxJump, Math.abs(smooth[8 * n + x + 1] - smooth[8 * n + x]));
        }
        assertTrue(maxJump <= 30.0 / (2 * r + 1) + 1e-9, "step of 30 spread over the blur width, got " + maxJump);
        // Right at the low side of the step it stays at the low seam.
        assertEquals(-40.0, smooth[8 * n + 7], 1e-9);
    }

    @Test
    void floorRowsAreLeftForTheOriginalBedrock() {
        assertEquals(-59, firstCarvedY(-64, -63));
        assertEquals(5, firstCarvedY(0, 1));
        assertEquals(-50, firstCarvedY(-64, -50));
    }

    @Test
    void bilinearAndTrilinearHitGridPointsExactly() {
        double[] g2 = {0, 1, 2, 3};
        assertEquals(3.0, bilinear(g2, 2, 2, 1, 1), 1e-9);
        assertEquals(1.5, bilinear(g2, 2, 2, 0.5, 0.5), 1e-9);
        double[] g3 = {0, 1, 0, 1, 0, 1, 0, 1};
        assertEquals(0.5, trilinear(g3, 2, 2, 2, 0.5, 0.5, 0.5), 1e-9);
        assertEquals(1.0, trilinear(g3, 2, 2, 2, 5, 5, 5), 1e-9);
    }
}
