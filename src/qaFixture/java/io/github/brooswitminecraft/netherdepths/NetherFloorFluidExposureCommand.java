package io.github.brooswitminecraft.netherdepths;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.QuartPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code /netherdepths exposedfluids [radius]}: a read-only check for the
 * question "does the overlay carve air next to existing Overworld lava
 * without scheduling a fluid update?"
 *
 * <p>Counts fluid source blocks in the band that have air directly below
 * or beside them (so they would flow if updated), split by lava and water,
 * by where the source sits ({@link NetherFloorFluidExposure.Region}),
 * whether that air is in the overlay's carved region, and whether the
 * source currently has a scheduled fluid tick. An Overworld source facing
 * overlay air with no tick is the frozen-lava case.
 *
 * <p>Reads only chunks that are already loaded ({@code getChunkNow}) and
 * writes nothing. Requires permission level 2; radius 0 to 8 chunks.
 */
@EventBusSubscriber(modid = NetherDepthsMod.MODID)
public final class NetherFloorFluidExposureCommand {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int DEFAULT_RADIUS = 4;
    static final int MAX_RADIUS = 8;
    private static final Direction[] OPEN_FACES = {
            Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};
    private static final int KEEP_EXAMPLES = 3;

    private NetherFloorFluidExposureCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("netherdepths")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("exposedfluids")
                        .executes(context -> run(context.getSource(), DEFAULT_RADIUS))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
                                .executes(context -> run(context.getSource(), IntegerArgumentType.getInteger(context, "radius"))))));
    }

    private static final class Counts {
        long facingOverlayNoTick;
        long facingOverlayTicked;
        long otherAirNoTick;
        final List<BlockPos> examples = new ArrayList<>();
    }

    static int run(CommandSourceStack source, int radius) {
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
        int topY = (int) Math.ceil(entry.bounds().upperY()) + 1;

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
        Map<String, Counts> table = new java.util.LinkedHashMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        BlockPos.MutableBlockPos airPos = new BlockPos.MutableBlockPos();

        for (LevelChunk chunk : chunks.values()) {
            int baseX = chunk.getPos().getMinBlockX();
            int baseZ = chunk.getPos().getMinBlockZ();
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    int x = baseX + dx;
                    int z = baseZ + dz;
                    int seamFloor = seamFloor(seamCache, randomState, entry, x, z);
                    for (int y = firstY; y <= topY; y++) {
                        FluidState fluid = chunk.getFluidState(pos.set(x, y, z));
                        if (fluid.isEmpty() || !fluid.isSource()) {
                            continue;
                        }
                        boolean facesAir = false;
                        boolean facesOverlayAir = false;
                        for (Direction face : OPEN_FACES) {
                            airPos.setWithOffset(pos, face);
                            LevelChunk airChunk = chunks.get(pack(airPos.getX() >> 4, airPos.getZ() >> 4));
                            if (airChunk == null || !airChunk.getBlockState(airPos).isAir()) {
                                continue;
                            }
                            facesAir = true;
                            int airSeam = seamFloor(seamCache, randomState, entry, airPos.getX(), airPos.getZ());
                            if (NetherFloorFluidExposure.isOverlayCarvedRegion(
                                    airPos.getY(), firstY, airSeam, isDeepDark(airChunk, airPos))) {
                                facesOverlayAir = true;
                                break;
                            }
                        }
                        if (!facesAir) {
                            continue;
                        }
                        NetherFloorFluidExposure.Region region =
                                NetherFloorFluidExposure.region(y, seamFloor, isDeepDark(chunk, pos));
                        String kind = fluid.is(FluidTags.LAVA) ? "lava" : fluid.is(FluidTags.WATER) ? "water" : "other";
                        Counts counts = table.computeIfAbsent(kind + " " + region.name(), key -> new Counts());
                        boolean ticked = chunk.getFluidTicks().hasScheduledTick(pos, fluid.getType());
                        if (!facesOverlayAir) {
                            if (!ticked) {
                                counts.otherAirNoTick++;
                            }
                        } else if (ticked) {
                            counts.facingOverlayTicked++;
                        } else {
                            counts.facingOverlayNoTick++;
                            if (counts.examples.size() < KEEP_EXAMPLES) {
                                counts.examples.add(pos.immutable());
                            }
                        }
                    }
                }
            }
        }

        List<String> lines = new ArrayList<>();
        lines.add("Scanned " + chunks.size() + " loaded chunks (radius " + radius + ") from Y " + firstY + " to " + topY
                + ". Counting fluid source blocks with air below or beside them.");
        if (table.isEmpty()) {
            lines.add("No exposed fluid sources found.");
        }
        for (Map.Entry<String, Counts> row : table.entrySet()) {
            Counts counts = row.getValue();
            StringBuilder line = new StringBuilder(row.getKey()).append(": facing overlay air with no fluid update ")
                    .append(counts.facingOverlayNoTick).append(", facing overlay air with an update pending ")
                    .append(counts.facingOverlayTicked).append(", facing other air with no update ")
                    .append(counts.otherAirNoTick);
            if (!counts.examples.isEmpty()) {
                line.append(". Examples:");
                for (BlockPos example : counts.examples) {
                    line.append(' ').append(example.getX()).append(',').append(example.getY()).append(',').append(example.getZ());
                }
            }
            lines.add(line.toString());
        }
        for (String line : lines) {
            source.sendSuccess(() -> Component.literal(line), false);
            LOGGER.info("netherdepths exposedfluids: {}", line);
        }
        return chunks.size();
    }

    private static int seamFloor(
            Map<Long, Integer> cache, RandomState randomState, NetherFloorOverlayRegistry.Entry entry, int x, int z) {
        return cache.computeIfAbsent(pack(x, z),
                key -> (int) Math.floor(NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds())));
    }

    private static boolean isDeepDark(LevelChunk chunk, BlockPos pos) {
        return NetherFloorOverlayTerrain.shouldPreserveOriginal(chunk.getNoiseBiome(
                QuartPos.fromBlock(pos.getX()), QuartPos.fromBlock(pos.getY()), QuartPos.fromBlock(pos.getZ())));
    }

    private static long pack(int a, int b) {
        return ((long) a << 32) ^ (b & 0xFFFFFFFFL);
    }
}
