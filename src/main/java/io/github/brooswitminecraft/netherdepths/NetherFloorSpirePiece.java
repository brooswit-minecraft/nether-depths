package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pieces.StructurePieceSerializationContext;

/**
 * One piece of a Nether Spire ({@link NetherFloorSpireStructure}): a vertical segment of the shell (its box is
 * the segment's rows and the widest of them), the tower's entrance corridor or one of its side dungeons (or a
 * branch saved by an earlier build). It places exactly the blocks
 * {@link NetherFloorSpireShape} gives for the columns of the chunk being decorated, air included for the tower's
 * hollow, and only the blocks its own box is the first box to hold ({@link NetherFloorSpireShape#owner}),
 * so a spire across several chunks is built piece by piece as each chunk generates, from the same numbers,
 * without loading or reading a neighbour, and no block is written twice.
 *
 * <p>Writes are skipped where they would disturb something already there:
 * <ul>
 *   <li>inside any piece box of another structure that references this chunk (villages, mineshafts,
 *       strongholds, trial chambers, the overlay fortress, ...), so the spire never cuts into them, whichever
 *       of the two is placed first;</li>
 *   <li>in a quart cell whose biome is Deep Dark (the site check already rejects spires near Deep Dark; this
 *       is the backstop);</li>
 *   <li>on bedrock, and on any block with a block entity outside the protected boxes (inside them, where the
 *       route runs, a block entity a feature left there, such as a monster room's chest, is replaced so it
 *       cannot block the route; another structure there rejects the whole spire instead);</li>
 *   <li>for a side dungeon outside the tower, in natural air (no block goes in, so a cave, the band or the open
 *       Overworld it meets stays an opening); a natural fluid where the dungeon wants air is sealed with
 *       blackstone instead of opened ({@link NetherFloorSpireConflicts#dungeonWrite}).</li>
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
    /** The tower's layout, or {@code null} for a piece saved before the tower existed (the solid spire). */
    private final NetherFloorSpireShape.Tower tower;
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
        this.tower = shape.tower();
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
        this.tower = tag.contains("Tower") ? NetherFloorSpireShape.Tower.fromArray(tag.getIntArray("Tower")) : null;
    }

    @Override
    protected void addAdditionalSaveData(StructurePieceSerializationContext context, CompoundTag tag) {
        tag.putInt("SpireX", centerX);
        tag.putInt("SpireZ", centerZ);
        tag.putInt("RootY", rootY);
        tag.putInt("SurfaceY", surfaceY);
        tag.putInt("TopY", topY);
        tag.putLong("ShapeSeed", seed);
        if (tower != null) {
            tag.putIntArray("Tower", tower.toArray());
        }
    }

    /** The whole spire this piece belongs to. */
    public NetherFloorSpireShape shape() {
        if (shape == null) {
            shape = tower == null
                    ? new NetherFloorSpireShape(centerX, centerZ, rootY, surfaceY, topY, seed)
                    : NetherFloorSpireShape.tower(centerX, centerZ, rootY, surfaceY, topY, seed, tower);
        }
        return shape;
    }

    /** This piece's index among the spire's piece boxes, or {@code -1} when it matches none. */
    int ownIndex(List<int[]> boxes) {
        BoundingBox box = getBoundingBox();
        for (int i = 0; i < boxes.size(); i++) {
            int[] b = boxes.get(i);
            if (b[0] == box.minX() && b[1] == box.minY() && b[2] == box.minZ() && b[3] == box.maxX() && b[4] == box.maxY()
                    && b[5] == box.maxZ()) {
                return i;
            }
        }
        return -1;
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
        NetherFloorSpireConflicts.Decision decision = coreDecision(level, shape());
        if (decision.conflict() != null) {
            NetherFloorSpireStructure.countCoreConflict();
            return;
        }
        // Only the dungeons every spire chunk can check are built (the same ones whichever chunk asks); a piece of a
        // dungeon left out is no longer among the boxes, so it writes nothing, and the tower keeps no doorway to it.
        NetherFloorSpireShape spire = decision.shape();
        List<int[]> others = new ArrayList<>();
        for (BoundingBox other : otherStructureBoxes(structureManager, chunkPos, new BoundingBox(x0, y0, z0, x1, y1, z1))) {
            others.add(toArray(other));
        }
        List<int[]> boxes = spire.pieceBoxes();
        int owner = ownIndex(boxes);
        if (owner < 0) {
            return;
        }
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        NetherFloorSpireConflicts.plan(spire, null, boxes, owner, x0, y0, z0, x1, y1, z1, others,
                (x, y, z) -> {
                    if (NetherFloorOverlayBiomes.isDeepDark(level.getNoiseBiome(
                            QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)))) {
                        return true;
                    }
                    BlockState existing = level.getBlockState(pos.set(x, y, z));
                    return existing.is(Blocks.BEDROCK) || (existing.hasBlockEntity() && !spire.isProtected(x, y, z));
                },
                (x, y, z) -> natural(level.getBlockState(pos.set(x, y, z))),
                (x, y, z, material) -> level.setBlock(pos.set(x, y, z), stateFor(material), 2));
    }

    /**
     * What a block in the world is to a side dungeon: open air (air, or a non-fluid block a player walks through,
     * such as a plant or a snow layer), a fluid, or solid terrain.
     */
    static NetherFloorSpireConflicts.Natural natural(BlockState state) {
        if (!state.getFluidState().isEmpty()) {
            return NetherFloorSpireConflicts.Natural.FLUID;
        }
        if (state.isAir() || state.canBeReplaced()) {
            return NetherFloorSpireConflicts.Natural.OPEN;
        }
        return NetherFloorSpireConflicts.Natural.SOLID;
    }

    /**
     * Why this spire must write nothing at all, or {@code null} to build it: reads the references held by every
     * chunk a protected box overlaps (the start chunk and, for the tower's corridors, chunks next to it) and the
     * starts they point to ({@link NetherFloorSpireConflicts}). During generation those are always within reach
     * of every spire chunk, so each chunk reaches the same answer. Outside generation (a placement command) a
     * chunk that is not already loaded is never loaded: the spire is then rejected.
     */
    static String coreConflict(LevelReader level, NetherFloorSpireShape spire) {
        return coreDecision(level, spire).conflict();
    }

    /**
     * {@link #coreConflict} and the spire as built: the side dungeons left out where some chunk of theirs could not
     * read every start that is read ({@link NetherFloorSpireConflicts#readableDungeons}).
     */
    static NetherFloorSpireConflicts.Decision coreDecision(LevelReader level, NetherFloorSpireShape spire) {
        int startX = SectionPos.blockToSectionCoord(spire.centerX());
        int startZ = SectionPos.blockToSectionCoord(spire.centerZ());
        List<NetherFloorSpireConflicts.Reference> references = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int readLimit = NetherFloorSpireConflicts.maxReadStartDistance(spire);
        for (int[] chunkXZ : NetherFloorSpireConflicts.referenceChunks(spire)) {
            if (!level.hasChunk(chunkXZ[0], chunkXZ[1])) {
                return rejected(spire, "chunk " + chunkXZ[0] + ", " + chunkXZ[1] + " under the spire's core or route is not available");
            }
            // Asked at STRUCTURE_STARTS, the status a world-gen region serves up to eight chunks out, since a
            // corridor chunk can be two chunks from the chunk decorating; the references are complete all the
            // same (the start chunk next to it is carved, so this chunk got past its references step before the
            // start chunk's noise), and the status check below says so outside generation too.
            ChunkAccess chunk = level.getChunk(chunkXZ[0], chunkXZ[1], ChunkStatus.STRUCTURE_STARTS, false);
            if (chunk == null || !chunk.getPersistedStatus().isOrAfter(ChunkStatus.STRUCTURE_REFERENCES)) {
                return rejected(spire, "chunk " + chunkXZ[0] + ", " + chunkXZ[1] + " under the spire's core or route has no structure references yet");
            }
            for (Map.Entry<Structure, LongSet> entry : chunk.getAllReferences().entrySet()) {
                Structure structure = entry.getKey();
                if (structure instanceof NetherFloorSpireStructure) {
                    continue;
                }
                String name = String.valueOf(level.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(structure));
                for (LongIterator it = entry.getValue().iterator(); it.hasNext(); ) {
                    ChunkPos ref = new ChunkPos(it.nextLong());
                    if (!seen.add(name + "@" + ref.x + "," + ref.z)) {
                        continue;
                    }
                    List<int[]> boxes = null;
                    int distance = Math.max(Math.abs(ref.x - startX), Math.abs(ref.z - startZ));
                    if (distance <= readLimit && level.hasChunk(ref.x, ref.z)) {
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
        }
        return NetherFloorSpireConflicts.decide(spire, references);
    }

    /**
     * The spire as decoration must leave it ({@link NetherFloorSpireConflicts#reserves}): the spire as built when this
     * level reads everything {@link #coreDecision} reads, {@code null} when it then finds the spire is not built, and
     * the whole spire, every side dungeon included, when this level cannot read all of it (a chunk next to the spire's
     * chunks can be too far from a start on its far side), so a feature from there never writes into a block the
     * spire may build.
     */
    static NetherFloorSpireShape reserved(LevelReader level, NetherFloorSpireShape spire) {
        if (!decisionReadable(level, spire)) {
            return spire;
        }
        NetherFloorSpireConflicts.Decision decision = coreDecision(level, spire);
        return decision.conflict() == null ? decision.shape() : null;
    }

    /** Whether {@link #coreDecision} can read every chunk and every start it reads, from {@code level}. */
    private static boolean decisionReadable(LevelReader level, NetherFloorSpireShape spire) {
        int startX = SectionPos.blockToSectionCoord(spire.centerX());
        int startZ = SectionPos.blockToSectionCoord(spire.centerZ());
        int readLimit = NetherFloorSpireConflicts.maxReadStartDistance(spire);
        for (int[] chunkXZ : NetherFloorSpireConflicts.referenceChunks(spire)) {
            if (!level.hasChunk(chunkXZ[0], chunkXZ[1])) {
                return false;
            }
            ChunkAccess chunk = level.getChunk(chunkXZ[0], chunkXZ[1], ChunkStatus.STRUCTURE_STARTS, false);
            if (chunk == null || !chunk.getPersistedStatus().isOrAfter(ChunkStatus.STRUCTURE_REFERENCES)) {
                return false;
            }
            for (Map.Entry<Structure, LongSet> entry : chunk.getAllReferences().entrySet()) {
                if (entry.getKey() instanceof NetherFloorSpireStructure) {
                    continue;
                }
                for (LongIterator it = entry.getValue().iterator(); it.hasNext(); ) {
                    ChunkPos ref = new ChunkPos(it.nextLong());
                    if (Math.max(Math.abs(ref.x - startX), Math.abs(ref.z - startZ)) <= readLimit
                            && (!level.hasChunk(ref.x, ref.z) || level.getChunk(ref.x, ref.z, ChunkStatus.STRUCTURE_STARTS, false) == null)) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    private static NetherFloorSpireConflicts.Decision rejected(NetherFloorSpireShape spire, String why) {
        return new NetherFloorSpireConflicts.Decision(why, spire);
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
            case AIR -> Blocks.AIR.defaultBlockState();
            case STAIRS_NORTH -> stairs(Direction.NORTH);
            case STAIRS_EAST -> stairs(Direction.EAST);
            case STAIRS_SOUTH -> stairs(Direction.SOUTH);
            case STAIRS_WEST -> stairs(Direction.WEST);
        };
    }

    private static BlockState stairs(Direction facing) {
        return Blocks.POLISHED_BLACKSTONE_BRICK_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, facing)
                .setValue(StairBlock.HALF, Half.BOTTOM)
                .setValue(StairBlock.SHAPE, StairsShape.STRAIGHT);
    }
}
