package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * MINECRAFT-618 review follow-up (PR comment 7523111450 / Zippy 57750):
 * vanilla's own Nether->Overworld portal return can land above Y=0 (the
 * common case -- it searches from the surface), which
 * {@link NetherPortalRestrictionHandler} then correctly refuses to let
 * anyone travel back OUT of -- an inert one-way "return" that breaks the
 * otherwise-normal below-zero round trip required by the ticket.
 *
 * <p>Deliberately NOT a {@code EntityTravelToDimensionEvent} listener:
 * personal-end-islands hit exactly this problem first (see that mod's
 * {@code PlayerEventHandler} class doc, "Deliberately NOT implemented as
 * an EntityTravelToDimensionEvent listener") -- that event only fires
 * from inside {@code Entity#changeDimension}, which
 * {@code Entity#handlePortal()} only calls AFTER already calling
 * {@code NetherPortalBlock#getPortalDestination}, which itself already
 * creates the real (possibly above-ground) exit portal as a side effect
 * of computing the destination, before any event fires at all.
 * Cancelling afterward would stop the player arriving there, but not
 * that structure from existing.
 *
 * <p>Instead this runs every tick, in {@code Pre} (before the player's
 * own tick -- and so before vanilla's {@code handlePortal()} for that
 * same tick), the same ordering personal-end-islands' own Overworld-
 * >island redirect relies on: as soon as a player in the Nether is
 * actually touching a {@code NETHER_PORTAL} block and isn't on portal
 * cooldown, this resolves and performs the Overworld-side transition
 * itself via {@link NetherToOverworldReturnResolver} (which keeps the
 * destination below Y=0), beating vanilla's own portal-dwell timer and
 * destination computation unconditionally -- so
 * {@code NetherPortalBlock#getPortalDestination} (and its possible
 * above-ground portal creation) never runs for this entity at all.
 */
public final class NetherReturnPortalHandler {

    private NetherReturnPortalHandler() {
    }

    @SubscribeEvent
    public static void onPlayerTickPre(PlayerTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (player.level().dimension() != Level.NETHER) {
            return;
        }
        if (player.isOnPortalCooldown()) {
            return;
        }
        if (!isTouchingBlock(player, Blocks.NETHER_PORTAL)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        ServerLevel overworld = server.getLevel(Level.OVERWORLD);
        if (overworld == null) {
            return;
        }
        ServerLevel nether = (ServerLevel) player.level();
        DimensionTransition transition = NetherToOverworldReturnResolver.resolve(nether, overworld, player);
        if (player.changeDimension(transition) != null) {
            player.setPortalCooldown();
        }
    }

    /** Same block scan as {@code Entity#checkInsideBlocks} (the real trigger for portal-block entry) -- mirrors personal-end-islands' own helper of the same name. */
    private static boolean isTouchingBlock(ServerPlayer player, Block block) {
        AABB aabb = player.getBoundingBox();
        BlockPos min = BlockPos.containing(aabb.minX + 1.0E-7, aabb.minY + 1.0E-7, aabb.minZ + 1.0E-7);
        BlockPos max = BlockPos.containing(aabb.maxX - 1.0E-7, aabb.maxY - 1.0E-7, aabb.maxZ - 1.0E-7);
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            if (player.level().getBlockState(pos).is(block)) {
                return true;
            }
        }
        return false;
    }
}
