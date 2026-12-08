package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-618 review follow-up (comment 7522113027): the forced
 * below-boundary landing Y must always be strictly negative (below this
 * mod's Y=0 Overworld restriction) so a return trip never lands
 * somewhere the book or a real portal there can't be used from again --
 * the no-boot-testable half of that fix; the actual portal
 * carving/placement needs the real engine (covered by the Zippy
 * playtest, not here).
 */
class NetherToOverworldReturnResolverTest {

    @Test
    void forcedYIsBelowTheOverworldRestrictionBoundary() {
        int y = NetherToOverworldReturnResolver.forcedBelowBoundaryY(-64);
        assertTrue(y < 0, "forced landing Y must stay below the Y=0 restriction, was " + y);
        assertEquals(-1, y);
    }

    /** A level with an unusually shallow min build height never gets handed a Y below its own world. */
    @Test
    void forcedYClampsToAnUnusuallyShallowMinBuildHeight() {
        assertEquals(-1, NetherToOverworldReturnResolver.forcedBelowBoundaryY(-64));
        assertEquals(1, NetherToOverworldReturnResolver.forcedBelowBoundaryY(0));
    }
}
