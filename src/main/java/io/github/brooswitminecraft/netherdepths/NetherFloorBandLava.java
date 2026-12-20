package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import io.github.brooswitminecraft.netherdepths.NetherFloorLavaPools.Box;
import io.github.brooswitminecraft.netherdepths.NetherFloorLavaPools.Cell;
import io.github.brooswitminecraft.netherdepths.NetherFloorSurfaceRules.NetherBiome;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The band's natural lava: lava pools set into band floors (delta pools with a magma rim in basalt deltas), wall
 * springs and ceiling lava falls, placed once per chunk after the band features. Its own switch,
 * {@code netherFloorOverlayLavaPools} (see {@link NetherFloorLavaPools.Mode}), is separate from the old native
 * lava sea ({@code netherFloorOverlayNativeLava}), which keeps its meaning and stays off by default.
 *
 * <p>Bounded by construction:
 * <ul>
 *   <li>Every write is in the decorated chunk and passes the band write guard
 *       ({@link NetherFloorBandFeatures#allowed}): carved band only, never the floor rows (bedrock), never Deep Dark,
 *       never an overlay structure's own blocks. Only generated band substrate is replaced.</li>
 *   <li>Lava stays {@link NetherFloorLavaPools#DEEP_DARK_CLEARANCE_QUARTS} quart cells away from Deep Dark and
 *       outside every structure piece grown by the structure margin, so fortress corridors, portal landings and
 *       other exits stay dry.</li>
 *   <li>Pools are sealed on every side and below, so they stay put; springs are placed only where a simulation of
 *       vanilla's lava flow shows every block their lava can reach stays inside the chunk's carved band.</li>
 *   <li>Each lava block gets one fluid tick in its own chunk, the way vanilla's springs and the exposed-fluid fix
 *       do, so the lava settles through the normal fluid rules once the chunk ticks, never during generation.</li>
 *   <li>Attempts use their own feature-seed slots ({@link NetherFloorLavaPools#SEED_STEP}), so every other feature
 *       keeps its exact position, and nothing outside the chunk is read for a decision except biomes and structure
 *       references, which are final by then: the result does not depend on chunk generation order.</li>
 *   <li>No chunk is loaded or created.</li>
 * </ul>
 */
public final class NetherFloorBandLava {

    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Map<ChunkGenerator, Boolean> CREATED_WITH_POOLS = new ConcurrentHashMap<>();
    private static final Set<Block> SUBSTRATE = Set.of(
            Blocks.NETHERRACK, Blocks.BASALT, Blocks.BLACKSTONE, Blocks.SOUL_SAND, Blocks.SOUL_SOIL,
            Blocks.CRIMSON_NYLIUM, Blocks.WARPED_NYLIUM, Blocks.GRAVEL, Blocks.MAGMA_BLOCK);

    private static final Map<NetherBiome, AtomicLong> POOLS = counters();
    private static final Map<NetherBiome, AtomicLong> POOL_LAVA = counters();
    private static final Map<NetherBiome, AtomicLong> MAGMA = counters();
    private static final Map<NetherBiome, AtomicLong> WALL_SPRINGS = counters();
    private static final Map<NetherBiome, AtomicLong> CEILING_FALLS = counters();
    private static final Map<NetherBiome, AtomicLong> POOL_TRIES = counters();
    private static final Map<NetherBiome, AtomicLong> SPRING_TRIES = counters();
    private static final AtomicLong CHUNKS = new AtomicLong();
    /** Floors of one column a pool attempt tries, from the rolled height down. */
    private static final int POOL_FLOORS_TRIED = 3;
    private static final AtomicLong CHUNKS_SKIPPED_UNRESOLVED_STRUCTURE = new AtomicLong();
    private static final AtomicLong WRITES_REFUSED = new AtomicLong();

    private NetherFloorBandLava() {
    }

    private static Map<NetherBiome, AtomicLong> counters() {
        Map<NetherBiome, AtomicLong> map = new EnumMap<>(NetherBiome.class);
        for (NetherBiome biome : NetherBiome.values()) {
            map.put(biome, new AtomicLong());
        }
        return map;
    }

    /**
     * Records, when the Overworld loads, whether this world was created with the pass available. A brand-new world
     * gets a marker (a level attachment) before any chunk generates; a world that existed before this version is
     * left as it is, with nothing written. The marker only matters under {@link NetherFloorLavaPools.Mode#NEW_WORLDS}.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLevelLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.dimension() != Level.OVERWORLD) {
            return;
        }
        boolean marked = level.getData(ModAttachments.NETHER_FLOOR_LAVA_POOLS_WORLD);
        boolean initialized = level.getServer().getWorldData().overworldData().isInitialized();
        boolean created = NetherFloorLavaPools.createdWithPools(marked, initialized);
        if (created && !marked) {
            level.setData(ModAttachments.NETHER_FLOOR_LAVA_POOLS_WORLD, Boolean.TRUE);
        }
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        CREATED_WITH_POOLS.put(generator, created);
        NetherFloorLavaPools.Mode mode = NetherFloorOverlayConfig.lavaPools();
        LOGGER.info("Nether Depths band lava pools: setting {}, world created with them {} -> {}", mode, created,
                NetherFloorLavaPools.enabled(mode, created) ? "on" : "off");
    }

    /** Whether the pass runs for this generator's world. */
    public static boolean activeFor(ChunkGenerator generator) {
        return NetherFloorLavaPools.enabled(NetherFloorOverlayConfig.lavaPools(),
                CREATED_WITH_POOLS.getOrDefault(generator, Boolean.FALSE));
    }

    /** Per-biome totals in this game process, all worlds since launch. */
    public static String counts() {
        StringBuilder out = new StringBuilder();
        for (NetherBiome biome : NetherBiome.values()) {
            out.append(biome.name().toLowerCase(java.util.Locale.ROOT)).append(": pools ").append(POOLS.get(biome).get())
                    .append(" of ").append(POOL_TRIES.get(biome).get()).append(" tried")
                    .append(" (lava ").append(POOL_LAVA.get(biome).get()).append(", magma rim ").append(MAGMA.get(biome).get())
                    .append("), wall springs ").append(WALL_SPRINGS.get(biome).get())
                    .append(", ceiling falls ").append(CEILING_FALLS.get(biome).get())
                    .append(" (springs and falls tried ").append(SPRING_TRIES.get(biome).get()).append("); ");
        }
        out.append("chunks ").append(CHUNKS.get()).append(", skipped for an unresolved structure ")
                .append(CHUNKS_SKIPPED_UNRESOLVED_STRUCTURE.get()).append(", writes refused ").append(WRITES_REFUSED.get());
        return out.toString();
    }

    public static void place(
            WorldGenLevel level, ChunkGenerator generator, ChunkAccess chunk, NetherFloorOverlayRegistry.Entry entry,
            NetherFloorOverlayTerrain.CarveResult carve) {
        if (carve == null || !activeFor(generator)) {
            return;
        }
        int firstCarvedY = carve.firstCarvedY();
        int maxTop = Integer.MIN_VALUE;
        for (int top : carve.carveTops()) {
            maxTop = Math.max(maxTop, top);
        }
        if (maxTop <= firstCarvedY + 3) {
            return;
        }
        ChunkPos home = chunk.getPos();
        List<Box> clearances = clearances(level, chunk);
        if (clearances == null) {
            CHUNKS_SKIPPED_UNRESOLVED_STRUCTURE.incrementAndGet();
            return;
        }
        boolean[][][] nearDeepDark = nearDeepDark(level, chunk, firstCarvedY, maxTop);
        if (nearDeepDark == null) {
            return;
        }
        CHUNKS.incrementAndGet();
        ChunkGrid grid = new ChunkGrid(level, chunk, entry, carve, clearances, nearDeepDark);

        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(level.getSeed()));
        long decorationSeed = random.setDecorationSeed(level.getSeed(), home.getMinBlockX(), home.getMinBlockZ());
        int span = maxTop - firstCarvedY;

        for (int i = 0; i < NetherFloorLavaPools.MAX_POOLS; i++) {
            random.setFeatureSeed(decorationSeed, NetherFloorLavaPools.POOL_SLOT + i, NetherFloorLavaPools.SEED_STEP);
            int dx = 2 + random.nextInt(12);
            int dz = 2 + random.nextInt(12);
            int startY = firstCarvedY + 1 + random.nextInt(span);
            int radiusRoll = 1 + random.nextInt(4);
            int deepRoll = random.nextInt(100);
            int x = home.getMinBlockX() + dx;
            int z = home.getMinBlockZ() + dz;
            int edge = Math.min(Math.min(dx - 1, 14 - dx), Math.min(dz - 1, 14 - dz));
            // Up to three floors of this column, from the rolled height down, until one holds a pool.
            int floorY = startY + 1;
            for (int floors = 0; floors < POOL_FLOORS_TRIED; floors++) {
                floorY = floorBelow(grid, x, floorY - 1, z, firstCarvedY);
                if (floorY == Integer.MIN_VALUE) {
                    break;
                }
                NetherBiome biome = biomeAt(chunk, x, floorY, z);
                if (biome == null) {
                    continue;
                }
                NetherFloorLavaPools.Rates rates = NetherFloorLavaPools.rates(biome);
                int radius = Math.min(Math.min(radiusRoll, rates.poolRadius()), edge);
                if (i >= rates.pools() || radius < 1) {
                    continue;
                }
                POOL_TRIES.get(biome).incrementAndGet();
                NetherFloorLavaPools.PoolPlan plan = NetherFloorLavaPools.planPool(grid, x, floorY, z, radius,
                        deepRoll < rates.deepPoolPct(), rates.maxFill(), rates.magmaRimPct(), () -> random.nextInt(100));
                if (plan == null) {
                    continue;
                }
                int lava = 0;
                for (int[] p : plan.lava()) {
                    if (write(level, grid, p, Blocks.LAVA.defaultBlockState(), true)) {
                        lava++;
                    }
                }
                int magma = 0;
                for (int[] p : plan.magma()) {
                    if (write(level, grid, p, Blocks.MAGMA_BLOCK.defaultBlockState(), false)) {
                        magma++;
                    }
                }
                POOLS.get(biome).incrementAndGet();
                POOL_LAVA.get(biome).addAndGet(lava);
                MAGMA.get(biome).addAndGet(magma);
                break;
            }
        }

        // Springs and falls look in the middle of the chunk, so that their whole flow has room inside it.
        for (int i = 0; i < NetherFloorLavaPools.MAX_SPRINGS; i++) {
            random.setFeatureSeed(decorationSeed, NetherFloorLavaPools.SPRING_SLOT + i, NetherFloorLavaPools.SEED_STEP);
            int x = home.getMinBlockX() + 4 + random.nextInt(8);
            int z = home.getMinBlockZ() + 4 + random.nextInt(8);
            int startY = firstCarvedY + 2 + random.nextInt(Math.max(1, span - 2));
            int[] side = NetherFloorLavaPools.SIDES[random.nextInt(4)];
            // The first wall face in this column, from the rolled height up, that opens toward the rolled side.
            for (int y = startY; y < maxTop; y++) {
                if (grid.cell(x, y, z) == Cell.SUBSTRATE && grid.cell(x + side[0], y, z + side[1]) == Cell.AIR) {
                    spring(level, grid, chunk, NetherFloorLavaPools.SpringKind.WALL, x, y, z, i);
                    break;
                }
            }
        }

        for (int i = 0; i < NetherFloorLavaPools.MAX_FALLS; i++) {
            random.setFeatureSeed(decorationSeed, NetherFloorLavaPools.FALL_SLOT + i, NetherFloorLavaPools.SEED_STEP);
            int x = home.getMinBlockX() + 4 + random.nextInt(8);
            int z = home.getMinBlockZ() + 4 + random.nextInt(8);
            int startY = firstCarvedY + 1 + random.nextInt(span);
            int y = ceilingAbove(grid, x, startY, z, maxTop);
            if (y != Integer.MIN_VALUE) {
                spring(level, grid, chunk, NetherFloorLavaPools.SpringKind.CEILING, x, y, z, i);
            }
        }
    }

    private static void spring(WorldGenLevel level, ChunkGrid grid, ChunkAccess chunk, NetherFloorLavaPools.SpringKind kind,
                               int x, int y, int z, int attempt) {
        NetherBiome biome = biomeAt(chunk, x, y, z);
        if (biome == null) {
            return;
        }
        NetherFloorLavaPools.Rates rates = NetherFloorLavaPools.rates(biome);
        int allowed = kind == NetherFloorLavaPools.SpringKind.WALL ? rates.wallSprings() : rates.ceilingFalls();
        if (attempt >= allowed) {
            return;
        }
        SPRING_TRIES.get(biome).incrementAndGet();
        if (NetherFloorLavaPools.checkSpring(grid, kind, x, y, z) < 0) {
            return;
        }
        if (write(level, grid, new int[] {x, y, z}, Blocks.LAVA.defaultBlockState(), true)) {
            (kind == NetherFloorLavaPools.SpringKind.WALL ? WALL_SPRINGS : CEILING_FALLS).get(biome).incrementAndGet();
        }
    }

    /** The first air above a floor of substrate at or below {@code startY}, or {@code MIN_VALUE}. */
    private static int floorBelow(ChunkGrid grid, int x, int startY, int z, int firstCarvedY) {
        for (int y = startY; y > firstCarvedY; y--) {
            if (grid.cell(x, y, z) == Cell.AIR && grid.cell(x, y - 1, z) == Cell.SUBSTRATE) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /** The first substrate block with air below it, at or above {@code startY}, below the carve top, or {@code MIN_VALUE}. */
    private static int ceilingAbove(ChunkGrid grid, int x, int startY, int z, int maxTop) {
        for (int y = startY; y < maxTop; y++) {
            if (grid.cell(x, y, z) == Cell.SUBSTRATE && grid.cell(x, y - 1, z) == Cell.AIR) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    private static boolean write(WorldGenLevel level, ChunkGrid grid, int[] p, BlockState state, boolean lava) {
        if (!grid.lavaAllowed(p[0], p[1], p[2])) {
            WRITES_REFUSED.incrementAndGet();
            return false;
        }
        BlockPos pos = new BlockPos(p[0], p[1], p[2]);
        if (!level.setBlock(pos, state, 2)) {
            WRITES_REFUSED.incrementAndGet();
            return false;
        }
        if (lava) {
            level.scheduleTick(pos, Fluids.LAVA, 0);
        }
        return true;
    }

    private static NetherBiome biomeAt(ChunkAccess chunk, int x, int y, int z) {
        return NetherFloorNetherSurface.netherBiome(chunk.getNoiseBiome(
                QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)));
    }

    /**
     * Clearance boxes of every structure piece referenced by this chunk or its eight neighbours, grown by the
     * structure margin and kept where they reach this chunk. {@code null} when a referenced start cannot be read
     * from the generation region (the chunk then gets no lava rather than risk a structure). Only chunks the region
     * guarantees are asked for: the neighbours, and structure starts within 8 chunks.
     */
    static List<Box> clearances(WorldGenLevel level, ChunkAccess chunk) {
        ChunkPos home = chunk.getPos();
        Set<List<Object>> seen = new HashSet<>();
        List<Box> out = new ArrayList<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                ChunkAccess c = dx == 0 && dz == 0 ? chunk : level.getChunk(home.x + dx, home.z + dz, ChunkStatus.EMPTY, false);
                if (c == null) {
                    return null;
                }
                for (Map.Entry<Structure, LongSet> refs : c.getAllReferences().entrySet()) {
                    for (long packed : refs.getValue()) {
                        ChunkPos at = new ChunkPos(packed);
                        if (!seen.add(List.of(refs.getKey(), packed))) {
                            continue;
                        }
                        // The generation region holds structure starts up to 8 chunks away; a start further out
                        // (only possible through a neighbour's reference) cannot be read, so the chunk gets no lava.
                        if (home.getChessboardDistance(at.x, at.z) > 8) {
                            return null;
                        }
                        ChunkAccess startChunk = level.getChunk(at.x, at.z, ChunkStatus.STRUCTURE_STARTS, false);
                        if (startChunk == null) {
                            return null;
                        }
                        StructureStart start = startChunk.getStartForStructure(refs.getKey());
                        if (start == null || !start.isValid()) {
                            continue;
                        }
                        for (StructurePiece piece : start.getPieces()) {
                            BoundingBox b = piece.getBoundingBox();
                            Box box = NetherFloorLavaPools.clearance(
                                    new Box(b.minX(), b.minY(), b.minZ(), b.maxX(), b.maxY(), b.maxZ()));
                            if (box.touchesChunk(home.x, home.z)) {
                                out.add(box);
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    /**
     * Per quart cell of this chunk's band ({@code [qx][qz][qy - qy0]}): whether any Deep Dark cell lies within the
     * clearance, read from this chunk's and its neighbours' biomes (final since the biome step). {@code null} when a
     * neighbour the clearance needs is not in the generation region.
     */
    private static boolean[][][] nearDeepDark(WorldGenLevel level, ChunkAccess chunk, int firstCarvedY, int maxTop) {
        int r = NetherFloorLavaPools.DEEP_DARK_CLEARANCE_QUARTS;
        ChunkPos home = chunk.getPos();
        int qx0 = QuartPos.fromBlock(home.getMinBlockX());
        int qz0 = QuartPos.fromBlock(home.getMinBlockZ());
        int qy0 = QuartPos.fromBlock(firstCarvedY);
        int qy1 = QuartPos.fromBlock(maxTop - 1);
        int rows = qy1 - qy0 + 1;
        int size = 4 + 2 * r;
        boolean[][][] deepDark = new boolean[size][size][rows + 2];
        boolean any = false;
        for (int i = 0; i < size; i++) {
            for (int j = 0; j < size; j++) {
                int qx = qx0 - r + i;
                int qz = qz0 - r + j;
                int cx = QuartPos.toSection(qx);
                int cz = QuartPos.toSection(qz);
                ChunkAccess c = cx == home.x && cz == home.z ? chunk : level.getChunk(cx, cz, ChunkStatus.EMPTY, false);
                if (c == null) {
                    return null;
                }
                for (int k = 0; k < rows + 2; k++) {
                    Holder<Biome> biome = c.getNoiseBiome(qx, qy0 - 1 + k, qz);
                    if (NetherFloorOverlayTerrain.shouldPreserveOriginal(biome)) {
                        deepDark[i][j][k] = true;
                        any = true;
                    }
                }
            }
        }
        boolean[][][] near = new boolean[4][4][rows];
        if (!any) {
            return near;
        }
        for (int i = 0; i < 4; i++) {
            for (int j = 0; j < 4; j++) {
                for (int k = 0; k < rows; k++) {
                    found:
                    for (int a = 0; a <= 2 * r; a++) {
                        for (int b = 0; b <= 2 * r; b++) {
                            for (int c = 0; c <= 2; c++) {
                                if (deepDark[i + a][j + b][k + c]) {
                                    near[i][j][k] = true;
                                    break found;
                                }
                            }
                        }
                    }
                }
            }
        }
        return near;
    }

    /** The decorated chunk as the pure rules see it. */
    private static final class ChunkGrid implements NetherFloorLavaPools.Grid {
        private final WorldGenLevel level;
        private final ChunkAccess chunk;
        private final ChunkPos home;
        private final NetherFloorOverlayRegistry.Entry entry;
        private final NetherFloorOverlayTerrain.CarveResult carve;
        private final List<Box> clearances;
        private final boolean[][][] nearDeepDark;
        private final int qy0;
        private final BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        ChunkGrid(WorldGenLevel level, ChunkAccess chunk, NetherFloorOverlayRegistry.Entry entry,
                  NetherFloorOverlayTerrain.CarveResult carve, List<Box> clearances, boolean[][][] nearDeepDark) {
            this.level = level;
            this.chunk = chunk;
            this.home = chunk.getPos();
            this.entry = entry;
            this.carve = carve;
            this.clearances = clearances;
            this.nearDeepDark = nearDeepDark;
            this.qy0 = QuartPos.fromBlock(carve.firstCarvedY());
        }

        @Override
        public boolean inHome(int x, int z) {
            return NetherFloorFeatureInventory.inChunk(x, z, home.x, home.z);
        }

        @Override
        public Cell cell(int x, int y, int z) {
            if (y < chunk.getMinBuildHeight() || y >= chunk.getMaxBuildHeight()) {
                return Cell.SOLID;
            }
            BlockState state = chunk.getBlockState(pos.set(x, y, z));
            if (state.isAir()) {
                return Cell.AIR;
            }
            if (!state.getFluidState().isEmpty()) {
                return state.getFluidState().is(Fluids.LAVA) || state.getFluidState().is(Fluids.FLOWING_LAVA)
                        ? Cell.LAVA : Cell.FLUID;
            }
            if (SUBSTRATE.contains(state.getBlock())) {
                return Cell.SUBSTRATE;
            }
            return state.blocksMotion() && !state.canBeReplaced() ? Cell.SOLID : Cell.OPEN;
        }

        @Override
        public boolean lavaAllowed(int x, int y, int z) {
            if (!inHome(x, z)) {
                return false;
            }
            int k = QuartPos.fromBlock(y) - qy0;
            if (k < 0 || k >= nearDeepDark[0][0].length
                    || nearDeepDark[QuartPos.fromBlock(x & 15)][QuartPos.fromBlock(z & 15)][k]) {
                return false;
            }
            if (!NetherFloorLavaPools.clearOf(clearances, x, y, z)) {
                return false;
            }
            return NetherFloorBandFeatures.allowed(level, chunk, home, entry, carve, pos.set(x, y, z).immutable());
        }
    }
}
