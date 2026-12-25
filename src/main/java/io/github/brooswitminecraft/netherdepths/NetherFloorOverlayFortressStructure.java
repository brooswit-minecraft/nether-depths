package io.github.brooswitminecraft.netherdepths;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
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
 *   <li>the fortress footprint and its start piece's floor must be rooted in the carved band; upper pieces
 *       may span above it within the world's build height, and keep clear of preserved Deep Dark ({@link NetherFloorOverlayFortressFit}); a fortress
 *       where any piece fails does not start;</li>
 *   <li>the start piece's own overlay biome must be one of the Nether biomes that carry fortresses.</li>
 * </ul>
 * Vanilla's generation-point biome check samples the generator's own (Overworld) biome source, which never
 * holds Nether biomes under the overlay, so this structure replaces it with the overlay biome check above.
 * Its {@code biomes} field lists the Overworld biomes only so the structure set survives the generator's
 * possible-biome filter. Every check reads noise only; no chunk is loaded.
 *
 * <p>Every fortress that starts carries exactly one complete portal frame, chosen by
 * {@link NetherFloorOverlayFortressPortal} from a seed the fortress draws from its own random after its pieces are
 * placed (so the pieces are exactly as before) and added to the start as a {@link NetherFloorOverlayPortalFramePiece}.
 * The fortress base is capped so the guaranteed alcove fits below Y 0; a fortress where no frame fits does not start.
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
    private static final AtomicLong REJECTED_PORTAL = new AtomicLong();
    private static final AtomicLong PORTAL_LANDING = new AtomicLong();
    private static final AtomicLong PORTAL_LANDING_NO_ROUTE = new AtomicLong();
    private static final AtomicLong PORTAL_ALCOVE = new AtomicLong();
    private static final AtomicLong PORTAL_LIT = new AtomicLong();
    private static final AtomicLong ACCEPTED = new AtomicLong();

    public NetherFloorOverlayFortressStructure(Structure.StructureSettings settings) {
        super(settings);
    }

    /** Start attempts since the server started, for the read-only check. */
    public static String startCounts() {
        return "considered " + CONSIDERED.get() + ", started " + ACCEPTED.get()
                + ", rejected: did not fit the band " + REJECTED_BAND.get()
                + ", start not in a fortress biome " + REJECTED_BIOME.get()
                + ", near Deep Dark " + REJECTED_DEEP_DARK.get()
                + ", no room for its portal frame below Y 0 " + REJECTED_PORTAL.get()
                + "; portal frames: on a landing outside " + PORTAL_LANDING.get() + ", in a crossing alcove "
                + PORTAL_ALCOVE.get() + ", lit " + PORTAL_LIT.get()
                + "; landings that fitted but had no walkable route from the fortress " + PORTAL_LANDING_NO_ROUTE.get();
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
        int highestBase = NetherFloorOverlayFortressFit.highestRootedBase(boxes, boxOf(startPiece.getBoundingBox()), tops, firstCarvedY,
                context.heightAccessor().getMaxBuildHeight());
        if (highestBase < firstCarvedY) {
            REJECTED_BAND.incrementAndGet();
            return Optional.empty();
        }
        boolean portal = NetherFloorOverlayConfig.fortressPortal();
        if (portal) {
            int startAboveBase = startPiece.getBoundingBox().minY() - NetherFloorOverlayFortressFit.baseOf(boxes);
            highestBase = Math.min(highestBase, NetherFloorOverlayFortressPortal.highestBaseForAlcove(startAboveBase));
            if (highestBase < firstCarvedY) {
                REJECTED_PORTAL.incrementAndGet();
                return Optional.empty();
            }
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
                QuartPos.fromBlock(center.getX()), QuartPos.fromBlock(startPiece.getBoundingBox().minY()),
                QuartPos.fromBlock(center.getZ()), sampler);
        if (!startBiome.is(BiomeTags.HAS_NETHER_FORTRESS)) {
            REJECTED_BIOME.incrementAndGet();
            return Optional.empty();
        }
        if (!NetherFloorOverlayFortressFit.avoidsDeepDark(placed, firstCarvedY, NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS,
                (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler)))) {
            REJECTED_DEEP_DARK.incrementAndGet();
            return Optional.empty();
        }
        if (portal) {
            Optional<NetherFloorOverlayFortressPortal.Choice> frame = choosePortal(entry, randomState, biomeSource,
                    context.heightAccessor().getMinBuildHeight(), placed, boxOf(startPiece.getBoundingBox()), random.nextLong());
            if (frame.isEmpty()) {
                REJECTED_PORTAL.incrementAndGet();
                return Optional.empty();
            }
            NetherFloorOverlayFortressPortal.Choice choice = frame.get();
            builder.addPiece(new NetherFloorOverlayPortalFramePiece(choice.layout(), choice.lit(), choice.kind()));
            (choice.kind() == NetherFloorOverlayFortressPortal.Kind.LANDING ? PORTAL_LANDING : PORTAL_ALCOVE).incrementAndGet();
            PORTAL_LANDING_NO_ROUTE.addAndGet(choice.landingsWithoutRoute());
            if (choice.lit()) {
                PORTAL_LIT.incrementAndGet();
            }
        }
        ACCEPTED.incrementAndGet();
        return Optional.of(new Structure.GenerationStub(center, Either.right(builder)));
    }

    /**
     * The fortress's portal frame ({@link NetherFloorOverlayFortressPortal#choose}) for its placed piece boxes
     * {@code placed} and start piece box {@code start}, from {@code portalSeed}: a landing place passes the
     * stand-alone site rule ({@link NetherFloorOverlayPortalFrameStructure#siteAt}) within the walkway window and
     * has a walkable route from the start crossing's walkway ({@link NetherFloorOverlayFortressRoute}) over the
     * band's terrain as {@link #routeTerrain} reads it; an alcove passes when its every write is below Y 0, at or
     * above the band's first carved row and clear of Deep Dark. Lit when the seed's roll falls under the fortress lit
     * chance and lit portals are on. Reads noise only.
     */
    public static Optional<NetherFloorOverlayFortressPortal.Choice> choosePortal(NetherFloorOverlayRegistry.Entry entry,
            RandomState randomState, BiomeSource biomeSource, int minBuildHeight, List<NetherFloorOverlayFortressFit.Box> placed,
            NetherFloorOverlayFortressFit.Box start, long portalSeed) {
        int firstCarvedY = firstCarvedY(minBuildHeight);
        Climate.Sampler sampler = randomState.sampler();
        NetherFloorOverlayFortressFit.DeepDarkCells deepDark =
                (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler));
        double litChance = NetherFloorOverlayConfig.litPortal() ? NetherFloorOverlayConfig.fortressPortalLitChance() : 0.0;
        // Built once per fortress, only when a landing's site passes; its answers are shared by every route search.
        NetherFloorOverlayFortressRoute.Terrain[] terrain = new NetherFloorOverlayFortressRoute.Terrain[1];
        return NetherFloorOverlayFortressPortal.choose(placed, start, portalSeed, litChance,
                (probe, fromY, downToY) -> NetherFloorOverlayPortalFrameStructure.siteAt(entry, randomState, biomeSource,
                                minBuildHeight, probe, fromY, downToY, null)
                        .map(layout -> OptionalInt.of(layout.y()))
                        .orElse(OptionalInt.empty()),
                (landing, lit) -> {
                    if (terrain[0] == null) {
                        terrain[0] = routeTerrain(entry, randomState, biomeSource, minBuildHeight, routeArea(placed),
                                NetherFloorOverlayConfig.nativeLava());
                    }
                    return NetherFloorOverlayFortressRoute.find(placed, start, landing, lit, terrain[0])
                            .map(route -> OptionalInt.of(route.steps()))
                            .orElse(OptionalInt.empty());
                },
                layout -> layout.belowPortalLimit() && layout.writeBox().minY() >= firstCarvedY
                        && NetherFloorOverlayFortressFit.avoidsDeepDark(List.of(layout.writeBox()), firstCarvedY,
                                NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS, deepDark));
    }

    /** The columns a route search can look at: the fortress's whole box, out past its farthest landing's search margin. */
    public static NetherFloorOverlayFortressFit.Box routeArea(List<NetherFloorOverlayFortressFit.Box> placed) {
        NetherFloorOverlayFortressFit.Box all = NetherFloorOverlayFortressPortal.union(placed);
        int reach = NetherFloorOverlayFortressPortal.LANDING_GAP + NetherFloorOverlayPortalFrameFit.WRITE_ACROSS
                + NetherFloorOverlayPortalFrameFit.WRITE_ALONG + NetherFloorOverlayFortressRoute.SEARCH_MARGIN + 1;
        return new NetherFloorOverlayFortressFit.Box(all.minX() - reach, all.minY(), all.minZ() - reach,
                all.maxX() + reach, all.maxY(), all.maxZ() + reach);
    }

    /**
     * The band's terrain for a fortress's route search ({@link NetherFloorOverlayFortressRoute.Terrain}), over the
     * columns of {@code area}, from noise only, each block computed at most once:
     * <ul>
     *   <li>outside {@code area}'s columns, below the band's first carved row, or at or above a column's unblended
     *       top (where the carve may blend toward the original terrain): {@code BLOCKED}, not known;</li>
     *   <li>within reach of the Deep Dark blend (any Deep Dark quart cell within
     *       {@link NetherFloorBoundarySmoothing#DEEP_DARK_BLUR_CELLS} plus one cells on every axis): {@code BLOCKED};</li>
     *   <li>where the pure Nether terrain is solid: {@code SOLID};</li>
     *   <li>open below the band's lava sea level ({@link NetherFloorNativeLava#seaTopY}) while {@code lavaSea} (native
     *       lava on, so the sea fills it): {@code BLOCKED};</li>
     *   <li>otherwise {@code AIR}. With native lava off nothing fills the band's open blocks when it is carved.</li>
     * </ul>
     * The setting is read when the fortress starts, like every other overlay setting the start depends on; a world
     * that turns native lava on later fills the sea only in chunks generated afterwards.
     * Blocks that later passes add (native band features such as basalt columns or lava pools from features, surface
     * blocks) are not known here; surface blocks stay solid floors.
     */
    public static NetherFloorOverlayFortressRoute.Terrain routeTerrain(NetherFloorOverlayRegistry.Entry entry,
            RandomState randomState, BiomeSource biomeSource, int minBuildHeight, NetherFloorOverlayFortressFit.Box area,
            boolean lavaSea) {
        int firstCarvedY = firstCarvedY(minBuildHeight);
        int seaTop = NetherFloorNativeLava.seaTopY(entry);
        double lowerY = entry.bounds().lowerY();
        NetherFloorProfiledDensity density = NetherFloorProfiledDensity.of(entry);
        NetherFloorOverlayFortressFit.CarveTops tops = NetherFloorOverlayFortressFit.CarveTops.over(
                area.minX(), area.minZ(), area.maxX(), area.maxZ(),
                (x, z) -> NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()));
        Climate.Sampler sampler = randomState.sampler();
        int reach = NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS + 1;
        Map<Long, Boolean> deepDarkCells = new HashMap<>();
        Map<Long, Boolean> nearDeepDark = new HashMap<>();
        Map<Long, NetherFloorOverlayFortressRoute.Cell> cells = new HashMap<>();
        return (x, y, z) -> {
            if (x < area.minX() || x > area.maxX() || z < area.minZ() || z > area.maxZ() || y < firstCarvedY
                    || y >= NetherFloorOverlayStructureFit.unblendedTop(tops, x, z)) {
                return NetherFloorOverlayFortressRoute.Cell.BLOCKED;
            }
            return cells.computeIfAbsent(NetherFloorOverlayFortressRoute.key(x, y, z), k -> {
                int qx = QuartPos.fromBlock(x);
                int qy = QuartPos.fromBlock(y);
                int qz = QuartPos.fromBlock(z);
                boolean near = nearDeepDark.computeIfAbsent(NetherFloorOverlayFortressRoute.key(qx, qy, qz), q -> {
                    for (int dx = -reach; dx <= reach; dx++) {
                        for (int dz = -reach; dz <= reach; dz++) {
                            for (int dy = -reach; dy <= reach; dy++) {
                                int cx = qx + dx;
                                int cy = qy + dy;
                                int cz = qz + dz;
                                if (deepDarkCells.computeIfAbsent(NetherFloorOverlayFortressRoute.key(cx, cy, cz),
                                        c -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(cx, cy, cz, sampler)))) {
                                    return true;
                                }
                            }
                        }
                    }
                    return false;
                });
                if (near) {
                    return NetherFloorOverlayFortressRoute.Cell.BLOCKED;
                }
                if (NetherFloorOverlayTerrain.netherDensityAt(density, x, y, z, lowerY) > NetherFloorOverlayTerrain.SOLID_THRESHOLD) {
                    return NetherFloorOverlayFortressRoute.Cell.SOLID;
                }
                return lavaSea && y < seaTop ? NetherFloorOverlayFortressRoute.Cell.BLOCKED : NetherFloorOverlayFortressRoute.Cell.AIR;
            });
        };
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
