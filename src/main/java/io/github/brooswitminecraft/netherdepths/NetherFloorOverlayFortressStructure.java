package io.github.brooswitminecraft.netherdepths;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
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
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;
import net.minecraft.world.level.levelgen.structure.structures.NetherFortressPieces;

/**
 * A Nether fortress for the FreeTerraForged-compatible Overworld overlay ({@link NetherFloorOverlayRegistry}),
 * kept apart from the preset's {@link NetherFloorFortressStructure}, which is unchanged.
 *
 * <p>The pieces are vanilla's own {@link NetherFortressPieces}, unmodified, so the castle's nether wart
 * garden, its chests with the vanilla fortress loot, and the blaze spawner on the throne come with it, and
 * this structure's {@code spawn_overrides} give the vanilla fortress mobs (blazes included) inside its pieces.
 *
 * <p>Where it may start:
 * <ul>
 *   <li>only in an Overworld the overlay is registered for, never in the real Nether, never in an Overworld
 *       without the overlay, and never in the preset's own Overworld;</li>
 *   <li>every piece must fit the carved band across its whole footprint, at one height for the whole
 *       fortress, and keep clear of preserved Deep Dark ({@link NetherFloorOverlayFortressFit}); a fortress
 *       where any piece fails does not start;</li>
 *   <li>the start piece's own overlay biome must be one of the Nether biomes that carry fortresses.</li>
 * </ul>
 * Vanilla's generation-point biome check samples the generator's own (Overworld) biome source, which never
 * holds Nether biomes under the overlay, so this structure replaces it with the overlay biome check above.
 * Its {@code biomes} field lists the Overworld biomes only so the structure set survives the generator's
 * possible-biome filter. Every check reads noise only; no chunk is loaded.
 */
public final class NetherFloorOverlayFortressStructure extends Structure implements NetherFloorOverlayStructure {

    public static final MapCodec<NetherFloorOverlayFortressStructure> CODEC =
            simpleCodec(NetherFloorOverlayFortressStructure::new);

    public static final ResourceKey<Structure> KEY = ResourceKey.create(Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "nether_floor_overlay_fortress"));

    private static final AtomicLong CONSIDERED = new AtomicLong();
    private static final AtomicLong REJECTED_BAND = new AtomicLong();
    private static final AtomicLong REJECTED_BIOME = new AtomicLong();
    private static final AtomicLong REJECTED_DEEP_DARK = new AtomicLong();
    private static final AtomicLong ACCEPTED = new AtomicLong();

    public NetherFloorOverlayFortressStructure(Structure.StructureSettings settings) {
        super(settings);
    }

    /** Start attempts since the server started, for the read-only check. */
    public static String startCounts() {
        return "considered " + CONSIDERED.get() + ", started " + ACCEPTED.get()
                + ", rejected: did not fit the band " + REJECTED_BAND.get()
                + ", start not in a fortress biome " + REJECTED_BIOME.get()
                + ", near Deep Dark " + REJECTED_DEEP_DARK.get();
    }

    /**
     * The overlay entry this fortress may use with {@code generator}, or {@code null}: only the overlay's own
     * registration (Overworld, vanilla's exact generator class, opted in) and never the preset's settings.
     */
    public static NetherFloorOverlayRegistry.Entry activeEntry(ChunkGenerator generator) {
        if (!(generator instanceof NoiseBasedChunkGenerator noise)
                || noise.stable(NetherFloorOverworldPreset.SETTINGS_KEY)) {
            return null;
        }
        return NetherFloorOverlayRegistry.activeFor(generator);
    }

    /** The band's first carved row for a dimension whose lowest block is {@code minBuildHeight}. */
    public static int firstCarvedY(int minBuildHeight) {
        return NetherFloorBoundarySmoothing.firstCarvedY(minBuildHeight, NetherFloorOverlayTerrain.firstOverlayY(minBuildHeight));
    }

    @Override
    public Optional<Structure.GenerationStub> findValidGenerationPoint(Structure.GenerationContext context) {
        // Vanilla's check samples the Overworld biome source at the stub; the overlay biome check in
        // findGenerationPoint replaces it.
        return findGenerationPoint(context);
    }

    @Override
    public Optional<Structure.GenerationStub> findGenerationPoint(Structure.GenerationContext context) {
        NetherFloorOverlayRegistry.Entry entry = activeEntry(context.chunkGenerator());
        if (entry == null || !NetherFloorOverlayConfig.fortress()) {
            return Optional.empty();
        }
        CONSIDERED.incrementAndGet();
        RandomSource random = context.random();
        ChunkPos chunkPos = context.chunkPos();
        StructurePiecesBuilder builder = new StructurePiecesBuilder();
        NetherFortressPieces.StartPiece startPiece = new NetherFortressPieces.StartPiece(
                random, chunkPos.getBlockX(2), chunkPos.getBlockZ(2));
        builder.addPiece(startPiece);
        startPiece.addChildren(startPiece, builder, random);
        List<StructurePiece> pendingChildren = startPiece.pendingChildren;
        while (!pendingChildren.isEmpty()) {
            StructurePiece piece = pendingChildren.remove(random.nextInt(pendingChildren.size()));
            piece.addChildren(startPiece, builder, random);
        }
        List<StructurePiece> pieces = builder.build().pieces();
        List<NetherFloorOverlayFortressFit.Box> boxes = boxesOf(pieces);

        RandomState randomState = context.randomState();
        int firstCarvedY = firstCarvedY(context.heightAccessor().getMinBuildHeight());
        NetherFloorOverlayFortressFit.CarveTops tops = NetherFloorOverlayFortressFit.CarveTops.over(boxes,
                (x, z) -> NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()));
        int highestBase = NetherFloorOverlayFortressFit.highestBase(boxes, tops, firstCarvedY);
        if (highestBase < firstCarvedY) {
            REJECTED_BAND.incrementAndGet();
            return Optional.empty();
        }
        int base = firstCarvedY + random.nextInt(highestBase - firstCarvedY + 1);
        int dy = base - NetherFloorOverlayFortressFit.baseOf(boxes);
        for (StructurePiece piece : pieces) {
            piece.move(0, dy, 0);
        }
        List<NetherFloorOverlayFortressFit.Box> placed = boxesOf(pieces);

        BiomeSource biomeSource = context.biomeSource();
        Climate.Sampler sampler = randomState.sampler();
        BlockPos center = startPiece.getBoundingBox().getCenter();
        Holder<Biome> startBiome = NetherFloorOverlayBiomes.resolve(biomeSource, entry,
                QuartPos.fromBlock(center.getX()), QuartPos.fromBlock(center.getY()), QuartPos.fromBlock(center.getZ()), sampler);
        if (!startBiome.is(BiomeTags.HAS_NETHER_FORTRESS)) {
            REJECTED_BIOME.incrementAndGet();
            return Optional.empty();
        }
        if (!NetherFloorOverlayFortressFit.avoidsDeepDark(placed, firstCarvedY, NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS,
                (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler)))) {
            REJECTED_DEEP_DARK.incrementAndGet();
            return Optional.empty();
        }
        ACCEPTED.incrementAndGet();
        return Optional.of(new Structure.GenerationStub(center, Either.right(builder)));
    }

    /** The pieces' bounding boxes as fit boxes. */
    public static List<NetherFloorOverlayFortressFit.Box> boxesOf(List<StructurePiece> pieces) {
        List<NetherFloorOverlayFortressFit.Box> boxes = new ArrayList<>(pieces.size());
        for (StructurePiece piece : pieces) {
            boxes.add(boxOf(piece.getBoundingBox()));
        }
        return boxes;
    }

    public static NetherFloorOverlayFortressFit.Box boxOf(BoundingBox box) {
        return new NetherFloorOverlayFortressFit.Box(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
    }

    @Override
    public StructureType<?> type() {
        return ModStructureTypes.NETHER_FLOOR_OVERLAY_FORTRESS.get();
    }
}
