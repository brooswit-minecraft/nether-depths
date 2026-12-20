package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * QA branch qa/band-lava only, never merged or shipped.
 *
 * <p>In the throwaway game test world (FreeTerraForged 1.0.0 deep preset, floor y -256, seed 500500500, overlay depth
 * 64, native lava off) this finds one interior example of each Nether biome near 0,0 from the overlay's own climate
 * (the same search as qa/biome-terrain, which does not depend on the lava pass), loads the same 4x4 chunks around each
 * and logs, from real generated blocks in the band: lava blocks, exposed lava surface, pools / wall springs / ceiling
 * falls (connected lava groups), magma, how many walkable floor cells are within 3 blocks of exposed lava, a hash of
 * every block that is not lava, magma or band substrate (equal before and after means no other block moved), safety
 * counts (lava in the floor rows, near Deep Dark, in structure clearance) and scheduled lava ticks. In Basalt Deltas it
 * walks a route on real blocks (no step over 1 block, 2 clear rows, never on, in or over lava, magma or fire) and logs
 * teleport waypoints. Last, it ticks a few springs' lava by hand and reports how far it flowed.
 */
@GameTestHolder(NetherDepthsMod.MODID)
@PrefixGameTestTemplate(false)
public final class QaBandLavaGameTest {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final long EXPECTED_SEED = 500500500L;
    private static final int SEARCH_RADIUS_BLOCKS = 4096;
    private static final int SEARCH_STEP = 32;
    private static final int INTERIOR_QUARTS = 9;
    private static final int MIN_ROWS = 14;
    private static final int PROBE_CHUNKS = 4;

    private QaBandLavaGameTest() {
    }

    private record Example(NetherFloorTerrainProfiles.Profile profile, int x, int z) {
    }

    @GameTest(template = "qa_empty", timeoutTicks = 2400)
    public static void bandLava(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        RandomState randomState = level.getChunkSource().randomState();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        boolean passOn = NetherFloorBandLava.activeFor(generator);
        LOGGER.info("NDQA setup seed={} minY={} overlay={} band={} nativeLava={} lavaPools={} passOn={} marker={}",
                level.getSeed(), level.getMinBuildHeight(), entry != null,
                entry == null ? "none" : entry.bounds().lowerY() + ".." + entry.bounds().upperY(),
                NetherFloorOverlayConfig.nativeLava(), NetherFloorOverlayConfig.lavaPools(), passOn,
                level.getData(ModAttachments.NETHER_FLOOR_LAVA_POOLS_WORLD));
        if (level.getSeed() != EXPECTED_SEED || entry == null || NetherFloorOverlayConfig.nativeLava()) {
            helper.fail("NDQA stop: wrong seed, overlay off or native lava on");
            return;
        }
        int minY = level.getMinBuildHeight();
        int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(minY);
        int bandTop = (int) Math.ceil(entry.bounds().upperY());

        Map<NetherFloorTerrainProfiles.Profile, Example> examples = findExamples(generator, randomState, entry, firstCarvedY);
        for (Example e : examples.values()) {
            LOGGER.info("NDQA ex {} interior centre x {} z {} (band y {}..{})", e.profile(), e.x(), e.z(), firstCarvedY, bandTop);
        }

        Example deltas = null;
        Set<Long> deltaLava = null;
        for (Example e : examples.values()) {
            int cx0 = (e.x() >> 4) - PROBE_CHUNKS / 2;
            int cz0 = (e.z() >> 4) - PROBE_CHUNKS / 2;
            int ax0 = cx0 << 4;
            int az0 = cz0 << 4;
            int span = PROBE_CHUNKS * 16;
            LevelChunk[][] chunks = new LevelChunk[PROBE_CHUNKS][PROBE_CHUNKS];
            for (int i = 0; i < PROBE_CHUNKS; i++) {
                for (int j = 0; j < PROBE_CHUNKS; j++) {
                    chunks[i][j] = level.getChunk(cx0 + i, cz0 + j);
                }
            }
            Set<Long> lava = new HashSet<>();
            Set<Long> exposed = new HashSet<>();
            int sources = 0;
            int magma = 0;
            int ticked = 0;
            int inFloorRows = 0;
            int nearDeepDark = 0;
            long otherHash = 1;
            int glowstone = 0;
            int fungi = 0;
            int ores = 0;
            Map<String, Integer> lavaByBiome = new TreeMap<>();
            Map<String, Integer> exposedByBiome = new TreeMap<>();
            BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
            for (int x = ax0; x < ax0 + span; x++) {
                for (int z = az0; z < az0 + span; z++) {
                    LevelChunk chunk = chunks[(x - ax0) >> 4][(z - az0) >> 4];
                    for (int y = minY; y < bandTop; y++) {
                        BlockState state = chunk.getBlockState(pos.set(x, y, z));
                        FluidState fluid = state.getFluidState();
                        boolean isLava = fluid.is(Fluids.LAVA) || fluid.is(Fluids.FLOWING_LAVA);
                        if (isLava) {
                            if (y < firstCarvedY) {
                                inFloorRows++;
                                continue;
                            }
                            long key = BlockPos.asLong(x, y, z);
                            lava.add(key);
                            if (fluid.isSource()) {
                                sources++;
                            }
                            String biome = biomeName(chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)));
                            lavaByBiome.merge(biome, 1, Integer::sum);
                            BlockState above = chunk.getBlockState(new BlockPos(x, y + 1, z));
                            if (above.isAir() || (!above.blocksMotion() && above.getFluidState().isEmpty())) {
                                exposed.add(key);
                                exposedByBiome.merge(biome, 1, Integer::sum);
                            }
                            if (level.getFluidTicks().hasScheduledTick(new BlockPos(x, y, z), Fluids.LAVA)) {
                                ticked++;
                            }
                            if (deepDarkNear(level, x, y, z)) {
                                nearDeepDark++;
                            }
                        } else if (y >= firstCarvedY) {
                            if (state.is(Blocks.MAGMA_BLOCK)) {
                                magma++;
                            } else if (!isSubstrate(state)) {
                                otherHash = otherHash * 31 + (BlockPos.asLong(x, y, z) * 17 + state.hashCode());
                                if (state.is(Blocks.GLOWSTONE)) {
                                    glowstone++;
                                } else if (state.is(Blocks.CRIMSON_FUNGUS) || state.is(Blocks.WARPED_FUNGUS)
                                        || state.is(BlockTags.WART_BLOCKS) || state.is(Blocks.CRIMSON_STEM) || state.is(Blocks.WARPED_STEM)) {
                                    fungi++;
                                } else if (state.is(Blocks.NETHER_GOLD_ORE) || state.is(Blocks.NETHER_QUARTZ_ORE)
                                        || state.is(Blocks.ANCIENT_DEBRIS)) {
                                    ores++;
                                }
                            }
                        }
                    }
                }
            }
            // Connected lava groups (6-neighbour), classified.
            int pools = 0;
            int poolBlocks = 0;
            int springs = 0;
            int falls = 0;
            int closed = 0;
            int flows = 0;
            Set<Long> seen = new HashSet<>();
            for (long start : lava) {
                if (!seen.add(start)) {
                    continue;
                }
                List<Long> group = new ArrayList<>();
                ArrayDeque<Long> queue = new ArrayDeque<>();
                queue.add(start);
                while (!queue.isEmpty()) {
                    long k = queue.poll();
                    group.add(k);
                    BlockPos p = BlockPos.of(k);
                    for (BlockPos n : new BlockPos[] {p.above(), p.below(), p.north(), p.south(), p.east(), p.west()}) {
                        long nk = n.asLong();
                        if (lava.contains(nk) && seen.add(nk)) {
                            queue.add(nk);
                        }
                    }
                }
                if (group.size() > 1) {
                    boolean flowing = false;
                    for (long k : group) {
                        if (!level.getFluidState(BlockPos.of(k)).isSource()) {
                            flowing = true;
                            break;
                        }
                    }
                    if (flowing) {
                        flows++;
                    } else {
                        pools++;
                        poolBlocks += group.size();
                    }
                } else {
                    BlockPos p = BlockPos.of(group.get(0));
                    if (level.getBlockState(p.below()).isAir()) {
                        falls++;
                    } else if (level.getBlockState(p.north()).isAir() || level.getBlockState(p.south()).isAir()
                            || level.getBlockState(p.east()).isAir() || level.getBlockState(p.west()).isAir()) {
                        springs++;
                    } else {
                        closed++;
                    }
                }
            }
            // Walkable floor cells near exposed lava (encounters).
            int floorCells = 0;
            int nearLava = 0;
            for (int x = ax0; x < ax0 + span; x++) {
                for (int z = az0; z < az0 + span; z++) {
                    for (int y = firstCarvedY + 1; y < bandTop - 1; y++) {
                        if (!standable(level, x, y, z)) {
                            continue;
                        }
                        floorCells++;
                        if (distanceToLava(exposed, x, y, z, 3) <= 3) {
                            nearLava++;
                        }
                    }
                }
            }
            int[] structure = structureLava(level, cx0, cz0, lava);
            LOGGER.info("NDQA lava {} chunks {},{}..{},{} ({} to {}): lava {} (sources {}, exposed surface {}), magma {}, groups: pools {} ({} blocks), "
                            + "wall springs {}, ceiling falls {}, flowing {}, closed {}; floor cells {}, within 3 of exposed lava {} ({}%); "
                            + "lava by biome {}, exposed by biome {}",
                    e.profile(), cx0, cz0, cx0 + PROBE_CHUNKS - 1, cz0 + PROBE_CHUNKS - 1, ax0 + "," + az0, (ax0 + span - 1) + "," + (az0 + span - 1),
                    lava.size(), sources, exposed.size(), magma, pools, poolBlocks, springs, falls, flows, closed, floorCells, nearLava,
                    floorCells == 0 ? 0 : Math.round(1000.0 * nearLava / floorCells) / 10.0, lavaByBiome, exposedByBiome);
            LOGGER.info("NDQA safe {}: lava in floor rows {}, within 3 quarts of Deep Dark {}, inside structure pieces {}, inside piece+margin {} "
                            + "({} pieces {}); lava with a scheduled tick {} of {}; other blocks hash {} (glowstone {}, fungi/stems/wart {}, Nether ores {})",
                    e.profile(), inFloorRows, nearDeepDark, structure[0], structure[1], structure[2], LAST_KINDS, ticked, lava.size(),
                    Long.toHexString(otherHash), glowstone, fungi, ores);
            if (e.profile() == NetherFloorTerrainProfiles.Profile.BASALT_DELTAS) {
                deltas = e;
                deltaLava = exposed;
                route(level, e, ax0, az0, span, firstCarvedY, bandTop, exposed);
            }
        }
        LOGGER.info("NDQA pass counters (whole process): {}", NetherFloorBandLava.counts());
        if (deltas != null && passOn) {
            flowCheck(level, deltas, deltaLava, firstCarvedY, bandTop);
        }
        if (examples.size() < 5) {
            helper.fail("NDQA stop: found " + examples.size() + " of 5 biome examples");
            return;
        }
        helper.succeed();
    }

    private static Map<NetherFloorTerrainProfiles.Profile, Example> findExamples(
            ChunkGenerator generator, RandomState randomState, NetherFloorOverlayRegistry.Entry entry, int firstCarvedY) {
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
        return examples;
    }

    /** Route across Basalt Deltas floor on real blocks: the longest shortest-path walk from a few starts near the centre. */
    private static void route(ServerLevel level, Example e, int ax0, int az0, int span, int firstCarvedY, int bandTop, Set<Long> exposed) {
        List<int[]> starts = new ArrayList<>();
        // Starts next to exposed lava in the deltas first, nearest the centre, spaced apart; then near the centre.
        List<int[]> byLava = new ArrayList<>();
        for (long k : exposed) {
            BlockPos l = BlockPos.of(k);
            if (!isDeltas(level, l.getX(), l.getY(), l.getZ())) {
                continue;
            }
            for (int[] d : new int[][] {{2, 0}, {-2, 0}, {0, 2}, {0, -2}}) {
                for (int dy = -1; dy <= 2; dy++) {
                    int x = l.getX() + d[0];
                    int y = l.getY() + dy;
                    int z = l.getZ() + d[1];
                    if (x >= ax0 && x < ax0 + span && z >= az0 && z < az0 + span && standable(level, x, y, z)) {
                        byLava.add(new int[] {x, y, z});
                    }
                }
            }
        }
        byLava.sort(java.util.Comparator.comparingDouble(p -> Math.hypot(p[0] - e.x(), p[2] - e.z())));
        for (int[] p : byLava) {
            boolean spaced = true;
            for (int[] q : starts) {
                spaced &= Math.abs(p[0] - q[0]) + Math.abs(p[2] - q[2]) > 10;
            }
            if (spaced && starts.size() < 6) {
                starts.add(p);
            }
        }
        for (int r = 0; r < 24 && starts.size() < 9; r++) {
            for (int dx = -r; dx <= r && starts.size() < 9; dx++) {
                for (int dz = -r; dz <= r && starts.size() < 9; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r || (dx + dz) % 5 != 0) {
                        continue;
                    }
                    int x = e.x() + dx;
                    int z = e.z() + dz;
                    for (int y = firstCarvedY + 1; y < bandTop - 1; y++) {
                        if (standable(level, x, y, z) && isDeltas(level, x, y, z)) {
                            starts.add(new int[] {x, y, z});
                            break;
                        }
                    }
                }
            }
        }
        List<int[]> best = null;
        for (int[] start : starts) {
            List<int[]> path = longestWalk(level, start, ax0, az0, span, firstCarvedY, bandTop);
            if (best == null || score(path, exposed) > score(best, exposed)) {
                best = path;
            }
        }
        if (best == null || best.isEmpty()) {
            LOGGER.info("NDQA route BASALT_DELTAS: no standable start found near {} {}", e.x(), e.z());
            return;
        }
        int[] a = best.get(0);
        int[] b = best.get(best.size() - 1);
        int minLava = Integer.MAX_VALUE;
        int within3 = 0;
        int ups = 0;
        int downs = 0;
        for (int i = 0; i < best.size(); i++) {
            int[] p = best.get(i);
            int d = distanceToLava(exposed, p[0], p[1], p[2], 6);
            minLava = Math.min(minLava, d);
            if (d <= 3) {
                within3++;
            }
            if (i > 0) {
                int dy = p[1] - best.get(i - 1)[1];
                ups += dy > 0 ? 1 : 0;
                downs += dy < 0 ? 1 : 0;
            }
        }
        LOGGER.info("NDQA route BASALT_DELTAS: {} steps from {} {} {} to {} {} {} (straight {} blocks), {} up and {} down steps of 1, "
                        + "{} of {} cells within 3 blocks of exposed lava, nearest lava {} blocks ({} starts tried)",
                best.size() - 1, a[0], a[1], a[2], b[0], b[1], b[2],
                Math.round(Math.sqrt(Math.pow(b[0] - a[0], 2) + Math.pow(b[2] - a[2], 2))), ups, downs, within3, best.size(),
                minLava == Integer.MAX_VALUE ? ">6" : minLava, starts.size());
        StringBuilder way = new StringBuilder();
        for (int i = 0; i < best.size(); i += 12) {
            int[] p = best.get(i);
            way.append(" /tp @s ").append(p[0]).append(' ').append(p[1]).append(' ').append(p[2]).append(';');
        }
        way.append(" /tp @s ").append(b[0]).append(' ').append(b[1]).append(' ').append(b[2]);
        LOGGER.info("NDQA way BASALT_DELTAS waypoints every 12 steps:{}", way);
    }

    /** Long enough first (48 steps), then straight distance covered, then lava passed on the way. */
    private static double score(List<int[]> path, Set<Long> exposed) {
        if (path.isEmpty()) {
            return -1;
        }
        int[] a = path.get(0);
        int[] b = path.get(path.size() - 1);
        int near = 0;
        for (int[] p : path) {
            if (distanceToLava(exposed, p[0], p[1], p[2], 3) <= 3) {
                near++;
            }
        }
        return (path.size() > 48 ? 1_000_000 : 0) + Math.round(Math.hypot(b[0] - a[0], b[2] - a[2])) * 1000 + Math.min(near, 999);
    }

    private static List<int[]> longestWalk(ServerLevel level, int[] start, int ax0, int az0, int span, int firstCarvedY, int bandTop) {
        Map<Long, Long> parent = new HashMap<>();
        Map<Long, Integer> dist = new HashMap<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        long s = BlockPos.asLong(start[0], start[1], start[2]);
        parent.put(s, s);
        dist.put(s, 0);
        queue.add(start);
        long far = s;
        int farDist = 0;
        double farStraight = 0;
        int[][] sides = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!queue.isEmpty()) {
            int[] p = queue.poll();
            long pk = BlockPos.asLong(p[0], p[1], p[2]);
            int d = dist.get(pk);
            double straight = Math.hypot(p[0] - start[0], p[2] - start[2]);
            if (straight > farStraight || (straight == farStraight && d < farDist)) {
                far = pk;
                farDist = d;
                farStraight = straight;
            }
            for (int[] side : sides) {
                int nx = p[0] + side[0];
                int nz = p[2] + side[1];
                if (nx < ax0 || nx >= ax0 + span || nz < az0 || nz >= az0 + span) {
                    continue;
                }
                for (int dy = -1; dy <= 1; dy++) {
                    int ny = p[1] + dy;
                    if (ny <= firstCarvedY || ny >= bandTop - 2) {
                        continue;
                    }
                    long nk = BlockPos.asLong(nx, ny, nz);
                    if (dist.containsKey(nk) || !standable(level, nx, ny, nz) || !isDeltas(level, nx, ny, nz)) {
                        continue;
                    }
                    // Jumping up needs a third clear row above the start; stepping down needs it above the target.
                    if (dy == 1 && !passable(level.getBlockState(new BlockPos(p[0], p[1] + 2, p[2])))) {
                        continue;
                    }
                    if (dy == -1 && !passable(level.getBlockState(new BlockPos(nx, ny + 2, nz)))) {
                        continue;
                    }
                    dist.put(nk, d + 1);
                    parent.put(nk, pk);
                    queue.add(new int[] {nx, ny, nz});
                }
            }
        }
        List<int[]> path = new ArrayList<>();
        long k = far;
        while (true) {
            BlockPos p = BlockPos.of(k);
            path.add(0, new int[] {p.getX(), p.getY(), p.getZ()});
            long up = parent.get(k);
            if (up == k) {
                break;
            }
            k = up;
        }
        return path;
    }

    /** Ticks the lava of up to three springs or falls in the Basalt Deltas probe by hand and reports how far it went. */
    private static void flowCheck(ServerLevel level, Example e, Set<Long> exposed, int firstCarvedY, int bandTop) {
        int cx0 = (e.x() >> 4) - PROBE_CHUNKS / 2;
        int cz0 = (e.z() >> 4) - PROBE_CHUNKS / 2;
        List<BlockPos> springs = new ArrayList<>();
        for (int x = cx0 << 4; x < (cx0 + PROBE_CHUNKS) << 4 && springs.size() < 3; x++) {
            for (int z = cz0 << 4; z < (cz0 + PROBE_CHUNKS) << 4 && springs.size() < 3; z++) {
                for (int y = firstCarvedY; y < bandTop && springs.size() < 3; y++) {
                    BlockPos p = new BlockPos(x, y, z);
                    FluidState f = level.getFluidState(p);
                    if (!f.is(Fluids.LAVA) || !f.isSource()) {
                        continue;
                    }
                    boolean single = !isLava(level, p.above()) && !isLava(level, p.below()) && !isLava(level, p.north())
                            && !isLava(level, p.south()) && !isLava(level, p.east()) && !isLava(level, p.west());
                    boolean open = level.getBlockState(p.below()).isAir() || level.getBlockState(p.north()).isAir()
                            || level.getBlockState(p.south()).isAir() || level.getBlockState(p.east()).isAir()
                            || level.getBlockState(p.west()).isAir();
                    if (single && open) {
                        springs.add(p);
                    }
                }
            }
        }
        for (BlockPos spring : springs) {
            ChunkPos home = new ChunkPos(spring);
            int x0 = home.getMinBlockX() - 8;
            int z0 = home.getMinBlockZ() - 8;
            int rounds = 0;
            int changed = 1;
            while (changed > 0 && rounds < 80) {
                changed = 0;
                rounds++;
                List<BlockPos> lava = new ArrayList<>();
                for (int x = x0; x < x0 + 32; x++) {
                    for (int z = z0; z < z0 + 32; z++) {
                        for (int y = firstCarvedY - 1; y <= spring.getY(); y++) {
                            BlockPos p = new BlockPos(x, y, z);
                            if (isLava(level, p) && connectedTo(level, spring, p)) {
                                lava.add(p);
                            }
                        }
                    }
                }
                int before = lava.size();
                for (BlockPos p : lava) {
                    FluidState f = level.getFluidState(p);
                    if (!f.isEmpty()) {
                        f.tick(level, p);
                    }
                }
                int after = 0;
                for (int x = x0; x < x0 + 32; x++) {
                    for (int z = z0; z < z0 + 32; z++) {
                        for (int y = firstCarvedY - 1; y <= spring.getY(); y++) {
                            if (isLava(level, new BlockPos(x, y, z))) {
                                after++;
                            }
                        }
                    }
                }
                changed = after != before ? 1 : 0;
                if (rounds < 3) {
                    changed = 1;
                }
            }
            // Measure the spring's connected flow.
            Set<Long> flow = new HashSet<>();
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            queue.add(spring);
            flow.add(spring.asLong());
            int outside = 0;
            int belowBand = 0;
            int maxDist = 0;
            while (!queue.isEmpty() && flow.size() < 2000) {
                BlockPos p = queue.poll();
                if (!new ChunkPos(p).equals(home)) {
                    outside++;
                }
                if (p.getY() < firstCarvedY) {
                    belowBand++;
                }
                maxDist = Math.max(maxDist, Math.max(Math.abs(p.getX() - spring.getX()), Math.abs(p.getZ() - spring.getZ())));
                for (BlockPos n : new BlockPos[] {p.above(), p.below(), p.north(), p.south(), p.east(), p.west()}) {
                    if (isLava(level, n) && flow.add(n.asLong())) {
                        queue.add(n);
                    }
                }
            }
            LOGGER.info("NDQA flow spring at {} {} {} (chunk {}): after {} rounds of hand ticks its lava is {} blocks, reaching {} blocks sideways; "
                            + "{} outside its chunk, {} in the floor rows",
                    spring.getX(), spring.getY(), spring.getZ(), home, rounds, flow.size(), maxDist, outside, belowBand);
        }
        if (springs.isEmpty()) {
            LOGGER.info("NDQA flow no single-source spring or fall in the Basalt Deltas probe");
        }
    }

    private static boolean connectedTo(ServerLevel level, BlockPos spring, BlockPos p) {
        return Math.abs(p.getX() - spring.getX()) <= 12 && Math.abs(p.getZ() - spring.getZ()) <= 12;
    }

    private static boolean isLava(ServerLevel level, BlockPos p) {
        FluidState f = level.getFluidState(p);
        return f.is(Fluids.LAVA) || f.is(Fluids.FLOWING_LAVA);
    }

    /** Lava counts inside structure pieces and inside pieces grown by the pass's margin; and the piece count. */
    private static int[] structureLava(ServerLevel level, int cx0, int cz0, Set<Long> lava) {
        Set<StructureStart> starts = new HashSet<>();
        for (int i = 0; i < PROBE_CHUNKS; i++) {
            for (int j = 0; j < PROBE_CHUNKS; j++) {
                starts.addAll(level.structureManager().startsForStructure(new ChunkPos(cx0 + i, cz0 + j), s -> true));
            }
        }
        List<BoundingBox> boxes = new ArrayList<>();
        Map<String, Integer> kinds = new TreeMap<>();
        for (StructureStart start : starts) {
            String name = level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.STRUCTURE)
                    .getResourceKey(start.getStructure()).map(k -> k.location().toString()).orElse("?");
            BoundingBox w = start.getBoundingBox();
            kinds.merge(name + " y" + w.minY() + ".." + w.maxY(), start.getPieces().size(), Integer::sum);
            for (StructurePiece piece : start.getPieces()) {
                boxes.add(piece.getBoundingBox());
            }
        }
        LAST_KINDS = kinds.toString();
        int inside = 0;
        int margin = 0;
        for (long k : lava) {
            BlockPos p = BlockPos.of(k);
            boolean in = false;
            boolean near = false;
            for (BoundingBox b : boxes) {
                if (b.isInside(p)) {
                    in = true;
                }
                if (b.inflatedBy(NetherFloorLavaPools.STRUCTURE_MARGIN_XZ, NetherFloorLavaPools.STRUCTURE_MARGIN_Y,
                        NetherFloorLavaPools.STRUCTURE_MARGIN_XZ).isInside(p)) {
                    near = true;
                }
            }
            inside += in ? 1 : 0;
            margin += near ? 1 : 0;
        }
        return new int[] {inside, margin, boxes.size()};
    }

    private static String LAST_KINDS = "";

    private static boolean deepDarkNear(ServerLevel level, int x, int y, int z) {
        int r = NetherFloorLavaPools.DEEP_DARK_CLEARANCE_QUARTS;
        int qx = QuartPos.fromBlock(x);
        int qy = QuartPos.fromBlock(y);
        int qz = QuartPos.fromBlock(z);
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = -1; dy <= 1; dy++) {
                    if (NetherFloorOverlayTerrain.shouldPreserveOriginal(level.getNoiseBiome(qx + dx, qy + dy, qz + dz))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static int distanceToLava(Set<Long> exposed, int x, int y, int z, int max) {
        int best = Integer.MAX_VALUE;
        for (int dx = -max; dx <= max; dx++) {
            for (int dz = -max; dz <= max; dz++) {
                for (int dy = -2; dy <= 2; dy++) {
                    if (exposed.contains(BlockPos.asLong(x + dx, y + dy, z + dz))) {
                        best = Math.min(best, Math.max(Math.abs(dx), Math.abs(dz)));
                    }
                }
            }
        }
        return best;
    }

    private static boolean standable(ServerLevel level, int x, int y, int z) {
        BlockState below = level.getBlockState(new BlockPos(x, y - 1, z));
        if (below.isAir() || !below.getFluidState().isEmpty() || !below.blocksMotion() || below.is(Blocks.MAGMA_BLOCK)
                || below.is(BlockTags.FIRE) || below.is(BlockTags.CAMPFIRES)) {
            return false;
        }
        return passable(level.getBlockState(new BlockPos(x, y, z))) && passable(level.getBlockState(new BlockPos(x, y + 1, z)));
    }

    private static boolean passable(BlockState state) {
        return state.isAir() || (!state.blocksMotion() && state.getFluidState().isEmpty() && !state.is(BlockTags.FIRE));
    }

    private static boolean isDeltas(ServerLevel level, int x, int y, int z) {
        return "basalt_deltas".equals(biomeName(level.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z))));
    }

    private static boolean isSubstrate(BlockState state) {
        return state.is(Blocks.NETHERRACK) || state.is(Blocks.BASALT) || state.is(Blocks.BLACKSTONE) || state.is(Blocks.SOUL_SAND)
                || state.is(Blocks.SOUL_SOIL) || state.is(Blocks.CRIMSON_NYLIUM) || state.is(Blocks.WARPED_NYLIUM)
                || state.is(Blocks.GRAVEL);
    }

    private static String biomeName(Holder<Biome> biome) {
        return biome.unwrapKey().map(k -> k.location().getPath()).orElse("?");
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
