package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 review kickback (self-review-opus, comment 58277): a fast,
 * no-boot regression for {@link NetherFloorOverlayTerrain#marginSplitY} --
 * the pure boundary arithmetic behind the deep/near-seam carve split
 * {@link NetherFloorOverlayTerrain#applyDeepOverlay}/{@link
 * NetherFloorOverlayTerrain#applyMarginOverlay} rely on. See that class's
 * own Javadoc for why the split exists at all (the previously-investigated
 * full defer of the terrain carve to after decoration breaks {@code
 * ore_quartz_nether}'s own Netherrack dependency) and why {@link
 * NetherFloorOverlayTerrain#SEAM_SCAN_MARGIN} is 32, not the one observed
 * {@code EnvironmentScanPlacement} {@code max_steps} value of 12.
 *
 * <p>What this does NOT cover (needs the real engine): whether {@link
 * NetherFloorOverlayTerrain#applyDeepOverlay}/{@link
 * NetherFloorOverlayTerrain#applyMarginOverlay} actually carve the exact
 * ranges this arithmetic implies against a real {@code ChunkAccess}/{@code
 * RandomState}-backed density function, and whether vanilla's own native
 * decoration genuinely observes identical above-band results once the
 * near-seam slice is deferred -- that remains Tayne's own paired-seed Zippy
 * re-run, same as every other claim on this ticket.
 */
class NetherFloorOverlayTerrainMarginSplitTest {

    @Test
    void marginSplitIsExactlySeamScanMarginBelowTheSeamWhenRoomAllows() {
        // A seam comfortably far from the dimension's own floor: the split point is
        // exactly SEAM_SCAN_MARGIN blocks above the seam, leaving a SEAM_SCAN_MARGIN-wide
        // near-seam slice for applyMarginOverlay and everything else for applyDeepOverlay.
        int firstOverlayY = -63;
        int seamFloor = 0;
        int split = NetherFloorOverlayTerrain.marginSplitY(firstOverlayY, seamFloor);
        assertEquals(seamFloor - NetherFloorOverlayTerrain.SEAM_SCAN_MARGIN, split);
        assertEquals(32, seamFloor - split, "the near-seam slice applyMarginOverlay carves must be exactly SEAM_SCAN_MARGIN blocks wide");
    }

    @Test
    void marginSplitNeverGoesBelowFirstOverlayYWhenTheSeamIsCloseToTheFloor() {
        // A seam too close to the dimension's own floor for a full SEAM_SCAN_MARGIN-wide
        // deep region to exist: the split clamps to firstOverlayY itself, so applyDeepOverlay
        // carves nothing (a valid, zero-length range) and applyMarginOverlay carves the
        // whole (necessarily short) below-seam range instead -- never underflowing past the
        // dimension's own floor.
        int firstOverlayY = -63;
        int seamFloor = -50; // only 13 blocks of below-seam room exist here, less than the 32-block margin
        int split = NetherFloorOverlayTerrain.marginSplitY(firstOverlayY, seamFloor);
        assertEquals(firstOverlayY, split);
        assertTrue(split <= seamFloor, "the split point must never exceed the seam itself");
    }

    @Test
    void theDeepAndMarginRangesTogetherExactlyCoverTheFullBelowSeamRangeWithNoGapOrOverlap() {
        int firstOverlayY = -255;
        int seamFloor = 10;
        int split = NetherFloorOverlayTerrain.marginSplitY(firstOverlayY, seamFloor);
        // applyDeepOverlay carves [firstOverlayY, split); applyMarginOverlay carves [split, seamFloor) --
        // together, exactly [firstOverlayY, seamFloor) with no gap and no double-carved block.
        assertTrue(firstOverlayY <= split && split <= seamFloor);
    }

    @Test
    void atConfiguredDepth32ApplyDeepOverlayCarvesNothingSoQuartzMustRunAfterTheMarginCarve() {
        // MINECRAFT-632 review (comment 58291): the exact scenario that broke quartz
        // positive when it ran at applyBiomeDecoration's HEAD (before any carve existed
        // for this chunk). minY -64, configured depth exactly 32 (== SEAM_SCAN_MARGIN):
        // the whole band is 32 blocks deep, so the margin slice swallows it entirely.
        int minY = -64;
        int depth = 32;
        int firstOverlayY = NetherFloorOverlayTerrain.firstOverlayY(minY);
        int seamFloor = minY + depth; // -32, the band's own upper edge at this depth
        int split = NetherFloorOverlayTerrain.marginSplitY(firstOverlayY, seamFloor);
        assertEquals(firstOverlayY, split,
                "at depth == SEAM_SCAN_MARGIN, applyDeepOverlay's own [firstOverlayY, split) range must be empty");
        assertTrue(split <= seamFloor, "the margin slice [split, seamFloor) must still be a valid, non-negative-length range");
    }

    @Test
    void atConfiguredDepth64ApplyDeepOverlayCarvesTheExpectedThirtyTwoBlockDeepRegion() {
        // The ticket's own default depth: deep region [firstOverlayY, split) is non-empty
        // (32 blocks), leaving exactly SEAM_SCAN_MARGIN (32) for the margin slice -- the
        // "comfortable room" case, contrasted with depth 32's full collapse above.
        int minY = -64;
        int depth = 64;
        int firstOverlayY = NetherFloorOverlayTerrain.firstOverlayY(minY);
        int seamFloor = minY + depth;
        int split = NetherFloorOverlayTerrain.marginSplitY(firstOverlayY, seamFloor);
        assertEquals(seamFloor - NetherFloorOverlayTerrain.SEAM_SCAN_MARGIN, split);
        assertTrue(split > firstOverlayY, "applyDeepOverlay's own range must be non-empty at the default depth");
    }
}
