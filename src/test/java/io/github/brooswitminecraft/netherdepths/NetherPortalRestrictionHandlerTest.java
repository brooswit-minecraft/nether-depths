package io.github.brooswitminecraft.netherdepths;

import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NetherPortalRestrictionHandlerTest {

    @Test
    void overworldAtOrAboveZeroIsRestricted() {
        assertTrue(NetherPortalRestrictionHandler.isOutboundRestricted(Level.OVERWORLD, 0.0));
        assertTrue(NetherPortalRestrictionHandler.isOutboundRestricted(Level.OVERWORLD, 64.0));
    }

    @Test
    void overworldJustBelowZeroIsNotRestricted() {
        assertFalse(NetherPortalRestrictionHandler.isOutboundRestricted(Level.OVERWORLD, -0.0001));
        assertFalse(NetherPortalRestrictionHandler.isOutboundRestricted(Level.OVERWORLD, -64.0));
    }

    /**
     * A portal column straddling Y=0 is governed by the player's own feet
     * position, not the portal's extent -- feet still below zero while
     * standing in the column's lower half stays unrestricted, matching
     * the upper-half case covered by {@link #overworldAtOrAboveZeroIsRestricted}.
     */
    @Test
    void straddlingPortalFollowsFeetPositionNotFrameExtent() {
        assertFalse(NetherPortalRestrictionHandler.isOutboundRestricted(Level.OVERWORLD, -1.0));
        assertTrue(NetherPortalRestrictionHandler.isOutboundRestricted(Level.OVERWORLD, 1.0));
    }

    @Test
    void netherAndEndAreNeverRestricted() {
        assertFalse(NetherPortalRestrictionHandler.isOutboundRestricted(Level.NETHER, 64.0));
        assertFalse(NetherPortalRestrictionHandler.isOutboundRestricted(Level.END, 64.0));
    }
}
