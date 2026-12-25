package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.QuartPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.placement.PlacementContext;
import net.minecraft.world.level.levelgen.placement.PlacementModifier;
import java.util.stream.Stream;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Places the five Nether biomes' own vanilla placed features in the Overworld overlay's
 * carved band, band-relative, after the carve and the native surface are done.
 *
 * <p>Features see a level whose Y axis is the band's ("Nether Y"): Y 0 is the band's lower
 * bound and the level is as tall as the band, so vanilla's height ranges, {@code above_bottom}
 * and {@code below_top} anchors and every-layer counts land inside the band, the same way the
 * carve samples the Nether's density. Biome filters see the real per-position biome, so each
 * feature only places where its own biome is.
 *
 * <p>Which features run is decided by {@link NetherFloorFeatureInventory}: lava springs and
 * delta lava pools are left to the lava work, quartz keeps its existing pass, and glowstone
 * ({@code glowstone_extra}, {@code glowstone}) is placed after the other features of its step in
 * seed slots of its own, so every other feature lands exactly where it did before glowstone was
 * added here.
 *
 * <p>Last, the overlay's own deepslate ore deposits ({@link NetherFloorBandOres}, switch
 * {@code netherFloorOverlayBandOres}) run from the mod's placed features, in seed slots of their own, through the same
 * guarded band level and kept to the decorated chunk ({@link #homeChunkWrites}), so they never move another feature
 * and never depend on which neighbour generated first.
 *
 * <p>Glowstone writes stay in the decorated chunk ({@link #homeChunkOnly}). Vanilla's ore feature writes
 * straight into chunk sections; it asks {@code ensureCanWrite} for each block first, and that answer uses the
 * same guard as {@code setBlock}.
 *
 * <p>Terrain, deposits and other non-growth writes are kept to carved blocks. Discrete growth whose actual
 * placement origin is in the carved band keeps its original placement distribution, but may finish above its
 * local carve top, within world height, replacing only replaceable material there. All writes stay at or
 * above the floor rows; never in Deep Dark; into a neighbouring chunk only once that neighbour
 * has finished its own decoration (its carve is final), and never further. No chunk is loaded or
 * created: neighbours are only read when the generation region already holds them. Work per
 * chunk is one pass over the features of the biomes present, like vanilla's own decoration.
 */
public final class NetherFloorBandFeatures {

    private static final Map<String, AtomicLong> PLACED = new ConcurrentHashMap<>();
    private static final Map<String, AtomicLong> ATTEMPTS = new ConcurrentHashMap<>();
    private static final AtomicLong WRITES_KEPT = new AtomicLong();
    private static final AtomicLong WRITES_DROPPED = new AtomicLong();
    private static final AtomicLong SECTION_WRITES_REFUSED = new AtomicLong();
    private static final AtomicLong GLOWSTONE_WRITES_KEPT_HOME = new AtomicLong();
    private static final AtomicLong ORE_WRITES_KEPT_HOME = new AtomicLong();

    private NetherFloorBandFeatures() {
    }

    /**
     * Placement results in this game process, by feature: "attempts/placed", sorted by name. JVM-wide, so they
     * include every world opened since launch; compare a fresh process or per-run deltas, never one world alone.
     */
    public static Map<String, String> placementCounts() {
        Map<String, String> out = new TreeMap<>();
        for (Map.Entry<String, AtomicLong> e : ATTEMPTS.entrySet()) {
            AtomicLong placed = PLACED.get(e.getKey());
            out.put(e.getKey(), e.getValue().get() + "/" + (placed == null ? 0 : placed.get()));
        }
        return out;
    }

    public static long writesKept() {
        return WRITES_KEPT.get();
    }

    public static long writesDropped() {
        return WRITES_DROPPED.get();
    }

    /** Section writes (vanilla's ore feature) refused by the write guard, JVM-wide. */
    public static long sectionWritesRefused() {
        return SECTION_WRITES_REFUSED.get();
    }

    /** Glowstone writes refused because they left the decorated chunk, JVM-wide. */
    public static long glowstoneWritesKeptHome() {
        return GLOWSTONE_WRITES_KEPT_HOME.get();
    }

    /** Band ore deposit writes refused because they left the decorated chunk, JVM-wide. */
    public static long oreWritesKeptHome() {
        return ORE_WRITES_KEPT_HOME.get();
    }

    public static void place(
            WorldGenLevel level, ChunkGenerator generator, ChunkAccess chunk, NetherFloorOverlayRegistry.Entry entry,
            NetherFloorOverlayTerrain.CarveResult carve) {
        place(level, generator, chunk, entry, carve, false);
    }

    /**
     * {@link #place}, or with {@code glowstoneOnly} only the glowstone features, with the same seeds and level
     * proxies. The glowstone-only form exists so a check can replay glowstone for two chunks in either order.
     */
    static void place(
            WorldGenLevel level, ChunkGenerator generator, ChunkAccess chunk, NetherFloorOverlayRegistry.Entry entry,
            NetherFloorOverlayTerrain.CarveResult carve, boolean glowstoneOnly) {
        if (carve == null) {
            return;
        }
        // Neighbours' band features read this chunk's real (smoothed) carve bound from here.
        if (!glowstoneOnly) {
            chunk.setData(ModAttachments.NETHER_FLOOR_CARVE_TOPS, carve.carveTops().clone());
        }
        boolean nativeFeatures = NetherFloorOverlayConfig.nativeFeatures();
        boolean bandOres = !glowstoneOnly && NetherFloorOverlayConfig.bandOres();
        if (!nativeFeatures && !bandOres) {
            return;
        }
        int maxTop = Integer.MIN_VALUE;
        for (int top : carve.carveTops()) {
            maxTop = Math.max(maxTop, top);
        }
        if (maxTop <= carve.firstCarvedY()) {
            return;
        }
        List<Holder<Biome>> biomes = netherBiomesIn(chunk, carve.firstCarvedY(), maxTop);
        if (biomes.isEmpty()) {
            return;
        }

        int offset = (int) Math.round(entry.bounds().lowerY());
        int height = NetherFloorFeatureInventory.bandHeight(offset, entry.bounds().upperY());
        ChunkPos chunkPos = chunk.getPos();
        WorldGenLevel band = bandLevel(level, chunk, entry, carve, offset, height);
        WorldGenLevel ceilingBand = stoneCeilingAsNetherrack(band);
        WorldGenLevel growthBand = bandLevel(level, chunk, entry, carve, offset, height, true);
        WorldGenLevel glowstoneBand = homeChunkOnly(ceilingBand, chunkPos);

        WorldgenRandom random = new WorldgenRandom(new XoroshiroRandomSource(level.getSeed()));
        long decorationSeed = random.setDecorationSeed(level.getSeed(), chunkPos.getMinBlockX(), chunkPos.getMinBlockZ());
        BlockPos origin = new BlockPos(chunkPos.getMinBlockX(), 0, chunkPos.getMinBlockZ());
        int steps = GenerationStep.Decoration.values().length;
        boolean lavaOn = NetherFloorOverlayConfig.nativeLava();
        for (int step = 0; nativeFeatures && step < steps; step++) {
            Set<Holder<PlacedFeature>> features = new LinkedHashSet<>();
            Set<Holder<PlacedFeature>> glowstone = new LinkedHashSet<>();
            for (Holder<Biome> biome : biomes) {
                List<HolderSet<PlacedFeature>> perStep = biome.value().getGenerationSettings().features();
                if (step >= perStep.size()) {
                    continue;
                }
                for (Holder<PlacedFeature> feature : perStep.get(step)) {
                    ResourceKey<PlacedFeature> key = feature.unwrapKey().orElse(null);
                    if (key != null && NetherFloorFeatureInventory.placedHere(
                            key.location().getNamespace(), key.location().getPath(), lavaOn)) {
                        features.add(feature);
                    } else if (key != null && NetherFloorFeatureInventory.placedAsGlowstone(
                            key.location().getNamespace(), key.location().getPath())) {
                        glowstone.add(feature);
                    }
                }
            }
            int index = 0;
            for (Holder<PlacedFeature> feature : features) {
                if (glowstoneOnly) {
                    break;
                }
                ResourceKey<PlacedFeature> key = feature.unwrapKey().orElse(null);
                if (key != null && NetherFloorFeatureInventory.mayGrowAboveBand(
                        key.location().getNamespace(), key.location().getPath())) {
                    WorldGenLevel placement = levelFor(feature, band, ceilingBand);
                    WorldGenLevel growth = levelFor(feature, growthBand, stoneCeilingAsNetherrack(growthBand));
                    placeRooted(feature, placement, growth, generator, random, decorationSeed, index++, step, origin,
                            root -> allowed(level, chunk, chunkPos, entry, carve, root.offset(0, offset, 0)));
                } else {
                    placeOne(feature, levelFor(feature, band, ceilingBand), generator, random, decorationSeed, index++, step, origin);
                }
            }
            int glowIndex = NetherFloorFeatureInventory.GLOWSTONE_SEED_SLOT;
            for (Holder<PlacedFeature> feature : glowstone) {
                placeOne(feature, glowstoneBand, generator, random, decorationSeed, glowIndex++, step, origin);
            }
        }
        if (bandOres) {
            placeOres(level, homeChunkWrites(band, chunkPos), generator, random, decorationSeed, origin);
        }
    }

    /**
     * The overlay's deepslate ore deposits ({@link NetherFloorBandOres#placedFeaturePaths()}), each with feature seed
     * slot {@link NetherFloorBandOres#SEED_SLOT} + its index in step {@link NetherFloorBandOres#SEED_STEP}, after every
     * other band feature. Each comes from the mod's data ({@code netherdepths:<path>}); one a data pack removed is
     * skipped and the others keep their slots. Their biome filter is in the data, so the plain {@code place} is used.
     */
    private static void placeOres(
            WorldGenLevel level, WorldGenLevel oreBand, ChunkGenerator generator, WorldgenRandom random,
            long decorationSeed, BlockPos origin) {
        Registry<PlacedFeature> registry = level.registryAccess().registryOrThrow(Registries.PLACED_FEATURE);
        List<String> paths = NetherFloorBandOres.placedFeaturePaths();
        for (int i = 0; i < paths.size(); i++) {
            String path = paths.get(i);
            Optional<Holder.Reference<PlacedFeature>> feature = registry.getHolder(ResourceKey.create(
                    Registries.PLACED_FEATURE, ResourceLocation.fromNamespaceAndPath(NetherDepthsMod.MODID, path)));
            if (feature.isEmpty()) {
                continue;
            }
            random.setFeatureSeed(decorationSeed, NetherFloorBandOres.SEED_SLOT + i, NetherFloorBandOres.SEED_STEP);
            ATTEMPTS.computeIfAbsent(path, n -> new AtomicLong()).incrementAndGet();
            if (feature.get().value().place(oreBand, generator, random, origin)) {
                PLACED.computeIfAbsent(path, n -> new AtomicLong()).incrementAndGet();
            }
        }
    }

    private static WorldGenLevel levelFor(Holder<PlacedFeature> feature, WorldGenLevel band, WorldGenLevel ceilingBand) {
        ResourceKey<PlacedFeature> key = feature.unwrapKey().orElse(null);
        return key != null && NetherFloorFeatureInventory.readsStoneCeilingAsNetherrack(
                key.location().getNamespace(), key.location().getPath()) ? ceilingBand : band;
    }

    /**
     * The band level, except that a block of {@code #minecraft:base_stone_overworld} reads as netherrack. Ceiling
     * features (see {@link NetherFloorFeatureInventory#CEILING_FEATURES}) check the block above their origin for
     * netherrack; where the band is open to the seam its ceiling is the original stone kept by the boundary blend.
     * Writes still go through the band level's guard unchanged.
     */
    static WorldGenLevel stoneCeilingAsNetherrack(WorldGenLevel band) {
        BlockState netherrack = Blocks.NETHERRACK.defaultBlockState();
        InvocationHandler handler = (proxy, method, args) -> {
            Object result;
            try {
                result = method.invoke(band, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if (method.getName().equals("getBlockState") && args != null && args.length == 1
                    && result instanceof BlockState state && state.is(BlockTags.BASE_STONE_OVERWORLD)) {
                return netherrack;
            }
            return result;
        };
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, handler);
    }

    /**
     * Keeps glowstone to the chunk being decorated, so its result does not depend on which of two neighbours
     * generates first. Writes outside {@code home} are refused, and glowstone outside {@code home} reads as cave
     * air, because vanilla's glowstone cluster grows only next to exactly one glowstone block and a neighbour's
     * cluster would otherwise change it. The cost: a cluster that would cross a chunk border is cut there.
     */
    static WorldGenLevel homeChunkOnly(WorldGenLevel band, ChunkPos home) {
        return homeChunk(band, home, true, GLOWSTONE_WRITES_KEPT_HOME);
    }

    /**
     * Keeps the band ore deposits' writes to the chunk being decorated, so a vein's blocks never depend on whether
     * a neighbour had already finished decorating (the band guard only writes into finished neighbours). Writes and
     * {@code ensureCanWrite} outside {@code home} are refused; reads are unchanged. A vein that would cross a chunk
     * border is cut there; the deposits read no block outside the vein's own section, since they keep ore exposed
     * to air ({@code discard_chance_on_air_exposure} 0).
     */
    static WorldGenLevel homeChunkWrites(WorldGenLevel band, ChunkPos home) {
        return homeChunk(band, home, false, ORE_WRITES_KEPT_HOME);
    }

    private static WorldGenLevel homeChunk(WorldGenLevel band, ChunkPos home, boolean hideAwayGlowstone, AtomicLong refused) {
        BlockState caveAir = Blocks.CAVE_AIR.defaultBlockState();
        InvocationHandler handler = (proxy, method, args) -> {
            String name = method.getName();
            boolean away = args != null && args.length > 0 && args[0] instanceof BlockPos p
                    && !NetherFloorFeatureInventory.inChunk(p.getX(), p.getZ(), home.x, home.z);
            if (away && (isWrite(name) || name.equals("ensureCanWrite"))) {
                refused.incrementAndGet();
                return Boolean.FALSE;
            }
            Object result;
            try {
                result = method.invoke(band, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if (hideAwayGlowstone && away && name.equals("getBlockState") && args.length == 1
                    && result instanceof BlockState state && state.is(Blocks.GLOWSTONE)) {
                return caveAir;
            }
            return result;
        };
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, handler);
    }

    private static void placeOne(
            Holder<PlacedFeature> feature, WorldGenLevel band, ChunkGenerator generator, WorldgenRandom random,
            long decorationSeed, int index, int step, BlockPos origin) {
        random.setFeatureSeed(decorationSeed, index, step);
        String name = feature.unwrapKey().map(k -> k.location().getPath()).orElse("?");
        ATTEMPTS.computeIfAbsent(name, n -> new AtomicLong()).incrementAndGet();
        if (feature.value().placeWithBiomeCheck(band, generator, random, origin)) {
            PLACED.computeIfAbsent(name, n -> new AtomicLong()).incrementAndGet();
        }
    }

    /**
     * Same lazy modifier stream, biome check and RNG order as vanilla PlacedFeature, but grant a different world
     * view only to a configured feature whose own candidate origin lies in the carved band. Placement modifiers
     * continue to see band height, so no new candidates can be scattered in the Overworld above it.
     */
    private static void placeRooted(Holder<PlacedFeature> holder, WorldGenLevel placement, WorldGenLevel growth,
            ChunkGenerator generator, WorldgenRandom random, long decorationSeed, int index, int step, BlockPos origin,
            java.util.function.Predicate<BlockPos> rooted) {
        random.setFeatureSeed(decorationSeed, index, step);
        PlacedFeature feature = holder.value();
        String name = holder.unwrapKey().map(k -> k.location().getPath()).orElse("?");
        ATTEMPTS.computeIfAbsent(name, n -> new AtomicLong()).incrementAndGet();
        PlacementContext context = new PlacementContext(placement, generator, Optional.of(feature));
        Stream<BlockPos> stream = Stream.of(origin);
        for (PlacementModifier modifier : feature.placement()) {
            stream = stream.flatMap(pos -> modifier.getPositions(context, random, pos));
        }
        boolean[] placed = { false };
        stream.forEach(pos -> {
            // Non-rooted candidates keep exactly the previous guarded behavior and random consumption.
            if (feature.feature().value().place(rooted.test(pos) ? growth : placement, generator, random, pos)) {
                placed[0] = true;
            }
        });
        if (placed[0]) {
            PLACED.computeIfAbsent(name, n -> new AtomicLong()).incrementAndGet();
        }
    }

    /** The Nether biomes present in the chunk's carved range, in a fixed order. */
    private static List<Holder<Biome>> netherBiomesIn(ChunkAccess chunk, int fromY, int toY) {
        Map<NetherFloorSurfaceRules.NetherBiome, Holder<Biome>> found = new TreeMap<>();
        ChunkPos chunkPos = chunk.getPos();
        int qx0 = QuartPos.fromBlock(chunkPos.getMinBlockX());
        int qz0 = QuartPos.fromBlock(chunkPos.getMinBlockZ());
        for (int qy = QuartPos.fromBlock(fromY); qy <= QuartPos.fromBlock(toY - 1); qy++) {
            for (int qx = 0; qx < 4; qx++) {
                for (int qz = 0; qz < 4; qz++) {
                    Holder<Biome> biome = chunk.getNoiseBiome(qx0 + qx, qy, qz0 + qz);
                    NetherFloorSurfaceRules.NetherBiome kind = NetherFloorNetherSurface.netherBiome(biome);
                    if (kind != null) {
                        found.putIfAbsent(kind, biome);
                    }
                }
            }
        }
        return new ArrayList<>(found.values());
    }

    /**
     * The level features see: Y shifted by {@code offset} so the band starts at 0, height
     * {@code height}, writes limited by {@link NetherFloorFeatureInventory#allowWrite}.
     */
    static WorldGenLevel bandLevel(
            WorldGenLevel real, ChunkAccess chunk, NetherFloorOverlayRegistry.Entry entry,
            NetherFloorOverlayTerrain.CarveResult carve, int offset, int height) {
        return bandLevel(real, chunk, entry, carve, offset, height, false);
    }

    private static WorldGenLevel bandLevel(
            WorldGenLevel real, ChunkAccess chunk, NetherFloorOverlayRegistry.Entry entry,
            NetherFloorOverlayTerrain.CarveResult carve, int offset, int height, boolean rootedGrowth) {
        ChunkPos home = chunk.getPos();
        int visibleHeight = rootedGrowth ? real.getMaxBuildHeight() - offset : height;
        InvocationHandler handler = (proxy, method, args) -> {
            String name = method.getName();
            int argc = args == null ? 0 : args.length;
            switch (name) {
                case "getMinBuildHeight":
                case "getMinY":
                    if (argc == 0) {
                        return 0;
                    }
                    break;
                case "getHeight":
                    if (argc == 0) {
                        return visibleHeight;
                    }
                    break;
                case "getMaxBuildHeight":
                    if (argc == 0) {
                        return visibleHeight;
                    }
                    break;
                case "getMinSection":
                    if (argc == 0) {
                        return 0;
                    }
                    break;
                case "getSectionIndex":
                    // Vanilla's ore feature writes through section access: it asks for the section index of a
                    // band Y and then reads and writes that section of the real chunk. Without this the band Y
                    // was taken as a world Y, so ores looked at a section far above the band and never placed.
                    if (argc == 1 && args[0] instanceof Integer y) {
                        return NetherFloorFeatureInventory.realSectionIndex(y, offset, real.getMinSection());
                    }
                    break;
                case "getMaxSection":
                    if (argc == 0) {
                        return SectionPos.blockToSectionCoord(visibleHeight - 1) + 1;
                    }
                    break;
                case "getSectionsCount":
                    if (argc == 0) {
                        return SectionPos.blockToSectionCoord(visibleHeight - 1) + 1;
                    }
                    break;
                case "isOutsideBuildHeight":
                    if (argc == 1 && args[0] instanceof BlockPos p) {
                        return p.getY() < 0 || p.getY() >= visibleHeight;
                    }
                    if (argc == 1 && args[0] instanceof Integer y) {
                        return y < 0 || y >= visibleHeight;
                    }
                    break;
                default:
                    break;
            }
            Object[] shifted = args;
            if (argc > 0) {
                shifted = args.clone();
                for (int i = 0; i < argc; i++) {
                    if (shifted[i] instanceof BlockPos p) {
                        shifted[i] = new BlockPos(p.getX(), NetherFloorFeatureInventory.worldY(p.getY(), offset), p.getZ());
                    }
                }
                if (name.equals("getNoiseBiome") && argc == 3 && shifted[1] instanceof Integer qy) {
                    shifted[1] = qy + QuartPos.fromBlock(offset);
                }
            }
            if (isWrite(name) && argc > 0 && shifted[0] instanceof BlockPos target
                    && !allowed(real, chunk, home, entry, carve, target, rootedGrowth)) {
                WRITES_DROPPED.incrementAndGet();
                return Boolean.FALSE;
            }
            // Vanilla's ore feature asks ensureCanWrite for every block before it writes straight into the
            // chunk section, past setBlock. Answering it with the same guard keeps each ore block to carved
            // blocks, out of Deep Dark and fortresses, and out of unfinished neighbours.
            if (name.equals("ensureCanWrite") && argc == 1 && shifted[0] instanceof BlockPos target
                    && !allowed(real, chunk, home, entry, carve, target)) {
                SECTION_WRITES_REFUSED.incrementAndGet();
                return Boolean.FALSE;
            }
            Object result;
            try {
                result = method.invoke(real, shifted);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
            if (isWrite(name) && Boolean.TRUE.equals(result)) {
                WRITES_KEPT.incrementAndGet();
            }
            // Heightmaps are clamped to the band's top, like the Nether's roof caps them there.
            if (name.equals("getHeightmapPos") && result instanceof BlockPos p) {
                return new BlockPos(p.getX(), Math.min(height, NetherFloorFeatureInventory.netherY(p.getY(), offset)), p.getZ());
            }
            if (name.equals("getHeight") && argc == 3 && result instanceof Integer y) {
                return Math.min(height, NetherFloorFeatureInventory.netherY(y, offset));
            }
            return result;
        };
        return (WorldGenLevel) Proxy.newProxyInstance(
                WorldGenLevel.class.getClassLoader(), new Class<?>[] {WorldGenLevel.class}, handler);
    }

    private static boolean isWrite(String name) {
        return name.equals("setBlock") || name.equals("setBlockAndUpdate") || name.equals("removeBlock")
                || name.equals("destroyBlock");
    }

    static boolean allowed(
            WorldGenLevel real, ChunkAccess chunk, ChunkPos home, NetherFloorOverlayRegistry.Entry entry,
            NetherFloorOverlayTerrain.CarveResult carve, BlockPos target) {
        return allowed(real, chunk, home, entry, carve, target, false);
    }

    private static boolean allowed(
            WorldGenLevel real, ChunkAccess chunk, ChunkPos home, NetherFloorOverlayRegistry.Entry entry,
            NetherFloorOverlayTerrain.CarveResult carve, BlockPos target, boolean rootedGrowth) {
        if (real.isOutsideBuildHeight(target)) {
            return false;
        }
        int cx = SectionPos.blockToSectionCoord(target.getX());
        int cz = SectionPos.blockToSectionCoord(target.getZ());
        int distance = Math.max(Math.abs(cx - home.x), Math.abs(cz - home.z));
        if (distance > 1) {
            return false;
        }
        ChunkAccess destination = chunk;
        int carveTopFloor;
        boolean neighbourDone = false;
        if (distance == 0) {
            carveTopFloor = carve.carveTops()[(target.getZ() & 15) * 16 + (target.getX() & 15)];
        } else {
            destination = real.getChunk(cx, cz, ChunkStatus.EMPTY, false);
            neighbourDone = destination != null && destination.getPersistedStatus().isOrAfter(ChunkStatus.FEATURES);
            if (!neighbourDone) {
                return false;
            }
            // The destination's own smoothed carve bound, never the raw seam: between the two the terrain is
            // original Overworld. A neighbour without the recorded bound refuses the write.
            int[] destinationTops = destination.hasData(ModAttachments.NETHER_FLOOR_CARVE_TOPS)
                    ? destination.getData(ModAttachments.NETHER_FLOOR_CARVE_TOPS)
                    : null;
            carveTopFloor = NetherFloorFeatureInventory.carveTopAt(destinationTops, target.getX() & 15, target.getZ() & 15);
        }
        if (NetherFloorFortressWrites.wrote(destination, target)) {
            return false; // never into an overlay fortress
        }
        boolean deepDark = NetherFloorOverlayTerrain.shouldPreserveOriginal(destination.getNoiseBiome(
                QuartPos.fromBlock(target.getX()), QuartPos.fromBlock(target.getY()), QuartPos.fromBlock(target.getZ())));
        if (!rootedGrowth) {
            return NetherFloorFeatureInventory.allowWrite(
                    distance, neighbourDone, target.getY(), carve.firstCarvedY(), carveTopFloor, deepDark);
        }
        return NetherFloorFeatureInventory.allowGrowthWrite(distance, neighbourDone, target.getY(),
                carve.firstCarvedY(), carveTopFloor, deepDark, true, real.getMaxBuildHeight(),
                target.getY() < carveTopFloor || real.getBlockState(target).canBeReplaced());
    }
}
