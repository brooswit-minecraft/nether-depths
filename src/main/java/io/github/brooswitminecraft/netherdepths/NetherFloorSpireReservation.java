package io.github.brooswitminecraft.netherdepths;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;

/**
 * Keeps a chunk's decoration out of every Nether Spire near it. While the overlay decorates a chunk
 * ({@code ChunkGeneratorDecorationGuardMixin}), the features and the overlay's own late passes get a level that
 * refuses a {@code setBlock} into a block a spire draws ({@link NetherFloorSpireConflicts#reserves}), whether that
 * spire's chunk is already built or not. Without it a feature from the chunk next door (an amethyst geode is the
 * case found live) could carve its cavity through a side dungeon's floor after the dungeon was built, or leave a
 * cavity there first that the dungeon then took for natural air, so one room of a kept dungeon was cut off.
 *
 * <p>The same guard also refuses glowstone at or above the seam ({@link NetherFloorGlowstoneHandler}), so a
 * feature's call passes one wrapper on its way to the level and not two.
 *
 * <p>Structure starts placing their pieces get a level with the glowstone rule only ({@link #unwrapped}), so the
 * spire itself and every other structure write exactly as before. Spires are found from the references of the chunk each write lands
 * in, read once per chunk and once per spire for the whole decoration.
 */
public final class NetherFloorSpireReservation {

    private NetherFloorSpireReservation() {
    }

    /** {@code level}, refusing writes into Nether Spire blocks and glowstone at or above the seam of {@code bounds}. */
    public static WorldGenLevel reserving(WorldGenLevel level, NetherFloorOverworldPreset.Bounds bounds) {
        return (WorldGenLevel) Proxy.newProxyInstance(WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class},
                new Guard(level, bounds));
    }

    /**
     * What structures write to: the level {@link #reserving} wrapped, under the glowstone rule alone, or
     * {@code level} itself when it is not such a wrapper.
     */
    public static WorldGenLevel unwrapped(WorldGenLevel level) {
        if (Proxy.isProxyClass(level.getClass()) && Proxy.getInvocationHandler(level) instanceof Guard guard) {
            return guard.glowstoneGuarded;
        }
        return level;
    }

    private static final class Guard implements InvocationHandler {
        private final WorldGenLevel level;
        private final NetherFloorOverworldPreset.Bounds bounds;
        private final WorldGenLevel glowstoneGuarded;
        /** Spires (as decoration leaves them) referenced by each chunk a write landed in, by chunk. */
        private final Map<Long, List<Reserved>> byChunk = new HashMap<>();
        /** Each spire start read, by its start chunk. */
        private final Map<Long, Optional<Reserved>> byStart = new HashMap<>();

        Guard(WorldGenLevel level, NetherFloorOverworldPreset.Bounds bounds) {
            this.level = level;
            this.bounds = bounds;
            this.glowstoneGuarded = NetherFloorGlowstoneHandler.seamGuardedLevel(level, bounds);
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            if ("setBlock".equals(method.getName()) && args != null && args.length > 0 && args[0] instanceof BlockPos pos
                    && (reserved(pos) || NetherFloorGlowstoneHandler.rejectsWrite(level, bounds, args))) {
                return false;
            }
            return NetherFloorLevelCalls.forward(level, method, args);
        }

        private boolean reserved(BlockPos pos) {
            int cx = SectionPos.blockToSectionCoord(pos.getX());
            int cz = SectionPos.blockToSectionCoord(pos.getZ());
            List<Reserved> spires = byChunk.get(ChunkPos.asLong(cx, cz));
            if (spires == null) {
                spires = spiresReferencedBy(cx, cz);
                byChunk.put(ChunkPos.asLong(cx, cz), spires);
            }
            for (Reserved spire : spires) {
                if (spire.holds(pos.getX(), pos.getY(), pos.getZ())) {
                    return true;
                }
            }
            return false;
        }

        private List<Reserved> spiresReferencedBy(int cx, int cz) {
            if (!level.hasChunk(cx, cz)) {
                return List.of();
            }
            ChunkAccess chunk = level.getChunk(cx, cz, ChunkStatus.STRUCTURE_STARTS, false);
            if (chunk == null) {
                return List.of();
            }
            List<Reserved> spires = new ArrayList<>();
            for (Map.Entry<Structure, LongSet> entry : chunk.getAllReferences().entrySet()) {
                if (!(entry.getKey() instanceof NetherFloorSpireStructure)) {
                    continue;
                }
                for (LongIterator it = entry.getValue().iterator(); it.hasNext(); ) {
                    long start = it.nextLong();
                    Optional<Reserved> spire = byStart.get(start);
                    if (spire == null) {
                        spire = read(entry.getKey(), new ChunkPos(start));
                        byStart.put(start, spire);
                    }
                    spire.ifPresent(spires::add);
                }
            }
            return spires;
        }

        private Optional<Reserved> read(Structure structure, ChunkPos startChunk) {
            if (!level.hasChunk(startChunk.x, startChunk.z)) {
                return Optional.empty();
            }
            ChunkAccess chunk = level.getChunk(startChunk.x, startChunk.z, ChunkStatus.STRUCTURE_STARTS, false);
            StructureStart start = chunk == null ? null : chunk.getStartForStructure(structure);
            if (start == null || !start.isValid() || start.getPieces().isEmpty()
                    || !(start.getPieces().get(0) instanceof NetherFloorSpirePiece piece)) {
                return Optional.empty();
            }
            NetherFloorSpireShape shape = NetherFloorSpirePiece.reserved(level, piece.shape());
            return shape == null ? Optional.empty() : Optional.of(new Reserved(shape));
        }
    }

    /** A spire as decoration leaves it, with the box around all its pieces for a quick miss. */
    private static final class Reserved {
        private final NetherFloorSpireShape shape;
        private final int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE,
                Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};

        Reserved(NetherFloorSpireShape shape) {
            this.shape = shape;
            for (int[] b : shape.pieceBoxes()) {
                for (int i = 0; i < 3; i++) {
                    box[i] = Math.min(box[i], b[i]);
                    box[i + 3] = Math.max(box[i + 3], b[i + 3]);
                }
            }
        }

        boolean holds(int x, int y, int z) {
            return x >= box[0] && x <= box[3] && y >= box[1] && y <= box[4] && z >= box[2] && z <= box[5]
                    && NetherFloorSpireConflicts.reserves(shape, x, y, z);
        }
    }
}
