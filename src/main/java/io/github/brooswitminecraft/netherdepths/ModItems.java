package io.github.brooswitminecraft.netherdepths;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class ModItems {

    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(NetherDepthsMod.MODID);

    public static final DeferredHolder<Item, TombOfNetherPortalItem> TOMB_OF_NETHER_PORTAL = ITEMS.registerItem(
            "tomb_of_nether_portal",
            TombOfNetherPortalItem::new,
            new Item.Properties().stacksTo(1).rarity(Rarity.UNCOMMON));

    private ModItems() {
    }

    public static void register(IEventBus modEventBus) {
        ITEMS.register(modEventBus);
    }
}
