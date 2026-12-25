package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorFeatureInventory.Handling;
import org.junit.jupiter.api.Test;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.brooswitminecraft.netherdepths.NetherFloorFeatureInventory.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks of the Nether feature inventory and the band write rule. */
class NetherFloorFeatureInventoryTest {

    @Test
    void allFiveNetherBiomesAreListed() {
        assertEquals(Set.of("nether_wastes", "soul_sand_valley", "basalt_deltas", "crimson_forest", "warped_forest"),
                VANILLA.keySet());
        assertEquals(VANILLA.keySet(), CHARACTERISTIC.keySet());
    }

    @Test
    void characteristicFeaturesAreAllPlacedByTheBandPassAndBelongToTheirBiome() {
        for (Map.Entry<String, List<String>> biome : CHARACTERISTIC.entrySet()) {
            List<String> all = VANILLA.get(biome.getKey()).values().stream().flatMap(List::stream).toList();
            for (String feature : biome.getValue()) {
                assertTrue(all.contains(feature), biome.getKey() + " has " + feature);
                assertEquals(Handling.PLACED_HERE, classify(feature), feature);
            }
        }
    }

    @Test
    void lavaQuartzAndGlowstoneAreAccountedForSeparately() {
        for (String lava : List.of("spring_open", "spring_closed", "spring_closed_double", "spring_delta", "spring_lava", "delta")) {
            assertEquals(Handling.LAVA_WORK, classify(lava), lava);
        }
        assertEquals(Handling.EXISTING_QUARTZ_PASS, classify("ore_quartz_nether"));
        assertEquals(Handling.PLACED_HERE, classify("ore_quartz_deltas"), "deltas quartz is not covered by the quartz pass");
        assertEquals(Handling.GLOWSTONE, classify("glowstone"));
        assertEquals(Handling.GLOWSTONE, classify("glowstone_extra"));
        assertTrue(placedAsGlowstone("minecraft", "glowstone"));
        assertTrue(placedAsGlowstone("minecraft", "glowstone_extra"));
        assertFalse(placedAsGlowstone("othermod", "glowstone"));
        assertFalse(placedAsGlowstone("minecraft", "ore_magma"));
        assertFalse(placedHere("minecraft", "glowstone", true), "glowstone has its own slots, never the shared ones");
        assertFalse(placedHere("othermod", "crimson_fungi"));
        assertTrue(placedHere("minecraft", "crimson_fungi"));
    }

    @Test
    void everyVanillaFeatureHasExactlyOneHandlingAndMostArePlaced() {
        Map<Handling, Integer> counts = new EnumMap<>(Handling.class);
        for (Map<Integer, List<String>> steps : VANILLA.values()) {
            for (List<String> features : steps.values()) {
                for (String feature : features) {
                    counts.merge(classify(feature), 1, Integer::sum);
                }
            }
        }
        assertTrue(counts.get(Handling.PLACED_HERE) > counts.get(Handling.LAVA_WORK));
        assertEquals(4, counts.get(Handling.EXISTING_QUARTZ_PASS), "ore_quartz_nether in four biomes");
        assertEquals(10, counts.get(Handling.GLOWSTONE), "two glowstone features in five biomes");
    }

    @Test
    void onlyCeilingFeaturesSeeTheStoneCeilingAsNetherrack() {
        Set<String> all = new java.util.HashSet<>();
        for (Map<Integer, List<String>> steps : VANILLA.values()) {
            steps.values().forEach(all::addAll);
        }
        for (String feature : CEILING_FEATURES) {
            assertTrue(all.contains(feature), feature + " is a vanilla Nether feature");
            assertTrue(readsStoneCeilingAsNetherrack("minecraft", feature), feature);
            assertFalse(readsStoneCeilingAsNetherrack("othermod", feature), feature);
        }
        assertFalse(readsStoneCeilingAsNetherrack("minecraft", "twisting_vines"), "grows up from the floor");
        assertFalse(readsStoneCeilingAsNetherrack("minecraft", "ore_magma"));
        assertFalse(readsStoneCeilingAsNetherrack("minecraft", "crimson_fungi"));
    }

    @Test
    void glowstoneSeedSlotsNeverMeetTheSharedOnes() {
        // The shared slots of a step run 0, 1, 2, ... over the union of the step's features in the chunk's biomes.
        for (int step = 0; step < 11; step++) {
            Set<String> union = new java.util.HashSet<>();
            for (Map<Integer, List<String>> steps : VANILLA.values()) {
                union.addAll(steps.getOrDefault(step, List.of()));
            }
            assertTrue(union.size() + 10 < GLOWSTONE_SEED_SLOT, "step " + step + " has " + union.size() + " features");
        }
    }

    @Test
    void sectionAccessFindsTheRealSectionOfABandY() {
        // Band from Y -256 in a world whose lowest section is -16: band Y 0..15 is the real chunk's section 0.
        assertEquals(0, realSectionIndex(0, -256, -16));
        assertEquals(0, realSectionIndex(15, -256, -16));
        assertEquals(1, realSectionIndex(16, -256, -16));
        assertEquals(3, realSectionIndex(63, -256, -16));
        // A band that starts above the world's bottom, on a section boundary.
        assertEquals(4, realSectionIndex(0, -64, -8));
        assertEquals(7, realSectionIndex(63, -64, -8));
        // Not on a section boundary: section-local Y would not match, so no section.
        assertEquals(-1, realSectionIndex(10, -250, -16));
        // Section-local Y of band and world agree whenever an index is given.
        for (int y = 0; y < 64; y++) {
            assertEquals(Math.floorMod(y, 16), Math.floorMod(worldY(y, -256), 16));
        }
    }

    @Test
    void glowstoneHomeChunkIncludesItsOwnColumnsOnly() {
        assertTrue(NetherFloorFeatureInventory.inChunk(0, 0, 0, 0));
        assertTrue(NetherFloorFeatureInventory.inChunk(15, 15, 0, 0));
        assertFalse(NetherFloorFeatureInventory.inChunk(16, 0, 0, 0));
        assertFalse(NetherFloorFeatureInventory.inChunk(0, -1, 0, 0));
        // Negative coordinates: chunk -1 is x -16..-1.
        assertTrue(NetherFloorFeatureInventory.inChunk(-1, -16, -1, -1));
        assertTrue(NetherFloorFeatureInventory.inChunk(-16, -1, -1, -1));
        assertFalse(NetherFloorFeatureInventory.inChunk(-17, -1, -1, -1));
        assertFalse(NetherFloorFeatureInventory.inChunk(0, -1, -1, -1));
    }

    @Test
    void bandCoordinatesRoundTrip() {
        assertEquals(-64, worldY(0, -64));
        assertEquals(31, netherY(-33, -64));
        assertEquals(64, bandHeight(-64, 0.0));
        assertEquals(16, bandHeight(-64, -60.0), "never less than one section");
    }

    @Test
    void writesStayInsideTheCarve() {
        // Decorated chunk: only between the floor rows and the carve top, never in Deep Dark.
        assertTrue(allowWrite(0, false, -40, -59, -10, false));
        assertFalse(allowWrite(0, false, -10, -59, -10, false), "carve top itself is original terrain");
        assertFalse(allowWrite(0, false, -60, -59, -10, false), "floor rows keep the bedrock");
        assertFalse(allowWrite(0, false, -40, -59, -10, true), "Deep Dark is preserved");
        // Neighbours: only once finished, and only the direct ring.
        assertTrue(allowWrite(1, true, -40, -59, -10, false));
        assertFalse(allowWrite(1, false, -40, -59, -10, false), "neighbour still to be carved");
        assertFalse(allowWrite(2, true, -40, -59, -10, false));
    }

    @Test
    void lavaFeaturesArePlacedOnlyWithNativeLavaOn() {
        assertFalse(placedHere("minecraft", "spring_open", false));
        assertTrue(placedHere("minecraft", "spring_open", true));
        assertTrue(placedHere("minecraft", "delta", true));
        assertTrue(placedHere("minecraft", "crimson_fungi", false));
        // Quartz and glowstone keep their own passes either way.
        assertFalse(placedHere("minecraft", "ore_quartz_nether", true));
        assertFalse(placedHere("minecraft", "glowstone", true));
    }

    /**
     * Review regression: a neighbour whose smoothed carve top (-20) sits below its raw seam (-10). A feature
     * write at -15 lands in original Overworld terrain there, so it must be refused; the neighbour's recorded
     * carve top, not the raw seam, decides. A neighbour with no recorded bound refuses every write.
     */
    @Test
    void neighbourWritesUseItsRealCarveTopNotTheRawSeam() {
        int[] tops = new int[256];
        java.util.Arrays.fill(tops, -10);
        tops[3 * 16 + 5] = -20;
        int top = carveTopAt(tops, 5, 3);
        assertEquals(-20, top);
        assertFalse(allowWrite(1, true, -15, -59, top, false), "between the smoothed carve top and the raw seam");
        assertTrue(allowWrite(1, true, -25, -59, top, false), "inside the neighbour's carve");
        assertTrue(allowWrite(1, true, -15, -59, carveTopAt(tops, 6, 3), false), "a column whose carve reaches the seam");

        int unknown = carveTopAt(null, 5, 3);
        assertEquals(Integer.MIN_VALUE, unknown);
        assertFalse(allowWrite(1, true, -40, -59, unknown, false), "no recorded bound");
        assertFalse(allowWrite(1, true, -40, -59, carveTopAt(new int[0], 5, 3), false), "empty default");
    }

    @Test
    void onlyRootedDiscreteGrowthMayCrossTheCarveTop() {
        assertTrue(mayGrowAboveBand("minecraft", "warped_fungi"));
        assertTrue(mayGrowAboveBand("minecraft", "crimson_fungi"));
        assertTrue(mayGrowAboveBand("minecraft", "twisting_vines"));
        assertTrue(mayGrowAboveBand("minecraft", "large_basalt_columns"));
        for (String path : List.of("ore_quartz_nether", "ore_gold_nether", "spring_lava", "delta",
                "basalt_blobs", "blackstone_blobs", "glowstone", "patch_fire")) {
            assertFalse(mayGrowAboveBand("minecraft", path), path);
        }
        assertFalse(mayGrowAboveBand("othermod", "warped_fungi"));
        assertTrue(allowGrowthWrite(0, false, -9, -59, -10, false, true, 320, true));
        assertTrue(allowGrowthWrite(0, false, -40, -59, -10, false, false, 320, false));
        assertFalse(allowGrowthWrite(0, false, -9, -59, -10, false, false, 320, true));
        assertFalse(allowGrowthWrite(0, false, -9, -59, -10, false, true, 320, false));
        assertFalse(allowGrowthWrite(0, false, -9, -59, -10, true, true, 320, true));
        assertFalse(allowGrowthWrite(0, false, 320, -59, -10, false, true, 320, true));
        assertFalse(allowGrowthWrite(0, false, -60, -59, -10, false, true, 320, true));
        assertTrue(allowGrowthWrite(1, true, -9, -59, -10, false, true, 320, true));
        assertFalse(allowGrowthWrite(1, false, -9, -59, -10, false, true, 320, true));
        assertFalse(allowGrowthWrite(1, true, -9, -59, Integer.MIN_VALUE, false, true, 320, true));
        assertFalse(allowGrowthWrite(2, true, -9, -59, -10, false, true, 320, true));
    }
}
