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
 * consumed on use. Reuses vanilla's own {@link Portal#getPortalDestination}
 * (the exact method a real {@code NETHER_PORTAL} block calls on entry) so
 * the destination lookup/creation, vanilla coordinate scaling, and safe
 * landing are all vanilla's own tested logic, not reimplemented here --
 * the only thing this item adds is the entry point (no portal block
 * needed) and the above-ground outbound check below.
 *
 * <p>Deliberately NOT routed through a real {@code NETHER_PORTAL} block
 * at all, which is what keeps this item from ever stranding its holder:
 * {@link NetherPortalRestrictionHandler} only blocks a vanilla portal
 * BLOCK from working above ground in the Overworld -- it has no bearing
 * on this item's own direct {@link net.minecraft.world.entity.Entity#changeDimension}
 * call, so a player returned from the Nether to an above-ground arrival
 * point is never left unable to go back: the book itself still works
 * from the Nether side, only a fresh Overworld->Nether attempt through
 * the vanilla portal BLOCK that landed them there would be refused.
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
        BlockPos pos = serverPlayer.blockPosition();
        DimensionTransition transition = ((Portal) Blocks.NETHER_PORTAL).getPortalDestination(serverLevel, serverPlayer, pos);
        if (transition == null) {
            serverPlayer.displayClientMessage(Component.translatable("item.netherdepths.tomb_of_nether_portal.no_destination"), true);
            return InteractionResultHolder.fail(stack);
        }
        serverPlayer.changeDimension(transition);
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
