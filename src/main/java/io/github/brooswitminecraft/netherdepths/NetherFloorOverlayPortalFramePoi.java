package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;

/**
 * Makes a generated lit portal findable as a portal. Vanilla registers a portal block as a point of interest
 * when a player lights it, or when a saved chunk is read back from disk, but not when world generation places
 * it in a chunk that has never been saved. The return trip ({@link NetherToOverworldReturnResolver}) finds an
 * existing below-zero portal through those points of interest, so without this a player coming back from the
 * Nether soon after the chunk generated would get a newly carved portal beside the generated one instead of
 * the generated one itself.
 *
 * <p>When a chunk of an active overlay Overworld loads and it holds a lit portal frame start, each of that
 * frame's interior blocks that is still a portal block and not yet registered is added. The whole frame lies
 * in its start chunk, so the chunk's own blocks are all it reads; it writes no block and loads no chunk.
 */
public final class NetherFloorOverlayPortalFramePoi {

    private NetherFloorOverlayPortalFramePoi() {
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (NetherFloorOverlayFortressStructure.activeEntry(level.getChunkSource().getGenerator()) == null) {
            return;
        }
        Structure lit = level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .get(NetherFloorOverlayPortalFrameStructure.LIT_KEY);
        if (lit == null) {
            return;
        }
        ChunkAccess chunk = event.getChunk();
        StructureStart start = chunk.getStartForStructure(lit);
        if (start == null || !start.isValid()) {
            return;
        }
        registerPortalBlocks(level, chunk, start);
    }

    /** Adds each still-standing, unregistered portal block of the start's frames; returns how many were added. */
    static int registerPortalBlocks(ServerLevel level, ChunkAccess chunk, StructureStart start) {
        PoiManager poi = level.getPoiManager();
        Holder<PoiType> portal = BuiltInRegistries.POINT_OF_INTEREST_TYPE.getHolderOrThrow(PoiTypes.NETHER_PORTAL);
        int added = 0;
        for (StructurePiece piece : start.getPieces()) {
            if (!(piece instanceof NetherFloorOverlayPortalFramePiece frame) || !frame.lit()) {
                continue;
            }
            NetherFloorOverlayPortalFrameFit.Layout layout = frame.layout();
            for (int u = 1; u <= NetherFloorOverlayPortalFrameFit.FRAME_WIDTH - 2; u++) {
                for (int v = 1; v <= NetherFloorOverlayPortalFrameFit.FRAME_HEIGHT - 2; v++) {
                    BlockPos pos = new BlockPos(layout.worldX(u, 0), layout.worldY(v), layout.worldZ(u, 0));
                    if (chunk.getBlockState(pos).is(Blocks.NETHER_PORTAL) && !poi.existsAtPosition(PoiTypes.NETHER_PORTAL, pos)) {
                        poi.add(pos, portal);
                        added++;
                    }
                }
            }
        }
        return added;
    }
}
