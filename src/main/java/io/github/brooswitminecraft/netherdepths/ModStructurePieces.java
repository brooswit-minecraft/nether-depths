package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registers this mod's own structure piece types into vanilla's {@code worldgen/structure_piece} registry, so a
 * saved structure start can load its pieces again. Pieces that reuse vanilla's own types (the fortress, bastion,
 * fossil and ruined portal adapters) need nothing here.
 */
public final class ModStructurePieces {

    private static final DeferredRegister<StructurePieceType> STRUCTURE_PIECES =
            DeferredRegister.create(Registries.STRUCTURE_PIECE, NetherDepthsMod.MODID);

    public static final DeferredHolder<StructurePieceType, StructurePieceType> NETHER_FLOOR_OVERLAY_PORTAL_FRAME =
            STRUCTURE_PIECES.register("nether_floor_overlay_portal_frame",
                    () -> (StructurePieceType) NetherFloorOverlayPortalFramePiece::new);

    private ModStructurePieces() {
    }

    public static void register(IEventBus modEventBus) {
        STRUCTURE_PIECES.register(modEventBus);
    }
}
