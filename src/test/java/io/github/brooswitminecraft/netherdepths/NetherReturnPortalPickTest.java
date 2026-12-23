package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No-boot checks of the return trip's choice, for the lit-portal acceptance cases: a clean world returns to the
 * generated portal deep in the band; a competing portal near Y -3 wins only when it is closer to the target in
 * 3D, which is the existing rule and is not changed.
 */
class NetherReturnPortalPickTest {

    private static final int[] TARGET = {800, -3, -1200};
    /** A generated lit portal's lower interior block, 37 rows under the target and 2 blocks off. */
    private static final int[] GENERATED = {802, -40, -1200};

    @Test
    void aCleanWorldReturnsToTheGeneratedPortal() {
        NetherReturnPortalPick.Outcome outcome = NetherReturnPortalPick.pick(TARGET, List.of(GENERATED));
        assertArrayEquals(GENERATED, outcome.existing());
    }

    @Test
    void aNearbyUndergroundPortalNearYMinusThreeWinsByNormalLinking() {
        int[] competing = {830, -3, -1200}; // 30 blocks off, distSq 900 < 4 + 37 * 37 = 1373
        NetherReturnPortalPick.Outcome outcome = NetherReturnPortalPick.pick(TARGET, List.of(GENERATED, competing));
        assertArrayEquals(competing, outcome.existing());
    }

    @Test
    void aFartherCompetingPortalLeavesTheGeneratedPortalChosen() {
        int[] competing = {840, -3, -1200}; // 40 blocks off, distSq 1600 > 1373
        NetherReturnPortalPick.Outcome outcome = NetherReturnPortalPick.pick(TARGET, List.of(competing, GENERATED));
        assertArrayEquals(GENERATED, outcome.existing());
    }

    @Test
    void aCloserPortalAtOrAboveZeroMakesTheTripCarveANewOneEvenWithTheGeneratedOneThere() {
        int[] surface = {800, 0, -1201};
        NetherReturnPortalPick.Outcome outcome = NetherReturnPortalPick.pick(TARGET, List.of(GENERATED, surface));
        assertTrue(outcome.carvesNew());
        assertArrayEquals(surface, outcome.closest());
    }

    @Test
    void outsideTheSearchSquareNothingIsFoundAndATieGoesToTheLowerBlock() {
        NetherReturnPortalPick.Outcome none = NetherReturnPortalPick.pick(TARGET, List.of(new int[] {800 + 129, -40, -1200}));
        assertTrue(none.carvesNew());
        assertNull(none.closest());
        int[] above = {800, 0, -1200};
        int[] below = {800, -6, -1200};
        NetherReturnPortalPick.Outcome tie = NetherReturnPortalPick.pick(TARGET, List.of(above, below));
        assertArrayEquals(below, tie.existing());
    }
}
