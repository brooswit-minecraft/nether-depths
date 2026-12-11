package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.QuartPos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 review follow-up (John's comment 58151): a "no-boot" check
 * that a LIVE seam caller resolving its bounds from the active overlay's
 * real configured depth -- rather than silently defaulting to 64 via
 * {@code bandBoundsFor(level.getMinBuildHeight())} -- lands on the correct
 * seam. Same shape as {@code NetherFloorGenericBandTest}/{@code NetherFloorFailSafeBoundsTest}:
 * plain JUnit, no {@code @GameTest}, no server/{@code ServerLevel}/registry
 * dependency at all.
 *
 * <p>{@link NetherFloorOverworldPreset#liveBoundsFor(net.minecraft.server.level.ServerLevel)}/
 * {@code liveBoundsFor(WorldGenLevel)} themselves need a real {@code ServerLevel}
 * (to check {@link NetherFloorOverworldPreset#isNetherFloorOverworld}/
 * {@link NetherFloorOverlayRegistry#activeFor}), so this suite instead
 * exercises the exact same pure arithmetic those live helpers now route
 * through for the generic-overlay-active case ({@code bandBoundsFor(minY, depth)}
 * with the OVERLAY's own real configured depth, matching exactly what
 * {@link NetherFloorOverlayRegistry#prime} stores in its {@code Entry#bounds()}
 * and what {@code liveBoundsFor} now returns for that case) -- confirming
 * the bug's exact before/after numbers from John's report rather than the
 * wiring around them.
 *
 * <p><b>What this does NOT cover</b> (needs the real engine): whether a
 * real {@code ServerLevel}/{@code WorldGenLevel} dispatches to the correct
 * branch of {@code liveBoundsFor} at runtime -- that wiring needs a booted
 * server with a real overlay-active generator instance, outside this
 * suite's no-boot scope.
 */
class NetherFloorLiveBoundsDepthTest {

    private static final int MIN_Y = -256;
    private static final double CONFIGURED_DEPTH = 32.0;

    @Test
    void defaultDepthCaseAtThisPresetsOwnFloorIsUnchangedLegacyBehavior() {
        // minY=-64, default depth 64 -> the existing preset's own band,
        // unchanged by this fix (legacy behavior must not change). Uses
        // the pure genericBandBounds overload directly (not bandBoundsFor,
        // which at minY=-64/depth=64 defers to NetherFloorBoundaryConfig's
        // live ModConfigSpec -- unavailable, same no-boot limitation
        // NetherFloorFailSafeBoundsTest's class Javadoc already documents)
        // -- both agree at these defaults, see NetherFloorGenericBandTest.
        NetherFloorOverworldPreset.Bounds bounds =
                NetherFloorOverworldPreset.genericBandBounds(-64, NetherFloorOverworldPreset.DEFAULT_DEPTH);
        assertEquals(-64.0, bounds.lowerY());
        assertEquals(0.0, bounds.upperY());
        assertEquals(-32.0, NetherFloorOverworldPreset.seamHeightFromContinentalness(0.0, bounds.lowerY(), bounds.upperY()));
    }

    /**
     * John's exact reported numbers: {@code minY = -256, depth = 32} must
     * resolve to band {@code [-256, -224)}, whose midpoint
     * (continentalness == 0) seam is {@code -240} -- NOT {@code -224}, the
     * wrong midpoint the depth-64 bug would have produced from band
     * {@code [-256, -192)}.
     */
    @Test
    void correctlyResolvedDepthAtADeeperFloorLandsOnTheCorrectMidpointSeamNotTheDepth64Bug() {
        NetherFloorOverworldPreset.Bounds correct = NetherFloorOverworldPreset.bandBoundsFor(MIN_Y, CONFIGURED_DEPTH);
        assertEquals(-256.0, correct.lowerY());
        assertEquals(-224.0, correct.upperY());

        double correctSeam = NetherFloorOverworldPreset.seamHeightFromContinentalness(0.0, correct.lowerY(), correct.upperY());
        assertEquals(-240.0, correctSeam, "the real, correctly-resolved midpoint seam");

        // The depth-64-bug path a live caller took before this fix:
        // bandBoundsFor(minY) with no depth -- silently defaulting to 64.
        NetherFloorOverworldPreset.Bounds buggy = NetherFloorOverworldPreset.bandBoundsFor(MIN_Y);
        double buggySeam = NetherFloorOverworldPreset.seamHeightFromContinentalness(0.0, buggy.lowerY(), buggy.upperY());
        assertEquals(-192.0, buggy.upperY(), "the wrong, depth-64-assuming band upper bound");
        assertEquals(-224.0, buggySeam, "the wrong midpoint seam the bug would have produced");

        assertTrue(correctSeam != buggySeam, "the fix must land on a materially different seam than the bug");
    }

    /**
     * A Y value strictly between the two seams (-240, -224] must classify
     * as ABOVE the correct seam (not below it) -- the depth-64 bug would
     * have misclassified this exact range as still below its own (wrong)
     * seam.
     */
    @Test
    void columnBetweenTheCorrectAndBuggySeamIsClassifiedOnTheCorrectSideOfTheRealSeam() {
        NetherFloorOverworldPreset.Bounds correct = NetherFloorOverworldPreset.bandBoundsFor(MIN_Y, CONFIGURED_DEPTH);
        int yInGapAboveCorrectSeam = -230; // in (-240, -224]
        int quartY = QuartPos.fromBlock(yInGapAboveCorrectSeam);

        // Below the CORRECT seam (-240)? No -- -230 is above -240.
        assertFalse(NetherFloorOverworldPreset.isBelowSeamGivenContinentalness(
                0.0, quartY, correct.lowerY(), correct.upperY()));

        // The buggy band would have placed the seam at -224, and -230 < -224
        // IS still below that wrong seam -- demonstrating the exact
        // misclassification this fix eliminates for a live caller.
        NetherFloorOverworldPreset.Bounds buggy = NetherFloorOverworldPreset.bandBoundsFor(MIN_Y);
        assertTrue(NetherFloorOverworldPreset.isBelowSeamGivenContinentalness(
                0.0, quartY, buggy.lowerY(), buggy.upperY()));
    }

    @Test
    void columnWellBelowTheCorrectSeamIsStillClassifiedBelowItEitherWay() {
        NetherFloorOverworldPreset.Bounds correct = NetherFloorOverworldPreset.bandBoundsFor(MIN_Y, CONFIGURED_DEPTH);
        int quartY = QuartPos.fromBlock(-250);
        assertTrue(NetherFloorOverworldPreset.isBelowSeamGivenContinentalness(
                0.0, quartY, correct.lowerY(), correct.upperY()));
    }
}
