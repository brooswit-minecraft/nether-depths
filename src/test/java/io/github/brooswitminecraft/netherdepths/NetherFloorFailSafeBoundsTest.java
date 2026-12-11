package io.github.brooswitminecraft.netherdepths;

import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * MINECRAFT-632 review (CHANGES_REQUESTED 58135, point 2) and John's
 * follow-up (comment 58136): "no-boot" coverage for the Mixin-wired
 * overlay's own config resolution and fail-safe bounds decision -- plain
 * JUnit, no {@code @GameTest}, no server/GameTestServer boot, same shape
 * and motivation as {@code NetherFloorGenericBandTest}/{@code NetherFloorSeamArithmeticTest}.
 *
 * <p>Deliberately exercises the pure overloads
 * ({@code NetherFloorOverlayConfig#isDimensionListed(Set, ResourceKey)},
 * {@code #parseDimensionIds}) rather than the live {@code ModConfigSpec}-backed
 * ones ({@code ENABLED_DIMENSIONS.get()}, {@code #depth()}) -- those throw
 * {@code IllegalStateException} until the backing config is actually
 * loaded by a running server, same limitation {@code NetherFloorBoundaryConfig}'s
 * own live config fields already have (see its class Javadoc), which is
 * exactly why this mod's existing no-boot suites never call {@code .get()}
 * directly either.
 */
class NetherFloorFailSafeBoundsTest {

    private static final ResourceKey<Level> OVERWORLD = Level.OVERWORLD;
    private static final ResourceKey<Level> NETHER = Level.NETHER;

    // --- dimension opt-in resolution -----------------------------------

    @Test
    void dimensionIsListedWhenItsIdAppearsInTheParsedSet() {
        Set<ResourceLocation> enabled = NetherFloorOverlayConfig.parseDimensionIds(List.of("minecraft:overworld"));
        assertTrue(NetherFloorOverlayConfig.isDimensionListed(enabled, OVERWORLD));
    }

    @Test
    void dimensionIsNotListedWhenAbsentFromTheConfiguredSet() {
        Set<ResourceLocation> enabled = NetherFloorOverlayConfig.parseDimensionIds(List.of("minecraft:overworld"));
        assertFalse(NetherFloorOverlayConfig.isDimensionListed(enabled, NETHER));
    }

    @Test
    void emptyConfiguredListMeansNoDimensionIsEnabledOptInByDefault() {
        Set<ResourceLocation> enabled = NetherFloorOverlayConfig.parseDimensionIds(List.of());
        assertFalse(NetherFloorOverlayConfig.isDimensionListed(enabled, OVERWORLD));
    }

    @Test
    void unparseableEntriesAreSilentlyDroppedRatherThanCrashingResolution() {
        Set<ResourceLocation> enabled = NetherFloorOverlayConfig.parseDimensionIds(List.of("not a valid id!!", "minecraft:overworld"));
        assertTrue(NetherFloorOverlayConfig.isDimensionListed(enabled, OVERWORLD));
        assertEquals(1, enabled.size());
    }

    // --- fail-safe bounds check -----------------------------------------

    @Test
    void isSafeOverlayBandAcceptsTheDefaultBandAtVanillasOwnOverworldFloor() {
        // minY=-64, height=384 (vanilla's own default Overworld), default depth
        // 64 -> band [-64, 0): fits entirely inside [-64, 320).
        assertTrue(NetherFloorOverworldPreset.isSafeOverlayBand(-64, 384, -64.0, 0.0, 64.0));
    }

    @Test
    void isSafeOverlayBandAcceptsADeeperFloorsOwnDefaultDepthBand() {
        // minY=-256, height=768 (the FreeTerraForged-evidenced floor per John's
        // comment 58106), default depth 64 -> band [-256, -192): fits inside
        // [-256, 512).
        assertTrue(NetherFloorOverworldPreset.isSafeOverlayBand(-256, 768, -256.0, -192.0, 64.0));
    }

    @Test
    void isSafeOverlayBandRejectsALowerYBelowTheLevelsOwnRealFloor() {
        // The old preset's own min_y-mismatch failure mode, generalized: a band
        // that reaches below the level's own real minBuildHeight must disable,
        // not silently clamp or apply a divergent seam.
        assertFalse(NetherFloorOverworldPreset.isSafeOverlayBand(-64, 384, -65.0, 0.0, 65.0));
    }

    @Test
    void isSafeOverlayBandRejectsAnUpperYAboveTheLevelsOwnRealCeiling() {
        assertFalse(NetherFloorOverworldPreset.isSafeOverlayBand(-256, 128, -256.0, 0.0, 256.0));
    }

    @Test
    void isSafeOverlayBandRejectsANonPositiveDepth() {
        assertFalse(NetherFloorOverworldPreset.isSafeOverlayBand(-64, 384, -64.0, -64.0, 0.0));
        assertFalse(NetherFloorOverworldPreset.isSafeOverlayBand(-64, 384, -64.0, -65.0, -1.0));
    }

    @Test
    void isSafeOverlayBandRejectsLowerYAtOrAboveUpperY() {
        assertFalse(NetherFloorOverworldPreset.isSafeOverlayBand(-64, 384, 0.0, 0.0, 64.0));
        assertFalse(NetherFloorOverworldPreset.isSafeOverlayBand(-64, 384, 1.0, 0.0, 64.0));
    }

    @Test
    void isSafeOverlayBandAcceptsANonDefaultNon64AlignedDepthWhenItStillFits() {
        // minY=-64, depth=65 -> band [-64, 1): still fits inside [-64, 320).
        assertTrue(NetherFloorOverworldPreset.isSafeOverlayBand(-64, 384, -64.0, 1.0, 65.0));
    }

    // --- band arithmetic feeding the fail-safe check, at the ticket's own worked examples ---

    @Test
    void bandBoundsForTheDefaultDepthAtADeeperFloorIsSafe() {
        NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.bandBoundsFor(-256, NetherFloorOverworldPreset.DEFAULT_DEPTH);
        assertEquals(-256.0, bounds.lowerY());
        assertEquals(-192.0, bounds.upperY());
        assertTrue(NetherFloorOverworldPreset.isSafeOverlayBand(-256, 768, bounds.lowerY(), bounds.upperY(),
                NetherFloorOverworldPreset.DEFAULT_DEPTH));
    }

    @Test
    void bandBoundsForANonAlignedDepthAtADeeperFloorIsSafe() {
        NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.bandBoundsFor(-256, 65.0);
        assertEquals(-256.0, bounds.lowerY());
        assertEquals(-191.0, bounds.upperY());
        assertTrue(NetherFloorOverworldPreset.isSafeOverlayBand(-256, 768, bounds.lowerY(), bounds.upperY(), 65.0));
    }
}
