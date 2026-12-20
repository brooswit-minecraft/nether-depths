package io.github.brooswitminecraft.netherdepths;

import java.util.BitSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Records exactly which blocks an overlay structure ({@link NetherFloorOverlayStructure}: the fortress,
 * bastion remnant, Nether fossil or Nether ruined portal) wrote in a chunk, so the overlay's passes that run
 * after structures (the near-seam carve, the Nether surface, quartz, the optional lava sea and its rims, and
 * band features) leave them alone. The class keeps its fortress name, from when the fortress was the only one.
 *
 * <p>Vanilla places structures during decoration, and the overlay's near-seam carve, surface, quartz, lava and
 * band features run at the end of decoration, so without this they would fill corridors with netherrack or
 * lava, or resurface a structure's floor. Only blocks a structure actually set are kept; parts of a piece's
 * box it never touches (the open corners of a bridge crossing, for example) are carved like any other band
 * terrain. Pillars a piece fills down to the floor are recorded too, since they are written the same way.
 *
 * <p>Recording wraps the level an overlay structure start is placed with
 * ({@code StructureStartFortressWritesMixin}), and records a block only once the level accepted its write;
 * the mask lives on the chunk in memory only.
 */
public final class NetherFloorFortressWrites {

    private NetherFloorFortressWrites() {
    }

    /**
     * {@code level}, recording each block it accepts a {@code setBlock} for into that block's chunk's mask.
     * A write the level refuses is not recorded, and every call returns and throws exactly as it would
     * without the wrapper.
     */
    public static WorldGenLevel recording(WorldGenLevel level) {
        return NetherFloorAcceptedWrites.reportingAccepted(WorldGenLevel.class, level, "setBlock", args -> {
            if (args.length > 0 && args[0] instanceof BlockPos pos) {
                record(level, pos);
            }
        });
    }

    private static void record(WorldGenLevel level, BlockPos pos) {
        ChunkAccess chunk = level.getChunk(
                SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()), ChunkStatus.EMPTY, false);
        if (chunk == null) {
            return;
        }
        int relY = pos.getY() - chunk.getMinBuildHeight();
        if (relY < 0 || relY >= chunk.getHeight()) {
            return;
        }
        if (!chunk.hasData(ModAttachments.NETHER_FLOOR_FORTRESS_WRITES)) {
            chunk.setData(ModAttachments.NETHER_FLOOR_FORTRESS_WRITES, new BitSet());
        }
        NetherFloorAcceptedWrites.mark(chunk.getData(ModAttachments.NETHER_FLOOR_FORTRESS_WRITES),
                chunk.getMinBuildHeight(), chunk.getHeight(), pos.getX(), pos.getY(), pos.getZ());
    }

    /** The chunk's overlay structure mask, or {@code null} when no overlay structure wrote there. */
    public static BitSet of(ChunkAccess chunk) {
        return chunk.hasData(ModAttachments.NETHER_FLOOR_FORTRESS_WRITES)
                ? chunk.getData(ModAttachments.NETHER_FLOOR_FORTRESS_WRITES)
                : null;
    }

    /** Whether an overlay structure wrote this block of the chunk the mask belongs to. */
    public static boolean wrote(BitSet mask, int minBuildHeight, int x, int y, int z) {
        return NetherFloorAcceptedWrites.marked(mask, minBuildHeight, x, y, z);
    }

    /** Whether an overlay structure wrote this block of {@code chunk}. */
    public static boolean wrote(ChunkAccess chunk, BlockPos pos) {
        return wrote(of(chunk), chunk.getMinBuildHeight(), pos.getX(), pos.getY(), pos.getZ());
    }
}
