package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ImposterProtoChunk;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/**
 * One complete Nether portal frame and its landing pocket ({@link NetherFloorOverlayPortalFrameFit} has the
 * layout). The lit variant fills the frame's interior with {@code nether_portal} blocks whose axis matches the
 * frame; the unlit variant leaves the interior as air. The pocket floor is blackstone.
 *
 * <p>Its bounding box is exactly the write box, so nothing outside it is touched. Placed by the overlay
 * structure path, every block it sets is recorded, so the later overlay passes (margin carve, native lava,
 * surface blocks, quartz, band features) leave the frame, the portal blocks, the pocket and its shell alone. It
 * reads the band's final terrain for the shell ({@link NetherFloorOverlayFinalTerrain}).
 *
 * <p>The same piece is an overlay fortress's own frame ({@link NetherFloorOverlayFortressPortal}), added to the
 * fortress start; then {@link #fortressKind()} says whether it stands on a landing outside the fortress or in an
 * alcove of the start crossing, and its blocks can span two or more chunks. Each chunk writes only its own part,
 * once. A lit frame's portal blocks are noted on the chunk they are written in
 * ({@code ModAttachments.NETHER_FLOOR_PENDING_PORTAL_POI}) so they are registered as portals when that chunk loads.
 */
public final class NetherFloorOverlayPortalFramePiece extends StructurePiece {

    private final NetherFloorOverlayPortalFrameFit.Layout layout;
    private final boolean lit;
    private final NetherFloorOverlayFortressPortal.Kind fortressKind;

    public NetherFloorOverlayPortalFramePiece(NetherFloorOverlayPortalFrameFit.Layout layout, boolean lit) {
        this(layout, lit, null);
    }

    /** A frame belonging to an overlay fortress ({@code fortressKind} non-null) or a stand-alone one ({@code null}). */
    public NetherFloorOverlayPortalFramePiece(NetherFloorOverlayPortalFrameFit.Layout layout, boolean lit,
            NetherFloorOverlayFortressPortal.Kind fortressKind) {
        super(ModStructurePieces.NETHER_FLOOR_OVERLAY_PORTAL_FRAME.get(), 0, boundingBoxOf(layout));
        this.layout = layout;
        this.lit = lit;
        this.fortressKind = fortressKind;
        setOrientation(null);
    }

    public NetherFloorOverlayPortalFramePiece(StructurePieceSerializationContext context, CompoundTag tag) {
        super(ModStructurePieces.NETHER_FLOOR_OVERLAY_PORTAL_FRAME.get(), tag);
        this.layout = new NetherFloorOverlayPortalFrameFit.Layout(
                tag.getInt("FrameX"), tag.getInt("FrameY"), tag.getInt("FrameZ"), tag.getBoolean("AlongX"));
        this.lit = tag.getBoolean("Lit");
        this.fortressKind = tag.contains("FortressKind") ? kindOf(tag.getString("FortressKind")) : null;
        setOrientation(null);
    }

    private static BoundingBox boundingBoxOf(NetherFloorOverlayPortalFrameFit.Layout layout) {
        NetherFloorOverlayFortressFit.Box box = layout.writeBox();
        return new BoundingBox(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ());
    }

    public NetherFloorOverlayPortalFrameFit.Layout layout() {
        return layout;
    }

    public boolean lit() {
        return lit;
    }

    /** Where an overlay fortress's frame stands, or {@code null} for a stand-alone frame. */
    public NetherFloorOverlayFortressPortal.Kind fortressKind() {
        return fortressKind;
    }

    private static NetherFloorOverlayFortressPortal.Kind kindOf(String name) {
        for (NetherFloorOverlayFortressPortal.Kind kind : NetherFloorOverlayFortressPortal.Kind.values()) {
            if (kind.name().equals(name)) {
                return kind;
            }
        }
        return NetherFloorOverlayFortressPortal.Kind.ALCOVE;
    }

    /** The axis of the portal blocks: the axis the frame runs along. */
    public Direction.Axis portalAxis() {
        return layout.alongX() ? Direction.Axis.X : Direction.Axis.Z;
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putInt("FrameX", layout.x());
        tag.putInt("FrameY", layout.y());
        tag.putInt("FrameZ", layout.z());
        tag.putBoolean("AlongX", layout.alongX());
        tag.putBoolean("Lit", lit);
        if (fortressKind != null) {
            tag.putString("FortressKind", fortressKind.name());
        }
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator,
            RandomSource random, BoundingBox chunkBox, ChunkPos chunkPos, BlockPos pivot) {
        place(level, chunkBox);
    }

    /** Writes every block of the layout that falls inside {@code clip}; returns how many were written. */
    public int place(WorldGenLevel level, BoundingBox clip) {
        BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
        BlockState floor = Blocks.BLACKSTONE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState interior = lit
                ? Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, portalAxis())
                : air;
        int written = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int side = NetherFloorOverlayPortalFrameFit.POCKET_SIDE + NetherFloorOverlayPortalFrameFit.SHELL;
        int depth = NetherFloorOverlayPortalFrameFit.POCKET_DEPTH + NetherFloorOverlayPortalFrameFit.SHELL;
        // The shell first, so a fluid in it is solid before the pocket next to it opens; then the pocket and the
        // frame. Portal blocks go last, once their whole frame stands.
        for (int pass = 0; pass < 3; pass++) {
            for (int u = -side; u <= NetherFloorOverlayPortalFrameFit.FRAME_WIDTH - 1 + side; u++) {
                for (int w = -depth; w <= depth; w++) {
                    for (int v = -NetherFloorOverlayPortalFrameFit.WRITE_BELOW; v <= NetherFloorOverlayPortalFrameFit.WRITE_TOP; v++) {
                        NetherFloorOverlayPortalFrameFit.Part part = NetherFloorOverlayPortalFrameFit.partAt(u, v, w);
                        int partPass = part == NetherFloorOverlayPortalFrameFit.Part.SHELL ? 0
                                : part == NetherFloorOverlayPortalFrameFit.Part.INTERIOR ? 2 : 1;
                        if (part == NetherFloorOverlayPortalFrameFit.Part.OUTSIDE || partPass != pass) {
                            continue;
                        }
                        pos.set(layout.worldX(u, w), layout.worldY(v), layout.worldZ(u, w));
                        if (!clip.isInside(pos)) {
                            continue;
                        }
                        BlockState state = switch (part) {
                            case FRAME -> obsidian;
                            case INTERIOR -> interior;
                            case FLOOR -> floor;
                            case AIR -> air;
                            case SHELL -> shellState(level.getBlockState(pos), u, v, w, floor);
                            default -> null;
                        };
                        if (state != null && level.setBlock(pos, state, 2)) {
                            written++;
                            if (lit && part == NetherFloorOverlayPortalFrameFit.Part.INTERIOR) {
                                notePendingPoi(level, pos);
                            }
                        }
                    }
                }
            }
        }
        return written;
    }

    /**
     * Notes a portal block written while its chunk generates, so {@link NetherFloorOverlayPortalFramePoi} registers
     * it when the chunk loads. Only a chunk still generating ({@link ProtoChunk}) is noted: a loaded chunk (the test
     * fixture) registers portal blocks as they are set.
     */
    private static void notePendingPoi(WorldGenLevel level, BlockPos pos) {
        ChunkAccess chunk = level.getChunk(SectionPos.blockToSectionCoord(pos.getX()), SectionPos.blockToSectionCoord(pos.getZ()),
                ChunkStatus.EMPTY, false);
        if (!(chunk instanceof ProtoChunk) || chunk instanceof ImposterProtoChunk) {
            return;
        }
        long[] old = chunk.hasData(ModAttachments.NETHER_FLOOR_PENDING_PORTAL_POI)
                ? chunk.getData(ModAttachments.NETHER_FLOOR_PENDING_PORTAL_POI)
                : new long[0];
        long packed = pos.asLong();
        for (long existing : old) {
            if (existing == packed) {
                return;
            }
        }
        long[] next = java.util.Arrays.copyOf(old, old.length + 1);
        next[old.length] = packed;
        chunk.setData(ModAttachments.NETHER_FLOOR_PENDING_PORTAL_POI, next);
    }

    /**
     * The shell keeps the pocket dry and steady: fluid becomes blackstone, a falling block right over the
     * pocket becomes blackstone, other solid blocks are written back unchanged (recording them), air stays.
     */
    private static BlockState shellState(BlockState current, int u, int v, int w, BlockState solid) {
        if (!current.getFluidState().isEmpty()) {
            return solid;
        }
        if (current.isAir()) {
            return null;
        }
        if (current.getBlock() instanceof FallingBlock && NetherFloorOverlayPortalFrameFit.shellOverPocket(u, v, w)) {
            return solid;
        }
        return current;
    }
}
