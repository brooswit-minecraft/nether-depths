package io.github.brooswitminecraft.netherdepths;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.QuartPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code /netherdepths cliffs [radius]}: a read-only report on the tall
 * walls below the overlay's seam around the command source, attributing each
 * one to Deep Dark cell preservation, the seam, or direct density
 * thresholding (see {@link NetherFloorCliffDiagnostics}).
 *
 * <p>Read-only and bounded by construction: it only reads chunks that are
 * already fully loaded ({@code ServerChunkCache#getChunkNow}, which returns
 * {@code null} rather than loading or generating anything), never writes a
 * block, and caps the radius at {@link #MAX_RADIUS} chunks. Requires
 * permission level 2.
 */
public final class NetherFloorDiagnosticsCommand {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int DEFAULT_RADIUS = 4;
    static final int MAX_RADIUS = 8;

    private NetherFloorDiagnosticsCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("netherdepths")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("cliffs")
                        .executes(context -> cliffs(context.getSource(), DEFAULT_RADIUS))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
                                .executes(context -> cliffs(context.getSource(), IntegerArgumentType.getInteger(context, "radius"))))));
    }

    static int cliffs(CommandSourceStack source, int radius) {
        ServerLevel level = source.getLevel();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayRegistry.activeFor(level.getChunkSource().getGenerator());
        if (entry == null) {
            source.sendFailure(Component.literal("Nether Depths overlay is not active in this dimension."));
            return 0;
        }
        RandomState randomState = level.getChunkSource().randomState();
        BlockPos origin = BlockPos.containing(source.getPosition());
        int centerX = origin.getX() >> 4;
        int centerZ = origin.getZ() >> 4;
        int firstY = NetherFloorOverlayTerrain.firstOverlayY(level.getMinBuildHeight());

        Map<Long, LevelChunk> chunks = new HashMap<>();
        for (int cx = centerX - radius; cx <= centerX + radius; cx++) {
            for (int cz = centerZ - radius; cz <= centerZ + radius; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk != null) {
                    chunks.put(pack(cx, cz), chunk);
                }
            }
        }
        if (chunks.isEmpty()) {
            source.sendFailure(Component.literal("No loaded chunks within " + radius + " chunks."));
            return 0;
        }

        Map<Long, Integer> seamCache = new HashMap<>();
        NetherFloorCliffDiagnostics.Tally tally = new NetherFloorCliffDiagnostics.Tally();
        long bandCells = 0;
        long deepDarkCells = 0;
        int minSeam = Integer.MAX_VALUE;
        int maxSeam = Integer.MIN_VALUE;

        for (LevelChunk chunk : chunks.values()) {
            int baseX = chunk.getPos().getMinBlockX();
            int baseZ = chunk.getPos().getMinBlockZ();
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    int x = baseX + dx;
                    int z = baseZ + dz;
                    int seam = seamFloor(seamCache, randomState, entry, x, z);
                    minSeam = Math.min(minSeam, seam);
                    maxSeam = Math.max(maxSeam, seam);
                    if ((dx & 3) == 0 && (dz & 3) == 0) {
                        for (int y = firstY - Math.floorMod(firstY, 4); y < seam; y += 4) {
                            bandCells++;
                            if (isDeepDark(chunk, x, y, z)) {
                                deepDarkCells++;
                            }
                        }
                    }
                    scanFace(chunks, seamCache, randomState, entry, tally, chunk, x, z, x + 1, z, 'x', firstY);
                    scanFace(chunks, seamCache, randomState, entry, tally, chunk, x, z, x, z + 1, 'z', firstY);
                }
            }
        }

        List<String> lines = report(tally, chunks.size(), radius, bandCells, deepDarkCells, minSeam, maxSeam);
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line), false);
            LOGGER.info("netherdepths cliffs: {}", line);
        }
        return chunks.size();
    }

    private static void scanFace(
            Map<Long, LevelChunk> chunks, Map<Long, Integer> seamCache, RandomState randomState,
            NetherFloorOverlayRegistry.Entry entry, NetherFloorCliffDiagnostics.Tally tally,
            LevelChunk chunkA, int ax, int az, int bx, int bz, char axis, int firstY) {
        LevelChunk chunkB = chunks.get(pack(bx >> 4, bz >> 4));
        if (chunkB == null) {
            return;
        }
        int seamA = seamFloor(seamCache, randomState, entry, ax, az);
        int seamB = seamFloor(seamCache, randomState, entry, bx, bz);
        int topY = Math.max(seamA, seamB) + NetherFloorCliffDiagnostics.SEAM_PROXIMITY;
        BlockPos.MutableBlockPos posA = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos posB = new BlockPos.MutableBlockPos();
        int runKind = 0;
        int runStart = 0;
        for (int y = firstY; y <= topY + 1; y++) {
            int kind = 0;
            if (y <= topY) {
                boolean solidA = isSolid(chunkA.getBlockState(posA.set(ax, y, az)));
                boolean solidB = isSolid(chunkB.getBlockState(posB.set(bx, y, bz)));
                kind = solidA == solidB ? 0 : (solidA ? 1 : 2);
            }
            if (kind != runKind) {
                if (runKind != 0) {
                    record(tally, chunkA, chunkB, ax, az, bx, bz, axis, runKind, runStart, y - 1, seamA, seamB);
                }
                runKind = kind;
                runStart = y;
            }
        }
    }

    private static void record(
            NetherFloorCliffDiagnostics.Tally tally, LevelChunk chunkA, LevelChunk chunkB,
            int ax, int az, int bx, int bz, char axis, int runKind, int bottomY, int topY, int seamA, int seamB) {
        if (topY - bottomY + 1 < NetherFloorCliffDiagnostics.MIN_WALL_HEIGHT) {
            return;
        }
        // Look at every row: a wall can be partly a preserved Deep Dark face and partly ordinary carve or seam,
        // and each stretch is counted under its own cause.
        boolean solidIsA = runKind == 1;
        int rows = topY - bottomY + 1;
        boolean[] solidDeepDark = new boolean[rows];
        boolean[] airDeepDark = new boolean[rows];
        for (int i = 0; i < rows; i++) {
            boolean deepDarkA = isDeepDark(chunkA, ax, bottomY + i, az);
            boolean deepDarkB = isDeepDark(chunkB, bx, bottomY + i, bz);
            solidDeepDark[i] = solidIsA ? deepDarkA : deepDarkB;
            airDeepDark[i] = solidIsA ? deepDarkB : deepDarkA;
        }
        List<NetherFloorCliffDiagnostics.Segment> segments = NetherFloorCliffDiagnostics.split(
                solidDeepDark, airDeepDark, bottomY, topY, solidIsA ? seamA : seamB, solidIsA ? seamB : seamA);
        boolean aligned = NetherFloorCliffDiagnostics.isQuartAligned(axis == 'x' ? ax : az);
        tally.addSplit(segments, new NetherFloorCliffDiagnostics.Example(ax, az, bottomY, topY, axis), aligned);
    }

    static List<String> report(
            NetherFloorCliffDiagnostics.Tally tally, int chunks, int radius, long bandCells, long deepDarkCells, int minSeam, int maxSeam) {
        List<String> lines = new ArrayList<>();
        lines.add("Scanned " + chunks + " loaded chunks (radius " + radius + "). Seam floor ranges " + minSeam + " to " + maxSeam
                + ". Deep Dark cells below the seam: " + deepDarkCells + " of " + bandCells
                + (bandCells == 0 ? "" : " (" + Math.round(100.0 * deepDarkCells / bandCells) + "%)") + ".");
        for (NetherFloorCliffDiagnostics.Cause cause : NetherFloorCliffDiagnostics.Cause.values()) {
            long walls = tally.walls(cause);
            StringBuilder line = new StringBuilder()
                    .append(cause.name()).append(": ").append(walls).append(" walls, ")
                    .append(tally.faceBlocks(cause)).append(" face blocks");
            if (walls > 0) {
                line.append(", ").append(tally.alignedPercent(cause)).append("% on 4-block cell lines");
                List<NetherFloorCliffDiagnostics.Example> examples = tally.examples(cause);
                line.append(". Tallest:");
                for (NetherFloorCliffDiagnostics.Example example : examples) {
                    line.append(' ').append(example.x()).append(',').append(example.bottomY()).append("..")
                            .append(example.topY()).append(',').append(example.z()).append('(').append(example.axis()).append(')');
                }
            }
            lines.add(line.toString());
        }
        lines.add("Mixed walls (more than one cause; face blocks above are split by cause, the wall goes to the cause with "
                + "the most rows): " + tally.mixedWalls() + " walls, " + tally.mixedFaceBlocks() + " face blocks.");
        return lines;
    }

    private static int seamFloor(
            Map<Long, Integer> cache, RandomState randomState, NetherFloorOverlayRegistry.Entry entry, int x, int z) {
        return cache.computeIfAbsent(pack(x, z),
                key -> (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds())));
    }

    private static boolean isDeepDark(LevelChunk chunk, int x, int y, int z) {
        return chunk.getNoiseBiome(QuartPos.fromBlock(x), QuartPos.fromBlock(y), QuartPos.fromBlock(z)).is(Biomes.DEEP_DARK);
    }

    private static boolean isSolid(BlockState state) {
        return !state.isAir() && state.getFluidState().isEmpty();
    }

    private static long pack(int a, int b) {
        return ((long) a << 32) ^ (b & 0xFFFFFFFFL);
    }
}
