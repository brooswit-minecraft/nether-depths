package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-618 review follow-up (PR comment 7523464293): the forced
 * below-boundary landing Y, and the whole 3-block-tall NETHER_PORTAL
 * interior carved starting there, must stay strictly below Y=0 (below
 * this mod's Overworld restriction) -- not just the origin block itself,
 * which an earlier version of this fix got wrong (an origin of -1 put
 * the interior's top row at Y=1, straddling the boundary). The actual
 * portal carving/placement and the tick-based interception needs the
 * real engine (covered by the Zippy playtest, not here).
 */
class NetherToOverworldReturnResolverTest {

    @Test
    void forcedOriginAndItsFullPortalInteriorStayBelowTheRestrictionBoundary() {
        int origin = NetherToOverworldReturnResolver.forcedBelowBoundaryY(-64);
        assertEquals(-3, origin);
        // The 3-block-tall NETHER_PORTAL interior occupies origin, origin+1, origin+2.
        for (int offset = 0; offset <= 2; offset++) {
            int interiorY = origin + offset;
            assertTrue(interiorY < 0, "portal interior row at Y=" + interiorY + " must stay below the Y=0 restriction");
        }
    }

    /** A level with an unusually shallow min build height never gets handed a Y below its own world. */
    @Test
    void forcedYClampsToAnUnusuallyShallowMinBuildHeight() {
        assertEquals(-3, NetherToOverworldReturnResolver.forcedBelowBoundaryY(-64));
        assertEquals(1, NetherToOverworldReturnResolver.forcedBelowBoundaryY(0));
    }
}
