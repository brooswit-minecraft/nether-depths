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
 * QA branch qa/spire-tower only, never merged or shipped.
 *
 * <p>In the throwaway game test world, built from FreeTerraForged 1.0.0's deep preset (floor y -256) with
 * seed 500500500, the overlay on for the Overworld at depth 64 and native lava off, this finds the nearest
 * natural Nether Spire site to x 0, z 0 at the normal rarity (regions in rings, at most
 * {@value #REGION_RADIUS} out), lets normal generation build the chunks it covers (at most
 * {@value #MAX_CHUNKS}), and then checks the dungeon tower on the blocks actually in the world: the route
 * from the surface entrance down to the band exit and back and up to the top storey, three clear rows over
 * every step, every storey's way up and down, and that no air of the route was filled by a later pass.
 */
@GameTestHolder(NetherDepthsMod.MODID)
@PrefixGameTestTemplate(false)
public final class QaSpireTowerGameTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long EXPECTED_SEED = 500500500L;
    private static final int EXPECTED_MIN_Y = -256;
    private static final int REGION_RADIUS = 3;
    private static final int MAX_CHUNKS = 100;

    private QaSpireTowerGameTest() {
    }

    @GameTest(template = "qa_empty", timeoutTicks = 400)
    public static void naturalSpireTowerIsWalkable(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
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
        LOGGER.info("NDQA summary reported={} routeOk={} filledAir={} tp entrance {} {} {} tp exit {} {} {}", reported, report.ok(),
                filledAir, in.x(), in.y() + 1, in.z(), out.x(), out.y() + 1, out.z());
        if (reported < 1 || !report.ok() || filledAir > 0) {
            helper.fail("NDQA result: tower not walkable in the world (reported " + reported + ", route ok " + report.ok()
                    + ", filled air " + filledAir + ")");
            return;
        }
        helper.succeed();
    }
}
