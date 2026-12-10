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
        modContainer.registerConfig(ModConfig.Type.SERVER, NetherFloorOverlayConfig.SPEC);
        ModAttachments.register(modEventBus);
        ModBiomeSources.register(modEventBus);
        ModDensityFunctions.register(modEventBus);
        ModChunkGenerators.register(modEventBus);
        ModStructureTypes.register(modEventBus);
        NeoForge.EVENT_BUS.register(NetherFloorMobSpawnHandler.class);
        NeoForge.EVENT_BUS.register(NetherFloorGlowstoneHandler.class);
        NeoForge.EVENT_BUS.register(NetherFloorBedrockFloorHandler.class);
        NeoForge.EVENT_BUS.register(NetherFloorZombificationHandler.class);
        NeoForge.EVENT_BUS.register(NetherFloorNetherClimate.class);
        NeoForge.EVENT_BUS.register(NetherFloorOverlayRegistry.class);
        NeoForge.EVENT_BUS.register(NetherPortalRestrictionHandler.class);
        NeoForge.EVENT_BUS.register(NetherReturnPortalHandler.class);
    }
}
