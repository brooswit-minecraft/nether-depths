package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * QA branch qa/biome-terrain only, never merged or shipped.
 *
 * <p>In the throwaway game test world (FreeTerraForged 1.0.0 deep preset, floor y -256, seed 500500500, overlay
 * depth 64, native lava off) this finds one interior example of each Nether biome near 0,0 from the overlay's
 * own Nether climate, then logs, per biome: the floor and headroom distribution of the band with the per-biome
 * profiles and with the old shape (density only, no chunk loaded), whether Basalt Deltas columns are bit-identical
 * to the old density, the same measures from real generated blocks in 2x2 chunks, and floor steps across chunk
 * borders versus inside chunks. Two lines across biome boundaries compare the biggest neighbouring floor step
 * with the profiles and with the old shape.
 */
@GameTestHolder(NetherDepthsMod.MODID)
@PrefixGameTestTemplate(false)
public final class QaBiomeTerrainGameTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long EXPECTED_SEED = 500500500L;
    private static final int SEARCH_RADIUS_BLOCKS = 2048;
    private static final int SEARCH_STEP = 32;
    private static final int INTERIOR_QUARTS = 9;
    private static final int AREA = 24;

    private QaBiomeTerrainGameTest() {
    }

    private record Example(NetherFloorTerrainProfiles.Profile profile, int x, int z) {
    }

    private record ColumnShape(int floor, int headroom, int open, int rows) {
    }

    @GameTest(template = "qa_empty", timeoutTicks = 2400)
    public static void biomeTerrainProfiles(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        LOGGER.info("NDQA setup seed={} minY={} overlay={} band={} depth={} nativeLava={} biomeTerrain={}",
                level.getSeed(), level.getMinBuildHeight(), entry != null,
                entry == null ? "none" : entry.bounds().lowerY() + ".." + entry.bounds().upperY(),
                NetherFloorOverlayConfig.depth(), NetherFloorOverlayConfig.nativeLava(), NetherFloorOverlayConfig.biomeTerrain());
        if (level.getSeed() != EXPECTED_SEED || entry == null || NetherFloorOverlayConfig.nativeLava()
                || !NetherFloorOverlayConfig.biomeTerrain()) {
            helper.fail("NDQA stop: wrong seed, overlay off, native lava on or biome terrain off");
            return;
        }
        int minY = level.getMinBuildHeight();
        int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(minY);

        // 1. One interior example per profile, nearest to 0,0 on a coarse grid.
        Map<NetherFloorTerrainProfiles.Profile, Example> examples = new EnumMap<>(NetherFloorTerrainProfiles.Profile.class);
        Map<NetherFloorTerrainProfiles.Profile, Integer> tally = new EnumMap<>(NetherFloorTerrainProfiles.Profile.class);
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
                    tally.merge(p, 1, Integer::sum);
                    if (!examples.containsKey(p) && interior(entry, p, x, z)) {
                        examples.put(p, new Example(p, x, z));
                    }
                }
            }
        }
        LOGGER.info("NDQA ex search tally (grid {} blocks, radius {}): {}; examples found {}", SEARCH_STEP,
                SEARCH_RADIUS_BLOCKS, tally, examples.size());
        for (Example e : examples.values()) {
            LOGGER.info("NDQA ex {} interior centre x {} z {} (band y {}..{}, seam y {})", e.profile(), e.x(), e.z(),
                    firstCarvedY, (int) entry.bounds().upperY(),
                    String.format("%.1f", NetherFloorOverworldPreset.seamHeight(randomState, e.x(), e.z(), entry.bounds())));
        }

        NetherFloorProfiledDensity profiled = NetherFloorProfiledDensity.of(entry, true);
        NetherFloorProfiledDensity old = NetherFloorProfiledDensity.of(entry, false);

        // 2. Density-only shape per example, new vs old, and bit-identity counts.
        for (Example e : examples.values()) {
            List<ColumnShape> now = new ArrayList<>();
            List<ColumnShape> before = new ArrayList<>();
            long rows = 0;
            long differing = 0;
            for (int x = e.x() - AREA / 2; x < e.x() + AREA / 2; x++) {
                for (int z = e.z() - AREA / 2; z < e.z() + AREA / 2; z++) {
                    int top = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()))
                            - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS;
                    if (top <= firstCarvedY + 4) {
                        continue;
                    }
                    boolean[] a = new boolean[top - firstCarvedY];
                    boolean[] b = new boolean[top - firstCarvedY];
                    for (int y = firstCarvedY; y < top; y++) {
                        double dn = profiled.at(x, y, z);
                        double dold = old.at(x, y, z);
                        a[y - firstCarvedY] = dn > NetherFloorOverlayTerrain.SOLID_THRESHOLD;
                        b[y - firstCarvedY] = dold > NetherFloorOverlayTerrain.SOLID_THRESHOLD;
                        rows++;
                        if (Double.doubleToRawLongBits(dn) != Double.doubleToRawLongBits(dold)) {
                            differing++;
                        }
                    }
                    now.add(shape(a, firstCarvedY - minY));
                    before.add(shape(b, firstCarvedY - minY));
                }
            }
            LOGGER.info("NDQA dens {} at {} {}: new {} | old {}", e.profile(), e.x(), e.z(), summary(now), summary(before));
            LOGGER.info("NDQA bd {}: {} of {} band densities differ from the old shape bit for bit", e.profile(), differing, rows);
        }

        // 3. Real generated blocks in 2x2 chunks per example, with chunk-border floor steps.
        for (Example e : examples.values()) {
            int cx0 = (e.x() >> 4) - (((e.x() & 15) < 8) ? 1 : 0);
            int cz0 = (e.z() >> 4) - (((e.z() & 15) < 8) ? 1 : 0);
            int[][] floor = new int[32][32];
            List<ColumnShape> shapes = new ArrayList<>();
            Map<String, Integer> biomes = new TreeMap<>();
            for (int ccx = 0; ccx < 2; ccx++) {
                for (int ccz = 0; ccz < 2; ccz++) {
                    LevelChunk chunk = level.getChunk(cx0 + ccx, cz0 + ccz);
                    for (int dx = 0; dx < 16; dx++) {
                        for (int dz = 0; dz < 16; dz++) {
                            int x = ((cx0 + ccx) << 4) + dx;
                            int z = ((cz0 + ccz) << 4) + dz;
                            int top = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()))
                                    - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS;
                            biomes.merge(chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(firstCarvedY + 8),
                                            QuartPos.fromBlock(z)).unwrapKey().map(k -> k.location().getPath()).orElse("?"),
                                    1, Integer::sum);
                            boolean[] solid = new boolean[Math.max(0, top - firstCarvedY)];
                            for (int y = firstCarvedY; y < top; y++) {
                                BlockState state = chunk.getBlockState(new BlockPos(x, y, z));
                                solid[y - firstCarvedY] = !state.isAir() && state.getFluidState().isEmpty();
                            }
                            ColumnShape s = shape(solid, firstCarvedY - minY);
                            shapes.add(s);
                            floor[ccx * 16 + dx][ccz * 16 + dz] = s.floor();
                        }
                    }
                }
            }
            double borderSum = 0;
            double insideSum = 0;
            int borderMax = 0;
            int insideMax = 0;
            int borderPairs = 0;
            int insidePairs = 0;
            for (int i = 0; i < 32; i++) {
                for (int j = 0; j < 32; j++) {
                    for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                        int i2 = i + d[0];
                        int j2 = j + d[1];
                        if (i2 >= 32 || j2 >= 32) {
                            continue;
                        }
                        int step = Math.abs(floor[i2][j2] - floor[i][j]);
                        boolean border = (d[0] == 1 && i == 15) || (d[1] == 1 && j == 15);
                        if (border) {
                            borderSum += step;
                            borderMax = Math.max(borderMax, step);
                            borderPairs++;
                        } else {
                            insideSum += step;
                            insideMax = Math.max(insideMax, step);
                            insidePairs++;
                        }
                    }
                }
            }
            LOGGER.info("NDQA blocks {} chunks {},{}..{},{}: {}; biomes {}", e.profile(), cx0, cz0, cx0 + 1, cz0 + 1,
                    summary(shapes), biomes);
            LOGGER.info("NDQA border {}: floor step across chunk borders mean {} max {} ({} pairs); inside chunks mean {} max {} ({} pairs)",
                    e.profile(), String.format("%.2f", borderSum / Math.max(1, borderPairs)), borderMax, borderPairs,
                    String.format("%.2f", insideSum / Math.max(1, insidePairs)), insideMax, insidePairs);
        }

        // 4. Lines across biome boundaries: biggest neighbouring floor step, new vs old (density only).
        List<Example> list = new ArrayList<>(examples.values());
        for (int i = 0; i + 1 < list.size() && i < 3; i++) {
            Example a = list.get(i);
            Example b = list.get(i + 1);
            int steps = Math.max(Math.abs(b.x() - a.x()), Math.abs(b.z() - a.z()));
            steps = Math.min(steps, 1024);
            int maxNew = 0;
            int maxOld = 0;
            double sumNew = 0;
            double sumOld = 0;
            int prevNew = Integer.MIN_VALUE;
            int prevOld = Integer.MIN_VALUE;
            int counted = 0;
            for (int s = 0; s <= steps; s++) {
                int x = a.x() + (int) Math.round((b.x() - a.x()) * (s / (double) steps));
                int z = a.z() + (int) Math.round((b.z() - a.z()) * (s / (double) steps));
                int top = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()))
                        - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS;
                if (top <= firstCarvedY + 4) {
                    prevNew = Integer.MIN_VALUE;
                    prevOld = Integer.MIN_VALUE;
                    continue;
                }
                int fNew = densityFloor(profiled, x, z, firstCarvedY, top) - minY;
                int fOld = densityFloor(old, x, z, firstCarvedY, top) - minY;
                if (prevNew != Integer.MIN_VALUE) {
                    maxNew = Math.max(maxNew, Math.abs(fNew - prevNew));
                    maxOld = Math.max(maxOld, Math.abs(fOld - prevOld));
                    sumNew += Math.abs(fNew - prevNew);
                    sumOld += Math.abs(fOld - prevOld);
                    counted++;
                }
                prevNew = fNew;
                prevOld = fOld;
            }
            LOGGER.info("NDQA line {} ({} {}) to {} ({} {}), {} steps: floor step new mean {} max {}; old mean {} max {}",
                    a.profile(), a.x(), a.z(), b.profile(), b.x(), b.z(), counted,
                    String.format("%.2f", sumNew / Math.max(1, counted)), maxNew,
                    String.format("%.2f", sumOld / Math.max(1, counted)), maxOld);
        }
        if (examples.size() < NetherFloorTerrainProfiles.Profile.values().length) {
            helper.fail("NDQA stop: found " + examples.size() + " of 5 biome examples");
            return;
        }
        helper.succeed();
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

    private static int densityFloor(NetherFloorProfiledDensity density, int x, int z, int from, int top) {
        for (int y = from; y < top; y++) {
            if (!density.solid(x, y, z)) {
                return y;
            }
        }
        return top;
    }

    /** Band-relative floor (first open row), headroom of that first open space, open rows, carved rows. */
    private static ColumnShape shape(boolean[] solid, int offset) {
        int i = 0;
        while (i < solid.length && solid[i]) {
            i++;
        }
        int floor = i;
        int j = i;
        while (j < solid.length && !solid[j]) {
            j++;
        }
        int open = 0;
        for (boolean s : solid) {
            if (!s) {
                open++;
            }
        }
        return new ColumnShape(offset + floor, j - i, open, solid.length);
    }

    private static String summary(List<ColumnShape> shapes) {
        if (shapes.isEmpty()) {
            return "no columns";
        }
        int[] floors = shapes.stream().mapToInt(ColumnShape::floor).sorted().toArray();
        int[] head = shapes.stream().mapToInt(ColumnShape::headroom).sorted().toArray();
        long open = shapes.stream().mapToLong(ColumnShape::open).sum();
        long rows = shapes.stream().mapToLong(ColumnShape::rows).sum();
        long pillars = shapes.stream().filter(s -> s.open() == 0).count();
        return String.format("cols %d floor p10/p50/p90 %d/%d/%d headroom p50/p90 %d/%d open %.0f%% solid cols %.1f%%",
                shapes.size(), pct(floors, 10), pct(floors, 50), pct(floors, 90), pct(head, 50), pct(head, 90),
                100.0 * open / Math.max(1, rows), 100.0 * pillars / shapes.size());
    }

    private static int pct(int[] sorted, int p) {
        return sorted[Math.min(sorted.length - 1, sorted.length * p / 100)];
    }
}
