package io.github.brooswitminecraft.netherdepths;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.MobSpawnSettings;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * {@code /netherdepths fortress [radius]}: read-only proof of the overlay fortress in the loaded chunks
 * around the player.
 *
 * <p>First says whether the overlay fortress can start in this dimension at all (the control: it never can
 * where the overlay is off, in the real Nether or in the preset's world), then for every overlay fortress
 * whose start chunk is loaded within the radius:
 * <ul>
 *   <li>its pieces by type, and whether it has the castle wart garden and the blaze throne;</li>
 *   <li>the fit, checked again against the live seam and biome source: how many pieces sit fully inside
 *       the carved band over their whole footprint, and how many keep clear of Deep Dark;</li>
 *   <li>what is actually in its pieces in the loaded chunks: nether brick blocks, nether wart, soul sand,
 *       fortress loot chests, and spawners with the mob each spawns;</li>
 *   <li>whether the natural monster spawn list inside the start piece is the fortress list with blazes;</li>
 *   <li>its portal frame: where it is (landing or crossing alcove), lit or not, and the frame, pocket, Y limit and
 *       portal registration checks of {@code /netherdepths portalframe}.</li>
 * </ul>
 * Then the start attempts since the server started. Reads only chunks that are already loaded
 * ({@code getChunkNow}), loads nothing and writes nothing. Requires permission level 2; radius 0 to 12.
 */
@EventBusSubscriber(modid = NetherDepthsMod.MODID)
public final class NetherFloorOverlayFortressCommand {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int DEFAULT_RADIUS = 8;
    static final int MAX_RADIUS = 12;

    private NetherFloorOverlayFortressCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("netherdepths")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("fortress")
                        .executes(context -> run(context.getSource(), DEFAULT_RADIUS))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
                                .executes(context -> run(context.getSource(), IntegerArgumentType.getInteger(context, "radius"))))));
    }

    static int run(CommandSourceStack source, int radius) {
        ServerLevel level = source.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        Structure structure = level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                .get(NetherFloorOverlayFortressStructure.KEY);
        List<String> lines = new ArrayList<>();
        lines.add("Overlay fortress in " + level.dimension().location() + ": "
                + (entry == null
                        ? "cannot start here (the overlay is not active in this dimension)."
                        : NetherFloorOverlayConfig.fortress()
                                ? "can start here."
                                : "turned off by netherFloorOverlayFortress."));
        if (structure == null) {
            lines.add("The structure netherdepths:nether_floor_overlay_fortress is not registered.");
            return send(source, lines, 0);
        }

        BlockPos origin = BlockPos.containing(source.getPosition());
        int centerX = origin.getX() >> 4;
        int centerZ = origin.getZ() >> 4;
        LongSet startChunks = new LongOpenHashSet();
        int scanned = 0;
        for (int cx = centerX - radius; cx <= centerX + radius; cx++) {
            for (int cz = centerZ - radius; cz <= centerZ + radius; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                scanned++;
                LongSet references = chunk.getAllReferences().get(structure);
                if (references != null) {
                    startChunks.addAll(references);
                }
            }
        }
        lines.add("Loaded chunks scanned within " + radius + " chunks: " + scanned
                + "; overlay fortresses referenced: " + startChunks.size() + ".");

        int reported = 0;
        int notLoaded = 0;
        for (long packed : startChunks) {
            ChunkPos startPos = new ChunkPos(packed);
            LevelChunk startChunk = level.getChunkSource().getChunkNow(startPos.x, startPos.z);
            StructureStart start = startChunk == null ? null : startChunk.getStartForStructure(structure);
            if (start == null || !start.isValid()) {
                notLoaded++;
                continue;
            }
            reported++;
            report(level, entry, start, lines);
        }
        if (notLoaded > 0) {
            lines.add(notLoaded + " referenced fortress start chunk(s) not loaded; stand nearer to check them.");
        }
        lines.add("Start attempts since the server started: " + NetherFloorOverlayFortressStructure.startCounts() + ".");
        return send(source, lines, reported);
    }

    private static void report(ServerLevel level, NetherFloorOverlayRegistry.Entry entry, StructureStart start, List<String> lines) {
        List<StructurePiece> pieces = new ArrayList<>();
        List<NetherFloorOverlayPortalFramePiece> frames = new ArrayList<>();
        for (StructurePiece piece : start.getPieces()) {
            if (piece instanceof NetherFloorOverlayPortalFramePiece frame) {
                frames.add(frame);
            } else {
                pieces.add(piece);
            }
        }
        BoundingBox whole = start.getBoundingBox();
        lines.add("Fortress at chunk " + start.getChunkPos() + ": " + pieces.size() + " pieces (plus " + frames.size()
                + " portal frame), y "
                + whole.minY() + ".." + whole.maxY() + ", x " + whole.minX() + ".." + whole.maxX()
                + ", z " + whole.minZ() + ".." + whole.maxZ() + ".");

        Map<String, Integer> types = new TreeMap<>();
        for (StructurePiece piece : pieces) {
            types.merge(piece.getClass().getSimpleName(), 1, Integer::sum);
        }
        lines.add("  Pieces: " + types + ".");
        lines.add("  Castle wart garden piece: " + types.getOrDefault("CastleStalkRoom", 0)
                + "; blaze throne piece: " + types.getOrDefault("MonsterThrone", 0) + ".");

        if (entry != null) {
            RandomState randomState = level.getChunkSource().randomState();
            int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(level.getMinBuildHeight());
            List<NetherFloorOverlayFortressFit.Box> boxes = NetherFloorOverlayFortressStructure.boxesOf(pieces);
            NetherFloorOverlayFortressFit.CarveTops tops = NetherFloorOverlayFortressFit.CarveTops.over(boxes,
                    (x, z) -> NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()));
            var biomeSource = level.getChunkSource().getGenerator().getBiomeSource();
            var sampler = randomState.sampler();
            int inside = 0;
            int clear = 0;
            for (NetherFloorOverlayFortressFit.Box box : boxes) {
                if (NetherFloorOverlayFortressFit.pieceInsideBand(box, tops, firstCarvedY)) {
                    inside++;
                }
                if (NetherFloorOverlayFortressFit.pieceAvoidsDeepDark(box, firstCarvedY,
                        NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS,
                        (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler)))) {
                    clear++;
                }
            }
            lines.add("  Fit: " + inside + "/" + boxes.size() + " pieces inside the carved band over their whole footprint; "
                    + clear + "/" + boxes.size() + " clear of Deep Dark.");
        }

        long bricks = 0;
        long wart = 0;
        long soulSand = 0;
        long lootChests = 0;
        long chests = 0;
        long notLoadedPieces = 0;
        Map<String, Integer> spawners = new TreeMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (StructurePiece piece : pieces) {
            BoundingBox box = piece.getBoundingBox();
            for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
                for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) {
                        notLoadedPieces++;
                        continue;
                    }
                    int x0 = Math.max(box.minX(), cx << 4);
                    int x1 = Math.min(box.maxX(), (cx << 4) + 15);
                    int z0 = Math.max(box.minZ(), cz << 4);
                    int z1 = Math.min(box.maxZ(), (cz << 4) + 15);
                    for (int x = x0; x <= x1; x++) {
                        for (int z = z0; z <= z1; z++) {
                            for (int y = box.minY(); y <= box.maxY(); y++) {
                                BlockState state = chunk.getBlockState(pos.set(x, y, z));
                                if (state.is(Blocks.NETHER_BRICKS) || state.is(Blocks.NETHER_BRICK_FENCE)
                                        || state.is(Blocks.NETHER_BRICK_STAIRS)) {
                                    bricks++;
                                } else if (state.is(Blocks.NETHER_WART)) {
                                    wart++;
                                } else if (state.is(Blocks.SOUL_SAND)) {
                                    soulSand++;
                                } else if (state.is(Blocks.SPAWNER) || state.is(Blocks.CHEST)) {
                                    BlockEntity blockEntity = chunk.getBlockEntity(pos);
                                    if (blockEntity instanceof SpawnerBlockEntity spawner) {
                                        spawners.merge(spawnerMob(level, spawner), 1, Integer::sum);
                                    } else if (blockEntity instanceof ChestBlockEntity chest) {
                                        chests++;
                                        if (chest.getLootTable() != null
                                                && chest.getLootTable().location().getPath().equals("chests/nether_bridge")) {
                                            lootChests++;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        lines.add("  In loaded chunks: nether brick blocks " + bricks + ", nether wart " + wart + ", soul sand " + soulSand
                + ", chests " + chests + " (" + lootChests + " still holding unrolled fortress loot, which can include nether wart)"
                + ", spawners " + (spawners.isEmpty() ? "none" : spawners.toString())
                + (notLoadedPieces > 0 ? "; " + notLoadedPieces + " piece/chunk overlaps not loaded" : "") + ".");

        BoundingBox first = pieces.get(0).getBoundingBox();
        BlockPos inStart = new BlockPos(first.getCenter().getX(), first.minY() + 3, first.getCenter().getZ());
        if (level.getChunkSource().getChunkNow(inStart.getX() >> 4, inStart.getZ() >> 4) != null) {
            boolean blazes = false;
            for (MobSpawnSettings.SpawnerData data : level.getChunkSource().getGenerator()
                    .getMobsAt(level.getBiome(inStart), level.structureManager(), MobCategory.MONSTER, inStart).unwrap()) {
                if (data.type == EntityType.BLAZE) {
                    blazes = true;
                }
            }
            lines.add("  Natural monster spawns inside the start piece at " + inStart.toShortString() + ": "
                    + (blazes ? "fortress list, blazes included." : "no blazes in the list."));
        }
        lines.add("  Portal frames: " + frames.size() + (frames.isEmpty()
                ? " (generated before fortress frames, or with netherFloorOverlayFortressPortal off)." : "."));
        for (NetherFloorOverlayPortalFramePiece frame : frames) {
            NetherFloorOverlayPortalFrameCommand.report(level, entry, frame, lines);
        }
    }

    private static String spawnerMob(ServerLevel level, SpawnerBlockEntity spawner) {
        CompoundTag tag = spawner.saveWithoutMetadata(level.registryAccess());
        String id = tag.getCompound("SpawnData").getCompound("entity").getString("id");
        return id.isEmpty() ? "unknown" : id;
    }

    private static int send(CommandSourceStack source, List<String> lines, int result) {
        for (String line : lines) {
            LOGGER.info("netherdepths fortress: {}", line);
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return result;
    }
}
