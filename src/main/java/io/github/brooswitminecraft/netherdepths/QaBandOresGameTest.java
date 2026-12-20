package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * QA branch qa/band-ores only, never merged or shipped.
 *
 * <p>In the throwaway game test world (FreeTerraForged 1.0.0 deep preset, floor y -256, seed 500500500, overlay depth
 * 64, native lava off, {@code netherFloorOverlayBandOres} as the workflow sets it) this finds the same interior
 * example of each Nether biome near 0,0 as qa/biome-terrain, loads 3x3 chunks around each, and logs from the real
 * generated blocks: deepslate ores in carved band blocks by biome and ore, the Nether's own ores by biome, guard
 * checks for every deepslate ore in carved blocks, hashes of everything below and above the band, the band
 * pass's placement counters, and exposed ores near the Basalt Deltas example.
 */
@GameTestHolder(NetherDepthsMod.MODID)
@PrefixGameTestTemplate(false)
public final class QaBandOresGameTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long EXPECTED_SEED = 500500500L;
    private static final int SEARCH_RADIUS_BLOCKS = 4096;
    private static final int MIN_ROWS = 14;
    private static final int SEARCH_STEP = 32;
    private static final int INTERIOR_QUARTS = 9;

    private static final List<Block> ORES = List.of(Blocks.DEEPSLATE_COAL_ORE, Blocks.DEEPSLATE_COPPER_ORE,
            Blocks.DEEPSLATE_IRON_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.DEEPSLATE_REDSTONE_ORE, Blocks.DEEPSLATE_LAPIS_ORE,
            Blocks.DEEPSLATE_DIAMOND_ORE, Blocks.DEEPSLATE_EMERALD_ORE);
    private static final List<Block> NATIVE = List.of(Blocks.NETHER_GOLD_ORE, Blocks.NETHER_QUARTZ_ORE, Blocks.ANCIENT_DEBRIS);

    private QaBandOresGameTest() {
    }

    private record Example(NetherFloorTerrainProfiles.Profile profile, int x, int z) {
    }

    private static final class Tally {
        long columns;
        long substrate;
        final long[] ores = new long[ORES.size()];
        final long[] natives = new long[NATIVE.size()];
    }

    @GameTest(template = "qa_empty", timeoutTicks = 2400)
    public static void bandOres(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        boolean oresOn = NetherFloorOverlayConfig.bandOres();
        LOGGER.info("NDQA setup seed={} minY={} overlay={} band={} nativeLava={} nativeFeatures={} bandOres={}",
                level.getSeed(), level.getMinBuildHeight(), entry != null,
                entry == null ? "none" : entry.bounds().lowerY() + ".." + entry.bounds().upperY(),
                NetherFloorOverlayConfig.nativeLava(), NetherFloorOverlayConfig.nativeFeatures(), oresOn);
        if (level.getSeed() != EXPECTED_SEED || entry == null || NetherFloorOverlayConfig.nativeLava()) {
            helper.fail("NDQA stop: wrong seed, overlay off or native lava on");
            return;
        }
        int minY = level.getMinBuildHeight();
        int maxY = level.getMaxBuildHeight();
        int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(minY);
        int bandTop = (int) Math.ceil(entry.bounds().upperY());

        Map<NetherFloorTerrainProfiles.Profile, Example> examples = new EnumMap<>(NetherFloorTerrainProfiles.Profile.class);
        for (int ring = 0; ring * SEARCH_STEP <= SEARCH_RADIUS_BLOCKS
                && examples.size() < NetherFloorTerrainProfiles.Profile.values().length; ring++) {
            for (int gx = -ring; gx <= ring; gx++) {
                for (int gz = -ring; gz <= ring; gz++) {
                    if (Math.max(Math.abs(gx), Math.abs(gz)) != ring) {
                        continue;
                    }
                    int x = gx * SEARCH_STEP;
                    int z = gz * SEARCH_STEP;
                    NetherFloorTerrainProfiles.Profile p = NetherFloorProfiledDensity.profileAt(entry, QuartPos.fromBlock(x), QuartPos.fromBlock(z));
                    if (!examples.containsKey(p) && deepEnough(entry, randomState, x, z, firstCarvedY)
                            && interior(entry, p, x, z) && noDeepDark(generator, randomState, x, z, firstCarvedY + 8)) {
                        examples.put(p, new Example(p, x, z));
                    }
                }
            }
        }
        StringBuilder exLine = new StringBuilder("NDQA ex chunks 3x3 around:");
        for (Example e : examples.values()) {
            exLine.append(' ').append(e.profile()).append(" chunk ").append(e.x() >> 4).append(',').append(e.z() >> 4)
                    .append(" (x ").append(e.x()).append(" z ").append(e.z()).append(')');
        }
        LOGGER.info("{}; band y {}..{} (carved from {})", exLine, minY, bandTop, firstCarvedY);

        Map<String, Tally> byBiome = new TreeMap<>();
        long ourOres = 0;
        long inDeepDark = 0;
        long inStructure = 0;
        long belowFloor = 0;
        long uncarvedOres = 0;
        long chunks = 0;
        long chunksWithTops = 0;
        long floorHash = 17;
        long aboveHash = 17;
        long bandNonOreHash = 17;
        long aboveOres = 0;
        StringBuilder chunkHashes = new StringBuilder();
        Map<String, Map<String, Long>> composition = new TreeMap<>();
        Map<String, String> exposed = new LinkedHashMap<>();
        String deltasStand = "none";
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (Example e : examples.values()) {
            int ecx = e.x() >> 4;
            int ecz = e.z() >> 4;
            chunkHashes.append(" | ").append(e.profile().name(), 0, 4);
            for (int cx = ecx - 1; cx <= ecx + 1; cx++) {
                for (int cz = ecz - 1; cz <= ecz + 1; cz++) {
                    LevelChunk chunk = level.getChunk(cx, cz);
                    chunks++;
                    long chunkAbove = 17;
                    int[] tops = chunk.hasData(ModAttachments.NETHER_FLOOR_CARVE_TOPS)
                            ? chunk.getData(ModAttachments.NETHER_FLOOR_CARVE_TOPS) : null;
                    if (tops != null && tops.length == 256) {
                        chunksWithTops++;
                    } else {
                        tops = null;
                    }
                    for (int dx = 0; dx < 16; dx++) {
                        for (int dz = 0; dz < 16; dz++) {
                            int x = (cx << 4) + dx;
                            int z = (cz << 4) + dz;
                            int top = tops != null ? tops[dz * 16 + dx]
                                    : (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()))
                                            - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS;
                            String colBiome = biomeName(chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(firstCarvedY + 8),
                                    QuartPos.fromBlock(z)));
                            byBiome.computeIfAbsent(colBiome, b -> new Tally()).columns++;
                            for (int y = minY; y < maxY; y++) {
                                BlockState state = chunk.getBlockState(pos.set(x, y, z));
                                int id = Block.getId(state);
                                if (y < firstCarvedY) {
                                    floorHash = floorHash * 31 + id;
                                    if (ORES.contains(state.getBlock())) {
                                        belowFloor++;
                                    }
                                    continue;
                                }
                                if (y >= bandTop) {
                                    aboveHash = aboveHash * 31 + id;
                                    chunkAbove = chunkAbove * 31 + id;
                                    if (ORES.contains(state.getBlock())) {
                                        aboveOres++;
                                    }
                                    continue;
                                }
                                Block block = state.getBlock();
                                int ore = ORES.indexOf(block);
                                if (ore >= 0 && y >= top) {
                                    uncarvedOres++;
                                }
                                bandNonOreHash = bandNonOreHash * 31 + (ore >= 0 || block == Blocks.NETHERRACK
                                        || block == Blocks.BASALT || block == Blocks.BLACKSTONE || block == Blocks.SOUL_SOIL ? -1 : id);
                                Holder<Biome> biomeHolder = chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z));
                                Tally t = byBiome.computeIfAbsent(biomeName(biomeHolder), b -> new Tally());
                                if (y < top && !state.isAir()) {
                                    composition.computeIfAbsent(biomeName(biomeHolder), b -> new TreeMap<>())
                                            .merge(BuiltInRegistries.BLOCK.getKey(block).getPath(), 1L, Long::sum);
                                }
                                if (block == Blocks.NETHERRACK || block == Blocks.BASALT || block == Blocks.BLACKSTONE
                                        || block == Blocks.SOUL_SOIL) {
                                    t.substrate++;
                                }
                                int nat = NATIVE.indexOf(block);
                                if (nat >= 0) {
                                    t.natives[nat]++;
                                }
                                if (ore < 0 || y >= top) {
                                    continue;
                                }
                                ourOres++;
                                t.ores[ore]++;
                                if (NetherFloorOverlayTerrain.shouldPreserveOriginal(biomeHolder)) {
                                    inDeepDark++;
                                }
                                if (NetherFloorFortressWrites.wrote(chunk, pos)) {
                                    inStructure++;
                                }
                                if (e.profile().name().contains("DELTA") && cx == ecx && cz == ecz
                                        && !exposed.containsKey(shortName(block)) && exposedToAir(chunk, pos)) {
                                    exposed.put(shortName(block), x + " " + y + " " + z);
                                }
                            }
                            if (e.profile().name().contains("DELTA") && dx == (e.x() & 15) && dz == (e.z() & 15)) {
                                deltasStand = standable(chunk, x, z, firstCarvedY, top);
                            }
                        }
                    }
                    chunkHashes.append(' ').append(String.format("%08x", (int) (chunkAbove ^ (chunkAbove >>> 32))));
                }
            }
        }
        byBiome.values().removeIf(t -> t.columns == 0 && java.util.Arrays.stream(t.ores).sum() == 0
                && java.util.Arrays.stream(t.natives).sum() == 0);
        for (Map.Entry<String, Tally> row : byBiome.entrySet()) {
            Tally t = row.getValue();
            StringBuilder line = new StringBuilder("NDQA ores ").append(row.getKey()).append(": columns ").append(t.columns)
                    .append(" substrate ").append(t.substrate);
            long total = 0;
            for (int i = 0; i < ORES.size(); i++) {
                line.append(' ').append(shortName(ORES.get(i))).append(' ').append(t.ores[i]);
                total += t.ores[i];
            }
            line.append(" total ").append(total).append(String.format(" per1000substrate %.1f",
                    1000.0 * total / Math.max(1, t.substrate + total)));
            LOGGER.info("{}", line);
        }
        for (Map.Entry<String, Tally> row : byBiome.entrySet()) {
            Tally t = row.getValue();
            StringBuilder line = new StringBuilder("NDQA native ").append(row.getKey()).append(':');
            for (int i = 0; i < NATIVE.size(); i++) {
                line.append(' ').append(shortName(NATIVE.get(i))).append(' ').append(t.natives[i]);
            }
            LOGGER.info("{}", line);
        }
        LOGGER.info("NDQA guard bandOres={}: deepslate ores in carved band blocks {}, of them in Deep Dark {}, in structure "
                        + "writes {}; deepslate ores in the floor rows {}; in uncarved band stone (Overworld's own) {}; "
                        + "chunks {} with recorded carve tops {}", oresOn, ourOres, inDeepDark, inStructure, belowFloor,
                uncarvedOres, chunks, chunksWithTops);
        LOGGER.info("NDQA hash bandOres={}: floor rows {} above band {} band with ores and Nether stone masked {}; "
                        + "deepslate ores above the band {}", oresOn,
                Long.toHexString(floorHash), Long.toHexString(aboveHash), Long.toHexString(bandNonOreHash), aboveOres);
        LOGGER.info("NDQA chunkhash above band per chunk{}", chunkHashes);
        for (Map.Entry<String, Map<String, Long>> c : composition.entrySet()) {
            List<Map.Entry<String, Long>> top = new ArrayList<>(c.getValue().entrySet());
            top.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
            if (byBiome.containsKey(c.getKey()) && byBiome.get(c.getKey()).columns > 0) {
                LOGGER.info("NDQA comp {} carved non-air blocks: {}", c.getKey(), top.subList(0, Math.min(8, top.size())));
            }
        }
        Map<String, String> counters = new TreeMap<>();
        for (Map.Entry<String, String> c : NetherFloorBandFeatures.placementCounts().entrySet()) {
            if (c.getKey().startsWith("band_ore_") || c.getKey().equals("ore_gold_nether") || c.getKey().equals("ore_gold_deltas")
                    || c.getKey().contains("debris") || c.getKey().equals("ore_quartz_deltas")) {
                counters.put(c.getKey(), c.getValue());
            }
        }
        LOGGER.info("NDQA counters tried/placed {}", counters);
        LOGGER.info("NDQA counters writes: section refused {} ore kept home {} dropped {}",
                NetherFloorBandFeatures.sectionWritesRefused(), NetherFloorBandFeatures.oreWritesKeptHome(),
                NetherFloorBandFeatures.writesDropped());
        LOGGER.info("NDQA route basalt deltas: stand {}; exposed ores in its centre chunk {}", deltasStand, exposed);
        if (oresOn && inStructure > 0) {
            helper.fail("NDQA stop: a deposit broke the guard");
            return;
        }
        helper.succeed();
    }

    private static String biomeName(Holder<Biome> biome) {
        return biome.unwrapKey().map(k -> k.location().getPath()).orElse("?");
    }

    private static String shortName(Block block) {
        return BuiltInRegistries.BLOCK.getKey(block).getPath().replace("deepslate_", "").replace("_ore", "");
    }

    private static boolean exposedToAir(LevelChunk chunk, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if ((n.getX() >> 4) == chunk.getPos().x && (n.getZ() >> 4) == chunk.getPos().z && chunk.getBlockState(n).isAir()) {
                return true;
            }
        }
        return false;
    }

    /** The lowest spot in the column with a solid block under two air blocks, or "none". */
    private static String standable(LevelChunk chunk, int x, int z, int from, int top) {
        for (int y = from + 1; y + 1 < top; y++) {
            BlockState below = chunk.getBlockState(new BlockPos(x, y - 1, z));
            if (!below.isAir() && below.getFluidState().isEmpty() && chunk.getBlockState(new BlockPos(x, y, z)).isAir()
                    && chunk.getBlockState(new BlockPos(x, y + 1, z)).isAir()) {
                return x + " " + y + " " + z + " on " + BuiltInRegistries.BLOCK.getKey(below.getBlock()).getPath();
            }
        }
        return "none at " + x + " " + z;
    }

    private static boolean interior(NetherFloorOverlayRegistry.Entry entry, NetherFloorTerrainProfiles.Profile p, int x, int z) {
        int qx = QuartPos.fromBlock(x);
        int qz = QuartPos.fromBlock(z);
        for (int dx = -INTERIOR_QUARTS; dx <= INTERIOR_QUARTS; dx++) {
            for (int dz = -INTERIOR_QUARTS; dz <= INTERIOR_QUARTS; dz++) {
                if (NetherFloorProfiledDensity.profileAt(entry, qx + dx, qz + dz) != p) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean deepEnough(NetherFloorOverlayRegistry.Entry entry, RandomState randomState, int x, int z, int firstCarvedY) {
        int top = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()))
                - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS;
        return top - firstCarvedY >= MIN_ROWS;
    }

    private static boolean noDeepDark(ChunkGenerator generator, RandomState randomState, int x, int z, int y) {
        int qx = QuartPos.fromBlock(x);
        int qz = QuartPos.fromBlock(z);
        int qy = QuartPos.fromBlock(y);
        for (int dx = -INTERIOR_QUARTS; dx <= INTERIOR_QUARTS; dx += 3) {
            for (int dz = -INTERIOR_QUARTS; dz <= INTERIOR_QUARTS; dz += 3) {
                if (NetherFloorOverlayBiomes.isDeepDark(
                        generator.getBiomeSource().getNoiseBiome(qx + dx, qy, qz + dz, randomState.sampler()))) {
                    return false;
                }
            }
        }
        return true;
    }
}
