package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks that the band's monster list is never padded where a Nether biome already supplies it. */
class NetherFloorMobSpawnParityTest {

    @Test
    void aNetherBiomeBelowTheSeamKeepsOnlyItsOwnList() {
        assertFalse(NetherFloorMobSpawnHandler.shouldAddNetherWastesMonsters(true, true, false),
                "nether_wastes, crimson, warped, soul sand valley, basalt deltas: no extra entries");
    }

    @Test
    void preservedDeepDarkKeepsItsOwnList() {
        assertFalse(NetherFloorMobSpawnHandler.shouldAddNetherWastesMonsters(true, false, true));
    }

    @Test
    void anOverworldBiomeBelowTheSeamStillGetsNetherWastesMonsters() {
        assertTrue(NetherFloorMobSpawnHandler.shouldAddNetherWastesMonsters(true, false, false));
    }

    @Test
    void aboveTheSeamNothingIsAdded() {
        assertFalse(NetherFloorMobSpawnHandler.shouldAddNetherWastesMonsters(false, false, false));
        assertFalse(NetherFloorMobSpawnHandler.shouldAddNetherWastesMonsters(false, true, false));
    }
}
