package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 review (comment 58268, Tayne's Zippy disposable test on
 * exact 0289b30): a fast, no-boot regression for the actual bug Tayne
 * found live -- the overlay's terrain pass was overwriting the
 * dimension's own sealed bedrock row (21,504/79,616 Y-minBuildHeight
 * cells across 311 matched interior chunks became Netherrack where
 * vanilla's own fill, with the overlay off, left solid bedrock).
 *
 * <p>{@link NetherFloorOverlayTerrain#applyOverlay}'s own per-column loop
 * now starts at {@link NetherFloorOverlayTerrain#firstOverlayY}, not at
 * {@code minBuildHeight} itself -- this is the pure, engine-free half of
 * that fix, directly testable without a real {@code ChunkAccess}/{@code
 * RandomState}. What this does NOT cover (needs the real engine): whether
 * {@code applyOverlay}'s own loop actually starts iterating from this
 * exact value in practice -- that remains Tayne's re-run of the same
 * disposable Zippy test.
 */
class NetherFloorOverlayTerrainBedrockPreservationTest {

    @Test
    void firstOverlayYIsStrictlyAboveTheDimensionsOwnFloor() {
        assertEquals(-63, NetherFloorOverlayTerrain.firstOverlayY(-64),
                "the default Overworld floor's own sealed bedrock row (-64) must never be the first overwritten Y");
        assertEquals(-255, NetherFloorOverlayTerrain.firstOverlayY(-256),
                "a deeper dimension's own sealed bedrock row (-256) must never be the first overwritten Y either");
    }

    @Test
    void firstOverlayYNeverEqualsTheDimensionsOwnFloorForAnyMinBuildHeight() {
        for (int minBuildHeight : new int[] {-64, -128, -192, -256, 0}) {
            assertTrue(NetherFloorOverlayTerrain.firstOverlayY(minBuildHeight) > minBuildHeight,
                    "firstOverlayY(" + minBuildHeight + ") must be strictly above the dimension's own floor");
        }
    }
}
