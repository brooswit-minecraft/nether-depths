package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.ticks.ScheduledTick;

import java.util.BitSet;

/**
 * Gives existing Overworld fluids that the overlay's carve newly exposes one
 * normal fluid tick, the same thing vanilla does for fluids its own noise
 * filler and carvers leave next to an opening (see {@link NetherFloorFluidExposure}).
 *
 * <p>Bounded by construction:
 * <ul>
 *   <li>Only fluids next to air the overlay itself just carved, in chunks
 *       being generated right now. Existing saves are never touched, because
 *       this only runs inside generation.</li>
 *   <li>Fluids in the chunk being generated get a tick in that chunk's own
 *       tick list ({@link #scheduleWithinChunk}).</li>
 *   <li>Fluids across a chunk edge are handled at decoration time, through
 *       the generation region, only for neighbours the region already holds
 *       ({@link #scheduleAcrossEdges}). Nothing is loaded or force-loaded.</li>
 *   <li>A scheduled tick only runs once its chunk is ticking, so the fluid
 *       moves through the normal fluid rules (including any fluid mod's),
 *       never during generation.</li>
 * </ul>
 * The overlay still never places a fluid of its own; native Nether lava is a
 * separate change.
 */
public final class NetherFloorFluidUpdates {

    private static final Direction[] FACES = Direction.values();

    private NetherFloorFluidUpdates() {
    }

    /**
     * For every block set in {@code carvedAir}, schedules a tick for each
     * neighbouring fluid inside the same chunk that can flow into it and was
     * not itself carved. Horizontal neighbours outside the chunk are left to
     * {@link #scheduleAcrossEdges}.
     *
     * @return the number of fluid blocks given a tick
     */
    public static int scheduleWithinChunk(ChunkAccess chunk, BitSet carvedAir) {
        if (carvedAir.isEmpty() || !NetherFloorOverlayConfig.exposedFluidUpdates()) {
            return 0;
        }
        ChunkPos chunkPos = chunk.getPos();
        int minY = chunk.getMinBuildHeight();
        int height = chunk.getHeight();
        BlockPos.MutableBlockPos neighbor = new BlockPos.MutableBlockPos();
        int scheduled = 0;
        for (int index = carvedAir.nextSetBit(0); index >= 0; index = carvedAir.nextSetBit(index + 1)) {
            int relX = NetherFloorFluidExposure.relX(index);
            int relZ = NetherFloorFluidExposure.relZ(index);
            int relY = NetherFloorFluidExposure.relYFromMin(index);
            for (Direction face : FACES) {
                // Offset from the air to the neighbour; the fluid's own flow direction is the reverse.
                int nx = relX + face.getStepX();
                int ny = relY + face.getStepY();
                int nz = relZ + face.getStepZ();
                if (nx < 0 || nx > 15 || nz < 0 || nz > 15 || ny < 0 || ny >= height) {
                    continue;
                }
                if (!NetherFloorFluidExposure.fluidCanFlowIntoAir(face.getStepX(), face.getStepY(), face.getStepZ())) {
                    continue;
                }
                if (carvedAir.get(NetherFloorFluidExposure.index(nx, ny, nz))) {
                    continue;
                }
                neighbor.set(chunkPos.getMinBlockX() + nx, minY + ny, chunkPos.getMinBlockZ() + nz);
                FluidState fluid = chunk.getFluidState(neighbor);
                if (fluid.isEmpty()) {
                    continue;
                }
                chunk.getFluidTicks().schedule(new ScheduledTick<>(fluid.getType(), neighbor.immutable(), 0L, 0L));
                scheduled++;
            }
        }
        return scheduled;
    }

    /**
     * At decoration time, after the margin carve: for each air block in the
     * overlay's carved region on this chunk's four edges, schedules a tick for
     * a fluid in the horizontally adjacent neighbour chunk, if the generation
     * region already holds that chunk. Run once per chunk; the neighbour does
     * the same for fluids on this side when it decorates.
     *
     * @return the number of fluid blocks given a tick
     */
    public static int scheduleAcrossEdges(
            WorldGenLevel level, ChunkAccess chunk, NetherFloorOverlayRegistry.Entry entry, RandomState activeRandomState) {
        if (!NetherFloorOverlayConfig.exposedFluidUpdates()) {
            return 0;
        }
        ChunkPos chunkPos = chunk.getPos();
        int firstOverlayY = NetherFloorOverlayTerrain.firstOverlayY(chunk.getMinBuildHeight());
        ChunkAccess[] neighbors = new ChunkAccess[4];
        Direction[] horizontal = {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
        for (int i = 0; i < 4; i++) {
            neighbors[i] = level.getChunk(
                    chunkPos.x + horizontal[i].getStepX(), chunkPos.z + horizontal[i].getStepZ(), ChunkStatus.EMPTY, false);
        }
        BlockPos.MutableBlockPos airPos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos fluidPos = new BlockPos.MutableBlockPos();
        int scheduled = 0;
        for (int dx = 0; dx < 16; dx++) {
            for (int dz = 0; dz < 16; dz++) {
                if (dx != 0 && dx != 15 && dz != 0 && dz != 15) {
                    continue;
                }
                int x = chunkPos.getMinBlockX() + dx;
                int z = chunkPos.getMinBlockZ() + dz;
                int seamFloor = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(activeRandomState, x, z, entry.bounds()));
                for (int y = firstOverlayY; y < seamFloor; y++) {
                    airPos.set(x, y, z);
                    if (!chunk.getBlockState(airPos).isAir()) {
                        continue;
                    }
                    boolean deepDark = NetherFloorOverlayTerrain.shouldPreserveOriginal(
                            chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)));
                    if (!NetherFloorFluidExposure.isOverlayCarvedRegion(y, firstOverlayY, seamFloor, deepDark)) {
                        continue;
                    }
                    for (int i = 0; i < 4; i++) {
                        Direction face = horizontal[i];
                        int nx = dx + face.getStepX();
                        int nz = dz + face.getStepZ();
                        if (nx >= 0 && nx <= 15 && nz >= 0 && nz <= 15) {
                            continue;
                        }
                        ChunkAccess neighbor = neighbors[i];
                        if (neighbor == null) {
                            continue;
                        }
                        fluidPos.set(x + face.getStepX(), y, z + face.getStepZ());
                        FluidState fluid = neighbor.getFluidState(fluidPos);
                        if (fluid.isEmpty()) {
                            continue;
                        }
                        Fluid type = fluid.getType();
                        level.scheduleTick(fluidPos.immutable(), type, type.getTickDelay(level));
                        scheduled++;
                    }
                }
            }
        }
        return scheduled;
    }
}
