package io.github.brooswitminecraft.netherdepths;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePiecesBuilder;

/**
 * A rare complete Nether portal frame in the FreeTerraForged-compatible Overworld overlay's band
 * ({@link NetherFloorOverlayRegistry}): a standard obsidian frame standing in a small landing pocket, unlit
 * ({@code netherdepths:nether_floor_overlay_portal_frame}) or, rarer still, already lit
 * ({@code netherdepths:nether_floor_overlay_lit_portal}). Distinct from the overlay's ruined portals: whole,
 * with no ruin, loot or netherrack spread.
 *
 * <p>Rarity is deterministic: each variant has its own structure set with a fixed salt, the unlit frame one
 * attempt per 16 by 16 chunks and the lit portal one per 24 by 24 chunks, both kept away from overlay
 * fortresses. In the chosen chunk up to {@value NetherFloorOverlayPortalFrameFit#SITE_TRIES} places and facings
 * are drawn from the structure random, in order, and the first that passes is used. An unlit frame does not
 * start in the chunk the lit portal's placement picks for its region, so the two never overwrite each other.
 * A site must pass, reading noise only and loading no chunk:
 * <ul>
 *   <li>a floor: walking down the middle of the frame on the overlay's pure Nether terrain, the first solid
 *       block with air on it, from as high as keeps every write below Y 0 and under the blend taper, down to the
 *       first carved row; walking down from the top takes the highest floor, so a column with a floor above the
 *       band's lava sea level (band Y 32) lands there;</li>
 *   <li>every block the piece can write inside the band rows the carve fills with pure Nether terrain (the
 *       unblended rows, below the blend taper on every column, at or above the first carved row);</li>
 *   <li>all of it strictly below Y 0, where {@link NetherPortalRestrictionHandler} lets Overworld portals work,
 *       so the round trip through {@link NetherReturnPortalHandler} comes back to it;</li>
 *   <li>clear of preserved Deep Dark.</li>
 * </ul>
 * The whole write box lies in the start chunk. Only in an Overworld the overlay is registered for; never in the
 * real Nether or the preset's world. Writes are recorded ({@link NetherFloorOverlayStructure}), so later overlay
 * passes leave them alone.
 */
public final class NetherFloorOverlayPortalFrameStructure extends Structure implements NetherFloorOverlayStructure {

    public static final MapCodec<NetherFloorOverlayPortalFrameStructure> CODEC = RecordCodecBuilder.<NetherFloorOverlayPortalFrameStructure>mapCodec(
            instance -> instance.group(
                            settingsCodec(instance),
                            Codec.BOOL.optionalFieldOf("lit", false).forGetter(s -> s.lit))
                    .apply(instance, NetherFloorOverlayPortalFrameStructure::new));

    public static final ResourceKey<Structure> UNLIT_KEY = ResourceKey.create(Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "nether_floor_overlay_portal_frame"));
    public static final ResourceKey<Structure> LIT_KEY = ResourceKey.create(Registries.STRUCTURE,
            ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "nether_floor_overlay_lit_portal"));

    private static final Counts UNLIT_COUNTS = new Counts();
    private static final Counts LIT_COUNTS = new Counts();

    private final boolean lit;

    public NetherFloorOverlayPortalFrameStructure(Structure.StructureSettings settings, boolean lit) {
        super(settings);
        this.lit = lit;
    }

    public boolean lit() {
        return lit;
    }

    /** Why a site was turned down, counted per variant since the server started. */
    public static final class Counts {
        final AtomicLong considered = new AtomicLong();
        final AtomicLong tries = new AtomicLong();
        final AtomicLong litPortalChunk = new AtomicLong();
        final AtomicLong noFloor = new AtomicLong();
        final AtomicLong aboveLimit = new AtomicLong();
        final AtomicLong outsideBand = new AtomicLong();
        final AtomicLong deepDark = new AtomicLong();
        final AtomicLong started = new AtomicLong();

        @Override
        public String toString() {
            return "considered " + considered.get() + ", started " + started.get()
                    + ", sites tried " + tries.get() + " (up to " + NetherFloorOverlayPortalFrameFit.SITE_TRIES + " per attempt)"
                    + ", skipped for the lit portal's chunk " + litPortalChunk.get()
                    + ", sites rejected: no floor in the band below the Y 0 limit and the blend taper " + noFloor.get()
                    + ", writes at or above Y 0 " + aboveLimit.get()
                    + ", writes outside the unblended band " + outsideBand.get()
                    + ", near Deep Dark " + deepDark.get();
        }
    }

    /** Start attempts since the server started, for the read-only check. */
    public static String startCounts(boolean lit) {
        return (lit ? LIT_COUNTS : UNLIT_COUNTS).toString();
    }

    /** Whether this variant's config switch is on. */
    public static boolean enabled(boolean lit) {
        return lit ? NetherFloorOverlayConfig.litPortal() : NetherFloorOverlayConfig.portalFrame();
    }

    @Override
    public Optional<Structure.GenerationStub> findValidGenerationPoint(Structure.GenerationContext context) {
        return findGenerationPoint(context);
    }

    @Override
    public Optional<Structure.GenerationStub> findGenerationPoint(Structure.GenerationContext context) {
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(context.chunkGenerator());
        if (entry == null || !enabled(lit)) {
            return Optional.empty();
        }
        Counts counts = lit ? LIT_COUNTS : UNLIT_COUNTS;
        counts.considered.incrementAndGet();
        ChunkPos chunkPos = context.chunkPos();
        if (!lit && NetherFloorOverlayConfig.litPortal() && isLitPortalChunk(context.seed(), chunkPos)) {
            counts.litPortalChunk.incrementAndGet();
            return Optional.empty();
        }
        Optional<NetherFloorOverlayPortalFrameFit.Layout> layout = chooseSite(entry, context.randomState(), context.biomeSource(),
                context.heightAccessor().getMinBuildHeight(), chunkPos, context.random(), NetherFloorOverlayPortalFrameFit.SITE_TRIES,
                counts);
        if (layout.isEmpty()) {
            return Optional.empty();
        }
        NetherFloorOverlayPortalFrameFit.Layout found = layout.get();
        StructurePiecesBuilder builder = new StructurePiecesBuilder();
        builder.addPiece(new NetherFloorOverlayPortalFramePiece(found, lit));
        counts.started.incrementAndGet();
        BlockPos pos = new BlockPos(found.floorColumnX(), found.y(), found.floorColumnZ());
        return Optional.of(new Structure.GenerationStub(pos, Either.right(builder)));
    }

    /** The lit portal's placement as shipped, used only to keep the unlit frame out of the lit portal's chunk. */
    private static final RandomSpreadStructurePlacement LIT_PLACEMENT = new RandomSpreadStructurePlacement(
            NetherFloorOverlayPortalFrameFit.LIT_SPACING, NetherFloorOverlayPortalFrameFit.LIT_SEPARATION, RandomSpreadType.LINEAR,
            NetherFloorOverlayPortalFrameFit.LIT_SALT);

    /** Whether {@code chunkPos} is the chunk the lit portal's placement picks for its region on this seed. */
    public static boolean isLitPortalChunk(long seed, ChunkPos chunkPos) {
        return LIT_PLACEMENT.getPotentialStructureChunk(seed, chunkPos.x, chunkPos.z).equals(chunkPos);
    }

    /**
     * Up to {@code tries} sites in {@code chunkPos}, each drawn from {@code random} in the same order (facing,
     * place along, place across) and checked with {@link #site}; the first that passes, or empty. With
     * {@code tries} 1 this is exactly the rule before the rate increase (the same draws, one site).
     */
    public static Optional<NetherFloorOverlayPortalFrameFit.Layout> chooseSite(
            NetherFloorOverlayRegistry.Entry entry, RandomState randomState, BiomeSource biomeSource, int minBuildHeight,
            ChunkPos chunkPos, RandomSource random, int tries, Counts counts) {
        for (int i = 0; i < tries; i++) {
            boolean alongX = random.nextBoolean();
            int along = random.nextInt(NetherFloorOverlayPortalFrameFit.ALONG_SLACK + 1);
            int across = random.nextInt(NetherFloorOverlayPortalFrameFit.ACROSS_SLACK + 1);
            count(counts == null ? null : counts.tries);
            Optional<NetherFloorOverlayPortalFrameFit.Layout> layout = site(entry, randomState, biomeSource, minBuildHeight,
                    chunkPos, along, across, alongX, counts);
            if (layout.isPresent()) {
                return layout;
            }
        }
        return Optional.empty();
    }

    /**
     * The one site rule, shared by world generation and the test fixture: the layout at {@code along},
     * {@code across} and {@code alongX} in {@code chunkPos}, on its pure Nether floor, if it passes every check.
     * Counts the rejection when it does not ({@code counts} may be {@code null}).
     */
    public static Optional<NetherFloorOverlayPortalFrameFit.Layout> site(
            NetherFloorOverlayRegistry.Entry entry, RandomState randomState, BiomeSource biomeSource, int minBuildHeight,
            ChunkPos chunkPos, int along, int across, boolean alongX, Counts counts) {
        NetherFloorOverlayPortalFrameFit.Layout probe = NetherFloorOverlayPortalFrameFit.Layout.inChunk(
                chunkPos.getMinBlockX(), chunkPos.getMinBlockZ(), along, across, 0, alongX);
        return siteAt(entry, randomState, biomeSource, minBuildHeight, probe, Integer.MAX_VALUE, Integer.MIN_VALUE, counts);
    }

    /**
     * The same site rule for a frame at {@code probe}'s columns and facing (its {@code y} is ignored), with the
     * floor also kept between {@code windowBottom} and {@code windowTop} inclusive (pass {@link Integer#MAX_VALUE}
     * and {@link Integer#MIN_VALUE} for no window). Used for the stand-alone frames and for an overlay fortress's
     * landing places ({@link NetherFloorOverlayFortressPortal}).
     */
    public static Optional<NetherFloorOverlayPortalFrameFit.Layout> siteAt(
            NetherFloorOverlayRegistry.Entry entry, RandomState randomState, BiomeSource biomeSource, int minBuildHeight,
            NetherFloorOverlayPortalFrameFit.Layout probe, int windowTop, int windowBottom, Counts counts) {
        NetherFloorOverlayFortressFit.Box footprint = probe.writeBox();
        int rawSeamFloor = Integer.MAX_VALUE;
        int[][] corners = {
            {footprint.minX(), footprint.minZ()}, {footprint.maxX(), footprint.minZ()},
            {footprint.minX(), footprint.maxZ()}, {footprint.maxX(), footprint.maxZ()}
        };
        for (int[] corner : corners) {
            rawSeamFloor = Math.min(rawSeamFloor,
                    (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, corner[0], corner[1], entry.bounds())));
        }
        double lowerY = entry.bounds().lowerY();
        int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(minBuildHeight);
        int start = NetherFloorOverlayPortalFrameFit.floorSearchStart(rawSeamFloor, NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS);
        if (windowTop != Integer.MAX_VALUE) {
            start = Math.min(start, windowTop + 1);
        }
        int lowest = Math.max(NetherFloorOverlayPortalFrameFit.lowestFloorY(firstCarvedY), windowBottom);
        DensityFunction density = entry.netherRandomState().router().finalDensity();
        int floorY = start <= lowest ? Integer.MIN_VALUE
                : NetherFloorOverlayStructureFit.fossilFloor(probe.floorColumnX(), probe.floorColumnZ(), start, lowest - 1,
                        (bx, by, bz) -> NetherFloorOverlayTerrain.netherDensityAt(density, bx, by, bz, lowerY)
                                > NetherFloorOverlayTerrain.SOLID_THRESHOLD);
        if (floorY == Integer.MIN_VALUE) {
            count(counts == null ? null : counts.noFloor);
            return Optional.empty();
        }
        NetherFloorOverlayPortalFrameFit.Layout layout = probe.atFloor(floorY);
        if (!layout.belowPortalLimit()) {
            count(counts == null ? null : counts.aboveLimit);
            return Optional.empty();
        }
        List<NetherFloorOverlayFortressFit.Box> boxes = List.of(layout.writeBox());
        NetherFloorOverlayFortressFit.CarveTops tops = NetherFloorOverlayFortressFit.CarveTops.over(boxes,
                (sx, sz) -> NetherFloorOverworldPreset.seamHeight(randomState, sx, sz, entry.bounds()));
        if (!NetherFloorOverlayStructureFit.everyInsideUnblended(boxes, tops, firstCarvedY)) {
            count(counts == null ? null : counts.outsideBand);
            return Optional.empty();
        }
        Climate.Sampler sampler = randomState.sampler();
        if (!NetherFloorOverlayFortressFit.avoidsDeepDark(boxes, firstCarvedY, NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS,
                (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler)))) {
            count(counts == null ? null : counts.deepDark);
            return Optional.empty();
        }
        return Optional.of(layout);
    }

    private static void count(AtomicLong counter) {
        if (counter != null) {
            counter.incrementAndGet();
        }
    }

    @Override
    public StructureType<?> type() {
        return ModStructureTypes.NETHER_FLOOR_OVERLAY_PORTAL_FRAME.get();
    }
}
