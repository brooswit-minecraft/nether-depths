package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.minecraft.world.level.portal.DimensionTransition;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

/**
 * QA branch qa/portal-rates only, never merged or shipped.
 *
 * <p>In the throwaway game test world (FreeTerraForged 1.0.0 deep preset, floor y -256, the seed the workflow
 * passes, overlay on at depth 64, native lava off, structures on):
 * <ol>
 *   <li>counts real portal frame starts in a {@value #RATE_SIDE_BLOCKS} by {@value #RATE_SIDE_BLOCKS} block square
 *       around 0,0 for the old and new placement of both variants, with the real placement check (exclusion zone
 *       included) and the real site rule, and cross-checks a sample of new attempts against
 *       {@code Structure.generate};</li>
 *   <li>generates every overlay fortress start in a {@value #FORTRESS_SIDE_BLOCKS} block square with the real
 *       structure code and checks each has exactly one portal frame;</li>
 *   <li>builds the nearest fortress's frame chunks and checks the frame on the actual blocks;</li>
 *   <li>builds the nearest natural lit portal's chunk and checks its portal blocks and their points of interest
 *       before any reload, then takes a mock player Overworld to Nether through it (vanilla's portal destination)
 *       and back (the mod's return resolver), recording both landings.</li>
 * </ol>
 */
@GameTestHolder(NetherDepthsMod.MODID)
@PrefixGameTestTemplate(false)
public final class QaPortalRatesGameTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int EXPECTED_MIN_Y = -256;
    private static final int RATE_HALF_CHUNKS = 192;
    private static final int RATE_SIDE_BLOCKS = RATE_HALF_CHUNKS * 2 * 16;
    private static final int FORTRESS_HALF_CHUNKS = 96;
    private static final int FORTRESS_SIDE_BLOCKS = FORTRESS_HALF_CHUNKS * 2 * 16;
    private static final int GENERATE_SAMPLE = 40;

    private static final ResourceKey<StructureSet> UNLIT_SET = setKey("nether_floor_overlay_portal_frame");
    private static final ResourceKey<StructureSet> LIT_SET = setKey("nether_floor_overlay_lit_portal");
    private static final ResourceKey<StructureSet> FORTRESS_SET = setKey("nether_floor_overlay_fortress");

    private QaPortalRatesGameTest() {
    }

    private static ResourceKey<StructureSet> setKey(String path) {
        return ResourceKey.create(Registries.STRUCTURE_SET, ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, path));
    }

    record Found(ChunkPos chunk, NetherFloorOverlayPortalFrameFit.Layout layout, int tryIndex) {
        long distSq() {
            long x = layout.x();
            long z = layout.z();
            return x * x + z * z;
        }
    }

    record Tally(String label, int attempts, int excluded, int skippedLitChunk, List<Found> found,
            NetherFloorOverlayPortalFrameStructure.Counts counts) {
    }

    record Fortress(ChunkPos chunk, StructureStart start, NetherFloorOverlayPortalFramePiece frame, int frames) {
        long distSq() {
            long x = chunk.getMinBlockX();
            long z = chunk.getMinBlockZ();
            return x * x + z * z;
        }
    }

    @GameTest(template = "qa_empty", timeoutTicks = 1200)
    public static void portalRatesFortressFramesAndLitTravel(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        long seed = level.getSeed();
        String expected = System.getProperty("netherdepths.qaSeed", "").trim();
        LOGGER.info("NDQA boot seed={} expectedSeed={} minY={} overlayActive={} band={} nativeLava={} portalFrame={} litPortal={} "
                        + "fortress={} fortressPortal={} fortressLitChance={} generateStructures={}",
                seed, expected, level.getMinBuildHeight(), entry != null,
                entry == null ? "none" : entry.bounds().lowerY() + ".." + entry.bounds().upperY(),
                NetherFloorOverlayConfig.nativeLava(), NetherFloorOverlayConfig.portalFrame(), NetherFloorOverlayConfig.litPortal(),
                NetherFloorOverlayConfig.fortress(), NetherFloorOverlayConfig.fortressPortal(),
                NetherFloorOverlayConfig.fortressPortalLitChance(), level.getServer().getWorldData().worldGenOptions().generateStructures());
        if (expected.isEmpty() || seed != Long.parseLong(expected)) {
            helper.fail("NDQA stop: world seed is " + seed + ", not " + expected);
            return;
        }
        if (level.getMinBuildHeight() != EXPECTED_MIN_Y || entry == null || NetherFloorOverlayConfig.nativeLava()) {
            helper.fail("NDQA stop: floor " + level.getMinBuildHeight() + ", overlay active " + (entry != null) + ", native lava "
                    + NetherFloorOverlayConfig.nativeLava());
            return;
        }
        var sets = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET);
        var structures = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
        Holder<StructureSet> fortressSetHolder = sets.getHolderOrThrow(FORTRESS_SET);
        StructureSet unlitSet = sets.get(UNLIT_SET);
        StructureSet litSet = sets.get(LIT_SET);
        Structure litStructure = structures.get(NetherFloorOverlayPortalFrameStructure.LIT_KEY);
        Structure unlitStructure = structures.get(NetherFloorOverlayPortalFrameStructure.UNLIT_KEY);
        Structure fortressStructure = structures.get(NetherFloorOverlayFortressStructure.KEY);
        if (unlitSet == null || litSet == null || litStructure == null || unlitStructure == null || fortressStructure == null
                || !(unlitSet.placement() instanceof RandomSpreadStructurePlacement newUnlit)
                || !(litSet.placement() instanceof RandomSpreadStructurePlacement newLit)) {
            helper.fail("NDQA stop: structures or structure sets missing");
            return;
        }
        LOGGER.info("NDQA boot placements: unlit spacing {} separation {}, lit spacing {} separation {}, both with the fortress "
                + "exclusion zone", newUnlit.spacing(), newUnlit.separation(), newLit.spacing(), newLit.separation());
        boolean possible = state.possibleStructureSets().stream().anyMatch(h -> h.is(UNLIT_SET))
                && state.possibleStructureSets().stream().anyMatch(h -> h.is(LIT_SET));
        LOGGER.info("NDQA boot both frame sets among the generator's possible structure sets: {}", possible);

        // 1. Rates.
        Optional<StructurePlacement.ExclusionZone> exclusion = Optional.of(new StructurePlacement.ExclusionZone(fortressSetHolder, 8));
        RandomSpreadStructurePlacement oldUnlit = new RandomSpreadStructurePlacement(Vec3i.ZERO,
                StructurePlacement.FrequencyReductionMethod.DEFAULT, 1.0F, NetherFloorOverlayPortalFrameFit.UNLIT_SALT, exclusion,
                NetherFloorOverlayPortalFrameFit.OLD_UNLIT_SPACING, NetherFloorOverlayPortalFrameFit.OLD_UNLIT_SEPARATION,
                RandomSpreadType.LINEAR);
        RandomSpreadStructurePlacement oldLit = new RandomSpreadStructurePlacement(Vec3i.ZERO,
                StructurePlacement.FrequencyReductionMethod.DEFAULT, 1.0F, NetherFloorOverlayPortalFrameFit.LIT_SALT, exclusion,
                NetherFloorOverlayPortalFrameFit.OLD_LIT_SPACING, NetherFloorOverlayPortalFrameFit.OLD_LIT_SEPARATION,
                RandomSpreadType.LINEAR);
        long t0 = System.currentTimeMillis();
        Tally oldUnlitTally = tally("old unlit", level, entry, randomState, state, oldUnlit, NetherFloorOverlayPortalFrameFit.OLD_SITE_TRIES, false);
        Tally oldLitTally = tally("old lit", level, entry, randomState, state, oldLit, NetherFloorOverlayPortalFrameFit.OLD_SITE_TRIES, false);
        Tally newUnlitTally = tally("new unlit", level, entry, randomState, state, newUnlit, NetherFloorOverlayPortalFrameFit.SITE_TRIES, true);
        Tally newLitTally = tally("new lit", level, entry, randomState, state, newLit, NetherFloorOverlayPortalFrameFit.SITE_TRIES, false);
        double km2 = (RATE_SIDE_BLOCKS / 1000.0) * (RATE_SIDE_BLOCKS / 1000.0);
        for (Tally t : List.of(oldUnlitTally, oldLitTally, newUnlitTally, newLitTally)) {
            long firstTry = t.found().stream().filter(f -> f.tryIndex() == 0).count();
            LOGGER.info("NDQA rate {}: {} frames in {} by {} blocks ({} per 1000x1000) from {} attempts ({} excluded near fortress "
                            + "placements, {} skipped as the lit portal's chunk); {} on the first try; site tally: {}",
                    t.label(), t.found().size(), RATE_SIDE_BLOCKS, RATE_SIDE_BLOCKS, String.format("%.2f", t.found().size() / km2),
                    t.attempts(), t.excluded(), t.skippedLitChunk(), firstTry, t.counts());
        }
        LOGGER.info("NDQA rate summary per 1000x1000 blocks: unlit {} -> {}, lit {} -> {}; lit/unlit now {}; nearest new unlit {}, "
                        + "nearest new lit {} ({} ms)",
                String.format("%.2f", oldUnlitTally.found().size() / km2), String.format("%.2f", newUnlitTally.found().size() / km2),
                String.format("%.2f", oldLitTally.found().size() / km2), String.format("%.2f", newLitTally.found().size() / km2),
                newUnlitTally.found().isEmpty() ? "n/a"
                        : String.format("%.2f", newLitTally.found().size() / (double) newUnlitTally.found().size()),
                nearest(newUnlitTally), nearest(newLitTally), System.currentTimeMillis() - t0);

        List<String> failures = new ArrayList<>();
        int agree = 0;
        int checked = 0;
        for (Tally t : List.of(newUnlitTally, newLitTally)) {
            Structure structure = t == newLitTally ? litStructure : unlitStructure;
            RandomSpreadStructurePlacement placement = t == newLitTally ? newLit : newUnlit;
            List<ChunkPos> attempts = attemptChunks(seed, state, placement, RATE_HALF_CHUNKS / 4);
            for (ChunkPos chunk : attempts.subList(0, Math.min(GENERATE_SAMPLE / 2, attempts.size()))) {
                StructureStart start = structure.generate(level.registryAccess(), generator, generator.getBiomeSource(), randomState,
                        level.getStructureManager(), seed, chunk, 0, level, biome -> true);
                boolean mine = t.found().stream().anyMatch(f -> f.chunk().equals(chunk));
                checked++;
                if (start.isValid() == mine) {
                    agree++;
                }
            }
        }
        LOGGER.info("NDQA rate cross-check: Structure.generate agreed with the counted site rule on {}/{} new attempts near 0,0",
                agree, checked);
        if (agree != checked) {
            failures.add("generate disagreed on " + (checked - agree) + " attempts");
        }

        // 2. Fortresses and their frames.
        RandomSpreadStructurePlacement fortressPlacement = (RandomSpreadStructurePlacement) sets.get(FORTRESS_SET).placement();
        List<Fortress> fortresses = new ArrayList<>();
        int fortressAttempts = 0;
        for (ChunkPos chunk : attemptChunks(seed, state, fortressPlacement, FORTRESS_HALF_CHUNKS)) {
            fortressAttempts++;
            StructureStart start = fortressStructure.generate(level.registryAccess(), generator, generator.getBiomeSource(),
                    randomState, level.getStructureManager(), seed, chunk, 0, level, biome -> true);
            if (!start.isValid()) {
                continue;
            }
            NetherFloorOverlayPortalFramePiece frame = null;
            int frames = 0;
            for (StructurePiece piece : start.getPieces()) {
                if (piece instanceof NetherFloorOverlayPortalFramePiece f) {
                    frame = f;
                    frames++;
                }
            }
            fortresses.add(new Fortress(chunk, start, frame, frames));
        }
        long landings = fortresses.stream().filter(f -> f.frame() != null
                && f.frame().fortressKind() == NetherFloorOverlayFortressPortal.Kind.LANDING).count();
        long alcoves = fortresses.stream().filter(f -> f.frame() != null
                && f.frame().fortressKind() == NetherFloorOverlayFortressPortal.Kind.ALCOVE).count();
        long litFrames = fortresses.stream().filter(f -> f.frame() != null && f.frame().lit()).count();
        long wrong = fortresses.stream().filter(f -> f.frames() != 1).count();
        LOGGER.info("NDQA fortress {} fortresses from {} placement attempts in {} by {} blocks; exactly one frame each: {}/{}; "
                        + "landing {}, alcove {}, lit {}; counters: {}",
                fortresses.size(), fortressAttempts, FORTRESS_SIDE_BLOCKS, FORTRESS_SIDE_BLOCKS, fortresses.size() - wrong,
                fortresses.size(), landings, alcoves, litFrames, NetherFloorOverlayFortressStructure.startCounts());
        fortresses.sort(Comparator.comparingLong(Fortress::distSq));
        for (Fortress f : fortresses.subList(0, Math.min(5, fortresses.size()))) {
            NetherFloorOverlayFortressFit.Box box = f.frame() == null ? null : f.frame().layout().frameBox();
            LOGGER.info("NDQA fortress at chunk {} box {}: frame {}", f.chunk(), f.start().getBoundingBox(), box == null ? "NONE"
                    : f.frame().fortressKind() + (f.frame().lit() ? " lit" : " unlit") + " x " + box.minX() + ".." + box.maxX()
                            + " y " + box.minY() + ".." + box.maxY() + " z " + box.minZ() + ".." + box.maxZ());
        }
        if (wrong > 0) {
            failures.add(wrong + " fortresses without exactly one frame");
        }

        // 3. The nearest fortress's frame on actual blocks.
        if (fortresses.isEmpty()) {
            failures.add("no overlay fortress within the fortress square");
        } else {
            Fortress nearest = fortresses.get(0);
            checkFortressFrameBlocks(level, entry, fortressStructure, nearest, failures);
            fortresses.stream().filter(f -> f.frame() != null && f.frame().lit()).findFirst().ifPresent(litFortress -> {
                LOGGER.info("NDQA frame lit fortress frame at chunk {} also checked", litFortress.chunk());
                checkFortressFrameBlocks(level, entry, fortressStructure, litFortress, failures);
            });
        }

        // 4. The nearest natural lit portal: blocks, points of interest, travel both ways.
        List<Found> lit = new ArrayList<>(newLitTally.found());
        lit.sort(Comparator.comparingLong(Found::distSq));
        if (lit.isEmpty()) {
            LOGGER.info("NDQA lit no natural lit portal in the square; travel not exercised");
            failures.add("no natural lit portal found");
        } else {
            Found found = lit.get(0);
            ChunkPos chunk = found.chunk();
            level.getChunk(chunk.x, chunk.z);
            StructureStart start = level.getChunk(chunk.x, chunk.z).getStartForStructure(litStructure);
            NetherFloorOverlayPortalFramePiece piece = null;
            if (start != null && start.isValid()) {
                for (StructurePiece p : start.getPieces()) {
                    if (p instanceof NetherFloorOverlayPortalFramePiece f) {
                        piece = f;
                    }
                }
            }
            if (piece == null) {
                failures.add("generation wrote no lit portal start in chunk " + chunk);
                LOGGER.info("NDQA lit chunk {}: NO start written by generation", chunk);
            } else {
                boolean same = piece.layout().equals(found.layout());
                int[] blocks = frameBlocks(level, piece.layout(), true, piece.portalAxis());
                LOGGER.info("NDQA lit natural lit portal chunk {} frame {} (same as counted: {}): obsidian {}/14, portal blocks {}/6 "
                                + "on axis {}, pocket clear {}/{}, floor solid {}/{}, registered portal POIs {}/6 before any reload; stand {} {} {}",
                        chunk, piece.layout().frameBox(), same, blocks[0], blocks[1], piece.portalAxis().getName(), blocks[2], blocks[3],
                        blocks[4], blocks[5], blocks[6], piece.layout().standX(), piece.layout().standY(), piece.layout().standZ());
                if (blocks[0] != 14 || blocks[1] != 6 || blocks[6] != 6) {
                    failures.add("lit portal blocks or POIs incomplete");
                }
                travel(helper, level, piece, "natural lit portal", failures);
            }
        }

        LOGGER.info("NDQA summary failures {}: {}", failures.size(), failures);
        if (failures.isEmpty()) {
            helper.succeed();
        } else {
            helper.fail("NDQA result: " + failures);
        }
    }

    private static String nearest(Tally t) {
        return t.found().stream().min(Comparator.comparingLong(Found::distSq))
                .map(f -> f.layout().frameBox().minX() + " " + f.layout().frameBox().minY() + " " + f.layout().frameBox().minZ()
                        + " (stand " + f.layout().standX() + " " + f.layout().standY() + " " + f.layout().standZ() + ")")
                .orElse("none");
    }

    /** The placement's attempt chunks within {@code halfChunks} of chunk 0,0 that pass the real placement check. */
    private static List<ChunkPos> attemptChunks(long seed, ChunkGeneratorStructureState state, RandomSpreadStructurePlacement placement,
            int halfChunks) {
        List<ChunkPos> out = new ArrayList<>();
        int spacing = placement.spacing();
        for (int rx = Math.floorDiv(-halfChunks, spacing); rx <= Math.floorDiv(halfChunks - 1, spacing); rx++) {
            for (int rz = Math.floorDiv(-halfChunks, spacing); rz <= Math.floorDiv(halfChunks - 1, spacing); rz++) {
                ChunkPos chunk = placement.getPotentialStructureChunk(seed, rx * spacing, rz * spacing);
                if (chunk.x < -halfChunks || chunk.x >= halfChunks || chunk.z < -halfChunks || chunk.z >= halfChunks) {
                    continue;
                }
                if (placement.isStructureChunk(state, chunk.x, chunk.z)) {
                    out.add(chunk);
                }
            }
        }
        out.sort(Comparator.comparingLong(c -> (long) c.x * c.x + (long) c.z * c.z));
        return out;
    }

    private static Tally tally(String label, ServerLevel level, NetherFloorOverlayRegistry.Entry entry, RandomState randomState,
            ChunkGeneratorStructureState state, RandomSpreadStructurePlacement placement, int tries, boolean skipLitChunk) {
        long seed = level.getSeed();
        int spacing = placement.spacing();
        int attempts = 0;
        int excluded = 0;
        int skipped = 0;
        List<Found> found = new ArrayList<>();
        NetherFloorOverlayPortalFrameStructure.Counts counts = new NetherFloorOverlayPortalFrameStructure.Counts();
        int half = RATE_HALF_CHUNKS;
        for (int rx = Math.floorDiv(-half, spacing); rx <= Math.floorDiv(half - 1, spacing); rx++) {
            for (int rz = Math.floorDiv(-half, spacing); rz <= Math.floorDiv(half - 1, spacing); rz++) {
                ChunkPos chunk = placement.getPotentialStructureChunk(seed, rx * spacing, rz * spacing);
                if (chunk.x < -half || chunk.x >= half || chunk.z < -half || chunk.z >= half) {
                    continue;
                }
                if (!placement.isStructureChunk(state, chunk.x, chunk.z)) {
                    excluded++;
                    continue;
                }
                attempts++;
                if (skipLitChunk && NetherFloorOverlayPortalFrameStructure.isLitPortalChunk(seed, chunk)) {
                    skipped++;
                    continue;
                }
                WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(0L));
                random.setLargeFeatureSeed(seed, chunk.x, chunk.z);
                for (int t = 0; t < tries; t++) {
                    boolean alongX = random.nextBoolean();
                    int along = random.nextInt(NetherFloorOverlayPortalFrameFit.ALONG_SLACK + 1);
                    int across = random.nextInt(NetherFloorOverlayPortalFrameFit.ACROSS_SLACK + 1);
                    counts.tries.incrementAndGet();
                    Optional<NetherFloorOverlayPortalFrameFit.Layout> layout = NetherFloorOverlayPortalFrameStructure.site(entry,
                            randomState, level.getChunkSource().getGenerator().getBiomeSource(), level.getMinBuildHeight(), chunk,
                            along, across, alongX, counts);
                    if (layout.isPresent()) {
                        found.add(new Found(chunk, layout.get(), t));
                        break;
                    }
                }
            }
        }
        counts.considered.addAndGet(attempts);
        counts.started.addAndGet(found.size());
        return new Tally(label, attempts, excluded, skipped, found, counts);
    }

    /**
     * Actual blocks of a frame: {obsidian, interior ok (portal on axis when lit, air when not), pocket air, pocket
     * cells, floor solid, floor cells, registered portal POIs}.
     */
    private static int[] frameBlocks(ServerLevel level, NetherFloorOverlayPortalFrameFit.Layout layout, boolean lit, Direction.Axis axis) {
        int[] out = new int[7];
        PoiManager poi = level.getPoiManager();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int u = -2; u <= 5; u++) {
            for (int w = -3; w <= 3; w++) {
                for (int v = -1; v <= NetherFloorOverlayPortalFrameFit.WRITE_TOP; v++) {
                    pos.set(layout.worldX(u, w), layout.worldY(v), layout.worldZ(u, w));
                    BlockState state = level.getBlockState(pos);
                    switch (NetherFloorOverlayPortalFrameFit.partAt(u, v, w)) {
                        case FRAME -> out[0] += state.is(Blocks.OBSIDIAN) ? 1 : 0;
                        case INTERIOR -> {
                            boolean ok = lit ? state.is(Blocks.NETHER_PORTAL) && state.getValue(NetherPortalBlock.AXIS) == axis
                                    : state.isAir();
                            out[1] += ok ? 1 : 0;
                            out[6] += poi.existsAtPosition(PoiTypes.NETHER_PORTAL, pos) ? 1 : 0;
                        }
                        case AIR -> {
                            out[3]++;
                            out[2] += state.isAir() ? 1 : 0;
                        }
                        case FLOOR -> {
                            out[5]++;
                            out[4] += !state.isAir() && state.getFluidState().isEmpty() ? 1 : 0;
                        }
                        default -> {
                        }
                    }
                }
            }
        }
        return out;
    }

    private static void checkFortressFrameBlocks(ServerLevel level, NetherFloorOverlayRegistry.Entry entry, Structure fortressStructure,
            Fortress fortress, List<String> failures) {
        NetherFloorOverlayPortalFramePiece frame = fortress.frame();
        if (frame == null) {
            failures.add("fortress at " + fortress.chunk() + " has no frame");
            return;
        }
        NetherFloorOverlayPortalFrameFit.Layout layout = frame.layout();
        NetherFloorOverlayFortressFit.Box write = layout.writeBox();
        int chunks = 0;
        for (int cx = write.minX() >> 4; cx <= write.maxX() >> 4; cx++) {
            for (int cz = write.minZ() >> 4; cz <= write.maxZ() >> 4; cz++) {
                level.getChunk(cx, cz);
                chunks++;
            }
        }
        StructureStart live = level.getChunk(fortress.chunk().x, fortress.chunk().z).getStartForStructure(fortressStructure);
        NetherFloorOverlayPortalFramePiece liveFrame = null;
        if (live != null && live.isValid()) {
            for (StructurePiece piece : live.getPieces()) {
                if (piece instanceof NetherFloorOverlayPortalFramePiece f) {
                    liveFrame = f;
                }
            }
        }
        boolean same = liveFrame != null && liveFrame.layout().equals(layout) && liveFrame.lit() == frame.lit();
        int[] blocks = frameBlocks(level, layout, frame.lit(), frame.portalAxis());
        int walkway = 0;
        int walkwayAir = 0;
        if (frame.fortressKind() == NetherFloorOverlayFortressPortal.Kind.ALCOVE) {
            // The shell column on the arm side of the doorway, at the walkway's three air rows, should be the arm's walkway.
            NetherFloorOverlayFortressFit.Box startBox = NetherFloorOverlayFortressStructure.boxOf(live == null
                    ? fortress.start().getPieces().get(0).getBoundingBox() : live.getPieces().get(0).getBoundingBox());
            for (int u : new int[] {-2, 5}) {
                for (int w = -2; w <= 2; w++) {
                    int x = layout.worldX(u, w) - startBox.minX();
                    int z = layout.worldZ(u, w) - startBox.minZ();
                    boolean arm = (x >= 8 && x <= 10) || (z >= 8 && z <= 10);
                    if (!arm) {
                        continue;
                    }
                    for (int v = 1; v <= 3; v++) {
                        walkway++;
                        if (level.getBlockState(new BlockPos(layout.worldX(u, w), layout.worldY(v), layout.worldZ(u, w))).isAir()) {
                            walkwayAir++;
                        }
                    }
                }
            }
        }
        LOGGER.info("NDQA frame fortress chunk {} {} {} frame {} ({} chunks built; live start has the same frame: {}): obsidian {}/14, "
                        + "interior {} {}/6, pocket clear {}/{}, floor solid {}/{}, POIs {}/6, walkway air beside the doorway {}/{}; "
                        + "highest write y {}; stand {} {} {}",
                fortress.chunk(), frame.fortressKind(), frame.lit() ? "lit" : "unlit", layout.frameBox(), chunks, same, blocks[0],
                frame.lit() ? "portal" : "air", blocks[1], blocks[2], blocks[3], blocks[4], blocks[5], blocks[6], walkwayAir, walkway,
                write.maxY(), layout.standX(), layout.standY(), layout.standZ());
        List<String> lines = new ArrayList<>();
        NetherFloorOverlayPortalFrameCommand.report(level, entry, frame, lines);
        for (String line : lines) {
            LOGGER.info("NDQA report {}", line.trim());
        }
        if (!same || blocks[0] != 14 || blocks[1] != 6 || blocks[2] != blocks[3] || blocks[4] != blocks[5]
                || (frame.lit() && blocks[6] != 6) || write.maxY() >= 0 || walkwayAir != walkway) {
            failures.add("fortress frame at " + fortress.chunk() + " incomplete on the actual blocks");
        }
    }

    private static int portalPoisNear(ServerLevel level, BlockPos centre, int radius) {
        return (int) level.getPoiManager().getInSquare(type -> type.is(PoiTypes.NETHER_PORTAL), centre, radius,
                PoiManager.Occupancy.ANY).count();
    }

    private static void travel(GameTestHelper helper, ServerLevel overworld, NetherFloorOverlayPortalFramePiece frame, String what,
            List<String> failures) {
        NetherFloorOverlayPortalFrameFit.Layout layout = frame.layout();
        BlockPos portalPos = new BlockPos(layout.worldX(1, 0), layout.worldY(1), layout.worldZ(1, 0));
        try {
            ServerPlayer player = helper.makeMockServerPlayerInLevel();
            double px = layout.alongX() ? layout.x() + 2.0 : layout.x() + 0.5;
            double pz = layout.alongX() ? layout.z() + 0.5 : layout.z() + 2.0;
            player.teleportTo(overworld, px, layout.worldY(1), pz, 0.0F, 0.0F);
            int before = portalPoisNear(overworld, portalPos, 32);
            DimensionTransition out = ((NetherPortalBlock) Blocks.NETHER_PORTAL).getPortalDestination(overworld, player, portalPos);
            if (out == null) {
                failures.add(what + ": vanilla gave no Nether destination");
                LOGGER.info("NDQA travel {}: no destination from {}", what, portalPos.toShortString());
                return;
            }
            player.changeDimension(out);
            if (player.level().dimension() != Level.NETHER) {
                failures.add(what + ": the player did not reach the Nether");
                LOGGER.info("NDQA travel {}: still in {}", what, player.level().dimension().location());
                return;
            }
            ServerLevel nether = (ServerLevel) player.level();
            BlockPos arrival = player.blockPosition();
            boolean inNetherPortal = nether.getBlockState(arrival).is(Blocks.NETHER_PORTAL)
                    || nether.getBlockState(arrival.above()).is(Blocks.NETHER_PORTAL);
            LOGGER.info("NDQA travel {} out: from Overworld portal {} feet y {} to Nether {} {} {} (in a Nether portal: {})", what,
                    portalPos.toShortString(), layout.worldY(1), String.format("%.2f", player.getX()), String.format("%.2f", player.getY()),
                    String.format("%.2f", player.getZ()), inNetherPortal);
            BlockPos target = NetherToOverworldReturnResolver.returnTarget(nether, overworld, player.getX(), player.getZ());
            DimensionTransition back = NetherToOverworldReturnResolver.resolve(nether, overworld, player);
            player.changeDimension(back);
            if (player.level().dimension() != Level.OVERWORLD) {
                failures.add(what + ": the player did not come back to the Overworld");
                LOGGER.info("NDQA travel {}: back failed, in {}", what, player.level().dimension().location());
                return;
            }
            BlockPos landing = player.blockPosition();
            NetherFloorOverlayFortressFit.Box interior = interiorBox(layout);
            boolean exact = landing.getX() >= interior.minX() && landing.getX() <= interior.maxX()
                    && landing.getZ() >= interior.minZ() && landing.getZ() <= interior.maxZ()
                    && landing.getY() >= interior.minY() && landing.getY() <= interior.maxY();
            int after = portalPoisNear(overworld, portalPos, 32);
            LOGGER.info("NDQA travel {} back: return target {} -> Overworld landing {} {} {} (block {}); generated interior x {}..{} y {}..{} "
                            + "z {}..{}; landed in the generated portal: {}; portal POIs within 32 blocks before {} after {}",
                    what, target.toShortString(), String.format("%.2f", player.getX()), String.format("%.2f", player.getY()),
                    String.format("%.2f", player.getZ()), landing.toShortString(), interior.minX(), interior.maxX(), interior.minY(), interior.maxY(),
                    interior.minZ(), interior.maxZ(), exact, before, after);
            if (!exact) {
                failures.add(what + ": the return landed at " + landing.toShortString() + ", not in the generated portal");
            }
            if (after != before) {
                failures.add(what + ": portal POIs near the generated portal changed from " + before + " to " + after);
            }
            player.discard();
        } catch (RuntimeException e) {
            LOGGER.info("NDQA travel {}: could not be exercised in the game test harness: {}", what, e.toString());
            failures.add(what + ": travel threw " + e);
        }
    }

    private static NetherFloorOverlayFortressFit.Box interiorBox(NetherFloorOverlayPortalFrameFit.Layout layout) {
        int ax = layout.worldX(1, 0);
        int bx = layout.worldX(2, 0);
        int az = layout.worldZ(1, 0);
        int bz = layout.worldZ(2, 0);
        return new NetherFloorOverlayFortressFit.Box(Math.min(ax, bx), layout.worldY(1), Math.min(az, bz), Math.max(ax, bx),
                layout.worldY(3), Math.max(az, bz));
    }
}
