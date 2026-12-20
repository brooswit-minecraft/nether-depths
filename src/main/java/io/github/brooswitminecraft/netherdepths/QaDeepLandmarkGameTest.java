package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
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
import net.minecraft.world.level.levelgen.Heightmap;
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
 * QA branch qa/deep-landmark only, never merged or shipped.
 *
 * <p>In the throwaway game test world, built from FreeTerraForged 1.0.0's deep preset (floor y -256) with
 * seed 500500500, the overlay on for the Overworld at depth 64 and native lava off, this finds the nearest
 * natural Nether Spire site to x 0, z 0 (regions in rings, at most {@value #REGION_RADIUS} regions out, at
 * the normal rarity, with no test override), stops at the first valid one, lets normal generation build the
 * chunks it covers (at most {@value #MAX_CHUNKS}), and then checks the blocks actually in the world: the
 * mod's own {@code /netherdepths spire} report, plus an independent walk up the centre column.
 */
@GameTestHolder(NetherDepthsMod.MODID)
@PrefixGameTestTemplate(false)
public final class QaDeepLandmarkGameTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long EXPECTED_SEED = 500500500L;
    private static final int EXPECTED_MIN_Y = -256;
    private static final int REGION_RADIUS = 3;
    private static final int MAX_CHUNKS = 100;

    private QaDeepLandmarkGameTest() {
    }

    @GameTest(template = "qa_empty", timeoutTicks = 400)
    public static void naturalSpireInTheDeepPreset(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        LOGGER.info("NDQA boot seed={} minY={} maxYExclusive={} generator={} biomeSource={} overlayActive={} band={} "
                        + "depthConfig={} nativeLava={} spire={} spireRegionChunks={} spireChance={} spireTestEveryRegion={}",
                level.getSeed(), level.getMinBuildHeight(), level.getMaxBuildHeight(), generator.getClass().getName(),
                generator.getBiomeSource().getClass().getName(), entry != null,
                entry == null ? "none" : entry.bounds().lowerY() + ".." + entry.bounds().upperY(),
                NetherFloorOverlayConfig.depth(), NetherFloorOverlayConfig.nativeLava(), NetherFloorOverlayConfig.spire(),
                NetherFloorOverlayConfig.spireRegionChunks(), NetherFloorOverlayConfig.spireChance(),
                NetherFloorOverlayConfig.spireTestEveryRegion());
        if (generator instanceof net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator noise) {
            LOGGER.info("NDQA setup Overworld noise settings {} (sea level {}, noise min y {}, height {})",
                    noise.generatorSettings().unwrapKey().map(k -> k.location().toString()).orElse("inline"),
                    noise.generatorSettings().value().seaLevel(), noise.generatorSettings().value().noiseSettings().minY(),
                    noise.generatorSettings().value().noiseSettings().height());
        }
        if (level.getSeed() != EXPECTED_SEED) {
            helper.fail("NDQA stop: world seed is " + level.getSeed() + ", not " + EXPECTED_SEED);
            return;
        }
        if (level.getMinBuildHeight() != EXPECTED_MIN_Y) {
            helper.fail("NDQA stop: world floor is y " + level.getMinBuildHeight() + ", not " + EXPECTED_MIN_Y);
            return;
        }
        if (entry == null) {
            helper.fail("NDQA stop: the overlay is not active on this Overworld generator");
            return;
        }
        if (NetherFloorOverlayConfig.nativeLava() || NetherFloorOverlayConfig.spireTestEveryRegion()) {
            helper.fail("NDQA stop: native lava or the spire test override is on");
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
        int passing = 0;
        search:
        for (int ring = 0; ring <= REGION_RADIUS; ring++) {
            for (int rx = -ring; rx <= ring; rx++) {
                for (int rz = -ring; rz <= ring; rz++) {
                    if (Math.max(Math.abs(rx), Math.abs(rz)) != ring
                            || !NetherFloorSpireMath.rollPasses(seed, salt, rx, rz, chance)) {
                        continue;
                    }
                    passing++;
                    ChunkPos chunk = new ChunkPos(NetherFloorSpireMath.candidateChunkX(seed, salt, rx, rz, regionChunks),
                            NetherFloorSpireMath.candidateChunkZ(seed, salt, rx, rz, regionChunks));
                    NetherFloorSpireStructure.Evaluation evaluation = NetherFloorSpireStructure.evaluate(entry, generator,
                            generator.getBiomeSource(), randomState, level, seed, chunk);
                    if (evaluation.site() == null) {
                        LOGGER.info("NDQA candidate region {},{} chunk {},{}: no spire ({}; {})", rx, rz, chunk.x, chunk.z,
                                evaluation.rejection(), evaluation.detail());
                        continue;
                    }
                    NetherFloorSpireShape shape = evaluation.site().shape();
                    LOGGER.info("NDQA candidate region {},{} chunk {},{}: SPIRE centre {} {}, root y {}, surface y {}, top y {}",
                            rx, rz, chunk.x, chunk.z, shape.centerX(), shape.centerZ(), shape.rootY(), shape.surfaceY(),
                            shape.topY());
                    site = evaluation.site();
                    siteChunk = chunk;
                    break search;
                }
            }
        }
        if (site == null) {
            helper.fail("NDQA stop: no valid spire site within " + REGION_RADIUS + " regions of 0,0 (" + passing
                    + " regions passed the rarity roll)");
            return;
        }

        NetherFloorSpireShape shape = site.shape();
        LevelChunk startChunk = level.getChunk(siteChunk.x, siteChunk.z);
        StructureStart start = startChunk.getStartForStructure(structure);
        if (start == null || !start.isValid()) {
            final ChunkPos probe = siteChunk;
            boolean inPossibleSets = level.getChunkSource().getGeneratorState().possibleStructureSets().stream()
                    .anyMatch(holder -> holder.is(NetherFloorSpireCommand.SET));
            LOGGER.info("NDQA diag spire set among the generator's possible structure sets: {}; placement chunk check: {}",
                    inPossibleSets, placement.isStructureChunk(level.getChunkSource().getGeneratorState(), probe.x, probe.z));
            LOGGER.info("NDQA diag start counts: {}", NetherFloorSpireStructure.startCounts());
            LOGGER.info("NDQA diag starts in chunk {},{}: {}; references there: {}", probe.x, probe.z,
                    startChunk.getAllStarts().keySet().stream().map(s1 -> String.valueOf(level.registryAccess()
                            .registryOrThrow(Registries.STRUCTURE).getKey(s1))).toList(),
                    startChunk.getAllReferences().keySet().stream().map(s1 -> String.valueOf(level.registryAccess()
                            .registryOrThrow(Registries.STRUCTURE).getKey(s1))).toList());
            NetherFloorSpireStructure.Evaluation again = NetherFloorSpireStructure.evaluate(entry, generator,
                    generator.getBiomeSource(), randomState, startChunk, seed, probe);
            LOGGER.info("NDQA diag re-evaluated with the chunk as height accessor: {}", again.site() != null ? "site"
                    : again.rejection() + " (" + again.detail() + ")");
            LOGGER.info("NDQA diag mods: freeterraforged {}", net.neoforged.fml.ModList.get().getModContainerById("freeterraforged")
                    .map(c -> c.getModInfo().getVersion().toString()).orElse("not loaded"));
            helper.fail("NDQA stop: generation wrote no spire start in chunk " + siteChunk.x + "," + siteChunk.z);
            return;
        }
        BoundingBox box = start.getBoundingBox();
        int minCx = box.minX() >> 4;
        int maxCx = box.maxX() >> 4;
        int minCz = box.minZ() >> 4;
        int maxCz = box.maxZ() >> 4;
        int chunkCount = (maxCx - minCx + 1) * (maxCz - minCz + 1);
        LOGGER.info("NDQA start chunk {},{} box x {}..{} y {}..{} z {}..{}, {} chunks to build", siteChunk.x, siteChunk.z,
                box.minX(), box.maxX(), box.minY(), box.maxY(), box.minZ(), box.maxZ(), chunkCount);
        if (chunkCount > MAX_CHUNKS) {
            helper.fail("NDQA stop: the spire covers " + chunkCount + " chunks, over the " + MAX_CHUNKS + " limit");
            return;
        }
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                level.getChunk(cx, cz);
            }
        }

        int centreCx = shape.centerX() >> 4;
        int centreCz = shape.centerZ() >> 4;
        int radius = Math.max(Math.max(centreCx - minCx, maxCx - centreCx), Math.max(centreCz - minCz, maxCz - centreCz)) + 1;
        CommandSourceStack source = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput()
                .withPosition(Vec3.atCenterOf(new BlockPos(shape.centerX(), shape.topY() + 2, shape.centerZ())));
        int reported = NetherFloorSpireCommand.run(source, radius);

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int rows = shape.topY() - shape.rootY() + 1;
        int matching = 0;
        int firstGap = Integer.MIN_VALUE;
        for (int y = shape.rootY(); y <= shape.topY(); y++) {
            NetherFloorSpireShape.Material material = shape.materialAt(shape.centerX(), y, shape.centerZ());
            BlockState state = level.getBlockState(pos.set(shape.centerX(), y, shape.centerZ()));
            if (material != null && state == NetherFloorSpirePiece.stateFor(material)) {
                matching++;
            } else if (firstGap == Integer.MIN_VALUE) {
                firstGap = y;
            }
        }
        int worldSurface = level.getHeight(Heightmap.Types.WORLD_SURFACE, shape.centerX(), shape.centerZ());
        int cap = Math.min(shape.surfaceY() + NetherFloorSpireMath.TOP_ABOVE_SURFACE, level.getMaxBuildHeight() - 1);
        LOGGER.info("NDQA centre column x {} z {}: {}/{} rows root y {} to top y {} are spire blocks{}; "
                        + "band rows below y {}: root is {} rows above the floor; natural surface y {}; cap {} ({}); "
                        + "world-surface heightmap y {}; block at root-1 {}, at top+1 {}",
                shape.centerX(), shape.centerZ(), matching, rows, shape.rootY(), shape.topY(),
                firstGap == Integer.MIN_VALUE ? ", unbroken" : ", first gap at y " + firstGap,
                (int) Math.ceil(entry.bounds().upperY()), shape.rootY() - level.getMinBuildHeight(), shape.surfaceY(), cap,
                shape.topY() == cap ? "top equals cap" : "top differs from cap", worldSurface - 1,
                level.getBlockState(pos.set(shape.centerX(), shape.rootY() - 1, shape.centerZ())).getBlock().getName().getString(),
                level.getBlockState(pos.set(shape.centerX(), shape.topY() + 1, shape.centerZ())).getBlock().getName().getString());
        LOGGER.info("NDQA summary spireReported={} centreUnbroken={} tp {} {} {}", reported, firstGap == Integer.MIN_VALUE,
                shape.centerX(), shape.topY() + 2, shape.centerZ());
        if (reported < 1 || firstGap != Integer.MIN_VALUE) {
            helper.fail("NDQA result: spire not found whole in the world (reported " + reported + ", first gap "
                    + (firstGap == Integer.MIN_VALUE ? "none" : Integer.toString(firstGap)) + ")");
            return;
        }
        helper.succeed();
    }
}
