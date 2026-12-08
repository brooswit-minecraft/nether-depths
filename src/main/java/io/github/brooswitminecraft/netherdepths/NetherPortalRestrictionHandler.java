package io.github.brooswitminecraft.netherdepths;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * MINECRAFT-618: an Overworld Nether portal is inert at or above Y=0 --
 * neither lighting a new one there nor travelling through one that is
 * already lit (built before this mod, or by some other means) ever
 * reaches the Nether. Below Y=0, vanilla portal behavior is untouched.
 *
 * <p>Two independent events cover the two things a portal needs to do:
 * {@link BlockEvent.PortalSpawnEvent} fires whenever vanilla is about to
 * place the actual {@code NETHER_PORTAL} blocks for a newly lit (or
 * newly auto-created) portal -- cancelling it stops the portal from ever
 * existing. {@link EntityTravelToDimensionEvent} fires whenever an
 * entity is about to actually change dimension into the Nether,
 * regardless of when or how the portal it's standing in was lit --
 * cancelling it is what makes "even for existing lit portals" true for a
 * portal this mod never got a chance to block the lighting of (one built
 * before this mod was installed, or by a portal gun/mod/command).
 */
public final class NetherPortalRestrictionHandler {

    private NetherPortalRestrictionHandler() {
    }

    @SubscribeEvent
    public static void onPortalSpawn(BlockEvent.PortalSpawnEvent event) {
        LevelAccessor level = event.getLevel();
        if (!(level instanceof Level realLevel)) {
            return;
        }
        if (!isOutboundRestricted(realLevel.dimension(), event.getPos().getY())) {
            return;
        }
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onTravelToDimension(EntityTravelToDimensionEvent event) {
        if (event.getDimension() != Level.NETHER) {
            return;
        }
        Entity entity = event.getEntity();
        if (!isOutboundRestricted(entity.level().dimension(), entity.getY())) {
            return;
        }
        event.setCanceled(true);
    }

    /**
     * The pure policy decision: an Overworld Nether portal stops working
     * exactly at the player's feet reaching Y=0 and above -- below that,
     * this is always false (vanilla untouched), covering a portal
     * straddling Y=0 the same way a player standing in its lower half
     * does (feet below zero, so still eligible) versus its upper half
     * (feet at or above zero, blocked).
     */
    public static boolean isOutboundRestricted(ResourceKey<Level> dimension, double y) {
        return dimension == Level.OVERWORLD && y >= 0;
    }
}
