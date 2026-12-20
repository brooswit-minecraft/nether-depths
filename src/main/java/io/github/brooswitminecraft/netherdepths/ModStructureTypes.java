package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.structure.StructureType;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceType;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacementType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Registers {@link NetherFloorFortressStructure}'s and {@link
 * NetherFloorNetherFossilStructure}'s codecs into vanilla's own
 * {@code worldgen/structure_type} registry (the registry backing the same
 * dispatch vanilla's own structure types like {@code minecraft:fortress}
 * live in), the same registration pattern {@link ModDensityFunctions} and
 * {@link ModChunkGenerators} already use for their own registries --
 * this is what lets this preset's own structure JSON files reference
 * {@code "type": "netherdepths:nether_floor_fortress"} and
 * {@code "type": "netherdepths:nether_floor_nether_fossil"}.
 *
 * <p>Unlike those two registries ({@code Registry<MapCodec<? extends ...>>}),
 * {@code Registries.STRUCTURE_TYPE} is a {@code Registry<StructureType<?>>}
 * directly -- {@link StructureType} is itself just a one-method
 * (@code codec()}) wrapper, so each entry here is a small lambda rather
 * than a bare {@code MapCodec} reference.
 */
public final class ModStructureTypes {

    private static final DeferredRegister<StructureType<?>> STRUCTURE_TYPES =
            DeferredRegister.create(Registries.STRUCTURE_TYPE, NetherDepthsMod.MODID);

    public static final DeferredHolder<StructureType<?>, StructureType<NetherFloorFortressStructure>> NETHER_FLOOR_FORTRESS =
            STRUCTURE_TYPES.register("nether_floor_fortress", () -> () -> NetherFloorFortressStructure.CODEC);

    public static final DeferredHolder<StructureType<?>, StructureType<NetherFloorNetherFossilStructure>> NETHER_FLOOR_NETHER_FOSSIL =
            STRUCTURE_TYPES.register("nether_floor_nether_fossil", () -> () -> NetherFloorNetherFossilStructure.CODEC);

    public static final DeferredHolder<StructureType<?>, StructureType<NetherFloorBastionRemnantStructure>> NETHER_FLOOR_BASTION_REMNANT =
            STRUCTURE_TYPES.register("nether_floor_bastion_remnant", () -> () -> NetherFloorBastionRemnantStructure.CODEC);

    public static final DeferredHolder<StructureType<?>, StructureType<NetherFloorRuinedPortalNetherStructure>> NETHER_FLOOR_RUINED_PORTAL_NETHER =
            STRUCTURE_TYPES.register("nether_floor_ruined_portal_nether", () -> () -> NetherFloorRuinedPortalNetherStructure.CODEC);

    public static final DeferredHolder<StructureType<?>, StructureType<NetherFloorOverlayFortressStructure>> NETHER_FLOOR_OVERLAY_FORTRESS =
            STRUCTURE_TYPES.register("nether_floor_overlay_fortress", () -> () -> NetherFloorOverlayFortressStructure.CODEC);

    public static final DeferredHolder<StructureType<?>, StructureType<NetherFloorOverlayBastionRemnantStructure>> NETHER_FLOOR_OVERLAY_BASTION_REMNANT =
            STRUCTURE_TYPES.register("nether_floor_overlay_bastion_remnant", () -> () -> NetherFloorOverlayBastionRemnantStructure.CODEC);

    public static final DeferredHolder<StructureType<?>, StructureType<NetherFloorOverlayNetherFossilStructure>> NETHER_FLOOR_OVERLAY_NETHER_FOSSIL =
            STRUCTURE_TYPES.register("nether_floor_overlay_nether_fossil", () -> () -> NetherFloorOverlayNetherFossilStructure.CODEC);

    public static final DeferredHolder<StructureType<?>, StructureType<NetherFloorOverlayRuinedPortalStructure>> NETHER_FLOOR_OVERLAY_RUINED_PORTAL =
            STRUCTURE_TYPES.register("nether_floor_overlay_ruined_portal", () -> () -> NetherFloorOverlayRuinedPortalStructure.CODEC);

    public static final DeferredHolder<StructureType<?>, StructureType<NetherFloorOverlayPortalFrameStructure>> NETHER_FLOOR_OVERLAY_PORTAL_FRAME =
            STRUCTURE_TYPES.register("nether_floor_overlay_portal_frame", () -> () -> NetherFloorOverlayPortalFrameStructure.CODEC);

    public static final DeferredHolder<StructureType<?>, StructureType<NetherFloorSpireStructure>> NETHER_FLOOR_SPIRE =
            STRUCTURE_TYPES.register("nether_floor_overlay_spire", () -> () -> NetherFloorSpireStructure.CODEC);

    /** The Nether Spire's piece type, so its segments are saved with the chunk and loaded back. */
    private static final DeferredRegister<StructurePieceType> PIECE_TYPES =
            DeferredRegister.create(Registries.STRUCTURE_PIECE, NetherDepthsMod.MODID);

    public static final DeferredHolder<StructurePieceType, StructurePieceType> NETHER_FLOOR_SPIRE_SEGMENT =
            PIECE_TYPES.register("nether_floor_spire_segment",
                    () -> (StructurePieceType.ContextlessType) NetherFloorSpirePiece::new);

    /** The Nether Spire's one-candidate-per-region placement ({@link NetherFloorSpirePlacement}). */
    private static final DeferredRegister<StructurePlacementType<?>> PLACEMENT_TYPES =
            DeferredRegister.create(Registries.STRUCTURE_PLACEMENT, NetherDepthsMod.MODID);

    public static final DeferredHolder<StructurePlacementType<?>, StructurePlacementType<NetherFloorSpirePlacement>> NETHER_FLOOR_SPIRE_PLACEMENT =
            PLACEMENT_TYPES.register("nether_floor_spire_region", () -> () -> NetherFloorSpirePlacement.CODEC);

    private ModStructureTypes() {
    }

    public static void register(IEventBus modEventBus) {
        STRUCTURE_TYPES.register(modEventBus);
        PIECE_TYPES.register(modEventBus);
        PLACEMENT_TYPES.register(modEventBus);
    }
}
