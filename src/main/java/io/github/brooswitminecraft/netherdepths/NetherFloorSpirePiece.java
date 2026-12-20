package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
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
        NetherFloorSpireShape spire = shape();
        String conflict = coreConflict(level, spire);
        if (conflict != null) {
            NetherFloorSpireStructure.countCoreConflict();
            return;
        }
        List<int[]> others = new ArrayList<>();
        for (BoundingBox other : otherStructureBoxes(structureManager, chunkPos, new BoundingBox(x0, y0, z0, x1, y1, z1))) {
            others.add(toArray(other));
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        NetherFloorSpireConflicts.plan(spire, null, x0, y0, z0, x1, y1, z1, others,
                (x, y, z) -> {
                    if (NetherFloorOverlayBiomes.isDeepDark(level.getNoiseBiome(
                            QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)))) {
                        return true;
                    }
                    BlockState existing = level.getBlockState(pos.set(x, y, z));
                    return existing.is(Blocks.BEDROCK) || existing.hasBlockEntity();
                },
                (x, y, z, material) -> level.setBlock(pos.set(x, y, z), stateFor(material), 2));
    }

    /**
     * Why this spire must write nothing at all, or {@code null} to build it: reads the spire start chunk's
     * references and the starts they point to ({@link NetherFloorSpireConflicts}). During generation those are
     * always within reach of every spire chunk, so each chunk reaches the same answer. Outside generation (a
     * placement command) a chunk that is not already loaded is never loaded: the spire is then rejected.
     */
    static String coreConflict(LevelReader level, NetherFloorSpireShape spire) {
        int startX = SectionPos.blockToSectionCoord(spire.centerX());
        int startZ = SectionPos.blockToSectionCoord(spire.centerZ());
        if (!level.hasChunk(startX, startZ)) {
            return "the spire's start chunk is not available";
        }
        ChunkAccess startChunk = level.getChunk(startX, startZ, ChunkStatus.STRUCTURE_REFERENCES, false);
        if (startChunk == null) {
            return "the spire's start chunk has no structure references yet";
        }
        List<NetherFloorSpireConflicts.Reference> references = new ArrayList<>();
        for (Map.Entry<Structure, LongSet> entry : startChunk.getAllReferences().entrySet()) {
            Structure structure = entry.getKey();
            if (structure instanceof NetherFloorSpireStructure) {
                continue;
            }
            String name = String.valueOf(level.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(structure));
            for (LongIterator it = entry.getValue().iterator(); it.hasNext(); ) {
                ChunkPos ref = new ChunkPos(it.nextLong());
                List<int[]> boxes = null;
                int distance = Math.max(Math.abs(ref.x - startX), Math.abs(ref.z - startZ));
                if (distance <= NetherFloorSpireConflicts.MAX_READ_START_DISTANCE && level.hasChunk(ref.x, ref.z)) {
                    ChunkAccess refChunk = level.getChunk(ref.x, ref.z, ChunkStatus.STRUCTURE_STARTS, false);
                    if (refChunk != null) {
                        boxes = new ArrayList<>();
                        StructureStart start = refChunk.getStartForStructure(structure);
                        if (start != null && start.isValid()) {
                            for (StructurePiece piece : start.getPieces()) {
                                boxes.add(toArray(piece.getBoundingBox()));
                            }
                        }
                    }
                }
                references.add(new NetherFloorSpireConflicts.Reference(name, ref.x, ref.z, boxes));
            }
        }
        return NetherFloorSpireConflicts.conflict(spire, references);
    }

    private static int[] toArray(BoundingBox box) {
        return new int[] {box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()};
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
