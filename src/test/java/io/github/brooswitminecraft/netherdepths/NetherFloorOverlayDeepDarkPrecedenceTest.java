package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.Holder;
import net.minecraft.core.HolderOwner;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-632, review 58147 (CHANGES_REQUESTED @ 3d4430c): "below the
 * seam, {@code NetherFloorOverlayBiomes.resolve} always returns a Nether
 * biome and {@code NetherFloorOverlayTerrain.applyOverlay} overwrites
 * every block; neither preserves the selected source's Deep Dark result/
 * terrain as required." This is a "no-boot" check of the fix -- plain
 * JUnit, no {@code @GameTest}, no server, no full registry/modlauncher
 * bootstrap -- exercising {@link NetherFloorOverlayBiomes#isDeepDark},
 * {@link NetherFloorOverlayBiomes#selectBelowSeamBiome} and
 * {@link NetherFloorOverlayTerrain#shouldPreserveOriginal} directly,
 * the same way {@link NetherFloorSeamArithmeticTest} exercises pure seam
 * arithmetic with directly injected values instead of a real seed/level.
 *
 * <p><b>Why a real {@code Holder<Biome>} is reachable here without any
 * registry bootstrap</b> (unlike {@code NetherFloorBiomeSource}'s static
 * {@code CODEC} field, which {@code NetherFloorSeamArithmeticTest}'s own
 * class Javadoc documents as transitively triggering
 * {@code BuiltInRegistries}/{@code FeatureFlags} static init): {@code Biomes}
 * is a plain holder of {@code ResourceKey<Biome>} constants built with
 * nothing but {@code ResourceKey.create(Registries.BIOME, ...)} -- no
 * registry lookup, no {@code Bootstrap} call. {@code ResourceKey.create}
 * globally interns its result (same {@code (registryName, location)} pair
 * always yields the same singleton instance, confirmed from this
 * project's own decompiled {@code ResourceKey} source), and
 * {@code Holder.Reference.createStandAlone(owner, key)} builds a real,
 * fully-functional {@code Holder.Reference} from nothing but that key --
 * no bound value, no registry access -- whose {@code is(ResourceKey)}
 * compares the interned key by identity. So a stand-alone reference built
 * here with {@code Biomes.DEEP_DARK} is indistinguishable, for every check
 * this fix performs, from the real registry-backed holder
 * {@code chunk.getNoiseBiome}/a real {@code BiomeResolver} would actually
 * return in production. (Deliberately NOT using {@code Holder.direct(...)}
 * for this: {@code Holder.Direct#is(ResourceKey)} always returns
 * {@code false} by construction -- confirmed from the same decompiled
 * source -- so it could never exercise this check at all.)
 *
 * <p><b>What this does NOT cover</b> (needs the real engine): whether a
 * real, booted {@code ServerLevel}'s operator-selected biome source ever
 * actually places Deep Dark below this mod's configured band in
 * practice, and the full {@code applyOverlay}/{@code resolve} integration
 * against a real {@code ChunkAccess}/{@code RandomState}/seeded
 * {@code DensityFunction} (already out of reach for this suite's other
 * tests covering those same methods' non-Deep-Dark behaviour, per
 * {@code NetherFloorOverlayTerrain}'s own class Javadoc on
 * {@code blockStateAt}). This only confirms the Deep-Dark-precedence
 * decision itself is correct once a biome holder is already known.
 */
class NetherFloorOverlayDeepDarkPrecedenceTest {

    private static final HolderOwner<Biome> OWNER = new HolderOwner<>() {
    };

    private static Holder<Biome> standAloneHolder(net.minecraft.resources.ResourceKey<Biome> key) {
        return Holder.Reference.createStandAlone(OWNER, key);
    }

    @Test
    void isDeepDarkRecognizesDeepDarkAndRejectsOtherBiomes() {
        assertTrue(NetherFloorOverlayBiomes.isDeepDark(standAloneHolder(Biomes.DEEP_DARK)));
        assertFalse(NetherFloorOverlayBiomes.isDeepDark(standAloneHolder(Biomes.PLAINS)));
        assertFalse(NetherFloorOverlayBiomes.isDeepDark(standAloneHolder(Biomes.NETHER_WASTES)));
    }

    @Test
    void selectBelowSeamBiomePreservesDeepDarkInsteadOfSubstitutingNether() {
        Holder<Biome> deepDark = standAloneHolder(Biomes.DEEP_DARK);
        Holder<Biome> netherWastes = standAloneHolder(Biomes.NETHER_WASTES);

        Holder<Biome> result = NetherFloorOverlayBiomes.selectBelowSeamBiome(deepDark, netherWastes);

        assertSame(deepDark, result, "Deep Dark must take precedence over the Nether overlay's own biome");
    }

    @Test
    void selectBelowSeamBiomeFallsThroughToNetherBiomeWhenOriginalIsNotDeepDark() {
        Holder<Biome> lushCaves = standAloneHolder(Biomes.LUSH_CAVES);
        Holder<Biome> netherWastes = standAloneHolder(Biomes.NETHER_WASTES);

        Holder<Biome> result = NetherFloorOverlayBiomes.selectBelowSeamBiome(lushCaves, netherWastes);

        assertSame(netherWastes, result, "non-Deep-Dark columns must keep today's Nether-overlay behavior");
    }

    @Test
    void terrainPreservesTheOriginalBlockWhenTheColumnIsDeepDark() {
        // shouldPreserveOriginal==true is exactly the signal applyOverlay
        // uses to skip chunk.setBlockState for this position -- leaving
        // whatever real fill vanilla's own generator already placed there,
        // instead of overwriting it with Netherrack/air.
        assertTrue(NetherFloorOverlayTerrain.shouldPreserveOriginal(standAloneHolder(Biomes.DEEP_DARK)));
    }

    @Test
    void terrainOverwritesAsBeforeWhenTheColumnIsNotDeepDark() {
        assertFalse(NetherFloorOverlayTerrain.shouldPreserveOriginal(standAloneHolder(Biomes.NETHER_WASTES)));
        assertFalse(NetherFloorOverlayTerrain.shouldPreserveOriginal(standAloneHolder(Biomes.PLAINS)));
    }
}
