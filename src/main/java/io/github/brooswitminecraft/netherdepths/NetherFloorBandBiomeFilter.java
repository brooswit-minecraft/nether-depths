package io.github.brooswitminecraft.netherdepths;

import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderSet;
import net.minecraft.core.RegistryCodecs;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementFilter;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;

/**
 * Placement filter {@code netherdepths:band_biome}: keeps a position only when the biome there is one of
 * {@code biomes}. Vanilla's {@code minecraft:biome} filter instead asks whether the biome's own feature list holds
 * the feature, which the overlay's band ore deposits ({@link NetherFloorBandOres}) are never part of. Reads the
 * biome the same way vanilla's filter does ({@code level.getBiome(pos)}); in the band pass that level is the
 * band-relative one, so the biome is the one at the real position.
 */
public final class NetherFloorBandBiomeFilter extends PlacementFilter {

    public static final MapCodec<NetherFloorBandBiomeFilter> CODEC = RecordCodecBuilder.mapCodec(instance -> instance
            .group(RegistryCodecs.homogeneousList(Registries.BIOME).fieldOf("biomes").forGetter(f -> f.biomes))
            .apply(instance, NetherFloorBandBiomeFilter::new));

    private final HolderSet<Biome> biomes;

    public NetherFloorBandBiomeFilter(HolderSet<Biome> biomes) {
        this.biomes = biomes;
    }

    @Override
    protected boolean shouldPlace(PlacementContext context, RandomSource random, BlockPos pos) {
        return biomes.contains(context.getLevel().getBiome(pos));
    }

    @Override
    public PlacementModifierType<?> type() {
        return ModPlacementModifiers.BAND_BIOME.get();
    }
}
