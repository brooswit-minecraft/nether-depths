package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.portal.DimensionTransition;

/**
 * MINECRAFT-618: a reusable Overworld<->Nether travel item -- never
 * consumed on use.
 *
 * <p>Review follow-up (comment 7522113027): the first version of this
 * item reused vanilla's own {@link Portal#getPortalDestination} for
 * BOTH directions, including Nether->Overworld. Vanilla's own natural
 * portal search has no idea this mod restricts an Overworld portal to
 * below Y=0 -- it happily selects or creates one at or above Y=0 (at or
 * near the surface is the common case), and the player then arrives
 * somewhere {@link NetherPortalRestrictionHandler} (and this item's own
 * {@link #isOutboundRestricted}) refuse to send them back out of: the
 * exact "above-ground return portal that strands the player" the ticket
 * calls out. Overworld->Nether keeps using vanilla's destination logic
 * unmodified (no restriction applies on the Nether side); Nether-
 * >Overworld instead goes through {@link NetherToOverworldReturnResolver},
 * which looks for or creates a destination that stays below Y=0 -- so
 * the return trip never lands somewhere this item (or a real portal
 * there) can't be used from again.
 */
public final class TombOfNetherPortalItem extends Item {

    public TombOfNetherPortalItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(level instanceof ServerLevel serverLevel) || !(player instanceof ServerPlayer serverPlayer)) {
            // Client side: let the server-side use() above drive the actual travel.
            return InteractionResultHolder.success(stack);
        }
        ResourceKey<Level> dimension = serverLevel.dimension();
        if (dimension != Level.OVERWORLD && dimension != Level.NETHER) {
            serverPlayer.displayClientMessage(Component.translatable("item.netherdepths.tomb_of_nether_portal.wrong_dimension"), true);
            return InteractionResultHolder.fail(stack);
        }
        if (isOutboundRestricted(dimension, serverPlayer.getY())) {
            serverPlayer.displayClientMessage(Component.translatable("item.netherdepths.tomb_of_nether_portal.restricted"), true);
            return InteractionResultHolder.fail(stack);
        }
        DimensionTransition transition;
        if (dimension == Level.NETHER) {
            ServerLevel overworld = serverLevel.getServer().getLevel(Level.OVERWORLD);
            if (overworld == null) {
                serverPlayer.displayClientMessage(Component.translatable("item.netherdepths.tomb_of_nether_portal.no_destination"), true);
                return InteractionResultHolder.fail(stack);
            }
            transition = NetherToOverworldReturnResolver.resolve(serverLevel, overworld, serverPlayer);
        } else {
            BlockPos pos = serverPlayer.blockPosition();
            transition = ((Portal) Blocks.NETHER_PORTAL).getPortalDestination(serverLevel, serverPlayer, pos);
        }
        if (transition == null) {
            serverPlayer.displayClientMessage(Component.translatable("item.netherdepths.tomb_of_nether_portal.no_destination"), true);
            return InteractionResultHolder.fail(stack);
        }
        serverPlayer.changeDimension(transition);
        serverPlayer.setPortalCooldown();
        return InteractionResultHolder.success(stack);
    }

    /**
     * The same above-ground Overworld outbound restriction
     * {@link NetherPortalRestrictionHandler#isOutboundRestricted} applies
     * to a real portal block, applied here to this item's own direct
     * travel instead -- kept as its own copy (not a shared call) since
     * the two are independently testable policy points that happen to
     * currently agree, not one definition the other depends on.
     */
    public static boolean isOutboundRestricted(ResourceKey<Level> dimension, double y) {
        return dimension == Level.OVERWORLD && y >= 0;
    }
}
