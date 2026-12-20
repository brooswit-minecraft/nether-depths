package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

/**
 * QA branch qa/nether-depths-combo only (#19 biome terrain + #21 walkable tower + #24 ores + #25 lava pools), never
 * merged or shipped.
 *
 * <p>In the throwaway game test world, built from FreeTerraForged 1.0.0's deep preset (floor y -256) with
 * seed 500500500, the overlay on for the Overworld at depth 64 and native lava off, this finds the nearest
 * natural Nether Spire site to x 0, z 0 at the normal rarity (regions in rings, at most
 * {@value #REGION_RADIUS} out), lets normal generation build the chunks it covers (at most
 * {@value #MAX_CHUNKS}), and then checks the dungeon tower on the blocks actually in the world: the route
 * from the surface entrance down to the band exit and back and up to the top storey, three clear rows over
 * every step, every storey's way up and down, and that no air of the route was filled by a later pass. Then it
 * walks on from the exit landing onto the natural band floor (no spire blocks under foot) at least
 * {@value #NATURAL_REACH} blocks out and back, and finds a wide storey's farthest side-room floor reachable
 * from the main route, so the player test has entrance, side-room and exit waypoints. It also walks #25's Basalt
 * Deltas route, then lets the exit and route chunks tick for {@value #FLUID_TICKS} game ticks (lava flows, with
 * or without Flowing Fluids on the classpath) and walks the exit and the route again.
 */
@GameTestHolder(NetherDepthsMod.MODID)
@PrefixGameTestTemplate(false)
public final class QaSpireTowerGameTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long EXPECTED_SEED = 500500500L;
    private static final int EXPECTED_MIN_Y = -256;
    private static final int REGION_RADIUS = 3;
    private static final int MAX_CHUNKS = 100;
    private static final int NATURAL_REACH = 16;
    private static final int NATURAL_BOX = 28;
    private static final int FLUID_TICKS = 1200;
    // #25's QA Basalt Deltas route on this seed (stand positions); support blocks are one lower.
    private static final NetherFloorSpireRoute.Pos BASALT_FROM = new NetherFloorSpireRoute.Pos(-170, -243, 199);
    private static final NetherFloorSpireRoute.Pos BASALT_TO = new NetherFloorSpireRoute.Pos(-132, -249, 169);

    private QaSpireTowerGameTest() {
    }

    @GameTest(template = "qa_empty", timeoutTicks = 2400)
    public static void naturalSpireTowerIsWalkable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        LOGGER.info("NDQA mods {} lavaPools={} poolsActive={} bandOres={}",
                net.neoforged.fml.ModList.get().getMods().stream().map(m -> m.getModId() + "@" + m.getVersion())
                        .filter(m -> !m.startsWith("minecraft@") && !m.startsWith("neoforge@")).toList(),
                NetherFloorOverlayConfig.lavaPools(), NetherFloorBandLava.activeFor(generator), NetherFloorOverlayConfig.bandOres());
        LOGGER.info("NDQA boot seed={} minY={} maxYExclusive={} overlayActive={} band={} nativeLava={} spire={} "
                        + "spireRegionChunks={} spireChance={} spireTestEveryRegion={}",
                level.getSeed(), level.getMinBuildHeight(), level.getMaxBuildHeight(), entry != null,
                entry == null ? "none" : entry.bounds().lowerY() + ".." + entry.bounds().upperY(),
                NetherFloorOverlayConfig.nativeLava(), NetherFloorOverlayConfig.spire(),
                NetherFloorOverlayConfig.spireRegionChunks(), NetherFloorOverlayConfig.spireChance(),
                NetherFloorOverlayConfig.spireTestEveryRegion());
        if (level.getSeed() != EXPECTED_SEED || level.getMinBuildHeight() != EXPECTED_MIN_Y || entry == null
                || NetherFloorOverlayConfig.nativeLava() || NetherFloorOverlayConfig.spireTestEveryRegion()
                || !NetherFloorBandLava.activeFor(generator)) {
            helper.fail("NDQA stop: not the expected QA world (seed, floor, overlay, native lava sea off, lava pools on, no test override)");
            return;
        }
        StructureSet set = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(NetherFloorSpireCommand.SET);
        Structure structure = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(NetherFloorSpireStructure.KEY);
        if (set == null || structure == null || !(set.placement() instanceof NetherFloorSpirePlacement placement)) {
            helper.fail("NDQA stop: the spire structure or its placement is not loaded");
            return;
        }
        int salt = placement.spireSalt();
        int regionChunks = NetherFloorOverlayConfig.spireRegionChunks();
        double chance = NetherFloorOverlayConfig.spireChance();
        long seed = level.getSeed();

        NetherFloorSpireStructure.Site site = null;
        ChunkPos siteChunk = null;
        search:
        for (int ring = 0; ring <= REGION_RADIUS; ring++) {
            for (int rx = -ring; rx <= ring; rx++) {
                for (int rz = -ring; rz <= ring; rz++) {
                    if (Math.max(Math.abs(rx), Math.abs(rz)) != ring
                            || !NetherFloorSpireMath.rollPasses(seed, salt, rx, rz, chance)) {
                        continue;
                    }
                    ChunkPos chunk = new ChunkPos(NetherFloorSpireMath.candidateChunkX(seed, salt, rx, rz, regionChunks),
                            NetherFloorSpireMath.candidateChunkZ(seed, salt, rx, rz, regionChunks));
                    NetherFloorSpireStructure.Evaluation evaluation = NetherFloorSpireStructure.evaluate(entry, generator,
                            generator.getBiomeSource(), randomState, level, seed, chunk);
                    if (evaluation.site() == null) {
                        LOGGER.info("NDQA candidate region {},{} chunk {},{}: no spire ({}; {})", rx, rz, chunk.x, chunk.z,
                                evaluation.rejection(), evaluation.detail());
                        continue;
                    }
                    NetherFloorSpireShape s = evaluation.site().shape();
                    LOGGER.info("NDQA candidate region {},{} chunk {},{}: SPIRE centre {} {}, root y {}, surface y {}, top y {}, {}",
                            rx, rz, chunk.x, chunk.z, s.centerX(), s.centerZ(), s.rootY(), s.surfaceY(), s.topY(), s.tower());
                    site = evaluation.site();
                    siteChunk = chunk;
                    break search;
                }
            }
        }
        if (site == null) {
            helper.fail("NDQA stop: no valid spire site within " + REGION_RADIUS + " regions of 0,0");
            return;
        }

        LevelChunk startChunk = level.getChunk(siteChunk.x, siteChunk.z);
        StructureStart start = startChunk.getStartForStructure(structure);
        if (start == null || !start.isValid() || start.getPieces().isEmpty()
                || !(start.getPieces().get(0) instanceof NetherFloorSpirePiece first)) {
            LOGGER.info("NDQA diag start counts: {}", NetherFloorSpireStructure.startCounts());
            helper.fail("NDQA stop: generation wrote no spire start in chunk " + siteChunk.x + "," + siteChunk.z);
            return;
        }
        NetherFloorSpireShape shape = first.shape();
        BoundingBox box = start.getBoundingBox();
        int minCx = box.minX() >> 4;
        int maxCx = box.maxX() >> 4;
        int minCz = box.minZ() >> 4;
        int maxCz = box.maxZ() >> 4;
        int chunkCount = (maxCx - minCx + 1) * (maxCz - minCz + 1);
        LOGGER.info("NDQA start chunk {},{} box x {}..{} y {}..{} z {}..{}, {} chunks, {} pieces, saved layout {} (planned {})",
                siteChunk.x, siteChunk.z, box.minX(), box.maxX(), box.minY(), box.maxY(), box.minZ(), box.maxZ(), chunkCount,
                start.getPieces().size(), shape.tower(), shape.tower() != null && shape.tower().equals(site.shape().tower())
                        ? "same" : "DIFFERENT");
        if (chunkCount > MAX_CHUNKS || shape.tower() == null) {
            helper.fail("NDQA stop: " + chunkCount + " chunks or no tower layout");
            return;
        }
        // The start chunk is already built (to read the start); build the rest outside-in, corners first.
        List<ChunkPos> order = new ArrayList<>();
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                order.add(new ChunkPos(cx, cz));
            }
        }
        final ChunkPos centreChunk = siteChunk;
        order.sort((a, b) -> Integer.compare(b.getChessboardDistance(centreChunk), a.getChessboardDistance(centreChunk)));
        StringBuilder built = new StringBuilder();
        for (ChunkPos c : order) {
            level.getChunk(c.x, c.z);
            built.append(' ').append(c.x).append(',').append(c.z);
        }
        LOGGER.info("NDQA tower chunks built in order:{}", built);

        NetherFloorSpireShape.Tower t = shape.tower();
        NetherFloorSpireRoute.Pos in = NetherFloorSpireRoute.entrance(shape);
        NetherFloorSpireRoute.Pos out = NetherFloorSpireRoute.exit(shape);
        LOGGER.info("NDQA tower entrance apron end {} {} {} (stand y {}), facing {}; exit landing {} {} {} (stand y {}), facing {}, "
                        + "from storey floor y {}, stairs {}; storeys {} from floor y {} to top floor y {} (ceiling y {}), top radius {}",
                in.x(), in.y(), in.z(), in.y() + 1, t.entranceDir(), out.x(), out.y(), out.z(), out.y() + 1, t.exitDir(),
                t.exitFloorY(), Math.abs(t.exitLandingY() - t.exitFloorY()), shape.highestStorey() - shape.lowestStorey() + 1,
                shape.lowestFloorY(), shape.storeyFloor(shape.highestStorey()), shape.ceilingY(),
                String.format("%.2f", shape.storeyRadius(shape.highestStorey())));

        NetherFloorSpireRoute.Report report = NetherFloorSpireCommand.routeReport(level, shape);
        LOGGER.info("NDQA route down {} steps, up {} steps, to top {} steps; min clear rows {}; storeys {} without up {} without down {}{}; ok {}",
                report.down() == null ? "BLOCKED" : report.down().size(), report.up() == null ? "BLOCKED" : report.up().size(),
                report.top() == null ? "BLOCKED" : report.top().size(), report.minHeadroom(), report.storeysChecked(),
                report.storeysWithoutUp(), report.storeysWithoutDown(),
                report.firstStoreyFailing() == Integer.MIN_VALUE ? "" : " (first failing floor y " + report.firstStoreyFailing() + ")",
                report.ok());
        if (report.down() != null) {
            List<NetherFloorSpireRoute.Pos> down = report.down();
            StringBuilder points = new StringBuilder();
            for (int i = 0; i < down.size(); i += Math.max(1, down.size() / 8)) {
                NetherFloorSpireRoute.Pos p = down.get(i);
                points.append(' ').append(p.x()).append(' ').append(p.y()).append(' ').append(p.z()).append(';');
            }
            NetherFloorSpireRoute.Pos last = down.get(down.size() - 1);
            points.append(" end ").append(last.x()).append(' ').append(last.y()).append(' ').append(last.z());
            LOGGER.info("NDQA route samples (support blocks):{}", points);
        }

        // Beyond the lower corridor: from the exit landing out onto natural floor and back.
        NetherFloorSpireRoute.Pos outsideGoal = null;
        boolean outsideBack = false;
        if (report.down() != null) {
            outsideGoal = beyondExit(helper, level, shape, out, entry);
            outsideBack = outsideGoal != null && naturalWalk(level, shape, outsideGoal, out, entry, p -> p.equals(out)) != null;
            LOGGER.info("NDQA outside back from natural floor to the exit landing: {}", outsideBack ? "walkable" : "BLOCKED");
        }
        NetherFloorSpireRoute.Pos room = sideRoom(level, shape);

        // Interior not filled: every block of the protected boxes compared with the shape, air and stairs included.
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int expectedAir = 0;
        int filledAir = 0;
        int otherMismatch = 0;
        int skippedNull = 0;
        StringBuilder firstFilled = new StringBuilder();
        for (int[] b : shape.protectedBoxes()) {
            for (int x = b[0]; x <= b[3]; x++) {
                for (int z = b[2]; z <= b[5]; z++) {
                    for (int y = b[1]; y <= b[4]; y++) {
                        NetherFloorSpireShape.Material material = shape.materialAt(x, y, z);
                        if (material == null) {
                            skippedNull++;
                            continue;
                        }
                        BlockState state = level.getBlockState(pos.set(x, y, z));
                        if (material == NetherFloorSpireShape.Material.AIR) {
                            expectedAir++;
                            if (!state.isAir()) {
                                filledAir++;
                                if (firstFilled.length() < 200) {
                                    firstFilled.append(' ').append(x).append(' ').append(y).append(' ').append(z).append('=')
                                            .append(state.getBlock().getName().getString()).append(';');
                                }
                            }
                        } else if (state != NetherFloorSpirePiece.stateFor(material)) {
                            otherMismatch++;
                        }
                    }
                }
            }
        }
        LOGGER.info("NDQA interior protected boxes: air expected {}, filled {}{}; other blocks differing {}; no spire block {}",
                expectedAir, filledAir, filledAir == 0 ? "" : " (first:" + firstFilled + ")", otherMismatch, skippedNull);

        CommandSourceStack source = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput()
                .withPosition(Vec3.atCenterOf(new BlockPos(shape.centerX(), shape.topY() + 2, shape.centerZ())));
        int reported = NetherFloorSpireCommand.run(source, Math.max(maxCx - minCx, maxCz - minCz) + 1);
        LOGGER.info("NDQA summary reported={} routeOk={} filledAir={} outsideOk={} tp entrance {} {} {} tp exit {} {} {}",
                reported, report.ok(), filledAir, outsideGoal != null && outsideBack, in.x(), in.y() + 1, in.z(), out.x(), out.y() + 1,
                out.z());
        LOGGER.info("NDQA waypoints entrance {} {} {}; side room {}; exit landing {} {} {}; natural floor {}", in.x(), in.y() + 1,
                in.z(), room == null ? "none" : room.x() + " " + (room.y() + 1) + " " + room.z(), out.x(), out.y() + 1, out.z(),
                outsideGoal == null ? "none" : outsideGoal.x() + " " + (outsideGoal.y() + 1) + " " + outsideGoal.z());
        if (reported < 1 || !report.ok() || filledAir > 0) {
            helper.fail("NDQA result: tower not walkable (reported " + reported + ", route ok " + report.ok() + ", filled air "
                    + filledAir + ")");
            return;
        }
        final String earlier = (outsideGoal == null ? " natural floor not reached;" : !outsideBack ? " no way back from natural floor;" : "")
                + (room == null ? " no side room;" : "");
        // #25's Basalt Deltas route, and a fluid-tick pass over the exit and the route.
        NetherFloorSpireRoute.Pos mid = new NetherFloorSpireRoute.Pos((BASALT_FROM.x() + BASALT_TO.x()) / 2, BASALT_FROM.y(),
                (BASALT_FROM.z() + BASALT_TO.z()) / 2);
        int boxX = Math.abs(BASALT_FROM.x() - BASALT_TO.x()) / 2 + 12;
        int boxZ = Math.abs(BASALT_FROM.z() - BASALT_TO.z()) / 2 + 12;
        List<ChunkPos> ticking = new ArrayList<>();
        for (int cx = (mid.x() - boxX) >> 4; cx <= (mid.x() + boxX) >> 4; cx++) {
            for (int cz = (mid.z() - boxZ) >> 4; cz <= (mid.z() + boxZ) >> 4; cz++) {
                ticking.add(new ChunkPos(cx, cz));
            }
        }
        int r = (NATURAL_BOX >> 4) + 1;
        for (int cx = (out.x() >> 4) - r; cx <= (out.x() >> 4) + r; cx++) {
            for (int cz = (out.z() >> 4) - r; cz <= (out.z() >> 4) + r; cz++) {
                ticking.add(new ChunkPos(cx, cz));
            }
        }
        for (ChunkPos c : ticking) {
            level.getChunk(c.x, c.z);
        }
        boolean basaltOk = basaltRoute(level, mid, boxX, boxZ, entry, "before ticks");
        int[] lavaBefore = {lavaNear(level, out, 8), lavaNear(level, mid, Math.max(boxX, boxZ))};
        LOGGER.info("NDQA fluids before ticks: lava within 8 of the exit landing {}, in the basalt route box {}", lavaBefore[0],
                lavaBefore[1]);
        for (ChunkPos c : ticking) {
            level.setChunkForced(c.x, c.z, true); // throwaway QA world only, so the fluids actually tick
        }
        final NetherFloorSpireRoute.Pos goalFinal = outsideGoal;
        final NetherFloorSpireRoute.Pos outFinal = out;
        final boolean basaltBefore = basaltOk;
        helper.runAfterDelay(FLUID_TICKS, () -> {
            int lavaExit = lavaNear(level, outFinal, 8);
            int lavaRoute = lavaNear(level, mid, Math.max(boxX, boxZ));
            boolean exitThere = goalFinal != null
                    && naturalWalk(level, shape, outFinal, outFinal, entry, p -> p.equals(goalFinal)) != null;
            boolean exitBack = goalFinal != null
                    && naturalWalk(level, shape, goalFinal, outFinal, entry, p -> p.equals(outFinal)) != null;
            boolean basaltAfter = basaltRoute(level, mid, boxX, boxZ, entry, "after " + FLUID_TICKS + " ticks");
            LOGGER.info("NDQA fluids after {} ticks: lava within 8 of the exit landing {} (was {}), in the basalt route box {} (was {}); "
                            + "exit landing to natural floor {}, back {}; basalt route {} (was {})", FLUID_TICKS, lavaExit, lavaBefore[0],
                    lavaRoute, lavaBefore[1], exitThere ? "walkable" : "BLOCKED", exitBack ? "walkable" : "BLOCKED",
                    basaltAfter ? "walkable" : "BLOCKED", basaltBefore ? "walkable" : "BLOCKED");
            for (ChunkPos c : ticking) {
                level.setChunkForced(c.x, c.z, false);
            }
            if (!earlier.isEmpty() || !exitThere || !exitBack || !basaltAfter || !basaltBefore) {
                helper.fail("NDQA result:" + earlier + " after fluid ticks exit " + exitThere + "/" + exitBack + ", basalt route "
                        + basaltBefore + "/" + basaltAfter);
                return;
            }
            helper.succeed();
        });
    }

    /** #25's Basalt Deltas route walked on this world's blocks, never standing in or on lava. */
    private static boolean basaltRoute(ServerLevel level, NetherFloorSpireRoute.Pos mid, int boxX, int boxZ,
            NetherFloorOverlayRegistry.Entry entry, String when) {
        List<NetherFloorSpireRoute.Pos> path = naturalWalk(level, BASALT_FROM, mid, boxX, boxZ, entry, p -> p.equals(BASALT_TO));
        if (path == null) {
            NetherFloorSpireRoute.Blocks blocks = naturalBlocks(level);
            LOGGER.info("NDQA basalt route {}: BLOCKED from {} {} {} (start support {}, head {} {}) to {} {} {}", when, BASALT_FROM.x(),
                    BASALT_FROM.y() + 1, BASALT_FROM.z(), blocks.at(BASALT_FROM.x(), BASALT_FROM.y(), BASALT_FROM.z()),
                    blocks.at(BASALT_FROM.x(), BASALT_FROM.y() + 1, BASALT_FROM.z()),
                    blocks.at(BASALT_FROM.x(), BASALT_FROM.y() + 2, BASALT_FROM.z()), BASALT_TO.x(), BASALT_TO.y() + 1, BASALT_TO.z());
            return false;
        }
        StringBuilder pts = new StringBuilder();
        int nearLava = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < path.size(); i++) {
            NetherFloorSpireRoute.Pos p = path.get(i);
            if (lavaNear(level, p, 3) > 0) {
                nearLava++;
            }
            if (i % Math.max(1, path.size() / 8) == 0 || i == path.size() - 1) {
                pts.append(' ').append(p.x()).append(' ').append(p.y() + 1).append(' ').append(p.z()).append(';');
            }
        }
        String biome = level.getBiome(pos.set(mid.x(), mid.y() + 1, mid.z())).unwrapKey().map(k -> k.location().getPath()).orElse("?");
        LOGGER.info("NDQA basalt route {}: {} steps, {} of {} places within 3 of lava, mid biome {}; stand:{}", when, path.size() - 1,
                nearLava, path.size(), biome, pts);
        return true;
    }

    /** Lava blocks (source or flowing) within a cube of half-size {@code r} round {@code p}. */
    private static int lavaNear(ServerLevel level, NetherFloorSpireRoute.Pos p, int r) {
        int n = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = p.x() - r; x <= p.x() + r; x++) {
            for (int z = p.z() - r; z <= p.z() + r; z++) {
                if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                    continue;
                }
                for (int y = p.y() - r; y <= p.y() + r; y++) {
                    if (level.getFluidState(pos.set(x, y, z)).is(net.minecraft.tags.FluidTags.LAVA)) {
                        n++;
                    }
                }
            }
        }
        return n;
    }

    /** World blocks as a player walks them outside the tower: plants and other blocks with no collision count as air. */
    private static NetherFloorSpireRoute.Blocks naturalBlocks(ServerLevel level) {
        NetherFloorSpireRoute.Blocks base = NetherFloorSpireCommand.worldBlocks(level);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return (x, y, z) -> {
            NetherFloorSpireRoute.Kind kind = base.at(x, y, z);
            if (kind != NetherFloorSpireRoute.Kind.OTHER || level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                return kind;
            }
            BlockState state = level.getBlockState(pos.set(x, y, z));
            return state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty()
                    ? NetherFloorSpireRoute.Kind.AIR : kind;
        };
    }

    /** Standing on a block the spire did not write (outside its outline and its protected boxes). */
    private static boolean natural(NetherFloorSpireShape shape, NetherFloorSpireRoute.Pos p) {
        return !shape.isProtected(p.x(), p.y(), p.z()) && shape.materialAt(p.x(), p.y(), p.z()) == null;
    }

    /** Two clear rows (a player's height) and the same steps as the tower route, inside a box round the landing. */
    private static List<NetherFloorSpireRoute.Pos> naturalWalk(ServerLevel level, NetherFloorSpireShape shape,
            NetherFloorSpireRoute.Pos from, NetherFloorSpireRoute.Pos landing, NetherFloorOverlayRegistry.Entry entry,
            java.util.function.Predicate<NetherFloorSpireRoute.Pos> goal) {
        return naturalWalk(level, from, landing, NATURAL_BOX, NATURAL_BOX, entry, goal);
    }

    private static List<NetherFloorSpireRoute.Pos> naturalWalk(ServerLevel level, NetherFloorSpireRoute.Pos from,
            NetherFloorSpireRoute.Pos landing, int boxX, int boxZ, NetherFloorOverlayRegistry.Entry entry,
            java.util.function.Predicate<NetherFloorSpireRoute.Pos> goal) {
        NetherFloorSpireRoute.Blocks blocks = naturalBlocks(level);
        int lower = (int) Math.floor(entry.bounds().lowerY());
        int upper = (int) Math.ceil(entry.bounds().upperY());
        java.util.Map<NetherFloorSpireRoute.Pos, NetherFloorSpireRoute.Pos> previous = new java.util.HashMap<>();
        java.util.ArrayDeque<NetherFloorSpireRoute.Pos> queue = new java.util.ArrayDeque<>();
        previous.put(from, from);
        queue.add(from);
        while (!queue.isEmpty() && previous.size() < 200_000) {
            NetherFloorSpireRoute.Pos p = queue.poll();
            if (goal.test(p)) {
                List<NetherFloorSpireRoute.Pos> path = new ArrayList<>();
                for (NetherFloorSpireRoute.Pos q = p; ; q = previous.get(q)) {
                    path.add(q);
                    if (q.equals(from)) {
                        break;
                    }
                }
                java.util.Collections.reverse(path);
                return path;
            }
            for (int d = 0; d < 4; d++) {
                for (int dy = -1; dy <= 1; dy++) {
                    NetherFloorSpireRoute.Pos q = new NetherFloorSpireRoute.Pos(p.x() + NetherFloorSpireShape.DX[d], p.y() + dy,
                            p.z() + NetherFloorSpireShape.DZ[d]);
                    if (Math.abs(q.x() - landing.x()) > boxX || Math.abs(q.z() - landing.z()) > boxZ
                            || q.y() < lower || q.y() > upper + 8 || previous.containsKey(q)) {
                        continue;
                    }
                    // Natural floor: two clear rows to stand, a step without a jump (the tower's own rule), or an ordinary
                    // one-block jump up with a third clear row over the lower place; never into or onto fluid.
                    if (!blocks.at(q.x(), q.y(), q.z()).support() || blocks.at(q.x(), q.y() + 1, q.z()) != NetherFloorSpireRoute.Kind.AIR
                            || blocks.at(q.x(), q.y() + 2, q.z()) != NetherFloorSpireRoute.Kind.AIR) {
                        continue;
                    }
                    if (!NetherFloorSpireRoute.step(blocks, p, q)) {
                        boolean jumpUp = q.y() == p.y() + 1 && blocks.at(p.x(), p.y() + 3, p.z()) == NetherFloorSpireRoute.Kind.AIR;
                        boolean dropDown = q.y() == p.y() - 1 && blocks.at(q.x(), q.y() + 3, q.z()) == NetherFloorSpireRoute.Kind.AIR;
                        if (!jumpUp && !dropDown) {
                            continue;
                        }
                    }
                    previous.put(q, p);
                    queue.add(q);
                }
            }
        }
        return null;
    }

    /** The nearest natural standing place at least {@value #NATURAL_REACH} blocks from the landing, walked to. */
    private static NetherFloorSpireRoute.Pos beyondExit(GameTestHelper helper, ServerLevel level, NetherFloorSpireShape shape,
            NetherFloorSpireRoute.Pos landing, NetherFloorOverlayRegistry.Entry entry) {
        int r = (NATURAL_BOX >> 4) + 1;
        for (int cx = (landing.x() >> 4) - r; cx <= (landing.x() >> 4) + r; cx++) {
            for (int cz = (landing.z() >> 4) - r; cz <= (landing.z() >> 4) + r; cz++) {
                level.getChunk(cx, cz);
            }
        }
        List<NetherFloorSpireRoute.Pos> path = naturalWalk(level, shape, landing, landing, entry,
                p -> natural(shape, p) && Math.max(Math.abs(p.x() - landing.x()), Math.abs(p.z() - landing.z())) >= NATURAL_REACH);
        if (path == null) {
            // What the walk did reach, and the natural floor heights straight out from the landing.
            int[] reach = {0, 0, 0};
            NetherFloorSpireRoute.Pos[] farthest = {landing};
            naturalWalk(level, shape, landing, landing, entry, p -> {
                reach[0]++;
                int d = Math.max(Math.abs(p.x() - landing.x()), Math.abs(p.z() - landing.z()));
                if (natural(shape, p)) {
                    reach[1]++;
                }
                if (d > reach[2]) {
                    reach[2] = d;
                    farthest[0] = p;
                }
                return false;
            });
            NetherFloorSpireRoute.Blocks blocks = naturalBlocks(level);
            int dir = shape.tower().exitDir();
            StringBuilder profile = new StringBuilder();
            for (int d = 0; d <= 20; d += 2) {
                int x = landing.x() + NetherFloorSpireShape.DX[dir] * d;
                int z = landing.z() + NetherFloorSpireShape.DZ[dir] * d;
                profile.append(" d").append(d).append(':');
                int found = 0;
                for (int y = landing.y() + 8; y >= entry.bounds().lowerY() && found < 3; y--) {
                    if (blocks.at(x, y, z).support() && blocks.at(x, y + 1, z) == NetherFloorSpireRoute.Kind.AIR
                            && blocks.at(x, y + 2, z) == NetherFloorSpireRoute.Kind.AIR) {
                        profile.append(found == 0 ? "" : ",").append(y + 1);
                        found++;
                    }
                }
                if (found == 0) {
                    profile.append('-');
                }
            }
            NetherFloorSpireRoute.Pos f = farthest[0];
            LOGGER.info("NDQA outside from the exit landing {} {} {}: no natural floor {} blocks out within {} (BLOCKED); landing "
                            + "support {} head {} {}; reached {} places ({} natural), farthest {} {} {} at {}; stand heights straight out:{}",
                    landing.x(), landing.y() + 1, landing.z(), NATURAL_REACH, NATURAL_BOX,
                    blocks.at(landing.x(), landing.y(), landing.z()), blocks.at(landing.x(), landing.y() + 1, landing.z()),
                    blocks.at(landing.x(), landing.y() + 2, landing.z()), reach[0], reach[1], f.x(), f.y() + 1, f.z(), reach[2], profile);
            return null;
        }
        int firstNatural = -1;
        int jumps = 0;
        String junction = "";
        NetherFloorSpireRoute.Blocks walkBlocks = naturalBlocks(level);
        for (int i = 1; i < path.size(); i++) {
            NetherFloorSpireRoute.Pos a = path.get(i - 1);
            NetherFloorSpireRoute.Pos b = path.get(i);
            boolean plain = NetherFloorSpireRoute.step(walkBlocks, a, b);
            if (!plain) {
                jumps++; // a one-block climb or drop: a jump on the way back or the way out
            }
            if (junction.isEmpty() && natural(shape, b)) {
                junction = (plain ? "no jump" : "one-block " + (b.y() > a.y() ? "climb" : "drop")) + " from " + a.x() + " " + (a.y() + 1)
                        + " " + a.z() + " to " + b.x() + " " + (b.y() + 1) + " " + b.z();
            }
        }
        LOGGER.info("NDQA outside junction tower to natural floor: {}; one-block steps on the walk out {} of {}", junction, jumps,
                path.size() - 1);
        StringBuilder floor = new StringBuilder();
        java.util.Map<String, Integer> blocksUnder = new java.util.TreeMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < path.size(); i++) {
            NetherFloorSpireRoute.Pos p = path.get(i);
            if (firstNatural < 0 && natural(shape, p)) {
                firstNatural = i;
            }
            if (natural(shape, p)) {
                blocksUnder.merge(net.minecraft.core.registries.BuiltInRegistries.BLOCK
                        .getKey(level.getBlockState(pos.set(p.x(), p.y(), p.z())).getBlock()).getPath(), 1, Integer::sum);
            }
            if (i % Math.max(1, path.size() / 6) == 0 || i == path.size() - 1) {
                floor.append(' ').append(p.x()).append(' ').append(p.y() + 1).append(' ').append(p.z()).append(';');
            }
        }
        NetherFloorSpireRoute.Pos goal = path.get(path.size() - 1);
        String biome = level.getBiome(pos.set(goal.x(), goal.y() + 1, goal.z())).unwrapKey().map(k -> k.location().toString())
                .orElse("?");
        // How much natural floor is walkable from there: a floor, not a ledge.
        int[] area = {0};
        naturalWalk(level, shape, goal, landing, entry, p -> {
            if (natural(shape, p)) {
                area[0]++;
            }
            return area[0] >= 400;
        });
        LOGGER.info("NDQA outside from the exit landing {} {} {}: natural floor {} {} {} in {} after {} steps (first natural step {}); "
                        + "blocks under foot {}; natural standing places walkable from there {}{}; path (stand):{}",
                landing.x(), landing.y() + 1, landing.z(), goal.x(), goal.y() + 1, goal.z(), biome, path.size() - 1, firstNatural,
                blocksUnder, area[0], area[0] >= 400 ? "+" : "", floor);
        return goal;
    }

    /** Over every storey wide enough for side rooms: the farthest floor place walkable from its walkway on that storey. */
    private static NetherFloorSpireRoute.Pos sideRoom(ServerLevel level, NetherFloorSpireShape shape) {
        NetherFloorSpireRoute.Blocks blocks = NetherFloorSpireCommand.worldBlocks(level);
        NetherFloorSpireRoute.Pos best = null;
        int bestC = -1;
        int bestPlaces = 0;
        int storeysWithRooms = 0;
        StringBuilder perStorey = new StringBuilder();
        for (int j = shape.lowestStorey(); j <= shape.highestStorey(); j++) {
            if (shape.storeyRadius(j) < NetherFloorSpireShape.ROOM_RADIUS) {
                continue;
            }
            storeysWithRooms++;
            int floorY = shape.storeyFloor(j);
            java.util.Set<NetherFloorSpireRoute.Pos> seen = new java.util.HashSet<>();
            NetherFloorSpireRoute.Pos[] far = {null};
            int[] farC = {-1};
            int shell = (int) Math.floor(shape.storeyRadius(j));
            NetherFloorSpireRoute.walk(blocks, NetherFloorSpireRoute.storeyFloor(shape, j),
                    (x, y, z) -> y == floorY && Math.max(Math.abs(x - shape.centerX()), Math.abs(z - shape.centerZ())) <= shell, p -> {
                        seen.add(p);
                        int c = Math.max(Math.abs(p.x() - shape.centerX()), Math.abs(p.z() - shape.centerZ()));
                        if (c > farC[0]) {
                            farC[0] = c;
                            far[0] = p;
                        }
                        return false;
                    }, 20_000);
            if (perStorey.length() < 300) {
                perStorey.append(' ').append(floorY).append(':').append(seen.size()).append('/').append(farC[0]);
            }
            if (far[0] != null && (farC[0] > bestC || (farC[0] == bestC && seen.size() > bestPlaces))) {
                best = far[0];
                bestC = farC[0];
                bestPlaces = seen.size();
            }
        }
        LOGGER.info("NDQA side room storeys wide enough {} (floor y: places walkable / farthest from centre):{}", storeysWithRooms,
                perStorey);
        if (best == null) {
            return null;
        }
        LOGGER.info("NDQA side room best {} {} {} (stand), {} blocks from the centre, {} floor places on that storey", best.x(),
                best.y() + 1, best.z(), bestC, bestPlaces);
        return bestC > NetherFloorSpireShape.ROOM_RING ? best : null;
    }
}
