package io.github.brooswitminecraft.netherdepths;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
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
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.NetherFossilPieces;

/**
 * A Nether fossil for the FreeTerraForged-compatible Overworld overlay ({@link NetherFloorOverlayRegistry}),
 * kept apart from the preset's {@link NetherFloorNetherFossilStructure}, which is unchanged.
 *
 * <p>Placement follows vanilla's {@code NetherFossilStructure} in Nether coordinates mapped into the band
 * (band Y = band lower edge + Nether Y): a random column in the chunk, a random start height between Nether
 * Y 32 and 125, then down to the first air block sitting on solid ground above the Nether's sea level. The
 * ground is the overlay's own pure Nether terrain, read from the Nether density the carve uses, since the band's
 * upper rows are not carved yet when structures are placed. The pieces are vanilla's {@link NetherFossilPieces}.
 *
 * <p>It starts only where the floor and every block of the fossil lie in the band rows the carve fills with
 * pure Nether terrain ({@link NetherFloorOverlayStructureFit#everyInsideUnblended}), clear of preserved Deep
 * Dark, in an overlay biome that carries Nether fossils (soul sand valley in vanilla). The start height is held
 * below that region's top at the chosen column, so a fossil never floats on terrain that the carve will change.
 * Only in an Overworld the overlay is registered for; never in the real Nether or the preset's world. Every
 * check reads noise only; no chunk is loaded.
 */
public final class NetherFloorOverlayNetherFossilStructure extends Structure implements NetherFloorOverlayStructure {

    public static final MapCodec<NetherFloorOverlayNetherFossilStructure> CODEC =
            simpleCodec(NetherFloorOverlayNetherFossilStructure::new);

    public static final ResourceKey<Structure> KEY = ResourceKey.create(Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "nether_floor_overlay_nether_fossil"));

    private static final AtomicLong CONSIDERED = new AtomicLong();
    private static final AtomicLong NO_FLOOR = new AtomicLong();
    private static final AtomicLong REJECTED_BIOME = new AtomicLong();
    private static final AtomicLong REJECTED_BAND = new AtomicLong();
    private static final AtomicLong REJECTED_DEEP_DARK = new AtomicLong();
    private static final AtomicLong ACCEPTED = new AtomicLong();

    public NetherFloorOverlayNetherFossilStructure(Structure.StructureSettings settings) {
        super(settings);
    }

    /** Start attempts since the server started, for the read-only check. */
    public static String startCounts() {
        return "considered " + CONSIDERED.get() + ", started " + ACCEPTED.get()
                + ", rejected: no floor in the band " + NO_FLOOR.get()
                + ", not in a fossil biome " + REJECTED_BIOME.get()
                + ", fossil outside the unblended band " + REJECTED_BAND.get()
                + ", near Deep Dark " + REJECTED_DEEP_DARK.get();
    }

    @Override
    public boolean readsFinalTerrain() {
        // Fossil templates never read terrain; the floor search above reads the Nether density directly.
        return false;
    }

    @Override
    public Optional<Structure.GenerationStub> findValidGenerationPoint(Structure.GenerationContext context) {
        return findGenerationPoint(context);
    }

    @Override
    public Optional<Structure.GenerationStub> findGenerationPoint(Structure.GenerationContext context) {
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(context.chunkGenerator());
        if (entry == null || !NetherFloorOverlayConfig.netherFossil()) {
            return Optional.empty();
        }
        CONSIDERED.incrementAndGet();
        WorldgenRandom random = context.random();
        ChunkPos chunkPos = context.chunkPos();
        int x = chunkPos.getMinBlockX() + random.nextInt(16);
        int z = chunkPos.getMinBlockZ() + random.nextInt(16);
        int netherStart = Mth.randomBetweenInclusive(random,
                NetherFloorOverlayStructureFit.FOSSIL_MIN_NETHER_Y, NetherFloorOverlayStructureFit.FOSSIL_MAX_NETHER_Y);

        RandomState randomState = context.randomState();
        double lowerY = entry.bounds().lowerY();
        int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(context.heightAccessor().getMinBuildHeight());
        // The raw seam bounds the carve top from above, so this keeps the walk below the blend taper cheaply;
        // the exact rule is checked on the fossil's box below.
        int rawSeamFloor = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()));
        int start = Math.min(NetherFloorOverlayStructureFit.bandY(netherStart, lowerY),
                rawSeamFloor - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS - 1);
        int lowest = Math.max(NetherFloorOverlayStructureFit.bandY(NetherFloorOverlayStructureFit.NETHER_SEA_LEVEL, lowerY),
                firstCarvedY - 1);
        NetherFloorProfiledDensity density = NetherFloorProfiledDensity.of(entry);
        int floor = NetherFloorOverlayStructureFit.fossilFloor(x, z, start, lowest, (bx, by, bz) ->
                NetherFloorOverlayTerrain.netherDensityAt(density, bx, by, bz, lowerY) > NetherFloorOverlayTerrain.SOLID_THRESHOLD);
        if (floor == Integer.MIN_VALUE) {
            NO_FLOOR.incrementAndGet();
            return Optional.empty();
        }
        BlockPos pos = new BlockPos(x, floor, z);

        BiomeSource biomeSource = context.biomeSource();
        Climate.Sampler sampler = randomState.sampler();
        Holder<Biome> biome = NetherFloorOverlayBiomes.resolve(biomeSource, entry,
                QuartPos.fromBlock(x), QuartPos.fromBlock(floor), QuartPos.fromBlock(z), sampler);
        if (!biome.is(BiomeTags.HAS_NETHER_FOSSIL)) {
            REJECTED_BIOME.incrementAndGet();
            return Optional.empty();
        }

        StructurePiecesBuilder builder = new StructurePiecesBuilder();
        NetherFossilPieces.addPieces(context.structureTemplateManager(), builder, random, pos);
        List<NetherFloorOverlayFortressFit.Box> boxes = NetherFloorOverlayFortressStructure.boxesOf(builder.build().pieces());
        if (boxes.isEmpty()) {
            REJECTED_BAND.incrementAndGet();
            return Optional.empty();
        }
        NetherFloorOverlayFortressFit.CarveTops tops = NetherFloorOverlayFortressFit.CarveTops.over(boxes,
                (sx, sz) -> NetherFloorOverworldPreset.seamHeight(randomState, sx, sz, entry.bounds()));
        if (boxes.stream().anyMatch(box -> !NetherFloorOverlayStructureFit.rootedTemplate(box, tops, firstCarvedY,
                floor, context.heightAccessor().getMaxBuildHeight()))) {
            REJECTED_BAND.incrementAndGet();
            return Optional.empty();
        }
        if (!NetherFloorOverlayFortressFit.avoidsDeepDark(boxes, firstCarvedY, NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS,
                (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler)))) {
            REJECTED_DEEP_DARK.incrementAndGet();
            return Optional.empty();
        }
        ACCEPTED.incrementAndGet();
        return Optional.of(new Structure.GenerationStub(pos, Either.right(builder)));
    }

    @Override
    public StructureType<?> type() {
        return ModStructureTypes.NETHER_FLOOR_OVERLAY_NETHER_FOSSIL.get();
    }
}
