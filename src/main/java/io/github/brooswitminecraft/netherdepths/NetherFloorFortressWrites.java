package io.github.brooswitminecraft.netherdepths;

import java.util.BitSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * Records exactly which blocks the overlay fortress wrote in a chunk, so the overlay's passes that run after
 * structures (the near-seam carve, the optional lava sea and its rims, and band features) leave them alone.
 *
 * <p>Vanilla places structures during decoration, and the overlay's near-seam carve, lava and band features
 * run at the end of decoration, so without this they would fill fortress corridors with netherrack or lava.
 * Only blocks the fortress actually set are kept; parts of a piece's box the fortress never touches (the
 * open corners of a bridge crossing, for example) are carved like any other band terrain. Pillars a piece
 * fills down to the floor are recorded too, since they are written the same way.
 *
 * <p>Recording wraps the level a fortress start is placed with ({@code StructureStartFortressWritesMixin}),
 * the same proxy the glowstone guard uses; the mask lives on the chunk in memory only.
 */
public final class NetherFloorFortressWrites {

    private NetherFloorFortressWrites() {
    }

    /** {@code level}, recording every block it is asked to set into that block's chunk's mask. */
    public static WorldGenLevel recording(WorldGenLevel level) {
        return NetherFloorGlowstoneHandler.interceptingProxy(WorldGenLevel.class, level, "setBlock", args -> {
            if (args.length > 0 && args[0] instanceof BlockPos pos) {
                record(level, pos);
            }
            return false; // never refuse the write, only note it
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
        chunk.getData(ModAttachments.NETHER_FLOOR_FORTRESS_WRITES)
                .set(NetherFloorFluidExposure.index(pos.getX() & 15, relY, pos.getZ() & 15));
    }

    /** The chunk's fortress mask, or {@code null} when no fortress wrote there. */
    public static BitSet of(ChunkAccess chunk) {
        return chunk.hasData(ModAttachments.NETHER_FLOOR_FORTRESS_WRITES)
                ? chunk.getData(ModAttachments.NETHER_FLOOR_FORTRESS_WRITES)
                : null;
    }

    /** Whether the fortress wrote this block of the chunk the mask belongs to. */
    public static boolean wrote(BitSet mask, int minBuildHeight, int x, int y, int z) {
        return mask != null && y >= minBuildHeight
                && mask.get(NetherFloorFluidExposure.index(x & 15, y - minBuildHeight, z & 15));
    }

    /** Whether the fortress wrote this block of {@code chunk}. */
    public static boolean wrote(ChunkAccess chunk, BlockPos pos) {
        return wrote(of(chunk), chunk.getMinBuildHeight(), pos.getX(), pos.getY(), pos.getZ());
    }
}
