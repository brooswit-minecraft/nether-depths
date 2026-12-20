package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;

import java.util.BitSet;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Optional native Nether lava in the Overworld overlay's band (config
 * {@code netherFloorOverlayNativeLava}, off by default). This is lava, not decoration, and is
 * kept apart from the surface blocks and the features on purpose.
 *
 * <p>The real Nether fills every cave below its lava sea level (Nether Y 32) with lava. Here the
 * same happens to carved air below band Y 32, but only where the carve is pure Nether (boundary
 * blend weight 0), never in a preserved Deep Dark cell, never in the blend toward the original
 * terrain. The sea is still lava, like the real Nether's.
 *
 * <p>So the sea never pours into Overworld caves or Deep Dark, every sea block that touches air
 * that is not sea (inside the chunk, or across an edge into a neighbour the generation region
 * already holds) becomes netherrack instead, a one-block rim. Edge air of this chunk that touches
 * a neighbour's lava gets the same rim. No chunk is loaded, and no fluid update is scheduled for
 * the sea, so it does not flow.
 */
public final class NetherFloorNativeLava {

    /** The real Nether's lava sea level, in band Y. */
    public static final int LAVA_SEA_TOP = 32;
    private static final Direction[] FLOW_FACES = {
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final AtomicLong SEA_BLOCKS = new AtomicLong();
    private static final AtomicLong RIM_BLOCKS = new AtomicLong();

    private NetherFloorNativeLava() {
    }

    public static long seaBlocks() {
        return SEA_BLOCKS.get();
    }

    public static long rimBlocks() {
        return RIM_BLOCKS.get();
    }

    /** World Y of the first block above the lava sea. */
    public static int seaTopY(NetherFloorOverlayRegistry.Entry entry) {
        return (int) Math.round(entry.bounds().lowerY()) + LAVA_SEA_TOP;
    }

    /**
     * Fills pure-Nether carved air below the sea level with lava and rims it inside the chunk.
     * Runs once per chunk, after the near-seam carve and before the surface blocks.
     *
     * @param carveTopsExact per column ({@code dz * 16 + dx}), the smoothed carve top
     */
    static void fillSea(
            ChunkAccess chunk, NetherFloorOverlayRegistry.Entry entry, NetherFloorBoundaryField field,
            int firstCarvedY, int[] carveTops, double[] carveTopsExact, BitSet fortress) {
        int seaTop = seaTopY(entry);
        int minY = chunk.getMinBuildHeight();
        ChunkPos chunkPos = chunk.getPos();
        BitSet lava = NetherFloorFluidExposure.newCarvedAirSet(chunk.getHeight());
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockState lavaState = Blocks.LAVA.defaultBlockState();
        long placed = 0;
        for (int dx = 0; dx < 16; dx++) {
            int x = chunkPos.getMinBlockX() + dx;
            for (int dz = 0; dz < 16; dz++) {
                int z = chunkPos.getMinBlockZ() + dz;
                int top = Math.min(seaTop, carveTops[dz * 16 + dx]);
                for (int y = firstCarvedY; y < top; y++) {
                    if (NetherFloorFortressWrites.wrote(fortress, minY, x, y, z)
                            || !chunk.getBlockState(pos.set(x, y, z)).isAir()) {
                        continue; // fortress air stays dry
                    }
                    if (NetherFloorOverlayTerrain.shouldPreserveOriginal(chunk.getNoiseBiome(
                            QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)))) {
                        continue;
                    }
                    double weight = Math.max(field.deepDarkWeight(x, y, z),
                            NetherFloorBoundarySmoothing.seamBlendWeight(y, carveTopsExact[dz * 16 + dx]));
                    if (weight > 0.0) {
                        continue;
                    }
                    chunk.setBlockState(pos, lavaState, false);
                    lava.set(NetherFloorFluidExposure.index(dx, y - minY, dz));
                    placed++;
                }
            }
        }
        if (placed == 0) {
            return;
        }
        long rims = 0;
        BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        for (int i = lava.nextSetBit(0); i >= 0; i = lava.nextSetBit(i + 1)) {
            int dx = i & 15;
            int dz = (i >> 4) & 15;
            int y = (i >> 8) + minY;
            pos.set(chunkPos.getMinBlockX() + dx, y, chunkPos.getMinBlockZ() + dz);
            for (Direction face : FLOW_FACES) {
                int nx = dx + face.getStepX();
                int nz = dz + face.getStepZ();
                if (nx < 0 || nx > 15 || nz < 0 || nz > 15) {
                    continue; // edges are handled by sealEdges, where the neighbour can be seen
                }
                next.setWithOffset(pos, face);
                if (next.getY() >= minY && chunk.getBlockState(next).isAir()) {
                    chunk.setBlockState(pos, Blocks.NETHERRACK.defaultBlockState(), false);
                    rims++;
                    break;
                }
            }
        }
        SEA_BLOCKS.addAndGet(placed - rims);
        RIM_BLOCKS.addAndGet(rims);
    }

    /**
     * Rims the sea across this chunk's edges: this chunk's sea block next to a neighbour's air,
     * and this chunk's edge air next to a neighbour's lava, both become netherrack. Only
     * neighbours the generation region already holds are looked at; none is loaded.
     */
    public static void sealEdges(
            WorldGenLevel level, ChunkAccess chunk, NetherFloorOverlayRegistry.Entry entry,
            NetherFloorOverlayTerrain.CarveResult carve) {
        if (carve == null || !NetherFloorOverlayConfig.nativeLava()) {
            return;
        }
        int seaTop = seaTopY(entry);
        ChunkPos chunkPos = chunk.getPos();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos outside = new BlockPos.MutableBlockPos();
        long rims = 0;
        BitSet fortress = NetherFloorFortressWrites.of(chunk);
        int minY = chunk.getMinBuildHeight();
        for (Direction face : new Direction[] {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST}) {
            ChunkAccess neighbour = level.getChunk(
                    chunkPos.x + face.getStepX(), chunkPos.z + face.getStepZ(), ChunkStatus.EMPTY, false);
            if (neighbour == null) {
                continue;
            }
            for (int k = 0; k < 16; k++) {
                int dx = face == Direction.WEST ? 0 : face == Direction.EAST ? 15 : k;
                int dz = face == Direction.NORTH ? 0 : face == Direction.SOUTH ? 15 : k;
                int x = chunkPos.getMinBlockX() + dx;
                int z = chunkPos.getMinBlockZ() + dz;
                int top = Math.min(seaTop, carve.carveTops()[dz * 16 + dx]);
                for (int y = carve.firstCarvedY(); y < top; y++) {
                    if (NetherFloorFortressWrites.wrote(fortress, minY, x, y, z)) {
                        continue;
                    }
                    BlockState mine = chunk.getBlockState(pos.set(x, y, z));
                    boolean mineIsLava = mine.is(Blocks.LAVA);
                    if (!mineIsLava && !mine.isAir()) {
                        continue;
                    }
                    if (NetherFloorOverlayTerrain.shouldPreserveOriginal(chunk.getNoiseBiome(
                            QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)))) {
                        continue;
                    }
                    BlockState theirs = neighbour.getBlockState(outside.setWithOffset(pos, face));
                    if (mineIsLava ? theirs.isAir() : theirs.is(Blocks.LAVA)) {
                        chunk.setBlockState(pos, Blocks.NETHERRACK.defaultBlockState(), false);
                        rims++;
                    }
                }
            }
        }
        RIM_BLOCKS.addAndGet(rims);
    }

    /** Whether a floor lava hole at {@code pos} would stay put: no air on any face lava flows to. */
    static boolean holeIsSealed(ChunkAccess chunk, BlockPos pos) {
        int dx = pos.getX() & 15;
        int dz = pos.getZ() & 15;
        BlockPos.MutableBlockPos next = new BlockPos.MutableBlockPos();
        for (Direction face : FLOW_FACES) {
            int nx = dx + face.getStepX();
            int nz = dz + face.getStepZ();
            if (nx < 0 || nx > 15 || nz < 0 || nz > 15) {
                return false;
            }
            BlockState state = chunk.getBlockState(next.setWithOffset(pos, face));
            if (state.isAir() || (!state.getFluidState().isEmpty() && !state.is(Blocks.LAVA))) {
                return false;
            }
        }
        return true;
    }
}
