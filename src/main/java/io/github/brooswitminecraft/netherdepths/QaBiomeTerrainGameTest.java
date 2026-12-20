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

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.FeaturePlaceContext;
import net.minecraft.world.level.levelgen.feature.configurations.OreConfiguration;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.templatesystem.BlockMatchTest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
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
    private static final int SEARCH_RADIUS_BLOCKS = 4096;
    private static final int MIN_ROWS = 14;
    private static final int SEARCH_STEP = 32;
    private static final int INTERIOR_QUARTS = 9;
    private static final int AREA = 32;

    private QaBiomeTerrainGameTest() {
    }

    private record Example(NetherFloorTerrainProfiles.Profile profile, int x, int z) {
    }

    private record ColumnShape(int floor, int headroom, int open, int rows, int runs) {
        boolean pillar() {
            return open == 0;
        }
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
                    if (!examples.containsKey(p) && deepEnough(entry, randomState, x, z, firstCarvedY)
                            && interior(entry, p, x, z) && noDeepDark(generator, randomState, x, z, firstCarvedY + 8)) {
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
            ColumnShape[][] gridNow = new ColumnShape[AREA][AREA];
            ColumnShape[][] gridOld = new ColumnShape[AREA][AREA];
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
                    ColumnShape sn = shape(a, firstCarvedY - minY);
                    ColumnShape so = shape(b, firstCarvedY - minY);
                    now.add(sn);
                    before.add(so);
                    gridNow[x - e.x() + AREA / 2][z - e.z() + AREA / 2] = sn;
                    gridOld[x - e.x() + AREA / 2][z - e.z() + AREA / 2] = so;
                }
            }
            LOGGER.info("NDQA dens {} at {} {}: new {} floor step {} | old {} floor step {}", e.profile(), e.x(), e.z(),
                    summary(now), roughness(gridNow), summary(before), roughness(gridOld));
            LOGGER.info("NDQA bd {}: {} of {} band densities differ from the old shape bit for bit", e.profile(), differing, rows);
        }

        // 3. Real generated blocks in 2x2 chunks per example, with chunk-border floor steps.
        for (Example e : examples.values()) {
            int cx0 = (e.x() >> 4) - (((e.x() & 15) < 8) ? 1 : 0);
            int cz0 = (e.z() >> 4) - (((e.z() & 15) < 8) ? 1 : 0);
            int[][] floor = new int[32][32];
            boolean[][][] cols = new boolean[32][32][];
            String[][] standOn = new String[32][32];
            List<ColumnShape> shapes = new ArrayList<>();
            Map<String, Integer> biomes = new TreeMap<>();
            int glowstone = 0;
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
                            int seamTop = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()));
                            for (int y = firstCarvedY; y < seamTop; y++) {
                                if (chunk.getBlockState(new BlockPos(x, y, z)).is(net.minecraft.world.level.block.Blocks.GLOWSTONE)) {
                                    glowstone++;
                                }
                            }
                            ColumnShape s = shape(solid, firstCarvedY - minY);
                            shapes.add(s);
                            floor[ccx * 16 + dx][ccz * 16 + dz] = s.floor();
                            cols[ccx * 16 + dx][ccz * 16 + dz] = solid;
                            int fy = minY + s.floor() - 1;
                            standOn[ccx * 16 + dx][ccz * 16 + dz] = fy >= firstCarvedY
                                    ? chunk.getBlockState(new BlockPos(x, fy, z)).getBlock().getDescriptionId().replace("block.minecraft.", "")
                                    : "floor-rows";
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
            int borderMatchedMax = 0;
            int insideMatchedMax = 0;
            String borderWorst = "";
            String borderMatchedWorst = "";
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
                        int matched = matchedStep(cols[i][j], floor[i][j], cols[i2][j2], floor[i2][j2], firstCarvedY - minY);
                        int ax = (cx0 << 4) + i;
                        int az = (cz0 << 4) + j;
                        int bx = (cx0 << 4) + i2;
                        int bz = (cz0 << 4) + j2;
                        String where = ax + "," + az + " floor " + floor[i][j] + " on " + standOn[i][j] + " -> " + bx + "," + bz
                                + " floor " + floor[i2][j2] + " on " + standOn[i2][j2];
                        if (border) {
                            if (step > borderMax) {
                                borderWorst = where;
                            }
                            if (matched > borderMatchedMax) {
                                borderMatchedMax = matched;
                                borderMatchedWorst = where + " (open runs " + runs(cols[i][j], firstCarvedY - minY) + " / "
                                        + runs(cols[i2][j2], firstCarvedY - minY) + ")";
                            }
                        } else {
                            insideMatchedMax = Math.max(insideMatchedMax, matched);
                        }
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
            LOGGER.info("NDQA blocks {} chunks {},{}..{},{}: {}; glowstone {}; biomes {}", e.profile(), cx0, cz0, cx0 + 1, cz0 + 1,
                    summary(shapes), glowstone, biomes);
            LOGGER.info("NDQA border {}: floor step across chunk borders mean {} max {} ({} pairs); inside chunks mean {} max {} ({} pairs); "
                            + "worst border first-floor jump {}; nearest walkable layer step max: border {} inside {}{}",
                    e.profile(), String.format("%.2f", borderSum / Math.max(1, borderPairs)), borderMax, borderPairs,
                    String.format("%.2f", insideSum / Math.max(1, insidePairs)), insideMax, insidePairs,
                    borderWorst, borderMatchedMax, insideMatchedMax,
                    borderMatchedMax > 0 ? "; worst border layer step " + borderMatchedWorst : "");
        }

        // 4. Lines across biome boundaries: biggest neighbouring floor step, new vs old (density only).
        List<Example> list = new ArrayList<>(examples.values());
        for (int i = 0; i + 1 < list.size() && i < 4; i++) {
            Example a = list.get(i);
            Example b = list.get(i + 1);
            int dist = Math.max(1, Math.max(Math.abs(b.x() - a.x()), Math.abs(b.z() - a.z())));
            int steps = Math.min(dist, 1024);
            int maxNew = 0;
            int maxOld = 0;
            double sumNew = 0;
            double sumOld = 0;
            int prevNew = Integer.MIN_VALUE;
            int prevOld = Integer.MIN_VALUE;
            int counted = 0;
            int pillarsSkipped = 0;
            int every = Math.max(4, steps / 48);
            StringBuilder profileLine = new StringBuilder();
            int worstStep = -1;
            int worstS = -1;
            int tracked = Integer.MIN_VALUE;
            int maxFollow = 0;
            int maxFollowS = -1;
            for (int s = 0; s <= steps; s++) {
                int x = a.x() + (int) Math.round((b.x() - a.x()) * (s / (double) dist));
                int z = a.z() + (int) Math.round((b.z() - a.z()) * (s / (double) dist));
                int top = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()))
                        - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS;
                if (top <= firstCarvedY + 4) {
                    prevNew = Integer.MIN_VALUE;
                    prevOld = Integer.MIN_VALUE;
                    continue;
                }
                int fNew = densityFloor(profiled, x, z, firstCarvedY, top) - minY;
                int fOld = densityFloor(old, x, z, firstCarvedY, top) - minY;
                List<Integer> walk = walkableFloors(densityColumn(profiled, x, z, firstCarvedY, top), firstCarvedY - minY);
                if (walk.isEmpty()) {
                    tracked = Integer.MIN_VALUE;
                } else if (tracked == Integer.MIN_VALUE) {
                    tracked = walk.get(0);
                } else {
                    int best = walk.get(0);
                    for (int w : walk) {
                        if (Math.abs(w - tracked) < Math.abs(best - tracked)) {
                            best = w;
                        }
                    }
                    if (Math.abs(best - tracked) > maxFollow) {
                        maxFollow = Math.abs(best - tracked);
                        maxFollowS = s;
                    }
                    tracked = best;
                }
                if (fNew == top - minY || fOld == top - minY) {
                    // A pillar (no open row): its edge is a feature, not a blend step.
                    pillarsSkipped++;
                    prevNew = Integer.MIN_VALUE;
                    prevOld = Integer.MIN_VALUE;
                    continue;
                }
                if (s % every == 0) {
                    String p = NetherFloorProfiledDensity.profileAt(entry, QuartPos.fromBlock(x), QuartPos.fromBlock(z)).name();
                    profileLine.append(' ').append(p.charAt(0)).append(p.charAt(p.indexOf('_') + 1)).append(fNew).append('/').append(fOld);
                }
                if (prevNew != Integer.MIN_VALUE) {
                    if (Math.abs(fNew - prevNew) > worstStep) {
                        worstStep = Math.abs(fNew - prevNew);
                        worstS = s;
                    }
                    maxNew = Math.max(maxNew, Math.abs(fNew - prevNew));
                    maxOld = Math.max(maxOld, Math.abs(fOld - prevOld));
                    sumNew += Math.abs(fNew - prevNew);
                    sumOld += Math.abs(fOld - prevOld);
                    counted++;
                }
                prevNew = fNew;
                prevOld = fOld;
            }
            StringBuilder around = new StringBuilder();
            if (worstS >= 0) {
                for (int s = Math.max(0, worstS - 2); s <= Math.min(steps, worstS + 2); s++) {
                    int x = a.x() + (int) Math.round((b.x() - a.x()) * (s / (double) dist));
                    int z = a.z() + (int) Math.round((b.z() - a.z()) * (s / (double) dist));
                    int top = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()))
                            - NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS;
                    around.append(" | ").append(x).append(',').append(z).append(" open ")
                            .append(runs(densityColumn(profiled, x, z, firstCarvedY, top), firstCarvedY - minY))
                            .append(" seamTop ").append(top - minY);
                }
            }
            int fx = maxFollowS < 0 ? 0 : a.x() + (int) Math.round((b.x() - a.x()) * (maxFollowS / (double) dist));
            int fz = maxFollowS < 0 ? 0 : a.z() + (int) Math.round((b.z() - a.z()) * (maxFollowS / (double) dist));
            LOGGER.info("NDQA line {} ({} {}) to {} ({} {}), {} steps ({} pillar columns skipped): floor step new mean {} max {}; old mean {} max {}; "
                            + "following one walkable layer (2+ rows) max step {} at {},{}; worst first-floor jump {} around (band-relative open runs):{}",
                    a.profile(), a.x(), a.z(), b.profile(), b.x(), b.z(), counted, pillarsSkipped,
                    String.format("%.2f", sumNew / Math.max(1, counted)), maxNew,
                    String.format("%.2f", sumOld / Math.max(1, counted)), maxOld, maxFollow, fx, fz, worstStep, around);
            LOGGER.info("NDQA prof {} to {} every {} blocks, biome+floor new/old:{}", a.profile(), b.profile(), every, profileLine);
        }
        Map<String, String> counts = NetherFloorBandFeatures.placementCounts();
        LOGGER.info("NDQA glow band pass attempts/placed: glowstone_extra {} glowstone {} weeping_vines {} (ore_magma {} for scale)",
                counts.get("glowstone_extra"), counts.get("glowstone"), counts.get("weeping_vines"), counts.get("ore_magma"));
        LOGGER.info("NDQA glow all band features attempts/placed: {}", counts);
        if (examples.size() < NetherFloorTerrainProfiles.Profile.values().length) {
            helper.fail("NDQA stop: found " + examples.size() + " of 5 biome examples");
            return;
        }
        Example fixtureAt = examples.get(NetherFloorTerrainProfiles.Profile.NETHER_WASTES);
        int fcx = fixtureAt.x() >> 4;
        int fcz = fixtureAt.z() >> 4;
        oreBoundaryFixture(level, generator, entry, minY, firstCarvedY, fcx, fcz + 3);
        glowstoneOrderFixture(level, generator, entry, minY, firstCarvedY, fcx, fcz);
        helper.succeed();
    }

    /**
     * A real vanilla ore vein (netherrack to magma, size 33) through the real band level, started at a carve-top
     * boundary: the chunk's west half is carved up to band row 40, its east half only up to row 20, and every
     * block of the test box is netherrack. Ore must appear in carved blocks on both halves and never above row 20
     * on the east half. The control replays the same veins with the whole chunk carved up to row 40 and counts how
     * many of them do reach that restricted part.
     */
    private static void oreBoundaryFixture(ServerLevel level, ChunkGenerator generator, NetherFloorOverlayRegistry.Entry entry,
            int minY, int firstCarvedY, int cx, int cz) {
        LevelChunk chunk = level.getChunk(cx, cz);
        ChunkPos cp = chunk.getPos();
        int offset = (int) Math.round(entry.bounds().lowerY());
        int height = NetherFloorFeatureInventory.bandHeight(offset, entry.bounds().upperY());
        int low = minY + 40;
        int high = minY + 20;
        int[] split = new int[256];
        int[] full = new int[256];
        for (int i = 0; i < 256; i++) {
            split[i] = (i & 15) < 8 ? low : high;
            full[i] = low;
        }
        long refusedBefore = NetherFloorBandFeatures.sectionWritesRefused();
        int[] guarded = runOres(level, generator, entry, chunk, cp, offset, height, minY, firstCarvedY, split, high);
        long refused = NetherFloorBandFeatures.sectionWritesRefused() - refusedBefore;
        int[] control = runOres(level, generator, entry, chunk, cp, offset, height, minY, firstCarvedY, full, high);
        LOGGER.info("NDQA ore boundary chunk {},{} (40 veins of netherrack->magma size 33 around x+8, band row 20): guarded "
                        + "magma west {} east-below-top {} east-above-top {} (section writes refused {}); control with no "
                        + "boundary east-above-top {}",
                cx, cz, guarded[0], guarded[1], guarded[2], refused, control[2]);
    }

    private static int[] runOres(ServerLevel level, ChunkGenerator generator, NetherFloorOverlayRegistry.Entry entry,
            LevelChunk chunk, ChunkPos cp, int offset, int height, int minY, int firstCarvedY, int[] tops, int high) {
        BlockState netherrack = Blocks.NETHERRACK.defaultBlockState();
        for (int x = cp.getMinBlockX() - 8; x <= cp.getMaxBlockX() + 8; x++) {
            for (int z = cp.getMinBlockZ() - 8; z <= cp.getMaxBlockZ() + 8; z++) {
                for (int y = firstCarvedY; y < minY + 48; y++) {
                    if ((x >> 4) == cp.x && (z >> 4) == cp.z) {
                        level.setBlock(new BlockPos(x, y, z), netherrack, 2 | 16);
                    } else if (level.getBlockState(new BlockPos(x, y, z)).is(Blocks.MAGMA_BLOCK)) {
                        level.setBlock(new BlockPos(x, y, z), netherrack, 2 | 16);
                    }
                }
            }
        }
        NetherFloorOverlayTerrain.CarveResult carve = new NetherFloorOverlayTerrain.CarveResult(firstCarvedY, tops.clone());
        WorldGenLevel band = NetherFloorBandFeatures.bandLevel(level, chunk, entry, carve, offset, height);
        OreConfiguration config = new OreConfiguration(new BlockMatchTest(Blocks.NETHERRACK), Blocks.MAGMA_BLOCK.defaultBlockState(), 33);
        RandomSource random = RandomSource.create(20261220L);
        for (int i = 0; i < 40; i++) {
            BlockPos origin = new BlockPos(cp.getMinBlockX() + 6 + random.nextInt(5), (high - minY) - 2 + random.nextInt(5),
                    cp.getMinBlockZ() + 3 + random.nextInt(10));
            Feature.ORE.place(new FeaturePlaceContext<>(Optional.empty(), band, generator, random, origin, config));
        }
        int west = 0;
        int eastBelow = 0;
        int eastAbove = 0;
        for (int x = cp.getMinBlockX(); x <= cp.getMaxBlockX(); x++) {
            for (int z = cp.getMinBlockZ(); z <= cp.getMaxBlockZ(); z++) {
                for (int y = firstCarvedY; y < minY + 48; y++) {
                    if (!level.getBlockState(new BlockPos(x, y, z)).is(Blocks.MAGMA_BLOCK)) {
                        continue;
                    }
                    if ((x & 15) < 8) {
                        west++;
                    } else if (y < high) {
                        eastBelow++;
                    } else {
                        eastAbove++;
                    }
                }
            }
        }
        return new int[] {west, eastBelow, eastAbove};
    }

    /**
     * Two neighbouring chunks rebuilt as stacked ceilings (a netherrack row every third row, cave air between) and
     * carved to band row 57, then glowstone placed for both: first A then B, then, from the same starting blocks,
     * B then A. With the shipped path (glowstone kept in its own chunk) the two final sets of glowstone coordinates
     * must match. The control replays the same seeded features without that limit.
     */
    private static void glowstoneOrderFixture(ServerLevel level, ChunkGenerator generator, NetherFloorOverlayRegistry.Entry entry,
            int minY, int firstCarvedY, int cx, int cz) {
        LevelChunk a = level.getChunk(cx, cz);
        LevelChunk b = level.getChunk(cx + 1, cz);
        for (int dx = -1; dx <= 2; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.getChunk(cx + dx, cz + dz);
            }
        }
        int[] tops = new int[256];
        Arrays.fill(tops, minY + 57);
        NetherFloorOverlayTerrain.CarveResult carve = new NetherFloorOverlayTerrain.CarveResult(firstCarvedY, tops);
        a.setData(ModAttachments.NETHER_FLOOR_CARVE_TOPS, tops.clone());
        b.setData(ModAttachments.NETHER_FLOOR_CARVE_TOPS, tops.clone());
        int x0 = a.getPos().getMinBlockX() - 16;
        int x1 = b.getPos().getMaxBlockX() + 16;
        int z0 = a.getPos().getMinBlockZ() - 16;
        int z1 = a.getPos().getMaxBlockZ() + 16;
        int y0 = minY;
        int y1 = minY + 64;
        BlockState air = Blocks.CAVE_AIR.defaultBlockState();
        BlockState netherrack = Blocks.NETHERRACK.defaultBlockState();
        for (int x = a.getPos().getMinBlockX(); x <= b.getPos().getMaxBlockX(); x++) {
            for (int z = a.getPos().getMinBlockZ(); z <= a.getPos().getMaxBlockZ(); z++) {
                for (int y = firstCarvedY; y < minY + 57; y++) {
                    int row = y - minY;
                    level.setBlock(new BlockPos(x, y, z), row > 5 && row % 3 != 0 ? air : netherrack, 2 | 16);
                }
            }
        }
        BlockState[] start = snapshot(level, x0, x1, z0, z1, y0, y1);
        Set<Long> before = glowstone(level, x0, x1, z0, z1, y0, y1);

        long homeBefore = NetherFloorBandFeatures.glowstoneWritesKeptHome();
        NetherFloorBandFeatures.place(level, generator, a, entry, carve, true);
        NetherFloorBandFeatures.place(level, generator, b, entry, carve, true);
        long kept = NetherFloorBandFeatures.glowstoneWritesKeptHome() - homeBefore;
        Set<Long> ab = glowstone(level, x0, x1, z0, z1, y0, y1);
        ab.removeAll(before);
        restore(level, start, x0, x1, z0, z1, y0, y1);
        NetherFloorBandFeatures.place(level, generator, b, entry, carve, true);
        NetherFloorBandFeatures.place(level, generator, a, entry, carve, true);
        Set<Long> ba = glowstone(level, x0, x1, z0, z1, y0, y1);
        ba.removeAll(before);
        restore(level, start, x0, x1, z0, z1, y0, y1);
        unboundedGlowstone(level, generator, a, entry, carve);
        unboundedGlowstone(level, generator, b, entry, carve);
        Set<Long> cab = glowstone(level, x0, x1, z0, z1, y0, y1);
        cab.removeAll(before);
        restore(level, start, x0, x1, z0, z1, y0, y1);
        unboundedGlowstone(level, generator, b, entry, carve);
        unboundedGlowstone(level, generator, a, entry, carve);
        Set<Long> cba = glowstone(level, x0, x1, z0, z1, y0, y1);
        cba.removeAll(before);
        restore(level, start, x0, x1, z0, z1, y0, y1);

        int seam = b.getPos().getMinBlockX();
        LOGGER.info("NDQA seam glowstone chunks {},{} and {},{}: shipped A-then-B {} blocks ({} within 2 of the seam, {} outside "
                        + "the two chunks), B-then-A {} blocks, differing coordinates {}, out-of-chunk writes refused {}; control "
                        + "without the limit A-then-B {} B-then-A {} differing {} ({} outside the two chunks)",
                cx, cz, cx + 1, cz, ab.size(), nearSeam(ab, seam), outside(ab, a, b), ba.size(), difference(ab, ba), kept,
                cab.size(), cba.size(), difference(cab, cba), outside(cab, a, b));
    }

    private static void unboundedGlowstone(ServerLevel level, ChunkGenerator generator, LevelChunk chunk,
            NetherFloorOverlayRegistry.Entry entry, NetherFloorOverlayTerrain.CarveResult carve) {
        int offset = (int) Math.round(entry.bounds().lowerY());
        int height = NetherFloorFeatureInventory.bandHeight(offset, entry.bounds().upperY());
        WorldGenLevel ceiling = NetherFloorBandFeatures.stoneCeilingAsNetherrack(
                NetherFloorBandFeatures.bandLevel(level, chunk, entry, carve, offset, height));
        ChunkPos cp = chunk.getPos();
        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(level.getSeed()));
        long seed = random.setDecorationSeed(level.getSeed(), cp.getMinBlockX(), cp.getMinBlockZ());
        BlockPos origin = new BlockPos(cp.getMinBlockX(), 0, cp.getMinBlockZ());
        Registry<PlacedFeature> placed = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        int slot = NetherFloorFeatureInventory.GLOWSTONE_SEED_SLOT;
        for (String name : List.of("glowstone_extra", "glowstone")) {
            Holder<PlacedFeature> feature = placed.getHolderOrThrow(
                    ResourceKey.create(Registries.PLACED_FEATURE, ResourceLocation.withDefaultNamespace(name)));
            random.setFeatureSeed(seed, slot++, GenerationStep.Decoration.UNDERGROUND_DECORATION.ordinal());
            feature.value().placeWithBiomeCheck(ceiling, generator, random, origin);
        }
    }

    private static BlockState[] snapshot(ServerLevel level, int x0, int x1, int z0, int z1, int y0, int y1) {
        BlockState[] out = new BlockState[(x1 - x0 + 1) * (z1 - z0 + 1) * (y1 - y0)];
        int i = 0;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y < y1; y++) {
                    out[i++] = level.getBlockState(new BlockPos(x, y, z));
                }
            }
        }
        return out;
    }

    private static void restore(ServerLevel level, BlockState[] states, int x0, int x1, int z0, int z1, int y0, int y1) {
        int i = 0;
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y < y1; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    BlockState want = states[i++];
                    if (level.getBlockState(pos) != want) {
                        level.setBlock(pos, want, 2 | 16);
                    }
                }
            }
        }
    }

    private static Set<Long> glowstone(ServerLevel level, int x0, int x1, int z0, int z1, int y0, int y1) {
        Set<Long> out = new HashSet<>();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y < y1; y++) {
                    BlockPos pos = new BlockPos(x, y, z);
                    if (level.getBlockState(pos).is(Blocks.GLOWSTONE)) {
                        out.add(pos.asLong());
                    }
                }
            }
        }
        return out;
    }

    private static int difference(Set<Long> p, Set<Long> q) {
        Set<Long> d = new HashSet<>(p);
        d.addAll(q);
        Set<Long> both = new HashSet<>(p);
        both.retainAll(q);
        d.removeAll(both);
        return d.size();
    }

    private static int nearSeam(Set<Long> set, int seamX) {
        int n = 0;
        for (long l : set) {
            int x = BlockPos.getX(l);
            if (x >= seamX - 2 && x <= seamX + 1) {
                n++;
            }
        }
        return n;
    }

    private static int outside(Set<Long> set, LevelChunk a, LevelChunk b) {
        int n = 0;
        for (long l : set) {
            int cx = BlockPos.getX(l) >> 4;
            int cz = BlockPos.getZ(l) >> 4;
            if (cz != a.getPos().z || (cx != a.getPos().x && cx != b.getPos().x)) {
                n++;
            }
        }
        return n;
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

    /** Mean and max floor step between neighbouring non-pillar columns of a density grid. */
    private static String roughness(ColumnShape[][] grid) {
        double sum = 0;
        int max = 0;
        int pairs = 0;
        for (int i = 0; i < grid.length; i++) {
            for (int j = 0; j < grid.length; j++) {
                for (int[] d : new int[][] {{1, 0}, {0, 1}}) {
                    int i2 = i + d[0];
                    int j2 = j + d[1];
                    if (i2 >= grid.length || j2 >= grid.length || grid[i][j] == null || grid[i2][j2] == null
                            || grid[i][j].pillar() || grid[i2][j2].pillar()) {
                        continue;
                    }
                    int step = Math.abs(grid[i][j].floor() - grid[i2][j2].floor());
                    sum += step;
                    max = Math.max(max, step);
                    pairs++;
                }
            }
        }
        return String.format("mean %.2f max %d", sum / Math.max(1, pairs), max);
    }

    private static boolean[] densityColumn(NetherFloorProfiledDensity density, int x, int z, int from, int top) {
        boolean[] solid = new boolean[Math.max(0, top - from)];
        for (int y = from; y < top; y++) {
            solid[y - from] = density.solid(x, y, z);
        }
        return solid;
    }

    /** Band-relative bottoms of open runs at least two rows tall that stand on a solid row (walkable floors). */
    private static List<Integer> walkableFloors(boolean[] solid, int offset) {
        List<Integer> out = new ArrayList<>();
        int i = 0;
        while (i < solid.length) {
            if (solid[i]) {
                i++;
                continue;
            }
            int j = i;
            while (j < solid.length && !solid[j]) {
                j++;
            }
            if (j - i >= 2 && (i == 0 || solid[i - 1])) {
                out.add(offset + i);
            }
            i = j;
        }
        return out;
    }

    /** Band-relative open runs as [from,to). */
    private static String runs(boolean[] solid, int offset) {
        StringBuilder b = new StringBuilder();
        int i = 0;
        while (i < solid.length) {
            if (solid[i]) {
                i++;
                continue;
            }
            int j = i;
            while (j < solid.length && !solid[j]) {
                j++;
            }
            b.append('[').append(offset + i).append(',').append(offset + j).append(')');
            i = j;
        }
        return b.length() == 0 ? "none" : b.toString();
    }

    /** Smallest floor change from one column's floor to any walkable floor of the other, in either direction. */
    private static int matchedStep(boolean[] a, int fa, boolean[] b, int fb, int offset) {
        int best = Math.abs(fa - fb);
        for (int w : walkableFloors(b, offset)) {
            best = Math.min(best, Math.abs(w - fa));
        }
        for (int w : walkableFloors(a, offset)) {
            best = Math.min(best, Math.abs(w - fb));
        }
        return best;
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
        int runs = 0;
        boolean previousOpen = false;
        for (boolean s : solid) {
            if (!s) {
                open++;
                if (!previousOpen) {
                    runs++;
                }
            }
            previousOpen = !s;
        }
        return new ColumnShape(offset + floor, j - i, open, solid.length, runs);
    }

    private static String summary(List<ColumnShape> shapes) {
        if (shapes.isEmpty()) {
            return "no columns";
        }
        int[] floors = shapes.stream().mapToInt(ColumnShape::floor).sorted().toArray();
        int[] head = shapes.stream().mapToInt(ColumnShape::headroom).sorted().toArray();
        long open = shapes.stream().mapToLong(ColumnShape::open).sum();
        long rows = shapes.stream().mapToLong(ColumnShape::rows).sum();
        long pillars = shapes.stream().filter(ColumnShape::pillar).count();
        long layered = shapes.stream().filter(s -> s.runs() >= 2).count();
        return String.format("cols %d floor p10/p50/p90 %d/%d/%d headroom p50/p90 %d/%d open %.0f%% pillar cols %.1f%% "
                        + "2+ open layers %.0f%%",
                shapes.size(), pct(floors, 10), pct(floors, 50), pct(floors, 90), pct(head, 50), pct(head, 90),
                100.0 * open / Math.max(1, rows), 100.0 * pillars / shapes.size(), 100.0 * layered / shapes.size());
    }

    private static int pct(int[] sorted, int p) {
        return sorted[Math.min(sorted.length - 1, sorted.length * p / 100)];
    }
}
