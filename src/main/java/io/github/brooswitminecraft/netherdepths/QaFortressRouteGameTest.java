package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.placement.RandomSpreadStructurePlacement;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

/**
 * QA branch qa/fortress-portal-route only, never merged or shipped.
 *
 * <p>In the throwaway game test world (FreeTerraForged 1.0.0 deep preset, floor y -256, the seed the workflow passes,
 * overlay on at depth 64, native lava off, structures on): generates every overlay fortress start in a
 * {@value #FORTRESS_SIDE_BLOCKS} block square with the real structure code, and for each
 * <ul>
 *   <li>which kind of place its frame went to, and for a landing the route the generation-time search found;</li>
 *   <li>all twelve landing places: how many fit the site rule, and how many of those have a route (an alcove
 *       must have none with a route, a landing must be one with a route);</li>
 * </ul>
 * then builds the chunks around the nearest landings and alcoves and walks the actual generated blocks, with the same
 * movement rule, from the start crossing's walkway to the frame's pocket.
 */
@GameTestHolder(NetherDepthsMod.MODID)
@PrefixGameTestTemplate(false)
public final class QaFortressRouteGameTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int EXPECTED_MIN_Y = -256;
    private static final int FORTRESS_HALF_CHUNKS = 96;
    private static final int FORTRESS_SIDE_BLOCKS = FORTRESS_HALF_CHUNKS * 2 * 16;
    private static final int WALK_LANDINGS = 3;
    private static final int WALK_ALCOVES = 2;
    private static final int REAL_MAX_STANDS = 16384;

    private static final ResourceKey<StructureSet> FORTRESS_SET = ResourceKey.create(Registries.STRUCTURE_SET,
            ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "nether_floor_overlay_fortress"));

    private QaFortressRouteGameTest() {
    }

    record Fortress(ChunkPos chunk, StructureStart start, NetherFloorOverlayPortalFramePiece frame, int frames,
            List<NetherFloorOverlayFortressFit.Box> placed, NetherFloorOverlayFortressFit.Box startBox,
            Optional<NetherFloorOverlayFortressRoute.Route> route, int fitting, int fittingWithRoute, boolean chosenAmongRouted) {
        long distSq() {
            long x = chunk.getMinBlockX();
            long z = chunk.getMinBlockZ();
            return x * x + z * z;
        }
    }

    @GameTest(template = "qa_empty", timeoutTicks = 1200)
    public static void fortressPortalRoutes(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        ChunkGeneratorStructureState state = level.getChunkSource().getGeneratorState();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        long seed = level.getSeed();
        String expected = System.getProperty("netherdepths.qaSeed", "").trim();
        LOGGER.info("NDQA boot seed={} expectedSeed={} minY={} overlayActive={} band={} nativeLava={} fortress={} fortressPortal={} "
                        + "generateStructures={} lavaSeaTop={}",
                seed, expected, level.getMinBuildHeight(), entry != null,
                entry == null ? "none" : entry.bounds().lowerY() + ".." + entry.bounds().upperY(), NetherFloorOverlayConfig.nativeLava(),
                NetherFloorOverlayConfig.fortress(), NetherFloorOverlayConfig.fortressPortal(),
                level.getServer().getWorldData().worldGenOptions().generateStructures(),
                entry == null ? "n/a" : NetherFloorNativeLava.seaTopY(entry));
        if (expected.isEmpty() || seed != Long.parseLong(expected)) {
            helper.fail("NDQA stop: world seed is " + seed + ", not " + expected);
            return;
        }
        if (level.getMinBuildHeight() != EXPECTED_MIN_Y || entry == null) {
            helper.fail("NDQA stop: floor " + level.getMinBuildHeight() + ", overlay active " + (entry != null));
            return;
        }
        var sets = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET);
        Structure fortressStructure = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(NetherFloorOverlayFortressStructure.KEY);
        StructureSet fortressSet = sets.get(FORTRESS_SET);
        if (fortressStructure == null || fortressSet == null
                || !(fortressSet.placement() instanceof RandomSpreadStructurePlacement placement)) {
            helper.fail("NDQA stop: fortress structure or set missing");
            return;
        }

        List<String> failures = new ArrayList<>();
        List<Fortress> fortresses = new ArrayList<>();
        int attempts = 0;
        long t0 = System.currentTimeMillis();
        for (ChunkPos chunk : attemptChunks(seed, state, placement, FORTRESS_HALF_CHUNKS)) {
            attempts++;
            StructureStart start = fortressStructure.generate(level.registryAccess(), generator, generator.getBiomeSource(),
                    randomState, level.getStructureManager(), seed, chunk, 0, level, biome -> true);
            if (!start.isValid()) {
                continue;
            }
            NetherFloorOverlayPortalFramePiece frame = null;
            int frames = 0;
            List<StructurePiece> fortressPieces = new ArrayList<>();
            for (StructurePiece piece : start.getPieces()) {
                if (piece instanceof NetherFloorOverlayPortalFramePiece f) {
                    frame = f;
                    frames++;
                } else {
                    fortressPieces.add(piece);
                }
            }
            List<NetherFloorOverlayFortressFit.Box> placed = NetherFloorOverlayFortressStructure.boxesOf(fortressPieces);
            NetherFloorOverlayFortressFit.Box startBox = NetherFloorOverlayFortressStructure.boxOf(fortressPieces.get(0).getBoundingBox());
            NetherFloorOverlayFortressRoute.Terrain terrain = NetherFloorOverlayFortressStructure.routeTerrain(entry, randomState,
                    generator.getBiomeSource(), level.getMinBuildHeight(), NetherFloorOverlayFortressStructure.routeArea(placed),
                    NetherFloorOverlayConfig.nativeLava());
            Optional<NetherFloorOverlayFortressRoute.Route> route = Optional.empty();
            if (frame != null && frame.fortressKind() == NetherFloorOverlayFortressPortal.Kind.LANDING) {
                route = NetherFloorOverlayFortressRoute.find(placed, startBox, frame.layout(), frame.lit(), terrain);
            }
            // All twelve landing places, by the same site rule and route search, in fixed order.
            int walkway = NetherFloorOverlayFortressPortal.alcoveFloorY(startBox);
            int fitting = 0;
            int withRoute = 0;
            boolean chosenAmongRouted = false;
            for (NetherFloorOverlayPortalFrameFit.Layout probe
                    : NetherFloorOverlayFortressPortal.landingCandidates(NetherFloorOverlayFortressPortal.union(placed))) {
                boolean touches = false;
                for (NetherFloorOverlayFortressFit.Box piece : placed) {
                    touches |= NetherFloorOverlayFortressPortal.nearHorizontally(probe.writeBox(), piece, 1);
                }
                if (touches) {
                    continue;
                }
                Optional<NetherFloorOverlayPortalFrameFit.Layout> site = NetherFloorOverlayPortalFrameStructure.siteAt(entry, randomState,
                        generator.getBiomeSource(), level.getMinBuildHeight(), probe,
                        walkway + NetherFloorOverlayFortressPortal.LANDING_WINDOW, walkway - NetherFloorOverlayFortressPortal.LANDING_WINDOW,
                        null);
                if (site.isEmpty()) {
                    continue;
                }
                fitting++;
                boolean lit = frame != null && frame.lit();
                if (NetherFloorOverlayFortressRoute.find(placed, startBox, site.get(), lit, terrain).isPresent()) {
                    withRoute++;
                    chosenAmongRouted |= frame != null && site.get().equals(frame.layout());
                }
            }
            fortresses.add(new Fortress(chunk, start, frame, frames, placed, startBox, route, fitting, withRoute, chosenAmongRouted));
        }
        long landings = fortresses.stream().filter(f -> kind(f) == NetherFloorOverlayFortressPortal.Kind.LANDING).count();
        long alcoves = fortresses.stream().filter(f -> kind(f) == NetherFloorOverlayFortressPortal.Kind.ALCOVE).count();
        long wrong = fortresses.stream().filter(f -> f.frames() != 1).count();
        int fittingAll = fortresses.stream().mapToInt(Fortress::fitting).sum();
        int routedAll = fortresses.stream().mapToInt(Fortress::fittingWithRoute).sum();
        long alcoveWithFitting = fortresses.stream()
                .filter(f -> kind(f) == NetherFloorOverlayFortressPortal.Kind.ALCOVE && f.fitting() > 0).count();
        LOGGER.info("NDQA fortress {} fortresses from {} placement attempts in {} by {} blocks ({} ms); exactly one frame each: {}/{}; "
                        + "landing {}, alcove {}; landing places fitting the site rule {} of which with a walkable route {}; "
                        + "alcove fortresses that had a fitting but unreachable landing (the old rule's landing) {}",
                fortresses.size(), attempts, FORTRESS_SIDE_BLOCKS, FORTRESS_SIDE_BLOCKS, System.currentTimeMillis() - t0,
                fortresses.size() - wrong, fortresses.size(), landings, alcoves, fittingAll, routedAll, alcoveWithFitting);
        LOGGER.info("NDQA counts {}", NetherFloorOverlayFortressStructure.startCounts());
        if (wrong > 0) {
            failures.add(wrong + " fortresses without exactly one frame");
        }
        int inconsistent = 0;
        for (Fortress f : fortresses) {
            boolean ok = kind(f) == NetherFloorOverlayFortressPortal.Kind.ALCOVE
                    ? f.fittingWithRoute() == 0
                    : f.route().isPresent() && f.chosenAmongRouted();
            if (!ok) {
                inconsistent++;
            }
        }
        LOGGER.info("NDQA fortress consistency: alcove only where no landing has a route, landing only with a route: {}/{}",
                fortresses.size() - inconsistent, fortresses.size());
        if (inconsistent > 0) {
            failures.add(inconsistent + " fortresses whose choice disagrees with the route rule");
        }

        fortresses.sort(Comparator.comparingLong(Fortress::distSq));
        int routeLines = 0;
        for (Fortress f : fortresses) {
            if (kind(f) != NetherFloorOverlayFortressPortal.Kind.LANDING || routeLines >= 6) {
                continue;
            }
            routeLines++;
            NetherFloorOverlayFortressRoute.Route r = f.route().orElse(null);
            NetherFloorOverlayPortalFrameFit.Layout layout = f.frame().layout();
            LOGGER.info("NDQA route landing fortress chunk {} crossing {}: {} frame {}; stand {} {} {}; generation-time route {} steps "
                            + "({} standing places searched), leaves the crossing at {}; landing places fitting {} with route {}",
                    f.chunk(), f.startBox(), f.frame().lit() ? "lit" : "unlit", layout.frameBox(), layout.standX(), layout.standY(),
                    layout.standZ(), r == null ? "NONE" : r.steps(), r == null ? 0 : r.visited(),
                    r == null ? "n/a" : r.exitX() + " " + r.exitY() + " " + r.exitZ(), f.fitting(), f.fittingWithRoute());
        }
        for (Fortress f : fortresses.subList(0, Math.min(4, fortresses.size()))) {
            if (kind(f) == NetherFloorOverlayFortressPortal.Kind.ALCOVE) {
                NetherFloorOverlayPortalFrameFit.Layout layout = f.frame().layout();
                LOGGER.info("NDQA route alcove fortress chunk {} crossing {}: {} frame {}; stand {} {} {}; landing places fitting {} "
                                + "with route {}", f.chunk(), f.startBox(), f.frame().lit() ? "lit" : "unlit", layout.frameBox(),
                        layout.standX(), layout.standY(), layout.standZ(), f.fitting(), f.fittingWithRoute());
            }
        }

        // Walk the actual blocks, once the chunks around the crossing and the frame are fully generated.
        int walkedLandings = 0;
        int walkedAlcoves = 0;
        for (Fortress f : fortresses) {
            NetherFloorOverlayFortressPortal.Kind kind = kind(f);
            if (kind == null) {
                continue;
            }
            if (kind == NetherFloorOverlayFortressPortal.Kind.LANDING ? walkedLandings >= WALK_LANDINGS : walkedAlcoves >= WALK_ALCOVES) {
                continue;
            }
            if (kind == NetherFloorOverlayFortressPortal.Kind.LANDING) {
                walkedLandings++;
            } else {
                walkedAlcoves++;
            }
            int[] walk = walkActualBlocks(level, f.startBox(), f.frame().layout());
            LOGGER.info("NDQA walk {} fortress chunk {}: on the generated blocks, walkway to pocket {} in {} steps ({} standing places, "
                            + "{} chunks built), leaves the crossing at {} {} {}; magma floors on the route {}; generation-time route {} steps",
                    kind, f.chunk(), walk[0] >= 0 ? "reached" : "NOT reached", walk[0], walk[1], walk[2], walk[3], walk[4], walk[5],
                    walk[6], f.route().map(r -> String.valueOf(r.steps())).orElse("n/a"));
            if (walk[0] < 0) {
                failures.add(kind + " frame at " + f.chunk() + " not reachable on the generated blocks");
            }
        }

        LOGGER.info("NDQA result {}", failures.isEmpty() ? "PASS" : "FAIL " + failures);
        if (failures.isEmpty()) {
            helper.succeed();
        } else {
            helper.fail("NDQA " + String.join("; ", failures));
        }
    }

    private static NetherFloorOverlayFortressPortal.Kind kind(Fortress f) {
        return f.frame() == null ? null : f.frame().fortressKind();
    }

    /**
     * Breadth-first walk on the generated blocks from the crossing's walkway to the frame's pocket, by the route rule
     * (stand on a block with collision and no fluid, feet and head without collision, fluid or portal; steps of at most
     * one block up or down), within the same box as the generation-time search. Returns steps (or -1), standing places
     * searched, chunks built, the exit x, y, z and the number of magma floor blocks on the route.
     */
    private static int[] walkActualBlocks(ServerLevel level, NetherFloorOverlayFortressFit.Box start,
            NetherFloorOverlayPortalFrameFit.Layout landing) {
        NetherFloorOverlayFortressFit.Box write = landing.writeBox();
        NetherFloorOverlayFortressFit.Box pocket = landing.pocketBox();
        int m = NetherFloorOverlayFortressRoute.SEARCH_MARGIN;
        int minX = Math.min(start.minX(), write.minX()) - m;
        int maxX = Math.max(start.maxX(), write.maxX()) + m;
        int minZ = Math.min(start.minZ(), write.minZ()) - m;
        int maxZ = Math.max(start.maxZ(), write.maxZ()) + m;
        int walkFeet = NetherFloorOverlayFortressRoute.walkwayFeetY(start);
        int pocketFeet = landing.worldY(1);
        int minY = Math.min(walkFeet, pocketFeet) - NetherFloorOverlayFortressRoute.ROWS_BELOW;
        int maxY = Math.max(walkFeet, pocketFeet) + NetherFloorOverlayFortressRoute.ROWS_ABOVE;
        int chunks = 0;
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                level.getChunk(cx, cz);
                chunks++;
            }
        }
        Map<Long, Long> parent = new HashMap<>();
        Map<Long, Integer> steps = new HashMap<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        for (int px = 0; px <= start.maxX() - start.minX(); px++) {
            for (int pz = 0; pz <= start.maxZ() - start.minZ(); pz++) {
                if (NetherFloorOverlayFortressRoute.inWalkwayAir(px, pz) && stand(level, start.minX() + px, walkFeet, start.minZ() + pz)) {
                    long k = NetherFloorOverlayFortressRoute.key(start.minX() + px, walkFeet, start.minZ() + pz);
                    parent.put(k, k);
                    steps.put(k, 0);
                    queue.add(new int[] {start.minX() + px, walkFeet, start.minZ() + pz});
                }
            }
        }
        int[][] dirs = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
        int visited = 0;
        while (!queue.isEmpty() && visited < REAL_MAX_STANDS) {
            int[] at = queue.poll();
            visited++;
            long here = NetherFloorOverlayFortressRoute.key(at[0], at[1], at[2]);
            if (at[1] == pocketFeet && NetherFloorOverlayFortressRoute.contains(pocket, at[0], at[1], at[2])) {
                // Trace back for the exit and magma floors.
                int[] exit = {at[0], at[1], at[2]};
                int magma = 0;
                int[] p = at;
                long k = here;
                while (true) {
                    if (!NetherFloorOverlayFortressRoute.contains(start, p[0], p[1], p[2])) {
                        exit = p;
                    }
                    if (level.getBlockState(new BlockPos(p[0], p[1] - 1, p[2])).is(Blocks.MAGMA_BLOCK)) {
                        magma++;
                    }
                    long up = parent.get(k);
                    if (up == k) {
                        break;
                    }
                    k = up;
                    p = unpack(k);
                }
                return new int[] {steps.get(here), visited, chunks, exit[0], exit[1], exit[2], magma};
            }
            for (int[] d : dirs) {
                int nx = at[0] + d[0];
                int nz = at[2] + d[1];
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) {
                    continue;
                }
                for (int dy : new int[] {0, 1, -1}) {
                    int ny = at[1] + dy;
                    if (ny < minY || ny > maxY || !stand(level, nx, ny, nz)) {
                        continue;
                    }
                    if (dy == 1 && !clear(level, at[0], at[1] + 2, at[2])) {
                        continue;
                    }
                    if (dy == -1 && !clear(level, nx, at[1] + 1, nz)) {
                        continue;
                    }
                    long next = NetherFloorOverlayFortressRoute.key(nx, ny, nz);
                    if (parent.putIfAbsent(next, here) == null) {
                        steps.put(next, steps.get(here) + 1);
                        queue.add(new int[] {nx, ny, nz});
                    }
                }
            }
        }
        return new int[] {-1, visited, chunks, 0, 0, 0, 0};
    }

    private static int[] unpack(long key) {
        int x = (int) (key >> 38);
        int z = (int) ((key >> 12) & 0x3FFFFFF) << 6 >> 6;
        int y = (int) (key & 0xFFF) << 20 >> 20;
        return new int[] {x, y, z};
    }

    private static boolean stand(ServerLevel level, int x, int y, int z) {
        BlockPos floor = new BlockPos(x, y - 1, z);
        BlockState below = level.getBlockState(floor);
        boolean solid = below.getFluidState().isEmpty() && !below.getCollisionShape(level, floor).isEmpty();
        return solid && clear(level, x, y, z) && clear(level, x, y + 1, z);
    }

    private static boolean clear(ServerLevel level, int x, int y, int z) {
        BlockPos pos = new BlockPos(x, y, z);
        BlockState state = level.getBlockState(pos);
        return state.getFluidState().isEmpty() && !state.is(Blocks.NETHER_PORTAL) && !state.is(Blocks.FIRE)
                && !state.is(Blocks.SOUL_FIRE) && state.getCollisionShape(level, pos).isEmpty();
    }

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
}
