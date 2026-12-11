package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 (John's review comment 58208): a "no-boot" check of {@link
 * NetherFloorOverlayFeatures#shouldAllowWrite} -- the pure write-allow
 * decision {@link NetherFloorOverlayFeatures#featureGuardedLevel}'s {@code
 * setBlock} guard funnels every write through, for the new explicit
 * below-band native-feature pass (starting with real vanilla Nether quartz
 * ore, {@code minecraft:ore_quartz_nether}). Plain JUnit, no {@code
 * @GameTest}, no server, no {@code BlockPos}/{@code Holder}/registry
 * dependency at all -- same "reduce to primitives" discipline {@code
 * NetherFloorGlowstoneGuardTest} already established for {@link
 * NetherFloorGlowstoneHandler#shouldRejectWrite}.
 *
 * <p><b>What this does NOT cover</b> (needs the real engine): whether
 * {@link NetherFloorOverlayFeatures#featureGuardedLevel}'s {@code Proxy}
 * actually extracts the right {@code BlockPos}/destination biome from a
 * real {@code setBlock} call and feeds them into this decision correctly,
 * and whether {@code ChunkGeneratorDecorationGuardMixin} is actually wired
 * up to call {@link NetherFloorOverlayFeatures#placeBelowBandFeatures} at
 * all -- see {@code NetherFloorOverlayFeaturesClipTest} for the dispatch
 * half.
 */
class NetherFloorOverlayFeaturesWriteGuardTest {

    @Test
    void allowsWriteStrictlyBelowSeamWhenNotDeepDark() {
        assertTrue(NetherFloorOverlayFeatures.shouldAllowWrite(false, 9, 10.0));
        assertTrue(NetherFloorOverlayFeatures.shouldAllowWrite(false, -40, -32.0));
    }

    @Test
    void rejectsWriteAtOrAboveItsDestinationSeamRegardlessOfBiome() {
        assertFalse(NetherFloorOverlayFeatures.shouldAllowWrite(false, 10, 10.0), "at the seam exactly");
        assertFalse(NetherFloorOverlayFeatures.shouldAllowWrite(false, 11, 10.0), "above the seam");
        assertFalse(NetherFloorOverlayFeatures.shouldAllowWrite(true, 300, -32.0), "far above a deeply negative seam, and Deep Dark");
    }

    @Test
    void rejectsWriteBelowSeamWhenDestinationIsDeepDark() {
        // Deep Dark priority wins even when the write would otherwise be
        // perfectly eligible on seam grounds alone -- same precedence
        // NetherFloorOverlayBiomes#selectBelowSeamBiome and
        // NetherFloorOverlayTerrain#shouldPreserveOriginal already
        // guarantee for biome selection and terrain.
        assertFalse(NetherFloorOverlayFeatures.shouldAllowWrite(true, 9, 10.0));
        assertFalse(NetherFloorOverlayFeatures.shouldAllowWrite(true, -40, -32.0));
    }
}
