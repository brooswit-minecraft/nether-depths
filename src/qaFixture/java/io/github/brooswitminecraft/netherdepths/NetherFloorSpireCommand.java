package io.github.brooswitminecraft.netherdepths;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.logging.LogUtils;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.placement.StructurePlacement;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

/**
 * Read-only proof commands for the Nether Spire ({@link NetherFloorSpireStructure}). Permission level 2.
 *
 * <p>{@code /netherdepths spire [radius]} first says whether a spire can start in this dimension at all (the
 * control: never where the overlay is off, in the real Nether or in the preset's world), then for every spire
 * whose start chunk is loaded within the radius: its site; root Y against the band's first carved row and the
 * band's carve top at the centre; the natural surface and top Y against the cap
 * {@code min(surface + 100, max build height - 1)}; the blocks found against the blocks the shape expects in
 * loaded chunks, split into the band (below each column's carve top), the Overworld rock above it, and above
 * the natural surface; whether the centre column is unbroken from root to top; and for the dungeon tower its
 * layout and a walk of its route on the world's actual blocks ({@link NetherFloorSpireRoute}): entrance down to
 * the lowest floor and back, entrance up to the top floor, the clear rows over every step, every storey's
 * way up and down, and whether every side dungeon room (and any saved side branch's end) is reachable from its storey. Reads only chunks that are already loaded.
 *
 * <p>{@code /netherdepths spire candidates [regions]} lists, for the regions around the player, each region's
 * one candidate site, its roll against the chance, and for rolls that pass the result of the site checks,
 * worked out from noise alone (nothing is loaded or written), so the reviewer can teleport straight to a
 * spire on a fresh world.
 */
@EventBusSubscriber(modid = NetherDepthsMod.MODID)
public final class NetherFloorSpireCommand {

    private static final Logger LOGGER = LogUtils.getLogger();
    static final int DEFAULT_RADIUS = 8;
    static final int MAX_RADIUS = 12;
    static final int DEFAULT_REGIONS = 1;
    static final int MAX_REGIONS = 3;
    static final ResourceKey<StructureSet> SET = ResourceKey.create(Registries.STRUCTURE_SET,
            ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, "nether_floor_overlay_spire"));

    private NetherFloorSpireCommand() {
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("netherdepths")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("spire")
                        .executes(context -> run(context.getSource(), DEFAULT_RADIUS))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(0, MAX_RADIUS))
                                .executes(context -> run(context.getSource(), IntegerArgumentType.getInteger(context, "radius"))))
                        .then(Commands.literal("candidates")
                                .executes(context -> candidates(context.getSource(), DEFAULT_REGIONS))
                                .then(Commands.argument("regions", IntegerArgumentType.integer(0, MAX_REGIONS))
                                        .executes(context -> candidates(context.getSource(),
                                                IntegerArgumentType.getInteger(context, "regions")))))));
    }

    private static String control(ServerLevel level, NetherFloorOverlayRegistry.Entry entry) {
        return "Nether Spire in " + level.dimension().location() + ": "
                + (entry == null
                        ? "cannot start here (the overlay is not active in this dimension)."
                        : NetherFloorOverlayConfig.spire()
                                ? "can start here."
                                : "turned off by netherFloorOverlaySpire.");
    }

    private static String settings(ServerLevel level) {
        int salt = salt(level);
        return "Settings: region " + NetherFloorOverlayConfig.spireRegionChunks() + " chunks, chance "
                + NetherFloorOverlayConfig.spireChance()
                + (NetherFloorOverlayConfig.spireTestEveryRegion() ? " (test override on: every region rolls)" : "")
                + ", salt " + (salt < 0 ? "unknown (structure set missing)" : Integer.toString(salt))
                + ", build height y " + level.getMinBuildHeight() + " to " + (level.getMaxBuildHeight() - 1) + ".";
    }

    /** The structure set's salt, or -1 when the set is not loaded with the spire placement. */
    private static int salt(ServerLevel level) {
        StructureSet set = level.registryAccess().registryOrThrow(Registries.STRUCTURE_SET).get(SET);
        if (set == null) {
            return -1;
        }
        StructurePlacement placement = set.placement();
        return placement instanceof NetherFloorSpirePlacement spire ? spire.spireSalt() : -1;
    }

    static int run(CommandSourceStack source, int radius) {
        ServerLevel level = source.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        Structure structure = level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(NetherFloorSpireStructure.KEY);
        List<String> lines = new ArrayList<>();
        lines.add(control(level, entry));
        lines.add(settings(level));
        if (structure == null) {
            lines.add("The structure netherdepths:nether_floor_overlay_spire is not registered.");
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
        lines.add("Loaded chunks scanned within " + radius + " chunks: " + scanned + "; spires referenced: " + startChunks.size() + ".");
        int reported = 0;
        int notLoaded = 0;
        for (long packed : startChunks) {
            ChunkPos startPos = new ChunkPos(packed);
            LevelChunk startChunk = level.getChunkSource().getChunkNow(startPos.x, startPos.z);
            StructureStart start = startChunk == null ? null : startChunk.getStartForStructure(structure);
            if (start == null || !start.isValid() || !(start.getPieces().get(0) instanceof NetherFloorSpirePiece first)) {
                notLoaded++;
                continue;
            }
            reported++;
            report(level, entry, start, first.shape(), NetherFloorSpirePiece.coreDecision(level, first.shape()), lines);
        }
        if (notLoaded > 0) {
            lines.add(notLoaded + " referenced spire start chunk(s) not loaded; stand nearer to check them.");
        }
        lines.add("Start attempts since the server started: " + NetherFloorSpireStructure.startCounts() + ".");
        return send(source, lines, reported);
    }

    private static void report(ServerLevel level, NetherFloorOverlayRegistry.Entry entry, StructureStart start,
            NetherFloorSpireShape saved, NetherFloorSpireConflicts.Decision decision, List<String> lines) {
        // What generation builds: the saved layout less any side dungeon it leaves out (read from loaded chunks only).
        NetherFloorSpireShape shape = decision.shape();
        int x = shape.centerX();
        int z = shape.centerZ();
        int firstCarvedY = NetherFloorOverlayFortressStructure.firstCarvedY(level.getMinBuildHeight());
        int cap = Math.min(shape.surfaceY() + NetherFloorSpireMath.TOP_ABOVE_SURFACE, level.getMaxBuildHeight() - 1);
        BoundingBox whole = start.getBoundingBox();
        lines.add("Spire at " + x + " " + z + " (start chunk " + start.getChunkPos() + "), " + start.getPieces().size()
                + " segments, box x " + whole.minX() + ".." + whole.maxX() + ", y " + whole.minY() + ".." + whole.maxY()
                + ", z " + whole.minZ() + ".." + whole.maxZ() + ".");
        lines.add("  Root y " + shape.rootY() + " (band's first carved row y " + firstCarvedY + "); natural surface y "
                + shape.surfaceY() + "; top y " + shape.topY() + " (cap min(surface + 100, max build height - 1) = " + cap
                + (shape.topY() == cap ? ", equal" : ", NOT equal") + ").");

        int[] rootBox = start.getPieces().get(0) instanceof NetherFloorSpirePiece p
                ? new int[] {p.getBoundingBox().minX(), p.getBoundingBox().minZ(), p.getBoundingBox().maxX(), p.getBoundingBox().maxZ()}
                : new int[] {x, z, x, z};
        NetherFloorOverlayFortressFit.CarveTops tops = null;
        if (entry != null) {
            RandomState randomState = level.getChunkSource().randomState();
            tops = NetherFloorOverlayFortressFit.CarveTops.over(rootBox[0], rootBox[1], rootBox[2], rootBox[3],
                    (sx, sz) -> NetherFloorOverworldPreset.seamHeight(randomState, sx, sz, entry.bounds()));
            int liveSurface = NetherFloorSpireStructure.surfaceY(level.getChunkSource().getGenerator(), level, randomState, x, z);
            lines.add("  Live re-check at the centre: band carve top y " + tops.carveTopFloor(x, z) + " (raw seam y "
                    + String.format("%.1f", NetherFloorOverworldPreset.seamHeight(randomState, x, z, entry.bounds()))
                    + "), natural surface y " + liveSurface + ", so the spire runs "
                    + (tops.carveTopFloor(x, z) - shape.rootY()) + " rows in the band, "
                    + (shape.surfaceY() - tops.carveTopFloor(x, z) + 1) + " through the Overworld and "
                    + (shape.topY() - shape.surfaceY()) + " above the surface.");
        }

        long[] expected = new long[3];
        long[] found = new long[3];
        long missingChunks = 0;
        long dungeonExpected = 0;
        long dungeonFound = 0;
        long dungeonOpenings = 0;
        long dungeonSealed = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        List<int[]> boxes = shape.pieceBoxes();
        for (int index = 0; index < boxes.size(); index++) {
            int[] b = boxes.get(index);
            BoundingBox box = new BoundingBox(b[0], b[1], b[2], b[3], b[4], b[5]);
            for (int cx = box.minX() >> 4; cx <= box.maxX() >> 4; cx++) {
                for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                    LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                    if (chunk == null) {
                        missingChunks++;
                        continue;
                    }
                    int x0 = Math.max(box.minX(), cx << 4);
                    int x1 = Math.min(box.maxX(), (cx << 4) + 15);
                    int z0 = Math.max(box.minZ(), cz << 4);
                    int z1 = Math.min(box.maxZ(), (cz << 4) + 15);
                    for (int bx = x0; bx <= x1; bx++) {
                        for (int bz = z0; bz <= z1; bz++) {
                            int carveTop = tops != null && bx >= rootBox[0] && bx <= rootBox[2] && bz >= rootBox[1] && bz <= rootBox[3]
                                    ? tops.carveTopFloor(bx, bz) : firstCarvedY;
                            for (int by = box.minY(); by <= box.maxY(); by++) {
                                NetherFloorSpireShape.Material material = shape.materialAt(bx, by, bz);
                                if (material == null || NetherFloorSpireShape.owner(boxes, bx, by, bz) != index) {
                                    continue;
                                }
                                BlockState actual = chunk.getBlockState(pos.set(bx, by, bz));
                                boolean matches = actual == NetherFloorSpirePiece.stateFor(material);
                                if (shape.dungeonOutside(bx, by, bz)) {
                                    // Dungeon blocks outside the tower are never written into natural air,
                                    // so an unmatched air block there is an opening left on purpose.
                                    dungeonExpected++;
                                    if (matches) {
                                        dungeonFound++;
                                    } else if (material != NetherFloorSpireShape.Material.AIR && actual.isAir()) {
                                        dungeonOpenings++;
                                    } else if (material == NetherFloorSpireShape.Material.AIR
                                            && actual == NetherFloorSpirePiece.stateFor(NetherFloorSpireShape.Material.BLACKSTONE)) {
                                        dungeonSealed++;
                                    }
                                    continue;
                                }
                                int zone = by < carveTop ? 0 : by <= shape.surfaceY() ? 1 : 2;
                                expected[zone]++;
                                if (matches) {
                                    found[zone]++;
                                }
                            }
                        }
                    }
                }
            }
        }
        lines.add("  Spire blocks (air of the hollow included) found / expected in loaded chunks: in the band " + found[0] + "/" + expected[0]
                + ", Overworld rock up to the surface " + found[1] + "/" + expected[1]
                + ", above the natural surface " + found[2] + "/" + expected[2]
                + (missingChunks > 0 ? "; " + missingChunks + " segment/chunk overlaps not loaded" : "") + ".");
        if (dungeonExpected > 0) {
            lines.add("  Side dungeon blocks outside the tower found / expected: " + dungeonFound + "/" + dungeonExpected
                    + ", natural openings left as air " + dungeonOpenings + ", fluid sealed with blackstone (or blackstone already there) "
                    + dungeonSealed + ".");
        }

        String conflict = decision.conflict();
        int core = 2 * (shape.tower() == null ? NetherFloorSpireConflicts.CORE_HALF_WIDTH : NetherFloorSpireShape.TOWER_CORE_HALF_WIDTH) + 1;
        lines.add("  Core check (other structures' pieces across the centre " + core + "x" + core + " columns"
                + (shape.tower() == null ? "" : " or the entrance corridor") + ", read from loaded chunks only): "
                + (conflict == null ? "clear, so the spire is built" : conflict + ", so generation writes no spire here") + ".");
        if (shape.tower() == null) {
            lines.add("  Saved before the dungeon tower existed: this is the original solid spire.");
        } else {
            int left = saved.tower().dungeons().size() - shape.tower().dungeons().size();
            if (left > 0) {
                lines.add("  Side dungeons left out whole because a chunk of theirs is too far from another structure's start to check it: "
                        + left + " (the rest are listed below).");
            }
            layout(shape, lines);
            route(level, shape, lines);
        }

        LevelChunk centerChunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
        if (centerChunk == null) {
            lines.add("  Centre column not loaded.");
            return;
        }
        int matching = 0;
        int firstGap = Integer.MIN_VALUE;
        int highest = Integer.MIN_VALUE;
        for (int y = shape.rootY(); y <= shape.topY(); y++) {
            NetherFloorSpireShape.Material material = shape.materialAt(x, y, z);
            BlockState state = centerChunk.getBlockState(pos.set(x, y, z));
            if (material != null && state == NetherFloorSpirePiece.stateFor(material)) {
                matching++;
                highest = y;
            } else if (firstGap == Integer.MIN_VALUE) {
                firstGap = y;
            }
        }
        int rows = shape.topY() - shape.rootY() + 1;
        lines.add("  Centre column: " + matching + "/" + rows + " rows are spire blocks"
                + (firstGap == Integer.MIN_VALUE ? ", unbroken from root to top" : ", first gap at y " + firstGap)
                + "; highest spire block y " + (highest == Integer.MIN_VALUE ? "none" : Integer.toString(highest))
                + "; block above the top: " + centerChunk.getBlockState(pos.set(x, shape.topY() + 1, z)).getBlock().getName().getString() + ".");
    }

    private static final String[] SIDES = {"east", "south", "west", "north"};

    /** The tower's layout in one line each for the entrance, dungeons and any saved branches, and the storeys. */
    static void layout(NetherFloorSpireShape shape, List<String> lines) {
        NetherFloorSpireShape.Tower t = shape.tower();
        NetherFloorSpireRoute.Pos in = NetherFloorSpireRoute.entrance(shape);
        int aboveGround = 0;
        for (int j = 0; j <= shape.highestStorey(); j++) {
            if (shape.storeyFloor(j) > shape.surfaceY()) {
                aboveGround++;
            }
        }
        lines.add("  Tower: entrance faces " + SIDES[t.entranceDir()] + ", floor y " + t.entranceY() + ", apron end "
                + in.x() + " " + (in.y() + 1) + " " + in.z() + "; " + t.dungeons().size() + " side dungeons"
                + (t.branches().isEmpty() ? "" : ", " + t.branches().size() + " saved side branches") + ".");
        for (NetherFloorSpireShape.Dungeon d : t.dungeons()) {
            NetherFloorSpireShape.Rect first = d.rects().stream().filter(NetherFloorSpireShape.Rect::room).findFirst().orElse(null);
            NetherFloorSpireRoute.Pos room = first == null ? null : NetherFloorSpireRoute.roomCentre(shape, d, first);
            lines.add("    dungeon facing " + SIDES[d.dir()] + " from the storey at y " + d.floorY() + ": " + d.rooms() + " rooms, "
                    + (d.rects().size() - d.rooms()) + " passages, floor area " + d.floorArea() + ", reach " + d.reach()
                    + (room == null ? "" : "; first room " + room.x() + " " + (room.y() + 1) + " " + room.z()) + ".");
        }
        for (NetherFloorSpireShape.Branch b : t.branches()) {
            NetherFloorSpireRoute.Pos end = NetherFloorSpireRoute.branchEnd(shape, b);
            lines.add("    " + (b.open() ? "open" : "dead end") + " branch facing " + SIDES[b.dir()] + " from the storey at y "
                    + b.floorY() + ", " + (b.open() ? "landing " : "end ") + end.x() + " " + (end.y() + 1) + " " + end.z()
                    + (b.open() ? " (" + Math.abs(b.landingY() - b.floorY()) + " stairs)" : "") + (b.guarded() ? ", saved lower exit" : "") + ".");
        }
        lines.add("  Storeys: " + (shape.highestStorey() - shape.lowestStorey() + 1) + " from floor y " + shape.lowestFloorY()
                + " to the top floor y " + shape.storeyFloor(shape.highestStorey()) + " (ceiling y " + shape.ceilingY() + "), "
                + aboveGround + " above the surface; top storey radius "
                + String.format("%.1f", shape.storeyRadius(shape.highestStorey())) + ".");
    }

    /** The world's blocks as a walking player sees them; unloaded chunks read as blocked. */
    static NetherFloorSpireRoute.Blocks worldBlocks(ServerLevel level) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return (x, y, z) -> {
            LevelChunk chunk = level.getChunkSource().getChunkNow(x >> 4, z >> 4);
            if (chunk == null) {
                return NetherFloorSpireRoute.Kind.OTHER;
            }
            pos.set(x, y, z);
            BlockState state = chunk.getBlockState(pos);
            if (state.isAir()) {
                return NetherFloorSpireRoute.Kind.AIR;
            }
            if (state.getBlock() instanceof StairBlock && state.getValue(StairBlock.HALF) == Half.BOTTOM) {
                return switch (state.getValue(StairBlock.FACING)) {
                    case EAST -> NetherFloorSpireRoute.Kind.STAIR_EAST;
                    case SOUTH -> NetherFloorSpireRoute.Kind.STAIR_SOUTH;
                    case WEST -> NetherFloorSpireRoute.Kind.STAIR_WEST;
                    default -> NetherFloorSpireRoute.Kind.STAIR_NORTH;
                };
            }
            return state.isCollisionShapeFullBlock(level, pos) && state.getFluidState().isEmpty()
                    ? NetherFloorSpireRoute.Kind.SOLID : NetherFloorSpireRoute.Kind.OTHER;
        };
    }

    /** Walks the tower on the world's actual blocks ({@link NetherFloorSpireRoute#check}). */
    public static NetherFloorSpireRoute.Report routeReport(ServerLevel level, NetherFloorSpireShape shape) {
        return NetherFloorSpireRoute.check(shape, worldBlocks(level), NetherFloorSpireRoute.protectedRegion(shape));
    }

    static void route(ServerLevel level, NetherFloorSpireShape shape, List<String> lines) {
        NetherFloorSpireRoute.Report report = routeReport(level, shape);
        lines.add("  Route on the world's blocks (no jump, no mining, at least " + NetherFloorSpireRoute.HEADROOM
                + " clear rows over every step): entrance to the lowest floor "
                + (report.down() == null ? "BLOCKED" : report.down().size() + " steps") + ", back up "
                + (report.up() == null ? "BLOCKED" : report.up().size() + " steps") + ", entrance to the top floor "
                + (report.top() == null ? "BLOCKED" : report.top().size() + " steps") + "; least clear rows over a step "
                + report.minHeadroom() + "; storeys " + report.storeysChecked() + ", without a way up "
                + report.storeysWithoutUp() + ", without a way down " + report.storeysWithoutDown()
                + (report.firstStoreyFailing() == Integer.MIN_VALUE ? "" : " (first at floor y " + report.firstStoreyFailing() + ")")
                + "; side branches " + report.branchesChecked() + ", unreachable " + report.branchesBlocked()
                + (report.firstBranchBlocked() == null ? "" : " (first ending at " + report.firstBranchBlocked().x() + " "
                        + report.firstBranchBlocked().y() + " " + report.firstBranchBlocked().z() + ")")
                + "; side dungeons " + report.dungeonsChecked() + ", rooms " + report.roomsChecked() + ", unreachable "
                + report.roomsUnreachable()
                + (report.firstRoomUnreachable() == null ? "" : " (first at " + report.firstRoomUnreachable().x() + " "
                        + report.firstRoomUnreachable().y() + " " + report.firstRoomUnreachable().z() + ")")
                + (report.ok() ? "; walkable." : "; NOT walkable."));
    }

    static int candidates(CommandSourceStack source, int regions) {
        ServerLevel level = source.getLevel();
        ChunkGenerator generator = level.getChunkSource().getGenerator();
        NetherFloorOverlayRegistry.Entry entry = NetherFloorOverlayFortressStructure.activeEntry(generator);
        List<String> lines = new ArrayList<>();
        lines.add(control(level, entry));
        lines.add(settings(level));
        int salt = salt(level);
        if (salt < 0) {
            lines.add("The structure set netherdepths:nether_floor_overlay_spire is not loaded with its placement.");
            return send(source, lines, 0);
        }
        int regionChunks = NetherFloorOverlayConfig.spireRegionChunks();
        double chance = NetherFloorOverlayConfig.spireChance();
        long seed = level.getSeed();
        BlockPos origin = BlockPos.containing(source.getPosition());
        int prx = NetherFloorSpireMath.region(origin.getX() >> 4, regionChunks);
        int prz = NetherFloorSpireMath.region(origin.getZ() >> 4, regionChunks);
        RandomState randomState = level.getChunkSource().randomState();
        int sites = 0;
        for (int rx = prx - regions; rx <= prx + regions; rx++) {
            for (int rz = prz - regions; rz <= prz + regions; rz++) {
                ChunkPos chunk = new ChunkPos(NetherFloorSpireMath.candidateChunkX(seed, salt, rx, rz, regionChunks),
                        NetherFloorSpireMath.candidateChunkZ(seed, salt, rx, rz, regionChunks));
                double roll = NetherFloorSpireMath.roll(seed, salt, rx, rz);
                boolean passes = NetherFloorSpireMath.rollPasses(seed, salt, rx, rz, chance);
                StringBuilder line = new StringBuilder("Region " + rx + "," + rz + ": site x " + chunk.getBlockX(8)
                        + " z " + chunk.getBlockZ(8) + " (chunk " + chunk.x + "," + chunk.z + "), roll "
                        + String.format("%.3f", roll) + (passes ? " passes" : " fails"));
                if (passes && entry != null && NetherFloorOverlayConfig.spire()) {
                    NetherFloorSpireStructure.Evaluation evaluation = NetherFloorSpireStructure.evaluate(entry, generator,
                            generator.getBiomeSource(), randomState, level, seed, chunk);
                    if (evaluation.site() != null) {
                        sites++;
                        NetherFloorSpireShape shape = evaluation.site().shape();
                        NetherFloorSpireRoute.Pos in = NetherFloorSpireRoute.entrance(shape);
                        int dungeons = shape.tower() == null ? 0 : shape.tower().dungeons().size();
                        int rooms = shape.tower() == null ? 0
                                : shape.tower().dungeons().stream().mapToInt(NetherFloorSpireShape.Dungeon::rooms).sum();
                        line.append("; SPIRE: root y ").append(shape.rootY()).append(", surface y ").append(shape.surfaceY())
                                .append(", top y ").append(shape.topY()).append(", entrance (tp ").append(in.x()).append(' ')
                                .append(in.y() + 1).append(' ').append(in.z()).append("), side dungeons ").append(dungeons)
                                .append(" (").append(rooms).append(" rooms)");
                    } else {
                        line.append("; no spire: ").append(evaluation.rejection().description()).append(" (")
                                .append(evaluation.detail()).append(')');
                    }
                }
                lines.add(line.append('.').toString());
            }
        }
        lines.add("Valid sites listed: " + sites + ". Generated chunks keep what they were generated with.");
        return send(source, lines, sites);
    }

    private static int send(CommandSourceStack source, List<String> lines, int result) {
        for (String line : lines) {
            LOGGER.info("netherdepths spire: {}", line);
            source.sendSuccess(() -> Component.literal(line), false);
        }
        return result;
    }
}
