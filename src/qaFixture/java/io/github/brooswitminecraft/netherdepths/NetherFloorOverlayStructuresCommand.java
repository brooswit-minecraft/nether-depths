package io.github.brooswitminecraft.netherdepths;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

/**
 * {@code /netherdepths structures [radius]}: read-only proof of the overlay's bastion remnants, Nether fossils
 * and Nether ruined portals in the loaded chunks around the player (the overlay fortress keeps its own
 * {@code /netherdepths fortress}).
 *
 * <p>For each structure type it first says whether it can start in this dimension at all (the control: never
 * where the overlay is off, in the real Nether or in the preset's world, or when its config switch is off),
 * then for every start whose chunk is loaded within the radius: where it is, its fit checked again against the
 * live seam and biome source, and the blocks that identify it in the loaded chunks:
 * <ul>
 *   <li>bastion remnant: blackstone family blocks, gilded blackstone, and chests still holding bastion loot;</li>
 *   <li>Nether fossil: bone blocks;</li>
 *   <li>ruined portal: obsidian, crying obsidian, magma and netherrack (the band's own netherrack counts too),
 *       and chests still holding ruined portal loot.</li>
 * </ul>
 * Then the start attempts since the server started. Reads only chunks that are already loaded
 * ({@code getChunkNow}), loads nothing and writes nothing. Requires permission level 2; radius 0 to 12.
 */
@EventBusSubscriber(modid = NetherDepthsMod.MODID)
public final class NetherFloorOverlayStructuresCommand {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int DEFAULT_RADIUS = 8;
    static final int MAX_RADIUS = 12;

    private NetherFloorOverlayStructuresCommand() {
    }

    /** What the check knows about one overlay structure type. */
    private enum Kind {
        BASTION_REMNANT("bastion remnant", NetherFloorOverlayBastionRemnantStructure.KEY, "netherFloorOverlayBastionRemnant",
                NetherFloorOverlayConfig::bastionRemnant, NetherFloorOverlayBastionRemnantStructure::startCounts),
        NETHER_FOSSIL("Nether fossil", NetherFloorOverlayNetherFossilStructure.KEY, "netherFloorOverlayNetherFossil",
                NetherFloorOverlayConfig::netherFossil, NetherFloorOverlayNetherFossilStructure::startCounts),
        RUINED_PORTAL("Nether ruined portal", NetherFloorOverlayRuinedPortalStructure.KEY, "netherFloorOverlayRuinedPortal",
                NetherFloorOverlayConfig::ruinedPortal, NetherFloorOverlayRuinedPortalStructure::startCounts);

        final String label;
        final ResourceKey<Structure> key;
        final String configKey;
        final BooleanSupplier enabled;
        final Supplier<String> counts;

        Kind(String label, ResourceKey<Structure> key, String configKey, BooleanSupplier enabled, Supplier<String> counts) {
            this.label = label;
            this.key = key;
            this.configKey = configKey;
            this.enabled = enabled;
            this.counts = counts;
        }
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("netherdepths")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("structures")
                        .executes(context -> run(context.getSource(), DEFAULT_RADIUS))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
                                .executes(context -> run(context.getSource(), IntegerArgumentType.getInteger(context, "radius"))))));
    }

    static int run(CommandSourceStack source, int radius) {
        ServerLevel level = source.getLevel();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(level.getChunkSource().getGenerator());
        List<String> lines = new ArrayList<>();
        BlockPos origin = BlockPos.containing(source.getPosition());
        int reported = 0;
        for (Kind kind : Kind.values()) {
            lines.add("Overlay " + kind.label + " in " + level.dimension().location() + ": "
                    + (entry == null
                            ? "cannot start here (the overlay is not active in this dimension)."
                            : kind.enabled.getAsBoolean() ? "can start here." : "turned off by " + kind.configKey + "."));
            Structure structure = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(kind.key);
            if (structure == null) {
                lines.add("  The structure " + kind.key.location() + " is not registered.");
                continue;
            }
            LongSet startChunks = new LongOpenHashSet();
            int scanned = 0;
            for (int cx = (origin.getX() >> 4) - radius; cx <= (origin.getX() >> 4) + radius; cx++) {
                for (int cz = (origin.getZ() >> 4) - radius; cz <= (origin.getZ() >> 4) + radius; cz++) {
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
            lines.add("  Loaded chunks scanned within " + radius + " chunks: " + scanned + "; starts referenced: " + startChunks.size() + ".");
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
                report(level, entry, kind, start, lines);
            }
            if (notLoaded > 0) {
                lines.add("  " + notLoaded + " referenced start chunk(s) not loaded; stand nearer to check them.");
            }
            lines.add("  Start attempts since the server started: " + kind.counts.get() + ".");
        }
        return send(source, lines, reported);
    }

    private static void report(ServerLevel level, NetherFloorOverlayRegistry.Entry entry, Kind kind, StructureStart start, List<String> lines) {
        List<StructurePiece> pieces = start.getPieces();
        var whole = start.getBoundingBox();
        lines.add("  " + kind.label + " at chunk " + start.getChunkPos() + ": " + pieces.size() + " piece(s), y "
                + whole.minY() + ".." + whole.maxY() + ", x " + whole.minX() + ".." + whole.maxX()
                + ", z " + whole.minZ() + ".." + whole.maxZ() + ".");
        List<NetherFloorOverlayFortressFit.Box> boxes = new ArrayList<>();
        for (StructurePiece piece : pieces) {
            NetherFloorOverlayFortressFit.Box box = NetherFloorOverlayFortressStructure.boxOf(piece.getBoundingBox());
            boxes.add(kind == Kind.RUINED_PORTAL ? NetherFloorOverlayStructureFit.ruinedPortalWriteBox(box) : box);
        }

        if (entry != null && !boxes.isEmpty()) {
            RandomState randomState = level.getChunkSource().randomState();
            int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(level.getMinBuildHeight());
            NetherFloorOverlayFortressFit.CarveTops tops = NetherFloorOverlayFortressFit.CarveTops.over(boxes,
                    (x, z) -> NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()));
            BiomeSource biomeSource = level.getChunkSource().getGenerator().getBiomeSource();
            Climate.Sampler sampler = randomState.sampler();
            int inside = 0;
            int clear = 0;
            for (NetherFloorOverlayFortressFit.Box box : boxes) {
                boolean fits = kind == Kind.BASTION_REMNANT
                        ? NetherFloorOverlayFortressFit.pieceInsideBand(box, tops, firstCarvedY)
                        : NetherFloorOverlayStructureFit.insideUnblended(box, tops, firstCarvedY);
                if (fits) {
                    inside++;
                }
                if (NetherFloorOverlayFortressFit.pieceAvoidsDeepDark(box, firstCarvedY, NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS,
                        (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler)))) {
                    clear++;
                }
            }
            lines.add("    Fit: " + inside + "/" + boxes.size() + (kind == Kind.BASTION_REMNANT
                    ? " pieces inside the carved band over their whole footprint; "
                    : kind == Kind.RUINED_PORTAL
                            ? " write boxes (template, netherrack spread and drips) inside the band's unblended rows; "
                            : " pieces inside the band's unblended rows; ")
                    + clear + "/" + boxes.size() + " clear of Deep Dark.");
        }

        long[] counts = new long[6];
        long notLoadedParts = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        LongSet seen = new LongOpenHashSet();
        for (NetherFloorOverlayFortressFit.Box box : boxes) {
            for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
                for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) {
                        notLoadedParts++;
                        continue;
                    }
                    int x0 = Math.max(box.minX(), cx << 4);
                    int x1 = Math.min(box.maxX(), (cx << 4) + 15);
                    int z0 = Math.max(box.minZ(), cz << 4);
                    int z1 = Math.min(box.maxZ(), (cz << 4) + 15);
                    for (int x = x0; x <= x1; x++) {
                        for (int z = z0; z <= z1; z++) {
                            for (int y = box.minY(); y <= box.maxY(); y++) {
                                if (!seen.add(BlockPos.asLong(x, y, z))) {
                                    continue; // overlapping piece boxes count a block once
                                }
                                count(kind, chunk, chunk.getBlockState(pos.set(x, y, z)), pos, counts);
                            }
                        }
                    }
                }
            }
        }
        String parts = notLoadedParts > 0 ? "; " + notLoadedParts + " box/chunk overlaps not loaded" : "";
        switch (kind) {
            case BASTION_REMNANT -> lines.add("    In loaded chunks: blackstone family blocks " + counts[0]
                    + ", gilded blackstone " + counts[1] + ", chests " + counts[2] + " (" + counts[3]
                    + " still holding unrolled bastion loot)" + parts + ".");
            case NETHER_FOSSIL -> lines.add("    In loaded chunks: bone blocks " + counts[0] + parts + ".");
            case RUINED_PORTAL -> lines.add("    In loaded chunks: obsidian " + counts[0] + ", crying obsidian " + counts[1]
                    + ", magma " + counts[4] + ", netherrack " + counts[5] + " (the band's own terrain counts too), chests " + counts[2] + " (" + counts[3]
                    + " still holding unrolled ruined portal loot)" + parts + ".");
            default -> {
            }
        }
    }

    private static void count(Kind kind, LevelChunk chunk, BlockState state, BlockPos pos, long[] counts) {
        switch (kind) {
            case BASTION_REMNANT -> {
                if (state.is(Blocks.GILDED_BLACKSTONE)) {
                    counts[1]++;
                } else if (BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath().contains("blackstone")) {
                    counts[0]++;
                } else if (state.is(Blocks.CHEST)) {
                    countChest(chunk, pos, "chests/bastion_", counts);
                }
            }
            case NETHER_FOSSIL -> {
                if (state.is(Blocks.BONE_BLOCK)) {
                    counts[0]++;
                }
            }
            case RUINED_PORTAL -> {
                if (state.is(Blocks.OBSIDIAN)) {
                    counts[0]++;
                } else if (state.is(Blocks.CRYING_OBSIDIAN)) {
                    counts[1]++;
                } else if (state.is(Blocks.MAGMA_BLOCK)) {
                    counts[4]++;
                } else if (state.is(Blocks.NETHERRACK)) {
                    counts[5]++;
                } else if (state.is(Blocks.CHEST)) {
                    countChest(chunk, pos, "chests/ruined_portal", counts);
                }
            }
            default -> {
            }
        }
    }

    private static void countChest(LevelChunk chunk, BlockPos pos, String lootPrefix, long[] counts) {
        BlockEntity blockEntity = chunk.getBlockEntity(pos);
        if (blockEntity instanceof ChestBlockEntity chest) {
            counts[2]++;
            if (chest.getLootTable() != null && chest.getLootTable().location().getPath().startsWith(lootPrefix)) {
                counts[3]++;
            }
        }
    }

    private static int send(CommandSourceStack source, List<String> lines, int result) {
        for (String line : lines) {
            LOGGER.info("netherdepths structures: {}", line);
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return result;
    }
}
