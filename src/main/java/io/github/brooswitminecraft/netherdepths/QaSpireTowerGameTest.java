package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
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
 * QA branches qa/spire-geode-* only, never merged or shipped (copied from qa/spire-branches; only the site
 * search and the geode report differ).
 *
 * <p>In the throwaway game test world, built from FreeTerraForged 1.0.0's deep preset (floor y -256) with
 * seed 500500500, the overlay on for the Overworld at depth 64 and native lava off, this takes the natural Nether
 * Spire in the region holding {@value #TARGET_X}, {@value #TARGET_Z} (the one a live check found with a side room
 * it could not reach, above an amethyst geode), lets normal generation build the chunks it covers (at most
 * {@value #MAX_CHUNKS}), and then checks on the blocks actually in the world: the stair route from the surface
 * entrance down to the lowest storey and back and up to the top storey, three clear rows over every step, every
 * storey's way up and down, that no air of the route was filled by a later pass, and that every retained
 * dungeon room is reachable from its storey (these fail the test). It reports, without failing, the shallowest
 * against the deepest side dungeon (rooms, passages, floor area, reach) and the natural openings: dungeon
 * floor, wall or ceiling cells outside the tower that are air in the world because a cave, the band or the open
 * Overworld was there, with a walk from the dungeon's rect nearest the opening out to natural floor and, for a
 * naturally wide opening, back in again.
 */
@GameTestHolder(NetherDepthsMod.MODID)
@PrefixGameTestTemplate(false)
public final class QaSpireTowerGameTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long EXPECTED_SEED = 500500500L;
    private static final int EXPECTED_MIN_Y = -256;
    private static final int TARGET_X = 1256;
    private static final int TARGET_Z = 1144;
    /** The room the live check could not reach, and the column under it where it saw a geode. */
    private static final int ROOM_X = 1256;
    private static final int ROOM_Z = 1179;
    private static final int MAX_CHUNKS = 100;
    private static final int NATURAL_BOX = 28;
    /** Open cells in one dungeon for its opening to count as naturally wide (about a doorway and more). */
    private static final int WIDE_OPENING = 6;
    // #25's QA Basalt Deltas route on this seed (stand positions); support blocks are one lower.

    private QaSpireTowerGameTest() {
    }

    @GameTest(template = "qa_empty", timeoutTicks = 2400)
    public static void naturalSpireTowerIsWalkable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        LOGGER.info("NDQA mods {}", net.neoforged.fml.ModList.get().getMods().stream().map(m -> m.getModId() + "@" + m.getVersion())
                .filter(m -> !m.startsWith("minecraft@") && !m.startsWith("neoforge@")).toList());
        LOGGER.info("NDQA boot seed={} minY={} maxYExclusive={} overlayActive={} band={} nativeLava={} spire={} "
                        + "spireRegionChunks={} spireChance={} spireTestEveryRegion={}",
                level.getSeed(), level.getMinBuildHeight(), level.getMaxBuildHeight(), entry != null,
                entry == null ? "none" : entry.bounds().lowerY() + ".." + entry.bounds().upperY(),
                NetherFloorOverlayConfig.nativeLava(), NetherFloorOverlayConfig.spire(),
                NetherFloorOverlayConfig.spireRegionChunks(), NetherFloorOverlayConfig.spireChance(),
                NetherFloorOverlayConfig.spireTestEveryRegion());
        if (level.getSeed() != EXPECTED_SEED || level.getMinBuildHeight() != EXPECTED_MIN_Y || entry == null
                || NetherFloorOverlayConfig.nativeLava() || NetherFloorOverlayConfig.spireTestEveryRegion()) {
            helper.fail("NDQA stop: not the expected QA world (seed, floor, overlay, native lava off, no test override)");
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

        // QA branch qa/spire-geode only: the one Spire the live check found (locate gave 1256, 1144), in its own region.
        int rx = Math.floorDiv(SectionPos.blockToSectionCoord(TARGET_X), regionChunks);
        int rz = Math.floorDiv(SectionPos.blockToSectionCoord(TARGET_Z), regionChunks);
        ChunkPos siteChunk = new ChunkPos(NetherFloorSpireMath.candidateChunkX(seed, salt, rx, rz, regionChunks),
                NetherFloorSpireMath.candidateChunkZ(seed, salt, rx, rz, regionChunks));
        NetherFloorSpireStructure.Evaluation evaluation = NetherFloorSpireStructure.evaluate(entry, generator,
                generator.getBiomeSource(), randomState, level, seed, siteChunk);
        NetherFloorSpireStructure.Site site = evaluation.site();
        LOGGER.info("NDQA target region {},{} (block {} {}) roll {} candidate chunk {},{}: {}", rx, rz, TARGET_X, TARGET_Z,
                NetherFloorSpireMath.rollPasses(seed, salt, rx, rz, chance), siteChunk.x, siteChunk.z,
                site == null ? "no spire (" + evaluation.rejection() + "; " + evaluation.detail() + ")"
                        : "SPIRE centre " + site.shape().centerX() + " " + site.shape().centerZ() + ", root y " + site.shape().rootY()
                                + ", surface y " + site.shape().surfaceY() + ", top y " + site.shape().topY() + ", " + site.shape().tower());
        if (site == null) {
            helper.fail("NDQA stop: no spire in the target region");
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
        LOGGER.info("NDQA tower entrance apron end {} {} {} (stand y {}), facing {}; storeys {} from floor y {} to top floor y {} "
                        + "(ceiling y {}), top radius {}; side dungeons {} ({} rooms), saved branches {}",
                in.x(), in.y(), in.z(), in.y() + 1, t.entranceDir(), shape.highestStorey() - shape.lowestStorey() + 1,
                shape.lowestFloorY(), shape.storeyFloor(shape.highestStorey()), shape.ceilingY(),
                String.format("%.2f", shape.storeyRadius(shape.highestStorey())), t.dungeons().size(),
                t.dungeons().stream().mapToInt(NetherFloorSpireShape.Dungeon::rooms).sum(), t.branches().size());
        for (NetherFloorSpireShape.Dungeon d : t.dungeons()) {
            logDungeon("dungeon", shape, d);
        }
        NetherFloorSpireShape.Dungeon shallow = t.dungeons().isEmpty() ? null : t.dungeons().get(t.dungeons().size() - 1);
        NetherFloorSpireShape.Dungeon deep = t.dungeons().isEmpty() ? null : t.dungeons().get(0);
        for (NetherFloorSpireShape.Dungeon d : t.dungeons()) {
            if (d.floorY() > shallow.floorY()) {
                shallow = d;
            }
            if (d.floorY() < deep.floorY()) {
                deep = d;
            }
        }
        if (shallow != null) {
            logDungeon("SHALLOWEST", shape, shallow);
            logDungeon("DEEPEST", shape, deep);
        }

        NetherFloorSpireRoute.Report report = NetherFloorSpireCommand.routeReport(level, shape);
        NetherFloorSpireRoute.Pos bottom = NetherFloorSpireRoute.bottom(shape);
        LOGGER.info("NDQA route entrance to the lowest storey (floor y {}, stand {} {} {}) {} steps, back up {} steps, to top {} steps; "
                        + "min clear rows {}; storeys {} without up {} without down {}{}; dungeons {} rooms {} unreachable on world blocks {}{}; ok {}",
                shape.lowestFloorY(), bottom.x(), bottom.y() + 1, bottom.z(),
                report.down() == null ? "BLOCKED" : report.down().size(), report.up() == null ? "BLOCKED" : report.up().size(),
                report.top() == null ? "BLOCKED" : report.top().size(), report.minHeadroom(), report.storeysChecked(),
                report.storeysWithoutUp(), report.storeysWithoutDown(),
                report.firstStoreyFailing() == Integer.MIN_VALUE ? "" : " (first failing floor y " + report.firstStoreyFailing() + ")",
                report.dungeonsChecked(), report.roomsChecked(), report.roomsUnreachable(),
                report.firstRoomUnreachable() == null ? "" : " (first at " + report.firstRoomUnreachable() + ")", report.ok());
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

        // Natural openings: dungeon cells outside the tower where the shape has a floor, wall or ceiling block
        // but the world has air, so the dungeon met a cave, the band or the open Overworld there and left it open.
        BlockPos.MutableBlockPos check = new BlockPos.MutableBlockPos();
        int dungeonCells = 0;
        int dungeonMatching = 0;
        int openings = 0;
        int dungeonsWithOpenings = 0;
        int dungeonsWalkedOut = 0;
        String firstOpening = "none";
        String firstWayOut = "none";
        int wideOpenings = 0;
        int wideTwoWay = 0;
        String firstTwoWay = "none";
        java.util.Map<String, Integer> differing = new java.util.TreeMap<>();
        int fluidBesideAir = 0;
        String firstFluid = "none";
        for (NetherFloorSpireShape.Dungeon d : t.dungeons()) {
            int[] b = shape.dungeonBox(d);
            NetherFloorSpireRoute.Pos opening = null;
            int here = 0;
            for (int x = b[0]; x <= b[3]; x++) {
                for (int z = b[2]; z <= b[5]; z++) {
                    for (int y = b[1]; y <= b[4]; y++) {
                        if (!shape.dungeonOutside(x, y, z)) {
                            continue;
                        }
                        NetherFloorSpireShape.Material material = shape.materialAt(x, y, z);
                        if (material == null) {
                            continue;
                        }
                        dungeonCells++;
                        BlockState state = level.getBlockState(check.set(x, y, z));
                        if (state.isAir() && shape.dungeonPart(x, y, z) == NetherFloorSpireShape.DungeonPart.INTERIOR) {
                            for (int side = 0; side < 6; side++) {
                                BlockState next = level.getBlockState(check.set(x + (side == 0 ? 1 : side == 1 ? -1 : 0),
                                        y + (side == 2 ? 1 : side == 3 ? -1 : 0), z + (side == 4 ? 1 : side == 5 ? -1 : 0)));
                                if (!next.getFluidState().isEmpty()) {
                                    fluidBesideAir++;
                                    if ("none".equals(firstFluid)) {
                                        firstFluid = x + " " + y + " " + z + " beside " + stateName(next);
                                    }
                                }
                            }
                            check.set(x, y, z);
                        }
                        if (state == NetherFloorSpirePiece.stateFor(material)) {
                            dungeonMatching++;
                        } else if (material != NetherFloorSpireShape.Material.AIR && state.isAir()) {
                            openings++;
                            here++;
                            if (opening == null) {
                                opening = new NetherFloorSpireRoute.Pos(x, y, z);
                            }
                        } else {
                            differing.merge(material + "->" + stateName(state), 1, Integer::sum);
                        }
                    }
                }
            }
            if (here == 0) {
                continue;
            }
            dungeonsWithOpenings++;
            if ("none".equals(firstOpening)) {
                firstOpening = opening.x() + " " + opening.y() + " " + opening.z() + " (" + shape.dungeonPart(opening.x(), opening.y(),
                        opening.z()) + " of the dungeon at y " + d.floorY() + ")";
            }
            // A usable connection: from the dungeon's rect nearest the opening, walk to natural floor outside the dungeon
            // and the spire; for a naturally wide opening, also walk back from there into that rect.
            NetherFloorSpireShape.Rect near = d.rects().get(0);
            int nearDist = Integer.MAX_VALUE;
            for (NetherFloorSpireShape.Rect r : d.rects()) {
                int ox = opening.x() - shape.centerX();
                int oz = opening.z() - shape.centerZ();
                int dist = Math.max(0, Math.max(r.x0() - ox, ox - r.x1())) + Math.max(0, Math.max(r.z0() - oz, oz - r.z1()));
                if (dist < nearDist) {
                    nearDist = dist;
                    near = r;
                }
            }
            NetherFloorSpireShape.Rect nearRect = near;
            NetherFloorSpireRoute.Pos startPos = NetherFloorSpireRoute.roomCentre(shape, d, nearRect);
            List<NetherFloorSpireRoute.Pos> way = naturalWalk(level, startPos, startPos, NATURAL_BOX + 24, NATURAL_BOX + 24,
                    d.floorY() - 12, d.floorY() + 12, p -> natural(shape, p) && !shape.inDungeon(p.x(), p.y(), p.z()));
            List<NetherFloorSpireRoute.Pos> back = null;
            boolean wide = here >= WIDE_OPENING;
            if (wide) {
                wideOpenings++;
                if (way != null) {
                    NetherFloorSpireRoute.Pos outside = way.get(way.size() - 1);
                    back = naturalWalk(level, outside, startPos, NATURAL_BOX + 24, NATURAL_BOX + 24, d.floorY() - 12, d.floorY() + 12,
                            p -> p.y() == d.floorY() && nearRect.contains(p.x() - shape.centerX(), p.z() - shape.centerZ()));
                }
                if (back != null) {
                    wideTwoWay++;
                    if ("none".equals(firstTwoWay)) {
                        NetherFloorSpireRoute.Pos g = way.get(way.size() - 1);
                        firstTwoWay = "dungeon at y " + d.floorY() + ", " + here + " open cells, " + (way.size() - 1) + " steps out to "
                                + g.x() + " " + (g.y() + 1) + " " + g.z() + ", " + (back.size() - 1) + " steps back in to "
                                + back.get(back.size() - 1).x() + " " + (back.get(back.size() - 1).y() + 1) + " " + back.get(back.size() - 1).z();
                    }
                }
            }
            LOGGER.info("NDQA openings dungeon at y {}: {} cells left open (first {} {} {}, {}); from its {} nearest the opening {} {} {} "
                            + "to natural floor outside: {}{}",
                    d.floorY(), here, opening.x(), opening.y(), opening.z(), shape.dungeonPart(opening.x(), opening.y(), opening.z()),
                    nearRect.room() ? "room" : "passage", startPos.x(), startPos.y() + 1, startPos.z(),
                    way == null ? "no walk found (reported only)"
                            : "walkable in " + (way.size() - 1) + " steps to " + way.get(way.size() - 1).x() + " "
                                    + (way.get(way.size() - 1).y() + 1) + " " + way.get(way.size() - 1).z(),
                    !wide ? " (narrow opening, no walk back checked)"
                            : back != null ? "; wide opening, walk back in " + (back.size() - 1) + " steps: TWO-WAY"
                                    : "; wide opening, no two-way walk (reported only)");
            if (way != null) {
                dungeonsWalkedOut++;
                if ("none".equals(firstWayOut)) {
                    NetherFloorSpireRoute.Pos g = way.get(way.size() - 1);
                    firstWayOut = g.x() + " " + (g.y() + 1) + " " + g.z();
                }
            }
        }
        LOGGER.info("NDQA openings: dungeon blocks outside the tower matching the shape {}/{}, natural openings left as air {} in {} of {} "
                        + "dungeons (first {}); dungeons with a walk from a room to natural floor outside {}; fluid faces beside dungeon air {} "
                        + "(first {})",
                dungeonMatching, dungeonCells, openings, dungeonsWithOpenings, t.dungeons().size(), firstOpening, dungeonsWalkedOut,
                fluidBesideAir, firstFluid);
        LOGGER.info("NDQA wide openings (at least {} open cells): {} of {} dungeons; with a two-way walk to natural floor and back {} "
                        + "(first {}); reported only, a tower need not have one",
                WIDE_OPENING, wideOpenings, t.dungeons().size(), wideTwoWay, firstTwoWay);
        LOGGER.info("NDQA retained rooms reachable from their storey on world blocks {}/{} in {} dungeons (unreachable {})",
                report.roomsChecked() - report.roomsUnreachable(), report.roomsChecked(), report.dungeonsChecked(),
                report.roomsUnreachable());
        // Why a room is not reachable on the world's blocks: the first such room's centre and what fills its space.
        String roomWhy = "none";
        NetherFloorSpireRoute.Pos stuck = report.firstRoomUnreachable();
        if (stuck != null) {
            StringBuilder why = new StringBuilder();
            why.append("centre ").append(stuck.x()).append(' ').append(stuck.y() + 1).append(' ').append(stuck.z()).append(" floor ")
                    .append(stateName(level.getBlockState(check.set(stuck.x(), stuck.y(), stuck.z())))).append(" feet ")
                    .append(stateName(level.getBlockState(check.set(stuck.x(), stuck.y() + 1, stuck.z())))).append(" head ")
                    .append(stateName(level.getBlockState(check.set(stuck.x(), stuck.y() + 2, stuck.z())))).append(" above ")
                    .append(stateName(level.getBlockState(check.set(stuck.x(), stuck.y() + 3, stuck.z()))));
            for (NetherFloorSpireShape.Dungeon d : t.dungeons()) {
                for (NetherFloorSpireShape.Rect r : d.rects()) {
                    if (!r.room() || d.floorY() != stuck.y() || !r.contains(stuck.x() - shape.centerX(), stuck.z() - shape.centerZ())) {
                        continue;
                    }
                    java.util.Map<String, Integer> fill = new java.util.TreeMap<>();
                    for (int x = r.x0(); x <= r.x1(); x++) {
                        for (int z = r.z0(); z <= r.z1(); z++) {
                            for (int y = d.floorY() + 1; y <= d.floorY() + NetherFloorSpireShape.DUNGEON_ROOM_HEIGHT; y++) {
                                fill.merge(stateName(level.getBlockState(check.set(shape.centerX() + x, y, shape.centerZ() + z))), 1,
                                        Integer::sum);
                            }
                        }
                    }
                    why.append("; room space ").append(fill);
                    // Its doorway side: the rect before it in the chain, at the shared edge.
                    int i = d.rects().indexOf(r);
                    if (i > 0) {
                        NetherFloorSpireShape.Rect prev = d.rects().get(i - 1);
                        java.util.Map<String, Integer> hall = new java.util.TreeMap<>();
                        for (int x = prev.x0(); x <= prev.x1(); x++) {
                            for (int z = prev.z0(); z <= prev.z1(); z++) {
                                for (int y = d.floorY(); y <= d.floorY() + NetherFloorSpireShape.DUNGEON_PASSAGE_HEIGHT; y++) {
                                    hall.merge((y == d.floorY() ? "floor " : "") + stateName(level.getBlockState(check.set(
                                            shape.centerX() + x, y, shape.centerZ() + z))), 1, Integer::sum);
                                }
                            }
                        }
                        why.append("; the passage before it ").append(hall);
                    }
                }
            }
            roomWhy = why.toString();
        }
        LOGGER.info("NDQA rooms unreachable {}/{}; first: {}; dungeon blocks differing from the shape (not openings) by shape->world {}",
                report.roomsUnreachable(), report.roomsChecked(), roomWhy, differing);
        // QA branch qa/spire-geode only: amethyst geode blocks in and around the side dungeons, and the column under the
        // room the live check could not reach. A geode block in a cell the dungeon builds means a geode wrote there after
        // the spire; an opening (dungeon block missing, air in the world) next to geode blocks means a geode cavity was
        // there before the spire and the dungeon left it open.
        java.util.Map<String, Integer> geodeInCells = new java.util.TreeMap<>();
        int geodeNear = 0;
        int openingsByGeode = 0;
        String firstGeodeCell = "none";
        String firstGeodeOpening = "none";
        for (NetherFloorSpireShape.Dungeon d : t.dungeons()) {
            int[] b = shape.dungeonBox(d);
            for (int x = b[0] - 8; x <= b[3] + 8; x++) {
                for (int z = b[2] - 8; z <= b[5] + 8; z++) {
                    for (int y = b[1] - 8; y <= b[4] + 8; y++) {
                        BlockState state = level.getBlockState(check.set(x, y, z));
                        NetherFloorSpireShape.Material material = shape.dungeonOutside(x, y, z) ? shape.materialAt(x, y, z) : null;
                        if (geode(state)) {
                            if (material != null) {
                                geodeInCells.merge(material + "->" + stateName(state), 1, Integer::sum);
                                if ("none".equals(firstGeodeCell)) {
                                    firstGeodeCell = x + " " + y + " " + z + " " + shape.dungeonPart(x, y, z) + " " + stateName(state);
                                }
                            } else {
                                geodeNear++;
                            }
                        } else if (material != null && material != NetherFloorSpireShape.Material.AIR && state.isAir()) {
                            for (int side = 0; side < 6; side++) {
                                if (geode(level.getBlockState(check.set(x + (side == 0 ? 1 : side == 1 ? -1 : 0),
                                        y + (side == 2 ? 1 : side == 3 ? -1 : 0), z + (side == 4 ? 1 : side == 5 ? -1 : 0))))) {
                                    openingsByGeode++;
                                    if ("none".equals(firstGeodeOpening)) {
                                        firstGeodeOpening = x + " " + y + " " + z + " " + shape.dungeonPart(x, y, z);
                                    }
                                    break;
                                }
                            }
                        }
                    }
                }
            }
        }
        LOGGER.info("NDQA geode blocks in cells the dungeons build {} (first {}); geode blocks within 8 of a dungeon, not its cells {}; "
                + "dungeon blocks left open beside a geode block {} (first {})", geodeInCells, firstGeodeCell, geodeNear,
                openingsByGeode, firstGeodeOpening);
        StringBuilder column = new StringBuilder();
        for (int y = -210; y >= -236; y--) {
            NetherFloorSpireShape.Material m = shape.materialAt(ROOM_X, y, ROOM_Z);
            column.append(' ').append(y).append('=').append(stateName(level.getBlockState(check.set(ROOM_X, y, ROOM_Z))))
                    .append(m == null ? "" : "(shape " + m + ")");
        }
        LOGGER.info("NDQA column {} {} (world block, shape block):{}", ROOM_X, ROOM_Z, column);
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
        LOGGER.info("NDQA summary reported={} routeOk={} downSteps={} upSteps={} filledAir={} dungeons={} roomsUnreachable={}/{} "
                        + "openings={} walkedOut={} wideOpenings={} wideTwoWay={} tp entrance {} {} {}",
                reported, report.ok(), report.down() == null ? -1 : report.down().size() - 1,
                report.up() == null ? -1 : report.up().size() - 1, filledAir, t.dungeons().size(), report.roomsUnreachable(),
                report.roomsChecked(), openings, dungeonsWalkedOut, wideOpenings, wideTwoWay, in.x(), in.y() + 1, in.z());
        LOGGER.info("NDQA waypoints entrance {} {} {}; lowest storey {} {} {}; side room {}; shallowest dungeon room {}; deepest dungeon "
                        + "room {}; first opening {}; natural floor reached through an opening {}",
                in.x(), in.y() + 1, in.z(), bottom.x(), bottom.y() + 1, bottom.z(),
                room == null ? "none" : room.x() + " " + (room.y() + 1) + " " + room.z(),
                shallow == null ? "none" : firstRoomStand(shape, shallow), deep == null ? "none" : firstRoomStand(shape, deep),
                firstOpening, firstWayOut);
        if (reported < 1 || !report.ok() || filledAir > 0 || report.roomsUnreachable() > 0) {
            helper.fail("NDQA result: tower not walkable (reported " + reported + ", route ok " + report.ok() + ", filled air "
                    + filledAir + ", rooms unreachable " + report.roomsUnreachable() + "/" + report.roomsChecked() + ")");
            return;
        }
        helper.succeed();
    }

    /** Blocks an amethyst geode places. */
    private static boolean geode(BlockState state) {
        return state.is(net.minecraft.world.level.block.Blocks.AMETHYST_BLOCK) || state.is(net.minecraft.world.level.block.Blocks.BUDDING_AMETHYST)
                || state.is(net.minecraft.world.level.block.Blocks.CALCITE) || state.is(net.minecraft.world.level.block.Blocks.SMOOTH_BASALT)
                || state.is(net.minecraft.world.level.block.Blocks.SMALL_AMETHYST_BUD) || state.is(net.minecraft.world.level.block.Blocks.MEDIUM_AMETHYST_BUD)
                || state.is(net.minecraft.world.level.block.Blocks.LARGE_AMETHYST_BUD) || state.is(net.minecraft.world.level.block.Blocks.AMETHYST_CLUSTER);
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

    /** Two clear rows (a player's height) and the same steps as the tower route, inside a box round the start. */
    private static List<NetherFloorSpireRoute.Pos> naturalWalk(ServerLevel level, NetherFloorSpireRoute.Pos from,
            NetherFloorSpireRoute.Pos landing, int boxX, int boxZ, int lower, int upper,
            java.util.function.Predicate<NetherFloorSpireRoute.Pos> goal) {
        NetherFloorSpireRoute.Blocks blocks = naturalBlocks(level);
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
                            || q.y() < lower || q.y() > upper || previous.containsKey(q)) {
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

    private static String stateName(BlockState state) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
    }

    /** One dungeon in one line: storey, side, rooms, passages, floor area, reach and its first room's stand position. */
    private static void logDungeon(String label, NetherFloorSpireShape shape, NetherFloorSpireShape.Dungeon d) {
        LOGGER.info("NDQA {} storey floor y {} ({} rows below the entrance), facing {}: {} rooms, {} passages, floor area {}, reach {}, "
                        + "first room stand {}",
                label, d.floorY(), shape.tower().entranceY() - d.floorY(), d.dir(), d.rooms(), d.rects().size() - d.rooms(),
                d.floorArea(), d.reach(), firstRoomStand(shape, d));
    }

    private static String firstRoomStand(NetherFloorSpireShape shape, NetherFloorSpireShape.Dungeon d) {
        NetherFloorSpireShape.Rect first = d.rects().stream().filter(NetherFloorSpireShape.Rect::room).findFirst().orElse(null);
        if (first == null) {
            return "none";
        }
        NetherFloorSpireRoute.Pos p = NetherFloorSpireRoute.roomCentre(shape, d, first);
        return p.x() + " " + (p.y() + 1) + " " + p.z();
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
