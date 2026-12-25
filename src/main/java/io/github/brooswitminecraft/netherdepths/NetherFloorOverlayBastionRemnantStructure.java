package io.github.brooswitminecraft.netherdepths;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.heightproviders.HeightProvider;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.pools.DimensionPadding;
import net.minecraft.world.level.levelgen.structure.pools.StructureTemplatePool;
import net.minecraft.world.level.levelgen.structure.pools.alias.PoolAliasBinding;
import net.minecraft.world.level.levelgen.structure.structures.JigsawStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.LiquidSettings;

/**
 * A bastion remnant for the FreeTerraForged-compatible Overworld overlay ({@link NetherFloorOverlayRegistry}),
 * kept apart from the preset's {@link NetherFloorBastionRemnantStructure}, which is unchanged.
 *
 * <p>The layout is vanilla's own: this structure decodes the same fields vanilla's jigsaw structure does
 * (the data uses vanilla's {@code minecraft:bastion/starts} pool, size and reach) and builds an unmodified
 * vanilla {@link JigsawStructure} from them, so the pieces, their processors, loot chests and piglins are
 * vanilla's. The overlay then moves the whole bastion vertically, by the same rules as the overlay fortress
 * ({@link NetherFloorOverlayFortressFit}): its whole footprint and start piece must remain rooted in the band at
 * one height and keep clear of preserved Deep Dark, or the bastion does not start. The start's own overlay
 * biome must be one of the Nether biomes that carry bastions.
 *
 * <p>Only in an Overworld the overlay is registered for: never in the real Nether, never without the
 * overlay, never in the preset's own Overworld. Its structure set keeps out of the overlay fortress set's
 * placements. Every check reads noise only; no chunk is loaded.
 */
public final class NetherFloorOverlayBastionRemnantStructure extends Structure implements NetherFloorOverlayStructure {

    public static final MapCodec<NetherFloorOverlayBastionRemnantStructure> CODEC = RecordCodecBuilder.<NetherFloorOverlayBastionRemnantStructure>mapCodec(
                    instance -> instance.group(
                                    settingsCodec(instance),
                                    StructureTemplatePool.CODEC.fieldOf("start_pool").forGetter(s -> s.startPool),
                                    ResourceLocation.CODEC.optionalFieldOf("start_jigsaw_name").forGetter(s -> s.startJigsawName),
                                    Codec.intRange(0, 20).fieldOf("size").forGetter(s -> s.maxDepth),
                                    HeightProvider.CODEC.fieldOf("start_height").forGetter(s -> s.startHeight),
                                    Codec.BOOL.fieldOf("use_expansion_hack").forGetter(s -> s.useExpansionHack),
                                    Heightmap.Types.CODEC.optionalFieldOf("project_start_to_heightmap").forGetter(s -> s.projectStartToHeightmap),
                                    Codec.intRange(1, 128).fieldOf("max_distance_from_center").forGetter(s -> s.maxDistanceFromCenter),
                                    Codec.list(PoolAliasBinding.CODEC).optionalFieldOf("pool_aliases", List.of()).forGetter(s -> s.poolAliases),
                                    DimensionPadding.CODEC
                                            .optionalFieldOf("dimension_padding", JigsawStructure.DEFAULT_DIMENSION_PADDING)
                                            .forGetter(s -> s.dimensionPadding),
                                    LiquidSettings.CODEC
                                            .optionalFieldOf("liquid_settings", JigsawStructure.DEFAULT_LIQUID_SETTINGS)
                                            .forGetter(s -> s.liquidSettings))
                            .apply(instance, NetherFloorOverlayBastionRemnantStructure::new))
            .validate(NetherFloorOverlayBastionRemnantStructure::verifyRange);

    public static final ResourceKey<Structure> KEY = ResourceKey.create(Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "nether_floor_overlay_bastion_remnant"));

    private static final AtomicLong CONSIDERED = new AtomicLong();
    private static final AtomicLong NO_LAYOUT = new AtomicLong();
    private static final AtomicLong REJECTED_BAND = new AtomicLong();
    private static final AtomicLong REJECTED_BIOME = new AtomicLong();
    private static final AtomicLong REJECTED_DEEP_DARK = new AtomicLong();
    private static final AtomicLong ACCEPTED = new AtomicLong();

    private final Holder<StructureTemplatePool> startPool;
    private final Optional<ResourceLocation> startJigsawName;
    private final int maxDepth;
    private final HeightProvider startHeight;
    private final boolean useExpansionHack;
    private final Optional<Heightmap.Types> projectStartToHeightmap;
    private final int maxDistanceFromCenter;
    private final List<PoolAliasBinding> poolAliases;
    private final DimensionPadding dimensionPadding;
    private final LiquidSettings liquidSettings;
    private final JigsawStructure delegate;

    public NetherFloorOverlayBastionRemnantStructure(
            Structure.StructureSettings settings,
            Holder<StructureTemplatePool> startPool,
            Optional<ResourceLocation> startJigsawName,
            int maxDepth,
            HeightProvider startHeight,
            boolean useExpansionHack,
            Optional<Heightmap.Types> projectStartToHeightmap,
            int maxDistanceFromCenter,
            List<PoolAliasBinding> poolAliases,
            DimensionPadding dimensionPadding,
            LiquidSettings liquidSettings) {
        super(settings);
        this.startPool = startPool;
        this.startJigsawName = startJigsawName;
        this.maxDepth = maxDepth;
        this.startHeight = startHeight;
        this.useExpansionHack = useExpansionHack;
        this.projectStartToHeightmap = projectStartToHeightmap;
        this.maxDistanceFromCenter = maxDistanceFromCenter;
        this.poolAliases = poolAliases;
        this.dimensionPadding = dimensionPadding;
        this.liquidSettings = liquidSettings;
        this.delegate = new JigsawStructure(
                settings, startPool, startJigsawName, maxDepth, startHeight, useExpansionHack,
                projectStartToHeightmap, maxDistanceFromCenter, poolAliases, dimensionPadding, liquidSettings);
    }

    private static DataResult<NetherFloorOverlayBastionRemnantStructure> verifyRange(NetherFloorOverlayBastionRemnantStructure structure) {
        int adaptationMargin = switch (structure.terrainAdaptation()) {
            case NONE -> 0;
            case BURY, BEARD_THIN, BEARD_BOX, ENCAPSULATE -> 12;
        };
        return structure.maxDistanceFromCenter + adaptationMargin > 128
                ? DataResult.error(() -> "Structure size including terrain adaptation must not exceed 128")
                : DataResult.success(structure);
    }

    /** Start attempts since the server started, for the read-only check. */
    public static String startCounts() {
        return "considered " + CONSIDERED.get() + ", started " + ACCEPTED.get()
                + ", rejected: no layout " + NO_LAYOUT.get()
                + ", did not fit the band " + REJECTED_BAND.get()
                + ", start not in a bastion biome " + REJECTED_BIOME.get()
                + ", near Deep Dark " + REJECTED_DEEP_DARK.get();
    }

    @Override
    public boolean readsFinalTerrain() {
        // Bastion pieces are templates that never read the terrain they are placed in (the data turns off
        // waterlogging, which would read it, and the real Nether has no water to waterlog with anyway).
        return false;
    }

    @Override
    public Optional<Structure.GenerationStub> findValidGenerationPoint(Structure.GenerationContext context) {
        // Vanilla's check samples the Overworld biome source at the stub; the overlay biome check below replaces it.
        return findGenerationPoint(context);
    }

    @Override
    public Optional<Structure.GenerationStub> findGenerationPoint(Structure.GenerationContext context) {
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(context.chunkGenerator());
        if (entry == null || !NetherFloorOverlayConfig.bastionRemnant()) {
            return Optional.empty();
        }
        CONSIDERED.incrementAndGet();
        Optional<Structure.GenerationStub> vanilla = delegate.findGenerationPoint(context);
        if (vanilla.isEmpty()) {
            NO_LAYOUT.incrementAndGet();
            return Optional.empty();
        }
        StructurePiecesBuilder builder = vanilla.get().getPiecesBuilder();
        // build() wraps the builder's list without clearing it, and its pieces are the builder's own objects.
        List<StructurePiece> pieces = builder.build().pieces();
        if (pieces.isEmpty()) {
            NO_LAYOUT.incrementAndGet();
            return Optional.empty();
        }
        List<NetherFloorOverlayFortressFit.Box> boxes = NetherFloorOverlayFortressStructure.boxesOf(pieces);

        RandomState randomState = context.randomState();
        int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(context.heightAccessor().getMinBuildHeight());
        BiomeSource biomeSource = context.biomeSource();
        Climate.Sampler sampler = randomState.sampler();
        BlockPos stub = vanilla.get().position();
        // A first look at the start column, at the band's first carved row, rejects most non-bastion biomes
        // before any seam is sampled; the start's own biome is checked again once its height is known.
        Holder<Biome> roughBiome = NetherFloorOverlayBiomes.resolve(biomeSource, entry,
                QuartPos.fromBlock(stub.getX()), QuartPos.fromBlock(firstCarvedY), QuartPos.fromBlock(stub.getZ()), sampler);
        if (!roughBiome.is(BiomeTags.HAS_BASTION_REMNANT)) {
            REJECTED_BIOME.incrementAndGet();
            return Optional.empty();
        }

        NetherFloorOverlayFortressFit.CarveTops tops = NetherFloorOverlayFortressFit.CarveTops.over(boxes,
                (x, z) -> NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()));
        int highestBase = NetherFloorOverlayFortressFit.highestRootedBase(boxes, boxes.getFirst(), tops, firstCarvedY,
                context.heightAccessor().getMaxBuildHeight());
        if (highestBase < firstCarvedY) {
            REJECTED_BAND.incrementAndGet();
            return Optional.empty();
        }
        int base = firstCarvedY + context.random().nextInt(highestBase - firstCarvedY + 1);
        int dy = base - NetherFloorOverlayFortressFit.baseOf(boxes);
        builder.offsetPiecesVertically(dy);
        List<NetherFloorOverlayFortressFit.Box> placed = NetherFloorOverlayFortressStructure.boxesOf(builder.build().pieces());

        BlockPos start = stub.offset(0, dy, 0);
        Holder<Biome> startBiome = NetherFloorOverlayBiomes.resolve(biomeSource, entry,
                QuartPos.fromBlock(start.getX()), QuartPos.fromBlock(placed.getFirst().minY()),
                QuartPos.fromBlock(start.getZ()), sampler);
        if (!startBiome.is(BiomeTags.HAS_BASTION_REMNANT)) {
            REJECTED_BIOME.incrementAndGet();
            return Optional.empty();
        }
        if (!NetherFloorOverlayFortressFit.avoidsDeepDark(placed, firstCarvedY, NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS,
                (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler)))) {
            REJECTED_DEEP_DARK.incrementAndGet();
            return Optional.empty();
        }
        ACCEPTED.incrementAndGet();
        return Optional.of(new Structure.GenerationStub(start, Either.right(builder)));
    }

    @Override
    public StructureType<?> type() {
        return ModStructureTypes.NETHER_FLOOR_OVERLAY_BASTION_REMNANT.get();
    }
}
