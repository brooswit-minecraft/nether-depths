package io.github.brooswitminecraft.netherdepths;

import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterList;
import net.minecraft.world.level.levelgen.DensityFunction;

import java.util.stream.Stream;

/**
 * Height-aware {@link BiomeSource} for the opt-in {@code nether_floor_overworld}
 * preset's {@code minecraft:overworld} dimension entry (MINECRAFT-606,
 * superseding MINECRAFT-605's ad hoc mob/glowstone handlers): at/above the
 * Y=0 seam it returns the exact same biomes a real vanilla Overworld would
 * (delegating to vanilla's own {@code minecraft:overworld}
 * {@link MultiNoiseBiomeSourceParameterList}); below it, it returns real
 * vanilla Nether biomes (delegating to vanilla's own {@code minecraft:nether}
 * parameter list) instead of a hand-authored "Nether-flavored" catalog.
 *
 * <p>Both parameter lists are resolved once, at decode time, from the real
 * registry entries named in the preset's own JSON ({@code overworld_preset}
 * / {@code nether_preset}, normally {@code minecraft:overworld} /
 * {@code minecraft:nether}) -- the same {@link MultiNoiseBiomeSourceParameterList#CODEC}
 * vanilla's own {@code minecraft:multi_noise} biome source uses for its
 * {@code preset} field, so this is ordinary, supported vanilla
 * datapack/registry machinery, not a private copy of vanilla's biome data.
 *
 * <p><b>Climate sampling below the seam -- MINECRAFT-609, superseding
 * MINECRAFT-606's "first, simplest thing" (John's original comment
 * 57364):</b> below the seam, this class now classifies against a real,
 * seed-correct, vanilla-Nether-native {@link Climate.Sampler}
 * ({@link NetherFloorNetherClimate#nativeOrFallback}) built from vanilla's
 * own {@code minecraft:nether} {@code NoiseGeneratorSettings} and the real
 * world seed, instead of reusing the caller's Overworld-inherited sampler
 * against Nether's parameter points. MINECRAFT-606 originally shipped the
 * latter, simpler approach as a deliberate first attempt; it was
 * empirically shown (see {@code docs/overworld-nether-floor-biomes.md}'s
 * "Climate sampling below the seam" section) to produce real but
 * seed/area-dependent biome variety, sometimes degenerating to
 * {@code nether_wastes} alone -- exactly the symptom John reported from a
 * real Zippy preview, which is what this slice fixes. At/above the seam,
 * sampling is completely unchanged: the caller's own inherited sampler
 * against {@code overworldPreset}, same as before.
 * {@code docs/overworld-nether-climate-sampling.md} records this slice's
 * own real evidence.
 *
 * <p><b>MINECRAFT-608 -- tracking the contoured seam, not a flat Y=0
 * line:</b> height-aware selection now switches at this column's local
 * seam height ({@link NetherFloorOverworldPreset#seamHeight}), the same
 * {@code minecraft:overworld/continents}-driven contour
 * {@code nether_floor_overworld.json}'s {@code final_density} gate uses,
 * sampled here directly off the {@link Climate.Sampler}'s own
 * {@code continentalness} density function (the exact density
 * {@code RandomState} builds from that JSON's {@code "continents"} router
 * entry) so biome selection tracks the same contour the terrain shape
 * does instead of splitting at an independent flat line. Per the
 * superseding Jira direction, a gradual/blended transition right at that
 * boundary is explicitly acceptable (not required to be pixel-perfect),
 * so no special-cased blend logic is implemented here -- vanilla's own
 * biome blending (already active in both parameter lists) is left to do
 * its usual job across the seam.
 *
 * <p><b>MINECRAFT-612 -- configurable bounds:</b> {@link #isBelowSeam}
 * reads {@link NetherFloorBoundaryConfig#currentBounds()} and passes it
 * explicitly into {@link NetherFloorOverworldPreset#isBelowSeamGivenContinentalness},
 * so biome selection tracks the same configured lower/upper Y bounds the
 * terrain gate ({@link NetherFloorSeamGateDensityFunction}) and every
 * other seam-relative check in this mod now do, instead of a fixed
 * amplitude around Y=0.
 *
 * <p><b>MINECRAFT-632 -- generic generator support:</b> {@link #getNoiseBiome}
 * is never handed the active dimension or its {@code minY} directly (only
 * coordinates and a {@code Climate.Sampler} -- see
 * {@link NetherFloorNetherClimate}'s class Javadoc for the same limitation
 * affecting climate sampling), so this class now carries its own
 * {@link #minY} field, decoded from this biome source's own JSON entry
 * (mirroring the active dimension's own {@code noise.min_y}, the same
 * "mirrors the JSON" convention {@link NetherFloorBoundaryConfig#WORLD_MIN_Y}
 * already uses). It defaults to {@link NetherFloorOverworldPreset#DEFAULT_LOWER_Y}
 * (-64) so the existing preset's own {@code nether_floor_overworld.json}
 * entry, which never set this field, decodes identically to before --
 * zero behavior change. {@link #isBelowSeam} passes {@link #minY} and
 * {@link #depth} into {@link NetherFloorOverworldPreset#bandBoundsFor},
 * which resolves to the exact same {@link NetherFloorBoundaryConfig#currentBounds()}
 * this class used unconditionally pre-632 whenever {@code minY} is -64 and
 * {@code depth} is the default 64, and to the generalized
 * {@code [minY, minY + depth)} band otherwise -- e.g. for a generic
 * dimension at a different floor, or a non-default band thickness.
 * {@link NetherFloorOverworldPreset#minYMatchesLevel} is the single
 * source-of-truth reconciliation this field needs against the active
 * level's own real {@code getMinBuildHeight()} -- see
 * {@link NetherFloorNetherClimate#prime} (the one real call site that has
 * both this biome source instance and the real {@code ServerLevel} at
 * once) for where that check actually runs against production data.
 *
 * <p><b>MINECRAFT-632 review (comment 58105) -- the delegate side is now a
 * genuine, arbitrary {@link BiomeSource}, not hardcoded to
 * {@link MultiNoiseBiomeSourceParameterList}:</b> {@link #overworldPreset}
 * decodes via {@link BiomeSource#CODEC} -- the exact same registry-dispatch
 * codec vanilla's own {@code minecraft:noise} generator type uses for ITS
 * {@code biome_source} field -- so the "above the seam" side can be wired
 * to literally any registered {@link BiomeSource} implementation (vanilla's
 * own {@code minecraft:multi_noise}/{@code minecraft:the_end}/{@code
 * minecraft:fixed}, or a third party's own registered biome source type),
 * not only vanilla's named Overworld/Nether multi-noise presets. Above the
 * seam, {@link #getNoiseBiome} now delegates to that {@code BiomeSource}'s
 * own {@code getNoiseBiome} wholesale (letting it do its own climate
 * sampling however it wants) instead of reaching into a
 * {@code MultiNoiseBiomeSourceParameterList}'s parameters directly -- this
 * is what actually fixes the composability gap: a server operator can now
 * point {@code overworld_preset} at an arbitrary already-selected generator's
 * own biome source entry (see {@code docs/overworld-generic-generator-support.md}),
 * not just at a hand-picked vanilla preset name. The {@code nether_preset}
 * side stays a {@link MultiNoiseBiomeSourceParameterList} -- below the seam
 * this class still wants direct {@code Climate.ParameterList} access (to
 * classify against the real Nether-native sampler built by
 * {@link NetherFloorNetherClimate}), and the reviewer's complaint was
 * specifically about composing with an arbitrary REAL-WORLD biome source
 * above the seam, not about the Nether side.
 */
public final class NetherFloorBiomeSource extends BiomeSource {

    public static final MapCodec<NetherFloorBiomeSource> CODEC = RecordCodecBuilder.mapCodec(
            instance -> instance.group(
                            BiomeSource.CODEC.fieldOf("overworld_preset")
                                    .forGetter(source -> source.overworldPreset),
                            MultiNoiseBiomeSourceParameterList.CODEC.fieldOf("nether_preset")
                                    .forGetter(source -> source.netherPreset),
                            com.mojang.serialization.Codec.INT
                                    .optionalFieldOf("min_y", (int) NetherFloorOverworldPreset.DEFAULT_LOWER_Y)
                                    .forGetter(source -> source.minY),
                            com.mojang.serialization.Codec.DOUBLE
                                    .optionalFieldOf("depth", NetherFloorOverworldPreset.DEFAULT_DEPTH)
                                    .forGetter(source -> source.depth))
                    .apply(instance, NetherFloorBiomeSource::new));

    private final BiomeSource overworldPreset;
    private final Holder<MultiNoiseBiomeSourceParameterList> netherPreset;
    private final int minY;
    private final double depth;

    public NetherFloorBiomeSource(
            BiomeSource overworldPreset,
            Holder<MultiNoiseBiomeSourceParameterList> netherPreset) {
        this(overworldPreset, netherPreset, (int) NetherFloorOverworldPreset.DEFAULT_LOWER_Y, NetherFloorOverworldPreset.DEFAULT_DEPTH);
    }

    public NetherFloorBiomeSource(
            BiomeSource overworldPreset,
            Holder<MultiNoiseBiomeSourceParameterList> netherPreset,
            int minY) {
        this(overworldPreset, netherPreset, minY, NetherFloorOverworldPreset.DEFAULT_DEPTH);
    }

    public NetherFloorBiomeSource(
            BiomeSource overworldPreset,
            Holder<MultiNoiseBiomeSourceParameterList> netherPreset,
            int minY,
            double depth) {
        this.overworldPreset = overworldPreset;
        this.netherPreset = netherPreset;
        this.minY = minY;
        this.depth = depth;
    }

    /** This biome source's own decoded {@code min_y} -- see class Javadoc on reconciling this against a real level's {@code getMinBuildHeight()}. */
    public int minY() {
        return minY;
    }

    /** This biome source's own decoded band {@code depth} (default 64). */
    public double depth() {
        return depth;
    }

    @Override
    protected MapCodec<? extends BiomeSource> codec() {
        return CODEC;
    }

    @Override
    protected Stream<Holder<Biome>> collectPossibleBiomes() {
        return Stream.concat(
                overworldPreset.possibleBiomes().stream(),
                netherPreset.value().parameters().values().stream().map(Pair::getSecond));
    }

    /**
     * True at a quart-space (x, y, z) strictly below this column's local
     * seam height, read off the sampler's own {@code continentalness}
     * density function -- see class Javadoc. {@code sampler} is the exact
     * {@link Climate.Sampler} the caller already built from this preset's
     * own {@code noise_router}, so this is the same seed-aware contour
     * {@code nether_floor_overworld.json}'s {@code final_density} uses, not
     * an independently-seeded approximation of it.
     */
    public static boolean isBelowSeam(Climate.Sampler sampler, int quartX, int quartY, int quartZ, int minY, double depth) {
        int blockX = QuartPos.toBlock(quartX);
        int blockZ = QuartPos.toBlock(quartZ);
        double continentalness = sampler.continentalness()
                .compute(new DensityFunction.SinglePointContext(blockX, 0, blockZ));
        NetherFloorOverworldPreset.Bounds bounds = NetherFloorOverworldPreset.bandBoundsFor(minY, depth);
        return NetherFloorOverworldPreset.isBelowSeamGivenContinentalness(continentalness, quartY, bounds.lowerY(), bounds.upperY());
    }

    @Override
    public Holder<Biome> getNoiseBiome(int x, int y, int z, Climate.Sampler sampler) {
        // MINECRAFT-632 review (CHANGES_REQUESTED 58135, point 2): a disabled instance
        // (min_y mismatch -- see NetherFloorNetherClimate#validateMinY) never applies the
        // below-seam branch at all, rather than applying a divergent seam.
        boolean belowSeam = !NetherFloorNetherClimate.isDisabled(this) && isBelowSeam(sampler, x, y, z, minY, depth);
        if (!belowSeam) {
            // MINECRAFT-632 (comment 58105): delegate wholesale to the arbitrary
            // configured BiomeSource above the seam -- it does its own climate
            // sampling however it wants, exactly as if it were installed directly.
            return overworldPreset.getNoiseBiome(x, y, z, sampler);
        }
        Climate.Sampler samplingSampler = NetherFloorNetherClimate.nativeOrFallback(this, true, sampler);
        Climate.TargetPoint point = samplingSampler.sample(x, y, z);
        return netherPreset.value().parameters().findValue(point);
    }
}
