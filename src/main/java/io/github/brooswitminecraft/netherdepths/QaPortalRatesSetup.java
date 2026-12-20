package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import io.github.brooswitminecraft.netherdepths.qamixin.QaGameTestServerAccessor;
import java.nio.file.Files;
import java.nio.file.Path;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.AddPackFindersEvent;
import org.slf4j.Logger;

/**
 * QA branch qa/fortress-portal-route only (harness from qa/portal-rates 43a024a), never merged or shipped. Both hooks act only when the QA workflow asks:
 * <ul>
 *   <li>the system property {@code netherdepths.qaSeed} sets the game test world's seed and turns structure
 *   generation on, as in a normal new world (vanilla's game test world has it off);</li>
 *   <li>when the workflow has copied FreeTerraForged's generated deep preset (from Smooth Slopes f3be082's own
 *   {@code runFtfPresetData}) into this mod's {@code qa_ftf_deep/} folder, that folder is added as an
 *   always-on data pack above all others, so its registry patch and its {@code minecraft:flat} world
 *   preset (the game test server always builds its world from that preset) win.</li>
 * </ul>
 */
@EventBusSubscriber(modid = NetherDepthsMod.MODID, bus = EventBusSubscriber.Bus.MOD)
public final class QaPortalRatesSetup {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final String PACK_FOLDER = "qa_ftf_deep";

    private QaPortalRatesSetup() {
    }

    @SubscribeEvent
    static void commonSetup(FMLCommonSetupEvent event) {
        String seed = System.getProperty("netherdepths.qaSeed");
        if (seed == null || seed.isBlank()) {
            return;
        }
        event.enqueueWork(() -> {
            QaGameTestServerAccessor.netherdepths$setWorldOptions(new WorldOptions(Long.parseLong(seed.trim()), true, false));
            WorldOptions set = QaGameTestServerAccessor.netherdepths$worldOptions();
            LOGGER.info("NDQA setup game test world seed set to {}, generate structures {}", set.seed(), set.generateStructures());
        });
    }

    @SubscribeEvent
    static void addPacks(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.SERVER_DATA) {
            return;
        }
        Path mcmeta = ModList.get().getModFileById(NetherDepthsMod.MODID).getFile().findResource(PACK_FOLDER, "pack.mcmeta");
        if (!Files.exists(mcmeta)) {
            LOGGER.info("NDQA setup no {} pack in this build", PACK_FOLDER);
            return;
        }
        event.addPackFinders(ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, PACK_FOLDER), PackType.SERVER_DATA,
                Component.literal("QA FreeTerraForged deep preset"), PackSource.BUILT_IN, true, Pack.Position.TOP);
        LOGGER.info("NDQA setup added always-on top data pack {} from {}", PACK_FOLDER, mcmeta.getParent());
    }
}
