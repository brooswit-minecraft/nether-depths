package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-637: a "no-boot" check of {@link NetherFloorOverworldPreset#isInBand},
 * the flat {@code [minY, minY + depth)} band every mob-conversion handler
 * shares -- plain JUnit, no engine/registry bootstrap, same shape as the
 * sibling no-boot suites ({@code NetherFloorGenericBandTest},
 * {@code NetherFloorSeamArithmeticTest}).
 *
 * <p>Reproduces the ticket's own worked example verbatim: at
 * {@code minY = -256}, {@code depth = 64} (band {@code [-256, -192)}), with
 * a local terrain seam sitting at -224 -- INSIDE that same band -- Y -200
 * and -193 must read as inside, and Y -192 as outside. The seam value
 * itself is never consulted by {@link NetherFloorOverworldPreset#isInBand}
 * at all (it takes a {@link NetherFloorOverworldPreset.Bounds}, not a
 * sampled continentalness), which is the structural proof that this check
 * is independent of the variable terrain seam {@link NetherFloorOverworldPreset#isActiveBelowZero}
 * uses -- the exact boundary regression the ticket calls out against
 * {@code NetherFloorZombificationHandler}'s old predicate.
 */
class NetherFloorMobConversionBandTest {

    private static final NetherFloorOverworldPreset.Bounds TICKET_EXAMPLE_BOUNDS =
            NetherFloorOverworldPreset.genericBandBounds(-256, 64.0);

    @Test
    void ticketsExampleBoundsAreExactlyMinYToMinYPlusDepth() {
        assertTrue(-256.0 == TICKET_EXAMPLE_BOUNDS.lowerY());
        assertTrue(-192.0 == TICKET_EXAMPLE_BOUNDS.upperY());
    }

    @Test
    void insideTheBandAwayFromTheEdges() {
        assertTrue(NetherFloorOverworldPreset.isInBand(-200, TICKET_EXAMPLE_BOUNDS));
    }

    @Test
    void insideTheBandOneBlockBelowTheUpperEdge() {
        assertTrue(NetherFloorOverworldPreset.isInBand(-193, TICKET_EXAMPLE_BOUNDS));
    }

    @Test
    void outsideTheBandExactlyAtTheExclusiveUpperEdge() {
        assertFalse(NetherFloorOverworldPreset.isInBand(-192, TICKET_EXAMPLE_BOUNDS));
    }

    @Test
    void insideTheBandExactlyAtTheInclusiveLowerEdge() {
        assertTrue(NetherFloorOverworldPreset.isInBand(-256, TICKET_EXAMPLE_BOUNDS));
    }

    @Test
    void outsideTheBandOneBlockBelowTheInclusiveLowerEdge() {
        assertFalse(NetherFloorOverworldPreset.isInBand(-257, TICKET_EXAMPLE_BOUNDS));
    }

    @Test
    void repeatedCrossingsOfTheSameEdgeAgreeEveryTime() {
        for (int i = 0; i < 3; i++) {
            assertTrue(NetherFloorOverworldPreset.isInBand(-193, TICKET_EXAMPLE_BOUNDS));
            assertFalse(NetherFloorOverworldPreset.isInBand(-192, TICKET_EXAMPLE_BOUNDS));
        }
    }

    @Test
    void thisPresetsOwnDefaultFloorBandMatchesItsOwnDefaultBounds() {
        NetherFloorOverworldPreset.Bounds defaultBounds = NetherFloorOverworldPreset.genericBandBounds(-64);
        assertTrue(NetherFloorOverworldPreset.isInBand(-64, defaultBounds));
        assertTrue(NetherFloorOverworldPreset.isInBand(-1, defaultBounds));
        assertFalse(NetherFloorOverworldPreset.isInBand(0, defaultBounds));
    }
}
