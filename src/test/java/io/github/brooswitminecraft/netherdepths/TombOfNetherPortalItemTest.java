package io.github.brooswitminecraft.netherdepths;

import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TombOfNetherPortalItemTest {

    @Test
    void overworldAtOrAboveZeroBlocksOutboundUse() {
        assertTrue(TombOfNetherPortalItem.isOutboundRestricted(Level.OVERWORLD, 0.0));
        assertTrue(TombOfNetherPortalItem.isOutboundRestricted(Level.OVERWORLD, 40.0));
    }

    @Test
    void overworldBelowZeroAllowsOutboundUse() {
        assertFalse(TombOfNetherPortalItem.isOutboundRestricted(Level.OVERWORLD, -1.0));
    }

    /** Returning from the Nether is never restricted, above ground included. */
    @Test
    void netherSideIsNeverRestricted() {
        assertFalse(TombOfNetherPortalItem.isOutboundRestricted(Level.NETHER, 64.0));
        assertFalse(TombOfNetherPortalItem.isOutboundRestricted(Level.NETHER, -1.0));
    }
}
