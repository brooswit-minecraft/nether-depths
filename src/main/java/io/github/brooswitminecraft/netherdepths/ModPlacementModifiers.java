package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** Registers the mod's placement modifier types, so placed feature JSON can use {@code netherdepths:band_biome}. */
public final class ModPlacementModifiers {

    private static final DeferredRegister<PlacementModifierType<?>> PLACEMENT_MODIFIERS =
            DeferredRegister.create(Registries.PLACEMENT_MODIFIER_TYPE, NetherDepthsMod.MODID);

    public static final DeferredHolder<PlacementModifierType<?>, PlacementModifierType<NetherFloorBandBiomeFilter>> BAND_BIOME =
            PLACEMENT_MODIFIERS.register("band_biome", () -> () -> NetherFloorBandBiomeFilter.CODEC);

    private ModPlacementModifiers() {
    }

    public static void register(IEventBus modEventBus) {
        PLACEMENT_MODIFIERS.register(modEventBus);
    }
}
