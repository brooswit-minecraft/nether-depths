package io.github.brooswitminecraft.netherdepths;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.Util;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.RuinedPortalPiece;
import net.minecraft.world.level.levelgen.structure.structures.RuinedPortalStructure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

/**
 * A Nether-style ruined portal for the FreeTerraForged-compatible Overworld overlay
 * ({@link NetherFloorOverlayRegistry}), kept apart from the preset's {@link NetherFloorRuinedPortalNetherStructure},
 * which is unchanged.
 *
 * <p>A port of vanilla {@link RuinedPortalStructure}'s {@code in_nether} path, with vanilla's setup data (air
 * pocket half the time, no moss, vines or cold, blackstone replacing stone), template list and 5% giant
 * portals, rotation, mirror and pivot, and vanilla's own {@link RuinedPortalPiece}, so the obsidian, crying
 * obsidian, gold, magma, netherrack spread, drips and the ruined portal loot chest are vanilla's. Heights are
 * vanilla's Nether heights mapped into the band (band Y = band lower edge + Nether Y): a random start, then down
 * until three of the template's four corner columns stand on solid ground. The ground is the overlay's own pure
 * Nether terrain, read from the Nether density the carve uses, since the band's upper rows are not carved yet
 * when structures are placed; while the piece places itself it reads that same final terrain
 * ({@link NetherFloorOverlayFinalTerrain}).
 *
 * <p>It starts only where every block the piece can write (its template box, the netherrack it spreads around
 * its centre and the drips below, {@link NetherFloorOverlayStructureFit#ruinedPortalWriteBox}) lies in the band
 * rows the carve fills with pure Nether terrain, clear of preserved Deep Dark, in an overlay biome that carries
 * Nether ruined portals. Only in an Overworld the overlay is registered for; never in the real Nether or the
 * preset's world. Every check reads noise only; no chunk is loaded.
 */
public final class NetherFloorOverlayRuinedPortalStructure extends Structure implements NetherFloorOverlayStructure {

    /** Vanilla RuinedPortalStructure's templates, which it keeps private. */
    private static final String[] PORTALS = {
        "ruined_portal/portal_1", "ruined_portal/portal_2", "ruined_portal/portal_3", "ruined_portal/portal_4",
        "ruined_portal/portal_5", "ruined_portal/portal_6", "ruined_portal/portal_7", "ruined_portal/portal_8",
        "ruined_portal/portal_9", "ruined_portal/portal_10"
    };
    private static final String[] GIANT_PORTALS = {
        "ruined_portal/giant_portal_1", "ruined_portal/giant_portal_2", "ruined_portal/giant_portal_3"
    };
    private static final float PROBABILITY_OF_GIANT_PORTAL = 0.05F;

    public static final MapCodec<NetherFloorOverlayRuinedPortalStructure> CODEC = RecordCodecBuilder.<NetherFloorOverlayRuinedPortalStructure>mapCodec(
                    instance -> instance.group(
                                    settingsCodec(instance),
                                    ExtraCodecs.nonEmptyList(RuinedPortalStructure.Setup.CODEC.listOf()).fieldOf("setups").forGetter(s -> s.setups))
                            .apply(instance, NetherFloorOverlayRuinedPortalStructure::new))
            .validate(NetherFloorOverlayRuinedPortalStructure::onlyInNether);

    public static final ResourceKey<Structure> KEY = ResourceKey.create(Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "nether_floor_overlay_ruined_portal"));

    private static final AtomicLong CONSIDERED = new AtomicLong();
    private static final AtomicLong REJECTED_BIOME = new AtomicLong();
    private static final AtomicLong REJECTED_BAND = new AtomicLong();
    private static final AtomicLong REJECTED_NO_GROUND = new AtomicLong();
    private static final AtomicLong REJECTED_DEEP_DARK = new AtomicLong();
    private static final AtomicLong ACCEPTED = new AtomicLong();

    private final List<RuinedPortalStructure.Setup> setups;

    public NetherFloorOverlayRuinedPortalStructure(Structure.StructureSettings settings, List<RuinedPortalStructure.Setup> setups) {
        super(settings);
        this.setups = setups;
    }

    private static DataResult<NetherFloorOverlayRuinedPortalStructure> onlyInNether(NetherFloorOverlayRuinedPortalStructure structure) {
        for (RuinedPortalStructure.Setup setup : structure.setups) {
            if (setup.placement() != RuinedPortalPiece.VerticalPlacement.IN_NETHER) {
                return DataResult.error(() -> "Overlay ruined portal setups must use placement in_nether");
            }
        }
        return DataResult.success(structure);
    }

    /** Start attempts since the server started, for the read-only check. */
    public static String startCounts() {
        return "considered " + CONSIDERED.get() + ", started " + ACCEPTED.get()
                + ", rejected: not in a Nether ruined portal biome " + REJECTED_BIOME.get()
                + ", no row with three solid corners " + REJECTED_NO_GROUND.get()
                + ", writes outside the unblended band " + REJECTED_BAND.get()
                + ", near Deep Dark " + REJECTED_DEEP_DARK.get();
    }

    @Override
    public Optional<Structure.GenerationStub> findValidGenerationPoint(Structure.GenerationContext context) {
        return findGenerationPoint(context);
    }

    @Override
    public Optional<Structure.GenerationStub> findGenerationPoint(Structure.GenerationContext context) {
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(context.chunkGenerator());
        if (entry == null || !NetherFloorOverlayConfig.ruinedPortal()) {
            return Optional.empty();
        }
        CONSIDERED.incrementAndGet();
        WorldgenRandom random = context.random();
        RuinedPortalStructure.Setup setup = pickSetup(random);
        RuinedPortalPiece.Properties properties = new RuinedPortalPiece.Properties();
        properties.airPocket = sample(random, setup.airPocketProbability());
        properties.mossiness = setup.mossiness();
        properties.overgrown = setup.overgrown();
        properties.vines = setup.vines();
        properties.replaceWithBlackstone = setup.replaceWithBlackstone();
        ResourceLocation location = random.nextFloat() < PROBABILITY_OF_GIANT_PORTAL
                ? ResourceLocation.withDefaultNamespace(GIANT_PORTALS[random.nextInt(GIANT_PORTALS.length)])
                : ResourceLocation.withDefaultNamespace(PORTALS[random.nextInt(PORTALS.length)]);
        StructureTemplate template = context.structureTemplateManager().getOrCreate(location);
        Rotation rotation = Util.getRandom(Rotation.values(), random);
        Mirror mirror = random.nextFloat() < 0.5F ? Mirror.NONE : Mirror.FRONT_BACK;
        BlockPos pivot = new BlockPos(template.getSize().getX() / 2, 0, template.getSize().getZ() / 2);
        BlockPos origin = context.chunkPos().getWorldPosition();
        BoundingBox templateBox = template.getBoundingBox(origin, rotation, pivot, mirror);

        // Vanilla's in_nether start height, in Nether Y.
        int netherStart;
        if (properties.airPocket) {
            netherStart = Mth.randomBetweenInclusive(random, 32, 100);
        } else if (random.nextFloat() < 0.5F) {
            netherStart = Mth.randomBetweenInclusive(random, 27, 29);
        } else {
            netherStart = Mth.randomBetweenInclusive(random, 29, 100);
        }
        int[][] corners = {
            {templateBox.minX(), templateBox.minZ()}, {templateBox.maxX(), templateBox.minZ()},
            {templateBox.minX(), templateBox.maxZ()}, {templateBox.maxX(), templateBox.maxZ()}
        };
        RandomState randomState = context.randomState();
        double lowerY = entry.bounds().lowerY();
        int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(context.heightAccessor().getMinBuildHeight());
        // The raw seam bounds the carve top from above, so this keeps the portal below the blend taper cheaply;
        // the exact rule is checked on everything the piece can write, below.
        int rawSeamFloor = Integer.MAX_VALUE;
        for (int[] corner : corners) {
            rawSeamFloor = Math.min(rawSeamFloor,
                    (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, corner[0], corner[1], entry.bounds())));
        }
        int start = Math.min(NetherFloorOverlayStructureFit.bandY(netherStart, lowerY),
                rawSeamFloor - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS - 1);
        int lowest = Math.max(NetherFloorOverlayStructureFit.bandY(NetherFloorOverlayStructureFit.RUINED_PORTAL_MIN_Y_INDEX, lowerY),
                firstCarvedY + NetherFloorOverlayStructureFit.RUINED_PORTAL_WRITES_BELOW);
        NetherFloorProfiledDensity density = NetherFloorProfiledDensity.of(entry);
        int y = NetherFloorOverlayStructureFit.ruinedPortalY(corners, start, lowest, (bx, by, bz) ->
                NetherFloorOverlayTerrain.netherDensityAt(density, bx, by, bz, lowerY) > NetherFloorOverlayTerrain.SOLID_THRESHOLD);
        if (y == Integer.MIN_VALUE) {
            // No ground contact anywhere in the searched rows: no portal, rather than vanilla's lowest-row fallback.
            REJECTED_NO_GROUND.incrementAndGet();
            return Optional.empty();
        }
        BlockPos pos = new BlockPos(origin.getX(), y, origin.getZ());

        BiomeSource biomeSource = context.biomeSource();
        Climate.Sampler sampler = randomState.sampler();
        Holder<Biome> biome = NetherFloorOverlayBiomes.resolve(biomeSource, entry,
                QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(pos.getY()), QuartPos.fromBlock(pos.getZ()), sampler);
        if (!biome.is(BiomeTags.HAS_RUINED_PORTAL_NETHER)) {
            REJECTED_BIOME.incrementAndGet();
            return Optional.empty();
        }

        RuinedPortalPiece piece = new RuinedPortalPiece(context.structureTemplateManager(), pos,
                RuinedPortalPiece.VerticalPlacement.IN_NETHER, properties, location, template, rotation, mirror, pivot);
        NetherFloorOverlayFortressFit.Box writes = NetherFloorOverlayStructureFit.ruinedPortalWriteBox(
                NetherFloorOverlayFortressStructure.boxOf(piece.getBoundingBox()));
        List<NetherFloorOverlayFortressFit.Box> boxes = List.of(writes);
        NetherFloorOverlayFortressFit.CarveTops tops = NetherFloorOverlayFortressFit.CarveTops.over(boxes,
                (sx, sz) -> NetherFloorOverworldPreset.seamHeight(randomState, sx, sz, entry.bounds()));
        if (!NetherFloorOverlayStructureFit.rootedTemplate(writes, tops, firstCarvedY, y,
                context.heightAccessor().getMaxBuildHeight())) {
            REJECTED_BAND.incrementAndGet();
            return Optional.empty();
        }
        if (!NetherFloorOverlayFortressFit.avoidsDeepDark(boxes, firstCarvedY, NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS,
                (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler)))) {
            REJECTED_DEEP_DARK.incrementAndGet();
            return Optional.empty();
        }
        StructurePiecesBuilder builder = new StructurePiecesBuilder();
        builder.addPiece(piece);
        ACCEPTED.incrementAndGet();
        return Optional.of(new Structure.GenerationStub(pos, Either.right(builder)));
    }

    private RuinedPortalStructure.Setup pickSetup(WorldgenRandom random) {
        if (setups.size() == 1) {
            return setups.get(0);
        }
        float total = 0.0F;
        for (RuinedPortalStructure.Setup setup : setups) {
            total += setup.weight();
        }
        float pick = random.nextFloat();
        for (RuinedPortalStructure.Setup setup : setups) {
            pick -= setup.weight() / total;
            if (pick < 0.0F) {
                return setup;
            }
        }
        return setups.get(setups.size() - 1);
    }

    private static boolean sample(WorldgenRandom random, float probability) {
        if (probability == 0.0F) {
            return false;
        }
        return probability == 1.0F || random.nextFloat() < probability;
    }

    @Override
    public StructureType<?> type() {
        return ModStructureTypes.NETHER_FLOOR_OVERLAY_RUINED_PORTAL.get();
    }
}
