package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 follow-up (comment 58288/58289, John's 58281 point): a
 * fast, no-boot regression for {@link NetherFloorOverlayBiomes#isDeepNetherZone}
 * -- the pure three-way boundary arithmetic behind the biome-side deep/
 * margin split, the exact same convention {@code
 * NetherFloorOverlayTerrainMarginSplitTest} already established for the
 * terrain-side split. See {@link NetherFloorOverlayBiomes#BIOME_ZOOM_MARGIN}'s
 * own Javadoc for the full derivation (worst case: {@code
 * BiomeManager#getBiome}'s own zoom can select a quart cell whose block
 * anchor is up to exactly 5 blocks below the query position, so a margin
 * of 5 is both sufficient and tight/necessary).
 *
 * <p>What this does NOT cover (needs the real engine): whether {@link
 * NetherFloorOverlayBiomes#resolve} actually wires this boundary correctly
 * against a real {@code Climate.Sampler}/{@code BiomeResolver}, and
 * whether a real, booted {@code BiomeManager#getBiome} zoom genuinely
 * never crosses this margin in practice -- that remains Tayne's own
 * paired-seed Zippy re-run, same as every other claim on this ticket.
 */
class NetherFloorOverlayBiomeZoomMarginTest {

    @Test
    void positionsMoreThanFiveBlocksBelowTheSeamAreDeepNether() {
        double seam = 10.0;
        // 6 blocks below the seam: just past the margin, still deep Nether
        assertTrue(NetherFloorOverlayBiomes.isDeepNetherZone(seam, 4));
        // comfortably deeper
        assertTrue(NetherFloorOverlayBiomes.isDeepNetherZone(seam, -100));
    }

    @Test
    void positionsWithinFiveBlocksBelowTheSeamAreMarginNotDeepNether() {
        double seam = 10.0;
        assertFalse(NetherFloorOverlayBiomes.isDeepNetherZone(seam, 5)); // exactly 5 blocks below the seam -- the margin's own inner edge
        assertFalse(NetherFloorOverlayBiomes.isDeepNetherZone(seam, 6)); // 4 blocks below the seam
        assertFalse(NetherFloorOverlayBiomes.isDeepNetherZone(seam, 9)); // 1 block below the seam
    }

    @Test
    void positionsAtOrAboveTheSeamAreNeverDeepNether() {
        double seam = 10.0;
        assertFalse(NetherFloorOverlayBiomes.isDeepNetherZone(seam, 10));
        assertFalse(NetherFloorOverlayBiomes.isDeepNetherZone(seam, 50));
    }

    @Test
    void theMarginBoundaryHoldsExactlyAtFiveNotFour() {
        // The derivation's own tight case: a query exactly AT a non-integer seam whose
        // zoom could still reach exactly 5 blocks below it must land in the margin, not
        // deep Nether -- confirming 5 is necessary, not merely sufficient-with-slack.
        double seam = 13.0; // seam mod 4 == 1, the exact tight case from the Javadoc derivation
        int worstCaseAnchor = (int) seam - NetherFloorOverlayBiomes.BIOME_ZOOM_MARGIN; // seam - 5
        assertFalse(NetherFloorOverlayBiomes.isDeepNetherZone(seam, worstCaseAnchor),
                "exactly seam - 5 must still be classified margin (original biome), not deep Nether");
        assertTrue(NetherFloorOverlayBiomes.isDeepNetherZone(seam, worstCaseAnchor - 1),
                "one block deeper than seam - 5 must be deep Nether");
    }
}
