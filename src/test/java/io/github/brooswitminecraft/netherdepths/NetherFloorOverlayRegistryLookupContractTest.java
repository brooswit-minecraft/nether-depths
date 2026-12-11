package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * MINECRAFT-632 review (self-review kickback on de052d7): a fast, no-boot
 * registry-lookup contract proving {@link NetherFloorOverlayRegistry}'s
 * own quartz-feature key genuinely targets real vanilla Nether quartz ore
 * -- {@code minecraft:ore_quartz_nether} -- not some other resource
 * location. {@code ResourceKey.create} triggers no registry/{@code
 * Bootstrap} static init (same boot-free construction already used
 * throughout this suite, e.g. {@code NetherFloorOverlayRegistry}'s own
 * {@code NETHER_PARAMETER_LIST} constant, or {@code Biomes.DEEP_DARK}'s
 * equality check in {@code NetherFloorOverlayDeepDarkPrecedenceTest}), so
 * this needs no engine/loader bootstrap at all.
 *
 * <p><b>What this does NOT cover</b> (needs the real engine): whether that
 * key actually resolves to a real {@code Holder<PlacedFeature>} from a
 * real {@code RegistryAccess} at {@code NetherFloorOverlayRegistry#prime}
 * time, and whether the resolved feature's own placement behaves as
 * documented -- both remain Tayne's Zippy verification. {@code
 * NetherFloorOverlayFeaturesIntegrationPathTest} separately covers that
 * {@link NetherFloorOverlayFeatures#placeBelowBandFeatures} invokes
 * whatever {@code Holder<PlacedFeature>} the Entry it is given actually
 * carries, exactly once; this test covers only that the KEY used to
 * populate that Entry at {@code prime} time is the genuine one.
 */
class NetherFloorOverlayRegistryLookupContractTest {

    @Test
    void quartzFeatureKeyTargetsTheRealVanillaOreQuartzNetherResource() {
        ResourceKey<PlacedFeature> expected =
                ResourceKey.create(Registries.PLACED_FEATURE, ResourceLocation.withDefaultNamespace("ore_quartz_nether"));

        assertEquals(expected, NetherFloorOverlayRegistry.ORE_QUARTZ_NETHER);
        assertEquals("minecraft:ore_quartz_nether", NetherFloorOverlayRegistry.ORE_QUARTZ_NETHER.location().toString());
    }
}
