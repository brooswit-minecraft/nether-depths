package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/**
 * One vertical segment of a Nether Spire ({@link NetherFloorSpireStructure}). Its box is the segment's rows
 * and the widest of them, and it places exactly the blocks {@link NetherFloorSpireShape} gives for the
 * columns of the chunk being decorated, so a spire across several chunks is built piece by piece as each
 * chunk generates, from the same numbers, without loading or reading a neighbour.
 *
 * <p>Writes are skipped where they would disturb something already there:
 * <ul>
 *   <li>inside any piece box of another structure that references this chunk (villages, mineshafts,
 *       strongholds, trial chambers, the overlay fortress, ...), so the spire never cuts into them, whichever
 *       of the two is placed first;</li>
 *   <li>in a quart cell whose biome is Deep Dark (the site check already rejects spires near Deep Dark; this
 *       is the backstop);</li>
 *   <li>on bedrock and on any block with a block entity.</li>
 * </ul>
 * Writes the level accepts are recorded ({@code StructureStartFortressWritesMixin}), so the overlay's later
 * carve, lava and band-feature passes leave the spire's band rows alone.
 */
public final class NetherFloorSpirePiece extends StructurePiece {

    private final int centerX;
    private final int centerZ;
    private final int rootY;
    private final int surfaceY;
    private final int topY;
    private final long seed;
    private NetherFloorSpireShape shape;

    public NetherFloorSpirePiece(NetherFloorSpireShape shape, int[] box) {
        super(ModStructureTypes.NETHER_FLOOR_SPIRE_SEGMENT.get(), 0,
                new BoundingBox(box[0], box[1], box[2], box[3], box[4], box[5]));
        this.centerX = shape.centerX();
        this.centerZ = shape.centerZ();
        this.rootY = shape.rootY();
        this.surfaceY = shape.surfaceY();
        this.topY = shape.topY();
        this.seed = shape.seed();
        this.shape = shape;
        setOrientation(null);
    }

    public NetherFloorSpirePiece(CompoundTag tag) {
        super(ModStructureTypes.NETHER_FLOOR_SPIRE_SEGMENT.get(), tag);
        this.centerX = tag.getInt("SpireX");
        this.centerZ = tag.getInt("SpireZ");
        this.rootY = tag.getInt("RootY");
        this.surfaceY = tag.getInt("SurfaceY");
        this.topY = tag.getInt("TopY");
        this.seed = tag.getLong("ShapeSeed");
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putInt("SpireX", centerX);
        tag.putInt("SpireZ", centerZ);
        tag.putInt("RootY", rootY);
        tag.putInt("SurfaceY", surfaceY);
        tag.putInt("TopY", topY);
        tag.putLong("ShapeSeed", seed);
    }

    /** The whole spire this segment belongs to. */
    public NetherFloorSpireShape shape() {
        if (shape == null) {
            shape = new NetherFloorSpireShape(centerX, centerZ, rootY, surfaceY, topY, seed);
        }
        return shape;
    }

    @Override
    public void postProcess(WorldGenLevel level, StructureManager structureManager, ChunkGenerator generator,
            RandomSource random, BoundingBox chunkBox, ChunkPos chunkPos, BlockPos pivot) {
        BoundingBox box = getBoundingBox();
        int x0 = Math.max(box.minX(), Math.max(chunkBox.minX(), chunkPos.getMinBlockX()));
        int x1 = Math.min(box.maxX(), Math.min(chunkBox.maxX(), chunkPos.getMaxBlockX()));
        int z0 = Math.max(box.minZ(), Math.max(chunkBox.minZ(), chunkPos.getMinBlockZ()));
        int z1 = Math.min(box.maxZ(), Math.min(chunkBox.maxZ(), chunkPos.getMaxBlockZ()));
        int y0 = Math.max(box.minY(), Math.max(chunkBox.minY(), level.getMinBuildHeight()));
        int y1 = Math.min(box.maxY(), Math.min(chunkBox.maxY(), level.getMaxBuildHeight() - 1));
        if (x0 > x1 || z0 > z1 || y0 > y1) {
            return;
        }
        List<BoundingBox> others = otherStructureBoxes(structureManager, chunkPos,
                new BoundingBox(x0, y0, z0, x1, y1, z1));
        NetherFloorSpireShape spire = shape();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = y0; y <= y1; y++) {
                    NetherFloorSpireShape.Material material = spire.materialAt(x, y, z);
                    if (material == null) {
                        continue;
                    }
                    pos.set(x, y, z);
                    if (insideAny(others, pos)) {
                        continue;
                    }
                    if (NetherFloorOverlayBiomes.isDeepDark(level.getNoiseBiome(
                            QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)))) {
                        continue;
                    }
                    BlockState existing = level.getBlockState(pos);
                    if (existing.is(Blocks.BEDROCK) || existing.hasBlockEntity()) {
                        continue;
                    }
                    level.setBlock(pos, stateFor(material), 2);
                }
            }
        }
    }

    /** Piece boxes of every other structure referencing this chunk that overlap {@code area}. */
    static List<BoundingBox> otherStructureBoxes(StructureManager structureManager, ChunkPos chunkPos, BoundingBox area) {
        List<BoundingBox> boxes = new ArrayList<>();
        for (StructureStart start : structureManager.startsForStructure(chunkPos,
                structure -> !(structure instanceof NetherFloorSpireStructure))) {
            if (!start.getBoundingBox().intersects(area)) {
                continue;
            }
            for (StructurePiece piece : start.getPieces()) {
                if (piece.getBoundingBox().intersects(area)) {
                    boxes.add(piece.getBoundingBox());
                }
            }
        }
        return boxes;
    }

    private static boolean insideAny(List<BoundingBox> boxes, BlockPos pos) {
        for (BoundingBox box : boxes) {
            if (box.isInside(pos)) {
                return true;
            }
        }
        return false;
    }

    /** The block state for a material. */
    public static BlockState stateFor(NetherFloorSpireShape.Material material) {
        return switch (material) {
            case BLACKSTONE -> Blocks.BLACKSTONE.defaultBlockState();
            case POLISHED_BLACKSTONE -> Blocks.POLISHED_BLACKSTONE.defaultBlockState();
            case POLISHED_BLACKSTONE_BRICKS -> Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
            case CRACKED_POLISHED_BLACKSTONE_BRICKS -> Blocks.CRACKED_POLISHED_BLACKSTONE_BRICKS.defaultBlockState();
            case GILDED_BLACKSTONE -> Blocks.GILDED_BLACKSTONE.defaultBlockState();
            case BASALT -> Blocks.POLISHED_BASALT.defaultBlockState();
            case MAGMA -> Blocks.MAGMA_BLOCK.defaultBlockState();
            case SHROOMLIGHT -> Blocks.SHROOMLIGHT.defaultBlockState();
            case NETHER_WART_BLOCK -> Blocks.NETHER_WART_BLOCK.defaultBlockState();
            case WARPED_WART_BLOCK -> Blocks.WARPED_WART_BLOCK.defaultBlockState();
            case OBSIDIAN -> Blocks.OBSIDIAN.defaultBlockState();
            case CRYING_OBSIDIAN -> Blocks.CRYING_OBSIDIAN.defaultBlockState();
        };
    }
}
