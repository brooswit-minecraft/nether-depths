package io.github.brooswitminecraft.netherdepths;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiRecord;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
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
 * The overlay portal frames' check and test fixture. Both require permission level 2.
 *
 * <p>{@code /netherdepths portalframe [radius]} is read-only. For the unlit frame and the lit portal it first
 * says whether the variant can start in this dimension at all (the control: never where the overlay is off, in
 * the real Nether or in the preset's world, or when its config switch is off), then for every start whose chunk
 * is loaded within the radius: the frame (obsidian, and portal blocks with their axis or the empty interior),
 * the pocket's clearance and floor, the highest write against the Y 0 portal limit, the band fit and Deep Dark
 * checked again on the live seam and biome source, for the lit portal whether its portal blocks are registered
 * as portals (what the return trip searches), and where to stand. Then the start attempts since the server
 * started. Reads only loaded chunks; loads and writes nothing. Radius 0 to 12.
 *
 * <p>{@code /netherdepths portalframe returnpick}, run in the Nether at the portal the player will walk back
 * through, is read-only too: it says where the return trip would land and whether that is a generated lit
 * portal ({@link #returnPick}).
 *
 * <p>{@code /netherdepths portalframe place <unlit|lit>} is for a disposable test world: it finds the first
 * site near the player, in a fixed order, that passes the very same site rule world generation uses
 * ({@link NetherFloorOverlayPortalFrameStructure#site}), and places the very same piece there, overwriting the
 * blocks in its write box. It refuses, and says why, where the overlay is not active, and when no site in the
 * searched chunks passes (no floor below the Y 0 limit and the blend taper, outside the unblended band, or near
 * Deep Dark). It only places into chunks that are already loaded.
 */
@EventBusSubscriber(modid = NetherDepthsMod.MODID)
public final class NetherFloorOverlayPortalFrameCommand {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int DEFAULT_RADIUS = 8;
    static final int MAX_RADIUS = 12;
    /** Chunks around the player's chunk the fixture searches (a 5 by 5 square). */
    static final int FIXTURE_CHUNK_RADIUS = 2;

    private NetherFloorOverlayPortalFrameCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("netherdepths")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("portalframe")
                        .executes(context -> check(context.getSource(), DEFAULT_RADIUS))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
                                .executes(context -> check(context.getSource(), IntegerArgumentType.getInteger(context, "radius"))))
                        .then(Commands.literal("returnpick").executes(context -> returnPick(context.getSource())))
                        .then(Commands.literal("place")
                                .then(Commands.literal("unlit").executes(context -> place(context.getSource(), false)))
                                .then(Commands.literal("lit").executes(context -> place(context.getSource(), true))))));
    }

    private static String label(boolean lit) {
        return lit ? "lit portal" : "unlit portal frame";
    }

    private static ResourceKey<Structure> key(boolean lit) {
        return lit ? NetherFloorOverlayPortalFrameStructure.LIT_KEY : NetherFloorOverlayPortalFrameStructure.UNLIT_KEY;
    }

    private static String configKey(boolean lit) {
        return lit ? "netherFloorOverlayLitPortal" : "netherFloorOverlayPortalFrame";
    }

    static int place(CommandSourceStack source, boolean lit) {
        ServerLevel level = source.getLevel();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(level.getChunkSource().getGenerator());
        if (entry == null) {
            source.sendFailure(Component.literal("Refused: the overlay is not active in " + level.dimension().location()
                    + ", so no overlay band to place a " + label(lit) + " in."));
            return 0;
        }
        RandomState randomState = level.getChunkSource().randomState();
        BiomeSource biomeSource = level.getChunkSource().getGenerator().getBiomeSource();
        ChunkPos centre = new ChunkPos(BlockPos.containing(source.getPosition()));
        NetherFloorOverlayPortalFrameStructure.Counts tally = new NetherFloorOverlayPortalFrameStructure.Counts();
        int notLoaded = 0;
        int[] alongs = {NetherFloorOverlayPortalFrameFit.ALONG_SLACK / 2, 0, NetherFloorOverlayPortalFrameFit.ALONG_SLACK};
        int[] acrosses = {NetherFloorOverlayPortalFrameFit.ACROSS_SLACK / 2, 0, NetherFloorOverlayPortalFrameFit.ACROSS_SLACK};
        for (int ring = 0; ring <= FIXTURE_CHUNK_RADIUS; ring++) {
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    ChunkPos chunkPos = new ChunkPos(centre.x + dx, centre.z + dz);
                    LevelChunk chunk = level.getChunkSource().getChunkNow(chunkPos.x, chunkPos.z);
                    if (chunk == null) {
                        notLoaded++;
                        continue;
                    }
                    for (boolean alongX : new boolean[] {true, false}) {
                        for (int along : alongs) {
                            for (int across : acrosses) {
                                tally.considered.incrementAndGet();
                                Optional<NetherFloorOverlayPortalFrameFit.Layout> site = NetherFloorOverlayPortalFrameStructure.site(
                                        entry, randomState, biomeSource, level.getMinBuildHeight(), chunkPos, along, across, alongX, tally);
                                if (site.isPresent()) {
                                    return placeAt(source, level, site.get(), lit);
                                }
                            }
                        }
                    }
                }
            }
        }
        source.sendFailure(Component.literal("Refused: no " + label(lit) + " site near you passes the rule ("
                + tally + (notLoaded > 0 ? "; " + notLoaded + " chunk(s) in the search not loaded" : "")
                + "). Move to another spot in the band, under carved Nether terrain away from Deep Dark, and try again."));
        return 0;
    }

    private static int placeAt(CommandSourceStack source, ServerLevel level, NetherFloorOverlayPortalFrameFit.Layout layout, boolean lit) {
        NetherFloorOverlayPortalFramePiece piece = new NetherFloorOverlayPortalFramePiece(layout, lit);
        int written = piece.place(level, piece.getBoundingBox());
        NetherFloorOverlayFortressFit.Box frame = layout.frameBox();
        String message = "Placed a " + label(lit) + " (test fixture, " + written + " blocks written): frame x "
                + frame.minX() + ".." + frame.maxX() + ", y " + frame.minY() + ".." + frame.maxY() + ", z "
                + frame.minZ() + ".." + frame.maxZ() + ", along " + (layout.alongX() ? "X" : "Z")
                + "; highest write y " + layout.writeBox().maxY() + " (below 0). Stand at "
                + layout.standX() + " " + layout.standY() + " " + layout.standZ()
                + (lit ? " and walk in." : " and light it with flint and steel.");
        LOGGER.info("[Nether Depths] {}", message);
        source.sendSuccess(() -> Component.literal(message), true);
        return 1;
    }

    /**
     * Read-only, run in the Nether where the player is about to walk into the return portal: says where the
     * return trip would land, using the same target and the same choice as {@link NetherToOverworldReturnResolver}
     * ({@link NetherReturnPortalPick}), and whether that is a generated lit portal or another portal (normal
     * linking). Reads the Overworld's registered portal points of interest and only loaded chunks' blocks; loads
     * no chunk. The trip itself first refreshes points of interest in the search area, so a portal whose points
     * of interest were never registered can still change the real result.
     */
    static int returnPick(CommandSourceStack source) {
        ServerLevel nether = source.getLevel();
        if (nether.dimension() != Level.NETHER) {
            source.sendFailure(Component.literal("Run this in the Nether, standing at the portal you will walk back through."));
            return 0;
        }
        ServerLevel overworld = source.getServer().getLevel(Level.OVERWORLD);
        if (overworld == null) {
            source.sendFailure(Component.literal("No Overworld is loaded."));
            return 0;
        }
        BlockPos target = NetherToOverworldReturnResolver.returnTarget(nether, overworld, source.getPosition().x, source.getPosition().z);
        List<int[]> portals = new ArrayList<>();
        int unchecked = 0;
        for (BlockPos pos : overworld.getPoiManager()
                .getInSquare(type -> type.is(PoiTypes.NETHER_PORTAL), target, NetherReturnPortalPick.SEARCH_RADIUS,
                        PoiManager.Occupancy.ANY)
                .map(PoiRecord::getPos)
                .toList()) {
            if (!overworld.getWorldBorder().isWithinBounds(pos)) {
                continue;
            }
            LevelChunk chunk = overworld.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) {
                unchecked++;
            } else if (!chunk.getBlockState(pos).hasProperty(BlockStateProperties.HORIZONTAL_AXIS)) {
                continue;
            }
            portals.add(new int[] {pos.getX(), pos.getY(), pos.getZ()});
        }
        int[] t = {target.getX(), target.getY(), target.getZ()};
        NetherReturnPortalPick.Outcome outcome = NetherReturnPortalPick.pick(t, portals);
        List<String> lines = new ArrayList<>();
        lines.add("Return from " + BlockPos.containing(source.getPosition()).toShortString() + " in the Nether: target in the Overworld "
                + target.toShortString() + "; registered portal blocks within " + NetherReturnPortalPick.SEARCH_RADIUS + " blocks: "
                + portals.size() + (unchecked > 0 ? " (" + unchecked + " in unloaded chunks, block not checked)" : "") + ".");
        if (outcome.closest() != null) {
            int[] c = outcome.closest();
            lines.add("  Closest: " + c[0] + " " + c[1] + " " + c[2] + ", " + String.format("%.1f", Math.sqrt(NetherReturnPortalPick.distSq(c, t)))
                    + " blocks from the target; " + describe(overworld, c) + ".");
        }
        lines.add("  So: " + outcome.why() + (outcome.carvesNew() ? " (" + target.toShortString() + ")" : "") + ".");
        for (String line : lines) {
            LOGGER.info("[Nether Depths] {}", line);
        }
        String text = String.join("\n", lines);
        source.sendSuccess(() -> Component.literal(text), false);
        return outcome.carvesNew() ? 0 : 1;
    }

    /** Whether a portal block belongs to a generated lit portal, read from its loaded start chunk. */
    private static String describe(ServerLevel overworld, int[] p) {
        Structure lit = overworld.registryAccess().registryOrThrow(Registries.STRUCTURE).get(NetherFloorOverlayPortalFrameStructure.LIT_KEY);
        LevelChunk chunk = overworld.getChunkSource().getChunkNow(p[0] >> 4, p[2] >> 4);
        if (lit == null || chunk == null) {
            return "its chunk is not loaded, so whether it is the generated lit portal is not checked";
        }
        StructureStart start = chunk.getStartForStructure(lit);
        if (start != null && start.isValid()) {
            for (StructurePiece piece : start.getPieces()) {
                if (piece instanceof NetherFloorOverlayPortalFramePiece frame && frame.lit()
                        && piece.getBoundingBox().isInside(p[0], p[1], p[2])) {
                    NetherFloorOverlayFortressFit.Box box = frame.layout().frameBox();
                    return "it is the generated lit portal at x " + box.minX() + ".." + box.maxX() + ", y " + box.minY() + ".."
                            + box.maxY() + ", z " + box.minZ() + ".." + box.maxZ();
                }
            }
        }
        Structure fortress = overworld.registryAccess().registryOrThrow(Registries.STRUCTURE).get(NetherFloorOverlayFortressStructure.KEY);
        LongSet references = fortress == null ? null : chunk.getAllReferences().get(fortress);
        if (references != null) {
            for (long packed : references) {
                ChunkPos startPos = new ChunkPos(packed);
                LevelChunk startChunk = overworld.getChunkSource().getChunkNow(startPos.x, startPos.z);
                StructureStart fortressStart = startChunk == null ? null : startChunk.getStartForStructure(fortress);
                if (fortressStart == null || !fortressStart.isValid()) {
                    continue;
                }
                for (StructurePiece piece : fortressStart.getPieces()) {
                    if (piece instanceof NetherFloorOverlayPortalFramePiece frame && frame.lit()
                            && piece.getBoundingBox().isInside(p[0], p[1], p[2])) {
                        NetherFloorOverlayFortressFit.Box box = frame.layout().frameBox();
                        return "it is an overlay fortress's generated lit portal at x " + box.minX() + ".." + box.maxX() + ", y "
                                + box.minY() + ".." + box.maxY() + ", z " + box.minZ() + ".." + box.maxZ();
                    }
                }
            }
        }
        return "it is not a generated lit portal (a built, carved or fixture portal: normal linking)";
    }

    static int check(CommandSourceStack source, int radius) {
        ServerLevel level = source.getLevel();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(level.getChunkSource().getGenerator());
        List<String> lines = new ArrayList<>();
        BlockPos origin = BlockPos.containing(source.getPosition());
        int reported = 0;
        for (boolean lit : new boolean[] {false, true}) {
            lines.add("Overlay " + label(lit) + " in " + level.dimension().location() + ": "
                    + (entry == null
                            ? "cannot start here (the overlay is not active in this dimension)."
                            : NetherFloorOverlayPortalFrameStructure.enabled(lit) ? "can start here." : "turned off by " + configKey(lit) + "."));
            Structure structure = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(key(lit));
            if (structure == null) {
                lines.add("  The structure " + key(lit).location() + " is not registered.");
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
                for (StructurePiece piece : start.getPieces()) {
                    if (piece instanceof NetherFloorOverlayPortalFramePiece frame) {
                        reported++;
                        report(level, entry, frame, lines);
                    }
                }
            }
            if (notLoaded > 0) {
                lines.add("  " + notLoaded + " referenced start chunk(s) not loaded; stand nearer to check them.");
            }
            lines.add("  Start attempts since the server started: " + NetherFloorOverlayPortalFrameStructure.startCounts(lit) + ".");
        }
        reported += fortressFrames(level, entry, origin, radius, lines);
        lines.add("A frame placed with /netherdepths portalframe place is not a structure start, so it is not listed here.");
        for (String line : lines) {
            LOGGER.info("[Nether Depths] {}", line);
        }
        String text = String.join("\n", lines);
        source.sendSuccess(() -> Component.literal(text), false);
        return reported;
    }

    /** Lists every overlay fortress frame whose fortress start chunk is loaded within the radius; returns how many. */
    private static int fortressFrames(ServerLevel level, NetherFloorOverlayRegistry.Entry entry, BlockPos origin, int radius,
            List<String> lines) {
        lines.add("Overlay fortress portal frames: "
                + (entry == null ? "none here (the overlay is not active in this dimension)."
                        : !NetherFloorOverlayConfig.fortress() ? "none (overlay fortresses are turned off by netherFloorOverlayFortress)."
                                : NetherFloorOverlayConfig.fortressPortal()
                                        ? "every overlay fortress generated with netherFloorOverlayFortressPortal on has one."
                                        : "turned off by netherFloorOverlayFortressPortal."));
        Structure fortress = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(NetherFloorOverlayFortressStructure.KEY);
        if (fortress == null) {
            return 0;
        }
        LongSet startChunks = new LongOpenHashSet();
        for (int cx = (origin.getX() >> 4) - radius; cx <= (origin.getX() >> 4) + radius; cx++) {
            for (int cz = (origin.getZ() >> 4) - radius; cz <= (origin.getZ() >> 4) + radius; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                LongSet references = chunk == null ? null : chunk.getAllReferences().get(fortress);
                if (references != null) {
                    startChunks.addAll(references);
                }
            }
        }
        int reported = 0;
        for (long packed : startChunks) {
            ChunkPos startPos = new ChunkPos(packed);
            LevelChunk startChunk = level.getChunkSource().getChunkNow(startPos.x, startPos.z);
            StructureStart start = startChunk == null ? null : startChunk.getStartForStructure(fortress);
            if (start == null || !start.isValid()) {
                lines.add("  Fortress at chunk " + startPos + ": start chunk not loaded; stand nearer to check its frame.");
                continue;
            }
            int frames = 0;
            for (StructurePiece piece : start.getPieces()) {
                if (piece instanceof NetherFloorOverlayPortalFramePiece frame) {
                    frames++;
                    reported++;
                    report(level, entry, frame, lines);
                }
            }
            if (frames == 0) {
                lines.add("  Fortress at chunk " + startPos + ": no portal frame (generated before fortress frames, or with "
                        + "netherFloorOverlayFortressPortal off).");
            }
        }
        lines.add("  Fortress start attempts since the server started: " + NetherFloorOverlayFortressStructure.startCounts() + ".");
        return reported;
    }

    /**
     * The frame's blocks, pocket, Y limit, band fit, Deep Dark and (lit) portal registration, read from loaded chunks
     * only. Shared with {@code /netherdepths fortress} for an overlay fortress's frame.
     */
    static void report(ServerLevel level, NetherFloorOverlayRegistry.Entry entry,
            NetherFloorOverlayPortalFramePiece frame, List<String> lines) {
        NetherFloorOverlayPortalFrameFit.Layout layout = frame.layout();
        NetherFloorOverlayFortressFit.Box box = layout.frameBox();
        String where = frame.fortressKind() == null ? ""
                : frame.fortressKind() == NetherFloorOverlayFortressPortal.Kind.LANDING ? " (fortress frame, landing outside the fortress)"
                        : " (fortress frame, alcove off the start crossing's walkway)";
        lines.add("  " + (frame.lit() ? "Lit portal" : "Unlit frame") + where + " at x " + box.minX() + ".." + box.maxX()
                + ", y " + box.minY() + ".." + box.maxY() + ", z " + box.minZ() + ".." + box.maxZ()
                + ", along " + (layout.alongX() ? "X" : "Z") + "; stand at " + layout.standX() + " " + layout.standY()
                + " " + layout.standZ() + ".");
        int obsidian = 0;
        int portal = 0;
        int portalWrongAxis = 0;
        int interiorAir = 0;
        int pocketAir = 0;
        int pocketCells = 0;
        int floorSolid = 0;
        int floorCells = 0;
        int fluid = 0;
        int notLoaded = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int side = NetherFloorOverlayPortalFrameFit.POCKET_SIDE + NetherFloorOverlayPortalFrameFit.SHELL;
        int depth = NetherFloorOverlayPortalFrameFit.POCKET_DEPTH + NetherFloorOverlayPortalFrameFit.SHELL;
        for (int u = -side; u <= NetherFloorOverlayPortalFrameFit.FRAME_WIDTH - 1 + side; u++) {
            for (int w = -depth; w <= depth; w++) {
                for (int v = -NetherFloorOverlayPortalFrameFit.WRITE_BELOW; v <= NetherFloorOverlayPortalFrameFit.WRITE_TOP; v++) {
                    NetherFloorOverlayPortalFrameFit.Part part = NetherFloorOverlayPortalFrameFit.partAt(u, v, w);
                    pos.set(layout.worldX(u, w), layout.worldY(v), layout.worldZ(u, w));
                    LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                    if (chunk == null) {
                        notLoaded++;
                        continue;
                    }
                    BlockState state = chunk.getBlockState(pos);
                    if (!state.getFluidState().isEmpty() && part != NetherFloorOverlayPortalFrameFit.Part.OUTSIDE) {
                        fluid++;
                    }
                    switch (part) {
                        case FRAME -> {
                            if (state.is(Blocks.OBSIDIAN)) {
                                obsidian++;
                            }
                        }
                        case INTERIOR -> {
                            if (state.is(Blocks.NETHER_PORTAL)) {
                                if (state.getValue(NetherPortalBlock.AXIS) == frame.portalAxis()) {
                                    portal++;
                                } else {
                                    portalWrongAxis++;
                                }
                            } else if (state.isAir()) {
                                interiorAir++;
                            }
                        }
                        case AIR -> {
                            pocketCells++;
                            if (state.isAir()) {
                                pocketAir++;
                            }
                        }
                        case FLOOR -> {
                            floorCells++;
                            if (!state.isAir() && state.getFluidState().isEmpty()) {
                                floorSolid++;
                            }
                        }
                        default -> {
                        }
                    }
                }
            }
        }
        lines.add("    Frame: obsidian " + obsidian + "/" + NetherFloorOverlayPortalFrameFit.OBSIDIAN_BLOCKS
                + (frame.lit()
                        ? ", portal blocks " + portal + "/" + NetherFloorOverlayPortalFrameFit.PORTAL_BLOCKS + " on axis "
                                + frame.portalAxis().getName() + (portalWrongAxis > 0 ? " (" + portalWrongAxis + " on the wrong axis)" : "")
                        : ", interior air " + interiorAir + "/" + NetherFloorOverlayPortalFrameFit.PORTAL_BLOCKS
                                + (portal > 0 ? " (" + portal + " portal blocks: it has been lit)" : ""))
                + ". Pocket: clear " + pocketAir + "/" + pocketCells + ", solid floor " + floorSolid + "/" + floorCells
                + ", fluid in pocket and shell " + fluid
                + (notLoaded > 0 ? "; " + notLoaded + " blocks in chunks not loaded, not checked" : "") + ".");
        int top = layout.writeBox().maxY();
        String fit = "    Highest write y " + top + " (" + (top < NetherFloorOverlayPortalFrameFit.PORTAL_LIMIT_Y ? "below" : "NOT below")
                + " the Y " + NetherFloorOverlayPortalFrameFit.PORTAL_LIMIT_Y + " portal limit)";
        if (entry != null) {
            RandomState randomState = level.getChunkSource().randomState();
            int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(level.getMinBuildHeight());
            List<NetherFloorOverlayFortressFit.Box> boxes = List.of(layout.writeBox());
            NetherFloorOverlayFortressFit.CarveTops tops = NetherFloorOverlayFortressFit.CarveTops.over(boxes,
                    (x, z) -> NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()));
            BiomeSource biomeSource = level.getChunkSource().getGenerator().getBiomeSource();
            Climate.Sampler sampler = randomState.sampler();
            boolean alcove = frame.fortressKind() == NetherFloorOverlayFortressPortal.Kind.ALCOVE;
            boolean inside = alcove ? boxes.get(0).minY() >= firstCarvedY
                    : NetherFloorOverlayStructureFit.everyInsideUnblended(boxes, tops, firstCarvedY);
            boolean clear = NetherFloorOverlayFortressFit.avoidsDeepDark(boxes, firstCarvedY, NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS,
                    (qx, qy, qz) -> NetherFloorOverlayBiomes.isDeepDark(biomeSource.getNoiseBiome(qx, qy, qz, sampler)));
            fit += "; " + (inside ? "inside" : "NOT inside") + (alcove
                    ? " the band (in the start crossing, which the fortress fit keeps in the carved band); "
                    : " the band's unblended rows; ")
                    + (clear ? "clear of" : "NOT clear of") + " Deep Dark";
        }
        lines.add(fit + ".");
        if (frame.lit()) {
            int registered = 0;
            for (int u = 1; u <= NetherFloorOverlayPortalFrameFit.FRAME_WIDTH - 2; u++) {
                for (int v = 1; v <= NetherFloorOverlayPortalFrameFit.FRAME_HEIGHT - 2; v++) {
                    if (level.getPoiManager().existsAtPosition(PoiTypes.NETHER_PORTAL,
                            new BlockPos(layout.worldX(u, 0), layout.worldY(v), layout.worldZ(u, 0)))) {
                        registered++;
                    }
                }
            }
            lines.add("    Registered as portal points of interest (what the return trip finds): " + registered + "/"
                    + NetherFloorOverlayPortalFrameFit.PORTAL_BLOCKS + ".");
        }
    }
}
