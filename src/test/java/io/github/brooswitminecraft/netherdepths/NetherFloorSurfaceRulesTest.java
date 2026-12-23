package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorSurfaceRules.Material;
import io.github.brooswitminecraft.netherdepths.NetherFloorSurfaceRules.NetherBiome;
import io.github.brooswitminecraft.netherdepths.NetherFloorSurfaceRules.Sample;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.Set;

import static io.github.brooswitminecraft.netherdepths.NetherFloorSurfaceRules.apply;
import static io.github.brooswitminecraft.netherdepths.NetherFloorSurfaceRules.surfaceDepth;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No-boot checks that the overlay's copy of the vanilla 1.21.1 Nether surface rule
 * ({@code worldgen/noise_settings/nether.json}) gives each of the five Nether biomes its
 * own characteristic blocks. The class under test imports nothing from Minecraft.
 */
class NetherFloorSurfaceRulesTest {

    /** A floor-top block at Nether Y 40, three blocks of surface depth, all noises neutral. */
    private static Sample floor(int netherY, double selector, double netherrack, double wart, double soul, double gravel) {
        return new Sample(netherY, 1, 50, 3, -1.0, selector, netherrack, wart, soul, gravel);
    }

    private static Sample ceiling(double selector) {
        return new Sample(60, 50, 1, 3, -1.0, selector, 1.0, 0.0, -1.0, -1.0);
    }

    /** Deep inside solid rock: no rule applies. */
    private static Sample buried() {
        return new Sample(60, 30, 30, 3, 1.0, 1.0, 0.0, 2.0, 1.0, 1.0);
    }

    @Test
    void surfaceDepthMatchesVanillaFormula() {
        assertEquals(3, surfaceDepth(0.0, 0.0));
        assertEquals(5, surfaceDepth(1.0, 0.9));
        assertEquals(0, surfaceDepth(-1.0, 0.5));
    }

    @Test
    void basaltDeltasUseBasaltBlackstoneAndGravel() {
        assertEquals(Material.BASALT, apply(NetherBiome.BASALT_DELTAS, ceiling(-1.0)));
        assertEquals(Material.BASALT, apply(NetherBiome.BASALT_DELTAS, floor(40, 0.2, 1.0, 0.0, -1.0, -1.0)));
        assertEquals(Material.BLACKSTONE, apply(NetherBiome.BASALT_DELTAS, floor(40, -0.2, 1.0, 0.0, -1.0, -1.0)));
        Sample gravelBand = new Sample(31, 1, 50, 3, 0.5, 0.2, 1.0, 0.0, -1.0, -1.0);
        assertEquals(Material.GRAVEL, apply(NetherBiome.BASALT_DELTAS, gravelBand));
    }

    @Test
    void soulSandValleyUsesSoulSandAndSoulSoil() {
        assertEquals(Material.SOUL_SAND, apply(NetherBiome.SOUL_SAND_VALLEY, ceiling(0.3)));
        assertEquals(Material.SOUL_SOIL, apply(NetherBiome.SOUL_SAND_VALLEY, ceiling(-0.3)));
        assertEquals(Material.SOUL_SAND, apply(NetherBiome.SOUL_SAND_VALLEY, floor(40, 0.3, 1.0, 0.0, -1.0, -1.0)));
        assertEquals(Material.SOUL_SOIL, apply(NetherBiome.SOUL_SAND_VALLEY, floor(40, -0.3, 1.0, 0.0, -1.0, -1.0)));
    }

    @Test
    void forestsUseNyliumAndWartBlocksOnTheirFloorTops() {
        assertEquals(Material.CRIMSON_NYLIUM, apply(NetherBiome.CRIMSON_FOREST, floor(40, 0.0, 0.0, 0.0, -1.0, -1.0)));
        assertEquals(Material.NETHER_WART_BLOCK, apply(NetherBiome.CRIMSON_FOREST, floor(40, 0.0, 0.0, 1.5, -1.0, -1.0)));
        assertEquals(Material.WARPED_NYLIUM, apply(NetherBiome.WARPED_FOREST, floor(40, 0.0, 0.0, 0.0, -1.0, -1.0)));
        assertEquals(Material.WARPED_WART_BLOCK, apply(NetherBiome.WARPED_FOREST, floor(40, 0.0, 0.0, 1.5, -1.0, -1.0)));
        // High netherrack noise leaves bare netherrack, as in the vanilla forests.
        assertEquals(Material.NETHERRACK, apply(NetherBiome.CRIMSON_FOREST, floor(40, 0.0, 0.9, 0.0, -1.0, -1.0)));
        // Ceilings stay netherrack in the forests.
        assertEquals(Material.NETHERRACK, apply(NetherBiome.WARPED_FOREST, ceiling(0.3)));
    }

    @Test
    void netherWastesGetSoulSandAndGravelOnlyNearTheLavaSeaLevel() {
        Sample soulBand = new Sample(31, 1, 50, 3, -1.0, 0.0, 1.0, 0.0, 0.5, -1.0);
        assertEquals(Material.SOUL_SAND, apply(NetherBiome.NETHER_WASTES, soulBand));
        Sample gravelBand = new Sample(32, 1, 50, 3, -1.0, 0.0, 1.0, 0.0, -1.0, 0.5);
        assertEquals(Material.GRAVEL, apply(NetherBiome.NETHER_WASTES, gravelBand));
        assertEquals(Material.NETHERRACK, apply(NetherBiome.NETHER_WASTES, floor(80, 0.0, 1.0, 0.0, 0.5, 0.5)));
    }

    @Test
    void lowFloorsWithNoSurfaceDepthAreLavaHoles() {
        Sample hole = new Sample(20, 1, 50, 0, -1.0, 0.0, 1.0, 0.0, -1.0, -1.0);
        assertEquals(Material.LAVA_HOLE, apply(NetherBiome.NETHER_WASTES, hole));
        assertEquals(Material.LAVA_HOLE, apply(NetherBiome.CRIMSON_FOREST, hole));
    }

    @Test
    void buriedRockIsAlwaysNetherrack() {
        for (NetherBiome biome : NetherBiome.values()) {
            assertEquals(Material.NETHERRACK, apply(biome, buried()), biome.name());
        }
    }

    @Test
    void everyBiomeHasAtLeastOneCharacteristicBlock() {
        Set<Material> seen = EnumSet.noneOf(Material.class);
        for (NetherBiome biome : NetherBiome.values()) {
            for (double selector : new double[] {-0.5, 0.5}) {
                for (double wart : new double[] {0.0, 1.5}) {
                    seen.add(apply(biome, floor(40, selector, 0.0, wart, 0.5, 0.5)));
                    seen.add(apply(biome, ceiling(selector)));
                }
            }
            seen.add(apply(biome, new Sample(31, 1, 50, 3, 0.5, 0.0, 1.0, 0.0, 0.5, 0.5)));
        }
        for (Material expected : EnumSet.complementOf(EnumSet.of(Material.LAVA_HOLE))) {
            assertTrue(seen.contains(expected), expected.name());
        }
    }

    @Test
    void lowForestFloorsGetNyliumOnlyWithoutALavaSea() {
        Sample low = floor(12, 0.0, 0.0, 0.0, -1.0, -1.0);
        // Vanilla (and the band with native lava on): below Nether Y 31 is lava sea, so the floor stays netherrack.
        assertEquals(Material.NETHERRACK, apply(NetherBiome.CRIMSON_FOREST, low));
        assertEquals(Material.NETHERRACK, apply(NetherBiome.CRIMSON_FOREST, low, true));
        assertEquals(Material.NETHERRACK, apply(NetherBiome.WARPED_FOREST, low, true));
        // The band without a lava sea: nylium and wart blocks at any height, same noise conditions as vanilla.
        assertEquals(Material.CRIMSON_NYLIUM, apply(NetherBiome.CRIMSON_FOREST, low, false));
        assertEquals(Material.WARPED_NYLIUM, apply(NetherBiome.WARPED_FOREST, low, false));
        assertEquals(Material.NETHER_WART_BLOCK, apply(NetherBiome.CRIMSON_FOREST, floor(12, 0.0, 0.0, 1.5, -1.0, -1.0), false));
        assertEquals(Material.WARPED_WART_BLOCK, apply(NetherBiome.WARPED_FOREST, floor(12, 0.0, 0.0, 1.5, -1.0, -1.0), false));
        assertEquals(Material.NETHERRACK, apply(NetherBiome.CRIMSON_FOREST, floor(12, 0.0, 0.9, 0.0, -1.0, -1.0), false),
                "netherrack patches stay");
        // Other biomes and high floors are unchanged by the flag.
        for (NetherBiome biome : NetherBiome.values()) {
            Sample high = floor(40, 0.2, 0.0, 0.0, 0.5, 0.5);
            assertEquals(apply(biome, high, true), apply(biome, high, false), biome.name());
        }
        assertEquals(apply(NetherBiome.NETHER_WASTES, low, true), apply(NetherBiome.NETHER_WASTES, low, false));
        assertEquals(apply(NetherBiome.BASALT_DELTAS, low, true), apply(NetherBiome.BASALT_DELTAS, low, false));
        assertEquals(apply(NetherBiome.SOUL_SAND_VALLEY, low, true), apply(NetherBiome.SOUL_SAND_VALLEY, low, false));
    }
}
