package io.github.brooswitminecraft.netherdepths;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.MapCodec;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;

/**
 * The Nether Spire: a huge tapering landmark of blackstone, basalt and magma for the Overworld Nether-floor
 * overlay, rooted on the carved band's floor and rising through the Overworld rock and out of the ground to
 * {@code min(surface + 100, build height - 1)}. Crossing the natural surface is this structure's explicit
 * exception: every other overlay feature stays in the band.
 *
 * <p>Where it may start (all checks read noise only, so no chunk is loaded):
 * <ul>
 *   <li>only in an Overworld the overlay is registered for (the overlay fortress's gate: never the real
 *       Nether, never an Overworld without the overlay, never the preset's world), with
 *       {@code netherFloorOverlaySpire} on;</li>
 *   <li>only at its region's one candidate chunk, when the region's roll passes
 *       ({@link NetherFloorSpirePlacement}); the site is the centre of that chunk;</li>
 *   <li>the natural surface there (the generator's own {@code WORLD_SURFACE_WG} height) is at least
 *       {@value #MIN_OVERWORLD_ROWS} rows above the band's top, so there is Overworld to rise through;</li>
 *   <li>at least {@value #MIN_EMERGENCE} rows of spire stand above the highest natural surface sampled around
 *       its footprint, after the height cap;</li>
 *   <li>every column of the root's footprint is carved at least {@value #MIN_BAND_ROWS} rows above the band's
 *       first carved row, so the root really sits in the band (the root is that first carved row, worked out
 *       from the dimension's own min Y);</li>
 *   <li>no quart cell from the band's first carved row up to the surface, under or within the Deep Dark blend
 *       radius of the spire's underground part, is Deep Dark;</li>
 *   <li>the dungeon tower's surface entrance fits ({@link NetherFloorSpireTower}): a side with ground just
 *       outside the shell, its corridor not near Deep Dark. The side dungeons are optional: a dungeon near Deep
 *       Dark is dropped, and a tower with no dungeon at all is still built.</li>
 * </ul>
 * A site that fails any check gives no spire in that region; the region is never tried again elsewhere. The
 * body is continuous from the root to the top by construction ({@link NetherFloorSpireShape}). Other
 * structures are not known yet when the start is made, so the one check that needs them, whether any of
 * their piece boxes touches the spire's protected boxes (the stair core and the entrance corridor), runs before the first write ({@link NetherFloorSpirePiece#coreConflict});
 * a spire that fails it writes nothing in any chunk, though its start still exists for {@code /locate}.
 */
public final class NetherFloorSpireStructure extends Structure {

    public static final MapCodec<NetherFloorSpireStructure> CODEC = simpleCodec(NetherFloorSpireStructure::new);

    public static final ResourceKey<Structure> KEY = ResourceKey.create(Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "nether_floor_overlay_spire"));

    /** Rows of Overworld the natural surface must have above the band's top. */
    public static final int MIN_OVERWORLD_ROWS = 8;
    /** Rows of spire that must stand above the highest natural surface around its footprint. */
    public static final int MIN_EMERGENCE = 32;
    /** Rows every root column must be carved above the band's first carved row. */
    public static final int MIN_BAND_ROWS = 16;

    /** Why a candidate site has no spire. */
    public enum Rejection {
        SURFACE_TOO_LOW("the natural surface is not far enough above the band"),
        NO_ROOM_ABOVE_SURFACE("too little room above the surface under the build-height cap"),
        BAND_NOT_CARVED("the band is not carved deep enough under the root"),
        DEEP_DARK("Deep Dark under or beside the underground part"),
        NO_ENTRANCE("no side has ground just outside the shell for a climbable surface entrance");

        private final String description;

        Rejection(String description) {
            this.description = description;
        }

        public String description() {
            return description;
        }
    }

    /** A valid site: the spire's shape plus the numbers the checks used, for the read-only command. */
    public record Site(NetherFloorSpireShape shape, int firstCarvedY, int minRootCarveTop, int maxFootprintSurfaceY,
            int maxBuildHeight) {
    }

    /** The outcome of checking a candidate: a site, or a rejection with the numbers known so far. */
    public record Evaluation(Site site, Rejection rejection, String detail) {
        static Evaluation rejected(Rejection rejection, String detail) {
            return new Evaluation(null, rejection, detail);
        }
    }

    private static final AtomicLong CONSIDERED = new AtomicLong();
    private static final AtomicLong ACCEPTED = new AtomicLong();
    private static final AtomicLong CORE_CONFLICTS = new AtomicLong();
    private static final AtomicLong[] REJECTED = new AtomicLong[Rejection.values().length];

    static {
        for (int i = 0; i < REJECTED.length; i++) {
            REJECTED[i] = new AtomicLong();
        }
    }

    public NetherFloorSpireStructure(Structure.StructureSettings settings) {
        super(settings);
    }

    /** Counts one segment-in-one-chunk pass that wrote nothing because another structure touches the core. */
    static void countCoreConflict() {
        CORE_CONFLICTS.incrementAndGet();
    }

    /** Start attempts since the server started, for the read-only check. */
    public static String startCounts() {
        StringBuilder text = new StringBuilder("candidate sites checked " + CONSIDERED.get() + ", started " + ACCEPTED.get()
                + ", rejected:");
        for (Rejection rejection : Rejection.values()) {
            text.append(' ').append(rejection.description()).append(' ').append(REJECTED[rejection.ordinal()].get()).append(';');
        }
        text.setLength(text.length() - 1);
        text.append("; segment passes that wrote nothing because another structure touches a started spire's core ")
                .append(CORE_CONFLICTS.get());
        return text.toString();
    }

    @Override
    public Optional<Structure.GenerationStub> findValidGenerationPoint(Structure.GenerationContext context) {
        // Vanilla's check samples the Overworld biome source at the stub; the spire's own checks replace it.
        return findGenerationPoint(context);
    }

    @Override
    public Optional<Structure.GenerationStub> findGenerationPoint(Structure.GenerationContext context) {
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(context.chunkGenerator());
        if (entry == null || !NetherFloorOverlayConfig.spire()) {
            return Optional.empty();
        }
        CONSIDERED.incrementAndGet();
        Evaluation evaluation = evaluate(entry, context.chunkGenerator(), context.biomeSource(), context.randomState(),
                context.heightAccessor(), context.seed(), context.chunkPos());
        if (evaluation.site() == null) {
            REJECTED[evaluation.rejection().ordinal()].incrementAndGet();
            return Optional.empty();
        }
        ACCEPTED.incrementAndGet();
        NetherFloorSpireShape shape = evaluation.site().shape();
        StructurePiecesBuilder builder = new StructurePiecesBuilder();
        for (int[] box : shape.pieceBoxes()) {
            builder.addPiece(new NetherFloorSpirePiece(shape, box));
        }
        return Optional.of(new Structure.GenerationStub(
                new BlockPos(shape.centerX(), shape.surfaceY(), shape.centerZ()), Either.right(builder)));
    }

    /**
     * Checks the candidate site at the centre of {@code chunkPos}. Reads noise only: the generator's surface
     * height, the overlay's seam and the biome source. Used by generation, {@code /locate} and the command.
     */
    public static Evaluation evaluate(NetherFloorOverlayRegistry.Entry entry, ChunkGenerator generator, BiomeSource biomeSource,
            RandomState randomState, LevelHeightAccessor heightAccessor, long seed, ChunkPos chunkPos) {
        int minBuildHeight = heightAccessor.getMinBuildHeight();
        int maxBuildHeight = heightAccessor.getMaxBuildHeight();
        int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(minBuildHeight);
        int x = chunkPos.getBlockX(8);
        int z = chunkPos.getBlockZ(8);
        int surfaceY = surfaceY(generator, heightAccessor, randomState, x, z);
        int bandTop = (int) Math.ceil(entry.bounds().upperY());
        if (surfaceY < bandTop + MIN_OVERWORLD_ROWS || surfaceY <= firstCarvedY) {
            return Evaluation.rejected(Rejection.SURFACE_TOO_LOW, "surface y " + surfaceY + ", band top y " + bandTop);
        }
        int topY = NetherFloorSpireMath.topY(surfaceY, maxBuildHeight);
        if (topY <= surfaceY) {
            return Evaluation.rejected(Rejection.NO_ROOM_ABOVE_SURFACE, "surface y " + surfaceY + ", top y " + topY);
        }
        NetherFloorSpireShape profile = NetherFloorSpireShape.towerProfile(x, z, firstCarvedY, surfaceY, topY,
                NetherFloorSpireMath.shapeSeed(seed, chunkPos.x, chunkPos.z));

        int ring = profile.halfWidth(surfaceY);
        int diagonal = (int) Math.ceil(ring * 0.7072);
        int maxSurface = surfaceY;
        int[][] around = {{ring, 0}, {-ring, 0}, {0, ring}, {0, -ring},
                {diagonal, diagonal}, {diagonal, -diagonal}, {-diagonal, diagonal}, {-diagonal, -diagonal}};
        for (int[] offset : around) {
            maxSurface = Math.max(maxSurface, surfaceY(generator, heightAccessor, randomState, x + offset[0], z + offset[1]));
        }
        if (topY - maxSurface < MIN_EMERGENCE) {
            return Evaluation.rejected(Rejection.NO_ROOM_ABOVE_SURFACE,
                    "top y " + topY + ", highest surface around the footprint y " + maxSurface);
        }

        int reach = Math.max(profile.halfWidth(firstCarvedY), NetherFloorSpireShape.DUNGEON_MAX_REACH + 2);
        NetherFloorOverlayFortressFit.CarveTops tops = NetherFloorOverlayFortressFit.CarveTops.over(x - reach, z - reach,
                x + reach, z + reach, (sx, sz) -> NetherFloorOverworldPreset.seamHeight(randomState, sx, sz, entry.bounds()));
        int h = profile.halfWidth(firstCarvedY);
        int minCarveTop = Integer.MAX_VALUE;
        for (int cx = x - h; cx <= x + h; cx++) {
            for (int cz = z - h; cz <= z + h; cz++) {
                if (profile.insideOutline(cx, firstCarvedY, cz)) {
                    minCarveTop = Math.min(minCarveTop, tops.carveTopFloor(cx, cz));
                }
            }
        }
        if (minCarveTop < firstCarvedY + MIN_BAND_ROWS) {
            return Evaluation.rejected(Rejection.BAND_NOT_CARVED,
                    "lowest carve top under the root y " + minCarveTop + ", first carved row y " + firstCarvedY);
        }

        Climate.Sampler sampler = randomState.sampler();
        NetherFloorOverlayFortressFit.DeepDarkCells deepDark =
                (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler));
        if (!NetherFloorOverlayFortressFit.avoidsDeepDark(underground(profile.segments(), surfaceY), firstCarvedY,
                NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS, deepDark)) {
            return Evaluation.rejected(Rejection.DEEP_DARK, "between y " + firstCarvedY + " and y " + surfaceY);
        }

        NetherFloorSpireTower.Plan plan = NetherFloorSpireTower.plan(profile,
                terrain(entry, generator, heightAccessor, randomState, tops, firstCarvedY));
        if (plan.tower() == null) {
            return Evaluation.rejected(Rejection.NO_ENTRANCE, plan.detail());
        }
        NetherFloorSpireShape planned = profile.withTower(plan.tower());
        if (!NetherFloorOverlayFortressFit.avoidsDeepDark(underground(List.of(planned.entranceBox()), surfaceY), firstCarvedY,
                NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS, deepDark)) {
            return Evaluation.rejected(Rejection.DEEP_DARK, "beside the entrance corridor");
        }
        List<NetherFloorSpireShape.Dungeon> dungeons = new ArrayList<>();
        for (NetherFloorSpireShape.Dungeon dungeon : plan.tower().dungeons()) {
            if (NetherFloorOverlayFortressFit.avoidsDeepDark(underground(List.of(planned.dungeonBox(dungeon)), surfaceY), firstCarvedY,
                    NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS, deepDark)) {
                dungeons.add(dungeon);
            }
        }
        NetherFloorSpireShape shape = dungeons.size() == plan.tower().dungeons().size() ? planned
                : profile.withTower(plan.tower().withDungeons(dungeons));
        return new Evaluation(new Site(shape, firstCarvedY, minCarveTop, maxSurface, maxBuildHeight), null, "");
    }

    /** The parts of {@code boxes} from their bottom up to the surface, as fit boxes. */
    private static List<NetherFloorOverlayFortressFit.Box> underground(List<int[]> boxes, int surfaceY) {
        List<NetherFloorOverlayFortressFit.Box> underground = new ArrayList<>();
        for (int[] box : boxes) {
            if (box[1] <= surfaceY) {
                underground.add(new NetherFloorOverlayFortressFit.Box(box[0], box[1], box[2], box[3], Math.min(box[4], surfaceY), box[5]));
            }
        }
        return underground;
    }

    /**
     * The terrain the tower's entrance and side dungeons are planned on, from noise only: the generator's own surface heights and
     * water, and the band as the overlay's carve fills it (the per-biome profiled Nether density with the band's Y
     * remap, pure Nether only below the blend under the carve top, above the first carved row, and with native
     * lava on, not in the lava sea).
     */
    private static NetherFloorSpireTower.Terrain terrain(NetherFloorOverlayRegistry.Entry entry, ChunkGenerator generator,
            LevelHeightAccessor heightAccessor, RandomState randomState, NetherFloorOverlayFortressFit.CarveTops tops,
            int firstCarvedY) {
        // Same per-biome band density the carve uses (#19), so the exit corridor's landing is planned on the
        // floor the carve actually leaves.
        NetherFloorProfiledDensity density = NetherFloorProfiledDensity.of(entry);
        double lowerY = entry.bounds().lowerY();
        boolean lava = NetherFloorOverlayConfig.nativeLava();
        int seaTop = NetherFloorNativeLava.seaTopY(entry);
        return new NetherFloorSpireTower.Terrain() {
            @Override
            public int surfaceY(int x, int z) {
                return NetherFloorSpireStructure.surfaceY(generator, heightAccessor, randomState, x, z);
            }

            @Override
            public boolean water(int x, int z) {
                return generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, heightAccessor, randomState)
                        != generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, heightAccessor, randomState);
            }

            @Override
            public int floorY(int x, int z) {
                return generator.getBaseHeight(x, z, Heightmap.Types.OCEAN_FLOOR_WG, heightAccessor, randomState) - 1;
            }

            private final java.util.Map<Long, net.minecraft.world.level.NoiseColumn> columns = new java.util.HashMap<>();

            @Override
            public boolean fluid(int x, int y, int z) {
                if (y < tops.carveTopFloor(x, z)) {
                    return false; // the band's carve decides what is there, not the Overworld noise
                }
                net.minecraft.world.level.NoiseColumn column = columns.computeIfAbsent(((long) x << 32) | (z & 0xFFFFFFFFL),
                        k -> generator.getBaseColumn(x, z, heightAccessor, randomState));
                return !column.getBlock(y).getFluidState().isEmpty();
            }

            @Override
            public boolean lateCarve(int x, int y, int z) {
                int seam = tops.carveTopFloor(x, z);
                return y >= seam - NetherFloorOverlayTerrain.SEAM_SCAN_MARGIN - 1 && y <= seam;
            }

            @Override
            public boolean bandSolid(int x, int y, int z) {
                return NetherFloorOverlayTerrain.netherDensityAt(density, x, y, z, lowerY) > NetherFloorOverlayTerrain.SOLID_THRESHOLD;
            }

            @Override
            public boolean bandUsable(int x, int y, int z, boolean air) {
                return y >= firstCarvedY
                        && NetherFloorBoundarySmoothing.seamBlendWeight(y, tops.carveTop(x, z)) <= 0.0
                        && (!air || !lava || y >= seaTop);
            }
        };
    }

    /** The Y of the natural terrain's top block at a column, from the generator's own noise. */
    public static int surfaceY(ChunkGenerator generator, LevelHeightAccessor heightAccessor, RandomState randomState, int x, int z) {
        return generator.getBaseHeight(x, z, Heightmap.Types.WORLD_SURFACE_WG, heightAccessor, randomState) - 1;
    }

    @Override
    public StructureType<?> type() {
        return ModStructureTypes.NETHER_FLOOR_SPIRE.get();
    }
}
