package io.github.brooswitminecraft.netherdepths;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;

@Mod(NetherDepthsMod.MODID)
public class NetherDepthsMod {

    public static final String MODID = "netherdepths";

    public NetherDepthsMod(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.SERVER, NetherFloorBoundaryConfig.SPEC);
        // MINECRAFT-632 review (comment 58182): the 2-arg overload derives a
        // filename from the mod id alone ("<modid>-<type>.toml"), so a second
        // SERVER-type spec registered that way collides with the boundary
        // config's own file -- FancyModLoader's ConfigTracker throws on the
        // second registration. An explicit, unique filename for this
        // additive overlay spec avoids the collision while leaving the
        // existing boundary config's own name/keys (and any already-written
        // netherdepths-server.toml) completely unchanged.
        modContainer.registerConfig(ModConfig.Type.SERVER, NetherFloorOverlayConfig.SPEC, NetherFloorOverlayConfig.FILE_NAME);
        ModAttachments.register(modEventBus);
        ModBiomeSources.register(modEventBus);
        ModDensityFunctions.register(modEventBus);
        ModChunkGenerators.register(modEventBus);
        ModStructureTypes.register(modEventBus);
        ModStructurePieces.register(modEventBus);
        ModPlacementModifiers.register(modEventBus);
        NeoForge.EVENT_BUS.register(NetherFloorMobSpawnHandler.class);
        NeoForge.EVENT_BUS.register(NetherFloorGlowstoneHandler.class);
        NeoForge.EVENT_BUS.register(NetherFloorBedrockFloorHandler.class);
        NeoForge.EVENT_BUS.register(NetherFloorZombificationHandler.class);
        NeoForge.EVENT_BUS.register(NetherFloorMobConversionHandler.class);
        NeoForge.EVENT_BUS.register(NetherFloorNetherClimate.class);
        NeoForge.EVENT_BUS.register(NetherFloorOverlayRegistry.class);
        NeoForge.EVENT_BUS.register(NetherFloorBandLava.class);
        NeoForge.EVENT_BUS.register(NetherFloorFluidExposureCommand.class);
        NeoForge.EVENT_BUS.register(NetherFloorFeatureCommand.class);
        NeoForge.EVENT_BUS.register(NetherFloorOverlayFortressCommand.class);
        NeoForge.EVENT_BUS.register(NetherFloorOverlayStructuresCommand.class);
        NeoForge.EVENT_BUS.register(NetherFloorOverlayPortalFrameCommand.class);
        NeoForge.EVENT_BUS.register(NetherFloorOverlayPortalFramePoi.class);

        NeoForge.EVENT_BUS.register(NetherFloorSpireCommand.class);
        NeoForge.EVENT_BUS.register(NetherPortalRestrictionHandler.class);
        NeoForge.EVENT_BUS.register(NetherReturnPortalHandler.class);
    }
}
