package io.github.brooswitminecraft.netherdepths;

import net.minecraft.world.level.levelgen.Heightmap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632 live Zippy re-run (comment 58370, John Winstead): a fast,
 * no-boot regression for the actual new bug this pass found and fixed --
 * {@link NetherFloorOverlayTerrain#applyDeepOverlay}'s own carve was
 * silently corrupting the {@code OCEAN_FLOOR_WG}/{@code WORLD_SURFACE_WG}
 * heightmaps for any column whose real, uncarved vanilla terrain already
 * had its topmost-relevant block within reach of the carve's own write
 * range (a deep ocean trench, a ravine, a natural subsurface void), which
 * then fed a wrong Y into decoration-time, heightmap-anchored vanilla
 * features (e.g. {@code minecraft:disk_clay}, registered via {@code
 * PlacementUtils#HEIGHTMAP_TOP_SOLID} = {@code HeightmapPlacement.onHeightmap(OCEAN_FLOOR_WG)})
 * even though {@link NetherFloorOverlayTerrain#applyDeepOverlay} never
 * writes at or above Y=0 itself. See {@link NetherFloorOverlayTerrain#SEAM_SCAN_MARGIN}'s
 * own Javadoc for the full decompiled-source investigation (real {@code
 * net.minecraft.world.level.chunk.ProtoChunk#setBlockState}/{@code
 * net.minecraft.world.level.levelgen.Heightmap#update}/{@code ChunkStatus}/{@code
 * ChunkStep}/{@code ChunkStatusTasks} sources, all confirmed directly
 * against this environment's own decompiled sources) and the fix: a
 * heightmap-bypassing write path for {@link NetherFloorOverlayTerrain#applyDeepOverlay}
 * only, never for {@link NetherFloorOverlayTerrain#applyMarginOverlay}.
 *
 * <p>This specific test does not touch any mocked/invented heightmap
 * classification -- {@link Heightmap.Types} is a plain enum with no
 * {@code BuiltInRegistries} bootstrap dependency (unlike {@code
 * ChunkStatus}, which this ticket's established "pure, no-boot" test
 * convention deliberately avoids touching), so this asserts directly
 * against the REAL vanilla enum: exactly the two types this fix protects
 * ({@code OCEAN_FLOOR_WG}, {@code WORLD_SURFACE_WG}) are exactly the two
 * types whose own {@link Heightmap.Types#keepAfterWorldgen()} reports
 * {@code false} (i.e. {@code Usage.WORLDGEN} -- discarded after worldgen,
 * confirmed in decompiled {@code Heightmap.Types}'s own enum constants).
 * If a future Minecraft version changes which types are WORLDGEN-usage,
 * this test fails here rather than silently reintroducing this exact
 * class of bug.
 *
 * <p>What this does NOT cover (needs the real engine, same as every other
 * claim on this ticket): whether {@link NetherFloorOverlayTerrain#applyDeepOverlay}'s
 * actual write path really does skip the engine's own heightmap-update
 * loop in practice against a real {@code ChunkAccess} -- that remains
 * Tayne's own paired-seed Zippy re-run.
 */
class NetherFloorOverlayTerrainHeightmapBypassTest {

    @Test
    void theOnlyWorldgenOnlyHeightmapTypesAreOceanFloorWgAndWorldSurfaceWg() {
        for (Heightmap.Types type : Heightmap.Types.values()) {
            boolean isWorldgenOnly = !type.keepAfterWorldgen();
            boolean isOneOfOurs = type == Heightmap.Types.OCEAN_FLOOR_WG || type == Heightmap.Types.WORLD_SURFACE_WG;
            assertEquals(isOneOfOurs, isWorldgenOnly,
                    "type " + type + ": WORLDGEN-usage classification must exactly match the two types "
                            + "NetherFloorOverlayTerrain#applyDeepOverlay's heightmap bypass protects, or that "
                            + "bypass's own scope (and this class's Javadoc investigation) is stale");
        }
    }

    @Test
    void oceanFloorWgAndWorldSurfaceWgAreTheExactTwoTypesLiveDuringTheDeepCarve() {
        // Documents, independent of the loop above, the specific pair applyDeepOverlay's
        // own call-time ChunkStatus (BIOMES or earlier, per the real decompiled ChunkStep/
        // ChunkStatusTasks ordering -- see SEAM_SCAN_MARGIN's own Javadoc) actually exposes.
        assertFalse(Heightmap.Types.OCEAN_FLOOR_WG.keepAfterWorldgen());
        assertFalse(Heightmap.Types.WORLD_SURFACE_WG.keepAfterWorldgen());
        assertTrue(Heightmap.Types.OCEAN_FLOOR.keepAfterWorldgen());
        assertTrue(Heightmap.Types.WORLD_SURFACE.keepAfterWorldgen());
        assertTrue(Heightmap.Types.MOTION_BLOCKING.keepAfterWorldgen());
        assertTrue(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES.keepAfterWorldgen());
    }
}
