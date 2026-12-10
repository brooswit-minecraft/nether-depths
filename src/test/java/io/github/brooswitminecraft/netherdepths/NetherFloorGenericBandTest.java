package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632: a "no-boot" check of the generalized {@code [minY, minY + 64)}
 * band arithmetic -- plain JUnit, no {@code @GameTest}, no server or
 * GameTestServer, no registry/modlauncher bootstrap at all, same shape and
 * same motivation as {@code NetherFloorSeamArithmeticTest} (see its class
 * Javadoc for why {@code NetherFloorOverworldPreset} specifically is safe
 * to load with zero engine bootstrap).
 *
 * <p>Covers both the ticket's own worked examples: this preset's existing
 * default floor ({@code minY = -64}, where the live, user-configurable
 * {@link NetherFloorBoundaryConfig} range must still be the one in effect
 * -- see {@code NetherFloorOverworldPreset#usesConfiguredBounds}) and a
 * deeper dimension ({@code minY = -128}, where the ticket's own example
 * band is {@code -128..-65} inclusive, i.e. the half-open {@code [-128, -64)}
 * this suite asserts).
 *
 * <p><b>What this does NOT cover</b> (needs the real engine, same
 * limitation as the sibling no-boot suites): whether a real {@code ServerLevel}
 * actually reports the {@code minY} this test injects directly, whether
 * {@code NetherFloorOverworldPreset#isGenericNetherFloorBiomeSource} and
 * {@code NetherFloorBiomeSource}'s new {@code min_y} codec field actually
 * wire this arithmetic into a real dimension -- that is covered
 * structurally (not live) by {@code NetherFloorGenericOverworldPresetDatapackContractTest},
 * and functionally only by the real-engine Zippy verification described in
 * {@code docs/overworld-generic-generator-support.md}.
 */
class NetherFloorGenericBandTest {

    @Test
    void genericBandBoundsAtThisPresetsOwnDefaultFloorMatchesTheExistingDefaultRange() {
        // minY = -64 (this preset's own world floor, and vanilla's own
        // default Overworld floor) -> band [-64, 0), exactly
        // NetherFloorOverworldPreset's own DEFAULT_LOWER_Y/DEFAULT_UPPER_Y pair.
        NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.genericBandBounds(-64);
        assertEquals(NetherFloorOverworldPreset.DEFAULT_LOWER_Y, bounds.lowerY());
        assertEquals(NetherFloorOverworldPreset.DEFAULT_UPPER_Y, bounds.upperY());
    }

    @Test
    void genericBandBoundsAtADeeperDimensionsFloorMatchesTheTicketsOwnExample() {
        // minY = -128 (the ticket's own worked example) -> band [-128, -64),
        // i.e. -128..-65 inclusive.
        NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.genericBandBounds(-128);
        assertEquals(-128.0, bounds.lowerY());
        assertEquals(-64.0, bounds.upperY());
        assertTrue(NetherFloorOverworldPreset.isValidBoundary(bounds.lowerY(), bounds.upperY()));
    }

    @Test
    void genericBandBoundsIsAlwaysExactly64BlocksWideRegardlessOfMinY() {
        for (int minY : new int[] {-64, -128, 0, -256, 60}) {
            NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.genericBandBounds(minY);
            assertEquals(64.0, bounds.upperY() - bounds.lowerY(), 0.0,
                    "band width must always be exactly 64 blocks for minY=" + minY);
            assertEquals((double) minY, bounds.lowerY(), "band lower bound must always be minY itself");
        }
    }

    @Test
    void usesConfiguredBoundsIsTrueOnlyAtThisPresetsOwnDefaultFloor() {
        assertTrue(NetherFloorOverworldPreset.usesConfiguredBounds(-64));
        assertFalse(NetherFloorOverworldPreset.usesConfiguredBounds(-128));
        assertFalse(NetherFloorOverworldPreset.usesConfiguredBounds(0));
    }

    @Test
    void bandBoundsForADeeperDimensionDiscriminatesAColumnTheDefaultMinus64To0BandWouldNot() {
        // At the ticket's deeper-dimension example (minY=-128), continentalness=0
        // puts the seam at the band's own midpoint, y=-96 -- a column that the
        // DEFAULT (-64, 0) band would never even reach (its own floor is -64).
        NetherFloorOverworldPreset.Bounds deeperBand = NetherFloorOverworldPreset.genericBandBounds(-128);
        assertEquals(-96.0, NetherFloorOverworldPreset.seamHeightFromContinentalness(0.0, deeperBand.lowerY(), deeperBand.upperY()));

        int quartYAt100 = net.minecraft.core.QuartPos.fromBlock(-100);
        assertTrue(NetherFloorOverworldPreset.isBelowSeamGivenContinentalness(
                0.0, quartYAt100, deeperBand.lowerY(), deeperBand.upperY()));
    }

    /**
     * MINECRAFT-632 review (comment 58116): "test both the default depth
     * and a non-default, non-64-aligned depth (e.g. 65)". 65 is
     * deliberately not a multiple of anything convenient (not even/odd-
     * aligned with the quart grid in any special way) -- a regression
     * guard against any future change that silently assumes 64 or an
     * even band width.
     */
    @Test
    void genericBandBoundsHonorsANonDefaultNon64AlignedDepth() {
        NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.genericBandBounds(-64, 65.0);
        assertEquals(-64.0, bounds.lowerY());
        assertEquals(1.0, bounds.upperY());
        assertEquals(65.0, bounds.upperY() - bounds.lowerY(), 0.0);
    }

    @Test
    void genericBandBoundsAtADeeperFloorHonorsANonDefaultDepthToo() {
        NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.genericBandBounds(-128, 65.0);
        assertEquals(-128.0, bounds.lowerY());
        assertEquals(-63.0, bounds.upperY());
    }

    @Test
    void genericBandBoundsNoArgOverloadDefaultsToTheTicketsOwn64BlockDepth() {
        NetherFloorOverworldPreset.Bounds viaOverload = NetherFloorOverworldPreset.genericBandBounds(-200);
        NetherFloorOverworldPreset.Bounds viaExplicitDefault =
                NetherFloorOverworldPreset.genericBandBounds(-200, NetherFloorOverworldPreset.DEFAULT_DEPTH);
        assertEquals(viaExplicitDefault.lowerY(), viaOverload.lowerY());
        assertEquals(viaExplicitDefault.upperY(), viaOverload.upperY());
        assertEquals(64.0, NetherFloorOverworldPreset.DEFAULT_DEPTH);
    }

    /**
     * MINECRAFT-632 review (comment 58116): at this preset's own default
     * floor (-64), a server operator's explicit non-default depth must
     * still be honored -- NOT silently overridden by
     * {@link NetherFloorBoundaryConfig}'s live configured bounds (which
     * only apply when BOTH minY and depth are at their defaults).
     */
    @Test
    void bandBoundsForDoesNotSilentlyIgnoreANonDefaultDepthEvenAtTheDefaultFloor() {
        NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.bandBoundsFor(-64, 65.0);
        assertEquals(-64.0, bounds.lowerY());
        assertEquals(1.0, bounds.upperY());
    }

    /**
     * MINECRAFT-632 review (comment 58094): {@code NetherFloorBiomeSource}'s
     * own decoded {@code min_y} and the active level's real
     * {@code getMinBuildHeight()} are two sources of truth that must never
     * be allowed to silently disagree -- see
     * {@code NetherFloorNetherClimate#warnIfMinYMismatched} for the real
     * wiring that reconciles them against production data; this is the
     * pure, no-boot arithmetic it delegates to.
     */
    @Test
    void minYMatchesLevelAgreesWhenBothSourcesOfTruthMatch() {
        assertTrue(NetherFloorOverworldPreset.minYMatchesLevel(-64, -64));
        assertTrue(NetherFloorOverworldPreset.minYMatchesLevel(-128, -128));
    }

    @Test
    void minYMatchesLevelDetectsADisagreementBetweenTheTwoSourcesOfTruth() {
        // A biome source's own JSON says -64 but the real dimension's
        // noise min_y is actually -128 -- exactly the authoring mistake
        // this check exists to catch instead of silently misplacing the seam.
        assertFalse(NetherFloorOverworldPreset.minYMatchesLevel(-64, -128));
        assertFalse(NetherFloorOverworldPreset.minYMatchesLevel(-128, -64));
    }
}
