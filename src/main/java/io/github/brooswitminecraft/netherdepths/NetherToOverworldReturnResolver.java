package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.portal.PortalShape;
import net.minecraft.BlockUtil;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * MINECRAFT-618 review follow-up (PR comment 7523111450 / Zippy 57750):
 * vanilla's own Nether->Overworld portal-return logic (reached from
 * {@code Entity#handlePortal} -> {@code NetherPortalBlock#getPortalDestination}
 * -> {@code PortalForcer}, all before any NeoForge event fires -- see
 * {@link NetherPortalRestrictionHandler}'s own class doc) has no idea this
 * mod restricts an Overworld Nether portal to below Y=0: when no already-
 * linked below-zero Overworld portal is found nearby, it happily creates a
 * brand new one near the surface, which the restriction then correctly
 * refuses to let anyone travel back OUT of -- an inert, one-way "return"
 * that breaks the otherwise-normal below-zero round trip. Used ONLY for
 * the Nether -> Overworld direction (see {@link NetherReturnPortalHandler}):
 * it looks for an existing lit portal already below Y=0 near the scaled
 * target first, and otherwise forces a brand new one there -- never at
 * vanilla's own natural (usually above-ground) pick.
 *
 * <p>The exit-position math below ({@link #buildTransition}) is the same
 * public-API composition vanilla's own (private)
 * {@code NetherPortalBlock#createDimensionTransition} performs, for the
 * common case where the player isn't being rotated 90 degrees relative
 * to the destination portal's axis.
 */
final class NetherToOverworldReturnResolver {

    private NetherToOverworldReturnResolver() {
    }

    public static DimensionTransition resolve(ServerLevel nether, ServerLevel overworld, ServerPlayer player) {
        WorldBorder worldBorder = overworld.getWorldBorder();
        BlockPos target = returnTarget(nether, overworld, player.getX(), player.getZ());

        Optional<BlockPos> existing = overworld.getPortalForcer()
                .findClosestPortalPosition(target, false, worldBorder)
                .filter(pos -> pos.getY() < 0);

        BlockUtil.FoundRectangle rect;
        if (existing.isPresent()) {
            BlockPos pos = existing.get();
            BlockState state = overworld.getBlockState(pos);
            rect = BlockUtil.getLargestRectangleAround(
                    pos, state.getValue(BlockStateProperties.HORIZONTAL_AXIS), 21, Direction.Axis.Y, 21,
                    p -> overworld.getBlockState(p) == state);
        } else {
            Direction.Axis axis = nether.getBlockState(player.blockPosition())
                    .getOptionalValue(BlockStateProperties.HORIZONTAL_AXIS)
                    .orElse(Direction.Axis.X);
            rect = carveBelowBoundaryPortal(overworld, target, axis);
        }
        return buildTransition(player, overworld, rect);
    }

    /**
     * Where the return trip searches from (and carves at, when nothing suitable is found) for a player at
     * ({@code x}, {@code z}) in the Nether: the scaled X/Z at {@link #forcedBelowBoundaryY}, inside the world
     * border. Shared with the QA build's read-only {@code /netherdepths portalframe returnpick}.
     */
    static BlockPos returnTarget(ServerLevel nether, ServerLevel overworld, double x, double z) {
        double scale = DimensionType.getTeleportationScale(nether.dimensionType(), overworld.dimensionType());
        int forcedY = forcedBelowBoundaryY(overworld.getMinBuildHeight());
        return overworld.getWorldBorder().clampToBounds(x * scale, forcedY, z * scale);
    }

    /**
     * The forced origin Y for a newly carved below-boundary portal.
     * Review follow-up (PR comment 7523464293): the portal's own 3-block-
     * tall NETHER_PORTAL interior occupies {@code origin, origin+1,
     * origin+2} ({@link #carveBelowBoundaryPortal}'s {@code l2} loop,
     * 0..2) -- an origin of -1 (one block below the restriction) puts
     * that interior at Y=-1,0,1, straddling the very boundary this
     * method exists to stay clear of. -3 is the lowest origin whose
     * entire 3-block interior (-3,-2,-1) still sits strictly below Y=0,
     * clamped so a level with an unusually shallow min build height
     * (not vanilla's -64, but a datapack could set one) never gets
     * handed a Y outside its own world.
     */
    public static int forcedBelowBoundaryY(int minBuildHeight) {
        return Math.max(minBuildHeight + 1, -3);
    }

    /**
     * Unconditionally carves a fresh portal at ({@code targetXZ.x},
     * {@link #forcedBelowBoundaryY}, {@code targetXZ.z}) -- deliberately
     * skipping vanilla {@code PortalForcer.createPortal}'s own natural-
     * frame search entirely (that search is exactly what picks a
     * near-surface, usually-above-ground spot), reusing only its
     * block-placement shape: a 4-wide/5-tall obsidian frame around a
     * 2x3 portal interior, identical to {@code PortalForcer.createPortal}'s
     * own final placement loops.
     */
    private static BlockUtil.FoundRectangle carveBelowBoundaryPortal(ServerLevel overworld, BlockPos targetXZ, Direction.Axis axis) {
        Direction direction = Direction.get(Direction.AxisDirection.POSITIVE, axis);
        Direction direction1 = direction.getClockWise();
        WorldBorder worldBorder = overworld.getWorldBorder();
        int forcedY = forcedBelowBoundaryY(overworld.getMinBuildHeight());
        BlockPos origin = worldBorder.clampToBounds(
                targetXZ.getX() - direction.getStepX(), forcedY, targetXZ.getZ() - direction.getStepZ());

        BlockPos.MutableBlockPos cursor = origin.mutable();
        for (int i3 = -1; i3 < 2; i3++) {
            for (int j3 = 0; j3 < 2; j3++) {
                for (int k3 = -1; k3 < 3; k3++) {
                    BlockState state = k3 < 0 ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState();
                    cursor.setWithOffset(origin, j3 * direction.getStepX() + i3 * direction1.getStepX(), k3,
                            j3 * direction.getStepZ() + i3 * direction1.getStepZ());
                    overworld.setBlockAndUpdate(cursor, state);
                }
            }
        }

        for (int l1 = -1; l1 < 3; l1++) {
            for (int j2 = -1; j2 < 4; j2++) {
                if (l1 == -1 || l1 == 2 || j2 == -1 || j2 == 3) {
                    cursor.setWithOffset(origin, l1 * direction.getStepX(), j2, l1 * direction.getStepZ());
                    overworld.setBlock(cursor, Blocks.OBSIDIAN.defaultBlockState(), 3);
                }
            }
        }

        BlockState portalState = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, axis);
        for (int k2 = 0; k2 < 2; k2++) {
            for (int l2 = 0; l2 < 3; l2++) {
                cursor.setWithOffset(origin, k2 * direction.getStepX(), l2, k2 * direction.getStepZ());
                overworld.setBlock(cursor, portalState, 18);
            }
        }

        return new BlockUtil.FoundRectangle(origin.immutable(), 2, 3);
    }

    /** Same public-API composition as vanilla's own (private) {@code NetherPortalBlock#createDimensionTransition}, for the non-rotated case. */
    private static DimensionTransition buildTransition(ServerPlayer player, ServerLevel destLevel, BlockUtil.FoundRectangle rect) {
        BlockPos minCorner = rect.minCorner;
        Direction.Axis axis = destLevel.getBlockState(minCorner)
                .getOptionalValue(BlockStateProperties.HORIZONTAL_AXIS)
                .orElse(Direction.Axis.X);
        Vec3 relative = player.getRelativePortalPosition(axis, rect);
        double width = rect.axis1Size;
        double height = rect.axis2Size;
        EntityDimensions dims = player.getDimensions(player.getPose());
        double dx = dims.width() / 2.0 + (width - dims.width()) * relative.x();
        double dy = (height - dims.height()) * relative.y();
        double dz = 0.5 + relative.z();
        boolean isXAxis = axis == Direction.Axis.X;
        Vec3 pos = new Vec3(
                minCorner.getX() + (isXAxis ? dx : dz),
                minCorner.getY() + dy,
                minCorner.getZ() + (isXAxis ? dz : dx));
        Vec3 safePos = PortalShape.findCollisionFreePosition(pos, destLevel, player, dims);
        return new DimensionTransition(destLevel, safePos, player.getDeltaMovement(), player.getYRot(), player.getXRot(), DimensionTransition.PLAY_PORTAL_SOUND);
    }
}
