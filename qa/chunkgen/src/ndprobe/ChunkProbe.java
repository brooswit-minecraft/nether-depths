package ndprobe;

import com.mojang.datafixers.util.Pair;
import java.io.DataOutputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.lang.management.ThreadMXBean;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.chunk.storage.ChunkSerializer;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/** QA only. Generates new chunks before the first tick, times them, writes one line of hashes per chunk, stops. */
@Mod("ndprobe")
public final class ChunkProbe {
    private static final String[] OVERLAY = {"fortress", "bastion_remnant", "nether_fossil", "ruined_portal",
            "portal_frame", "lit_portal", "spire"};
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    public ChunkProbe(IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(ChunkProbe::started);
        if (Integer.getInteger("ndprobe.expire") != null) {
            NeoForge.EVENT_BUS.addListener(ChunkProbe::oneWorker);
        }
    }

    /** Before the levels exist, so every chunk stage runs on it. */
    private static void oneWorker(ServerAboutToStartEvent event) {
        try {
            // FreeTerraForged keeps Minecraft's own pool for the tiles this worker waits for; read here it cannot
            // pick up the worker itself, which would then wait for its own next task forever.
            try {
                Class.forName("etcodehome.freeterraforged.concurrent.ThreadPools").getField("WORLD_GEN").get(null);
            } catch (ClassNotFoundException absent) {
                say("one worker without FreeTerraForged");
            }
            var executor = MinecraftServer.class.getDeclaredField("executor");
            executor.setAccessible(true);
            OneWorker one = new OneWorker();
            executor.set(event.getServer(), one);
            OneWorker.active = one;
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(error);
        }
    }

    private static void started(ServerStartedEvent event) {
        MinecraftServer server = event.getServer();
        try {
            if (Boolean.getBoolean("ndprobe.preset")) {
                PresetWriter.write(server);
                say("PRESET WRITTEN");
            } else if (System.getProperty("ndprobe.ties") != null) {
                ties(server.overworld());
            } else if (System.getProperty("ndprobe.stability") != null) {
                stability(server.overworld());
            } else {
                run(server);
            }
            ChunkTrace.close();
            say("DONE");
        } catch (Throwable error) {
            error.printStackTrace();
            say("FAILED " + error);
        }
        server.halt(false);
    }

    /** FreeTerraForged drops cached terrain by the clock (60 s, looked at every 20 s) and answers a climate question
     *  differently afterwards. With ndprobe.expire=N the timers are stopped and everything cached is dropped after every
     *  N asked chunks instead (0: never), so two worlds go through the same states. */
    private static final Integer EXPIRE = Integer.getInteger("ndprobe.expire");
    private static int asked;
    private static int dropped;

    private static List<?> climateCaches() throws Exception {
        if (!ModList.get().isLoaded("freeterraforged")) {
            return List.of();
        }
        var field = Class.forName("etcodehome.freeterraforged.concurrent.cache.CacheManager").getDeclaredField("CACHES");
        field.setAccessible(true);
        return List.copyOf((List<?>) field.get(null));
    }

    private static void dropCaches() throws Exception {
        OneWorker.active.submit(() -> { }).get(); // whatever it still had to do is done
        for (Object cache : climateCaches()) {
            var lifetime = cache.getClass().getDeclaredField("lifetimeMS");
            lifetime.setAccessible(true);
            long usual = lifetime.getLong(cache);
            lifetime.setLong(cache, -3_600_000L);
            cache.getClass().getMethod("poll").invoke(cache);
            lifetime.setLong(cache, usual);
        }
        dropped++;
    }

    private static void ask(ServerLevel level, int x, int z, ChunkStatus status) throws Exception {
        level.getChunk(x, z, status, true);
        if (EXPIRE != null && EXPIRE > 0 && ++asked % EXPIRE == 0) {
            dropCaches();
        }
    }

    private static void say(String line) {
        System.out.println("NDPROBE " + line);
    }

    private record Grid(String name, int x, int z, int radius) { }

    private static void run(MinecraftServer server) throws Exception {
        ServerLevel level = server.overworld();
        boolean parallel = Boolean.getBoolean("ndprobe.parallel");
        say("world seed=" + level.getSeed() + " minY=" + level.getMinBuildHeight() + " height=" + level.getHeight()
                + " parallel=" + parallel);
        List<Grid> grids = new ArrayList<>();
        for (String part : System.getProperty("ndprobe.grids").split(";")) {
            String[] n = part.split(",");
            grids.add(new Grid(n[0], Integer.parseInt(n[1]), Integer.parseInt(n[2]), Integer.parseInt(n[3])));
        }
        int structureRadius = Integer.getInteger("ndprobe.structureRadius", -1);
        if (structureRadius >= 0) {
            var registry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            for (String name : OVERLAY) {
                ResourceKey<Structure> key = ResourceKey.create(Registries.STRUCTURE,
                        ResourceLocation.fromNamespaceAndPath("netherdepths", "nether_floor_overlay_" + name));
                Holder<Structure> holder = registry.getHolder(key).orElse(null);
                Pair<BlockPos, Holder<Structure>> found = holder == null ? null : level.getChunkSource().getGenerator()
                        .findNearestMapStructure(level, HolderSet.direct(holder), new BlockPos(20000, 0, 20000), 100, false);
                say("locate " + name + " " + (found == null ? "none" : found.getFirst().toShortString()));
                if (found != null) {
                    ChunkPos at = new ChunkPos(found.getFirst());
                    grids.add(new Grid(name, at.x, at.z, structureRadius));
                }
            }
        }
        if (EXPIRE != null) {
            for (Object cache : climateCaches()) {
                ((AutoCloseable) cache).close(); // cancels its timer, nothing else
            }
            dropCaches();
            OneWorker.active.fresh();
        }
        for (Grid grid : grids) {
            long[] cpu = cpu();
            long wall = System.nanoTime();
            if (!parallel) {
                // Features write into neighbour chunks, so their order matters: finish them one chunk at a time, in one
                // fixed order and three chunks past the edge, before anything asks for a full chunk.
                for (int z = grid.z - grid.radius - 3; z <= grid.z + grid.radius + 3; z++) {
                    for (int x = grid.x - grid.radius - 3; x <= grid.x + grid.radius + 3; x++) {
                        ask(level, x, z, ChunkStatus.FEATURES);
                    }
                }
            }
            if (parallel) {
                level.getChunkSource().addRegionTicket(TicketType.START, new ChunkPos(grid.x, grid.z), grid.radius, Unit.INSTANCE);
            }
            for (int z = grid.z - grid.radius; z <= grid.z + grid.radius; z++) {
                for (int x = grid.x - grid.radius; x <= grid.x + grid.radius; x++) {
                    ask(level, x, z, ChunkStatus.FULL);
                }
            }
            wall = System.nanoTime() - wall;
            long[] after = cpu();
            int side = 2 * grid.radius + 1;
            say(String.format(Locale.ROOT, "grid %s chunks=%d wall_ms=%.1f threads_cpu_ms=%.1f process_cpu_ms=%.1f",
                    grid.name, side * side, wall / 1e6, (after[0] - cpu[0]) / 1e6, (after[1] - cpu[1]) / 1e6));
        }
        if (EXPIRE != null) {
            say("expire every=" + EXPIRE + " caches=" + climateCaches().size() + " dropped=" + dropped + " asked=" + asked);
        }
        String out = System.getProperty("ndprobe.out");
        if (out == null) {
            return;
        }
        Map<Long, List<String>> entities = new TreeMap<>();
        for (Entity entity : level.getAllEntities()) {
            entities.computeIfAbsent(entity.chunkPosition().toLong(), k -> new ArrayList<>())
                    .add(entity.getType() + "@" + entity.position());
        }
        Map<String, Integer> starts = new TreeMap<>();
        Map<String, Integer> biomeCells = new TreeMap<>();
        List<String> lines = new ArrayList<>();
        java.util.Set<Long> done = new java.util.HashSet<>();
        int entityCount = 0;
        java.io.PrintWriter dump = new java.io.PrintWriter(new java.io.OutputStreamWriter(new java.util.zip.GZIPOutputStream(
                Files.newOutputStream(Path.of(out + ".gz"))), java.nio.charset.StandardCharsets.UTF_8));
        for (Grid grid : grids) {
            for (int z = grid.z - grid.radius; z <= grid.z + grid.radius; z++) {
                for (int x = grid.x - grid.radius; x <= grid.x + grid.radius; x++) {
                    if (!done.add(ChunkPos.asLong(x, z))) {
                        continue;
                    }
                    ChunkAccess chunk = level.getChunk(x, z, ChunkStatus.FULL, true);
                    Map<String, String> parts = new TreeMap<>();
                    parts.put("=blocks", blocks(chunk));
                    parts.put("=biomes", biomes(chunk, level.getMinBuildHeight(), biomeCells));
                    CompoundTag tag = ChunkSerializer.write(level, chunk);
                    // NeoForge's monster rooms pick the spawner's mob from a list whose order changes between starts, so
                    // that one value is compared by itself and left out of the bytes.
                    parts.put("=spawner_mobs", spawnerMobs(tag));
                    // A chunk's maps are written in the order of their hash table, which depends on where Java happened to
                    // put the structure objects: the content is compared with sorted names, the raw order by itself.
                    parts.put("=bytes", hashText(tag.toString()));
                    parts.put("=raw_bytes", hash(tag));
                    for (String key : tag.getAllKeys()) {
                        parts.put(key, hashText(tag.get(key).toString()));
                        if (!key.equals("sections")) {
                            dump.println(x + "\t" + z + "\t" + key + "\t" + tag.get(key).toString().replace('\n', ' '));
                        }
                    }
                    dump.println(x + "\t" + z + "\t=blocks\t" + runs(chunk));
                    List<String> here = entities.getOrDefault(ChunkPos.asLong(x, z), List.of());
                    entityCount += here.size();
                    parts.put("=entities", hashText(here.stream().sorted().toList().toString()));
                    for (Map.Entry<Structure, StructureStart> start : chunk.getAllStarts().entrySet()) {
                        if (start.getValue().isValid()) {
                            starts.merge(String.valueOf(level.registryAccess().registryOrThrow(Registries.STRUCTURE)
                                    .getKey(start.getKey())), 1, Integer::sum);
                        }
                    }
                    StringBuilder line = new StringBuilder(grid.name + " " + x + " " + z);
                    parts.forEach((k, v) -> line.append(' ').append(k).append(':').append(v));
                    lines.add(line.toString());
                }
            }
        }
        Files.write(Path.of(out), lines);
        for (int id = 0; id < Block.BLOCK_STATE_REGISTRY.size(); id++) {
            dump.println("0\t0\t#" + id + "\t" + Block.stateById(id));
        }
        dump.close();
        try {
            var steady = Class.forName("io.github.brooswitminecraft.netherdepths.NetherFloorSteadyClimate")
                    .getDeclaredMethod("isSteady", net.minecraft.world.level.biome.Climate.Sampler.class);
            steady.setAccessible(true);
            say("steady climate " + steady.invoke(null, level.getChunkSource().randomState().sampler()));
        } catch (ClassNotFoundException released) {
            say("steady climate not asked by this build");
        }
        say("hashed chunks=" + lines.size() + " entities=" + entityCount);
        say("starts " + starts);
        say("band biomes " + biomeCells);
    }

    /**
     * Vanilla's biome search starts from the last biome this thread found and only moves on when another one is
     * strictly nearer, so at an exact tie the answer is whichever was found last. For every Deep Dark cell a chunk's
     * carve reads, this asks the search again after each biome found nearby and reports the cells where that decides
     * whether it is Deep Dark.
     */
    private static void ties(ServerLevel level) {
        var source = level.getChunkSource().getGenerator().getBiomeSource();
        var sampler = level.getChunkSource().randomState().sampler();
        say("biome source " + source.getClass().getName() + ", sampler kept " + (sampler == level.getChunkSource().randomState().sampler()));
        for (String part : System.getProperty("ndprobe.ties").split(";")) {
            int chunkX = Integer.parseInt(part.split(",")[0]);
            int chunkZ = Integer.parseInt(part.split(",")[1]);
            int minQy = (level.getMinBuildHeight() >> 2) - 3;
            Map<String, int[]> primers = new TreeMap<>();
            for (int qy = minQy; qy < 8; qy++) {
                for (int qz = chunkZ * 4 - 3; qz < chunkZ * 4 + 7; qz++) {
                    for (int qx = chunkX * 4 - 3; qx < chunkX * 4 + 7; qx++) {
                        primers.putIfAbsent(name(source.getNoiseBiome(qx, qy, qz, sampler)), new int[] {qx, qy, qz});
                    }
                }
            }
            int cells = 0;
            int decided = 0;
            List<String> shown = new ArrayList<>();
            for (int qy = minQy; qy < 8; qy++) {
                for (int qz = chunkZ * 4 - 3; qz < chunkZ * 4 + 7; qz++) {
                    for (int qx = chunkX * 4 - 3; qx < chunkX * 4 + 7; qx++) {
                        cells++;
                        Map<String, String> answers = new TreeMap<>();
                        for (int[] at : primers.values()) {
                            String primer = name(source.getNoiseBiome(at[0], at[1], at[2], sampler));
                            answers.merge(name(source.getNoiseBiome(qx, qy, qz, sampler)), primer, (a, b) -> a + "+" + b);
                        }
                        if (answers.size() > 1 && answers.containsKey("minecraft:deep_dark")) {
                            decided++;
                            if (shown.size() < 4) {
                                shown.add("block (" + qx * 4 + "," + qy * 4 + "," + qz * 4 + ") answer=after " + answers + " climate " + sampler.sample(qx, qy, qz));
                            }
                        }
                    }
                }
            }
            say("ties " + part + " cells=" + cells + " biomes near " + primers.keySet() + " deep dark decided by the search before=" + decided + " " + shown);
        }
    }

    /** Whether the world's climate gives the same answer for the same place before and after chunks there exist. */
    private static void stability(ServerLevel level) throws Exception {
        for (String part : System.getProperty("ndprobe.stability").split(";")) {
            int chunkX = Integer.parseInt(part.split(",")[0]);
            int chunkZ = Integer.parseInt(part.split(",")[1]);
            double[] fresh = climate(level, chunkX, chunkZ);
            double[] again = climate(level, chunkX, chunkZ);
            for (int z = chunkZ - 2; z <= chunkZ + 2; z++) {
                for (int x = chunkX - 2; x <= chunkX + 2; x++) {
                    level.getChunk(x, z, ChunkStatus.FEATURES, true);
                }
            }
            double[] after = climate(level, chunkX, chunkZ);
            for (int x = chunkX + 40; x < chunkX + 56; x++) {
                for (int z = chunkZ + 40; z < chunkZ + 56; z++) {
                    level.getChunk(x, z, ChunkStatus.NOISE, true);
                }
            }
            double[] later = climate(level, chunkX, chunkZ);
            say("climate at " + part + " values=" + fresh.length + " asked twice before generating: " + compare(fresh, again)
                    + "; before against right after generating: " + compare(fresh, after)
                    + "; right after against after 256 far chunks: " + compare(after, later)
                    + "; before against after 256 far chunks: " + compare(fresh, later));
        }
    }

    private static final String[] CLIMATE = {"continentalness", "erosion", "depth", "temperature", "humidity", "weirdness"};

    private static double[] climate(ServerLevel level, int chunkX, int chunkZ) {
        var sampler = level.getChunkSource().randomState().sampler();
        var functions = new net.minecraft.world.level.levelgen.DensityFunction[] {sampler.continentalness(), sampler.erosion(),
                sampler.depth(), sampler.temperature(), sampler.humidity(), sampler.weirdness()};
        double[] values = new double[functions.length * 80 * 80];
        for (int f = 0; f < functions.length; f++) {
            for (int i = 0; i < 6400; i++) {
                values[f * 6400 + i] = functions[f].compute(new net.minecraft.world.level.levelgen.DensityFunction.SinglePointContext(
                        (chunkX - 2) * 16 + i % 80, 0, (chunkZ - 2) * 16 + i / 80));
            }
        }
        return values;
    }

    private static String compare(double[] one, double[] two) {
        StringBuilder text = new StringBuilder();
        for (int f = 0; f < CLIMATE.length; f++) {
            int changed = 0;
            double most = 0;
            for (int i = f * 6400; i < (f + 1) * 6400; i++) {
                if (one[i] != two[i]) {
                    changed++;
                    most = Math.max(most, Math.abs(one[i] - two[i]));
                }
            }
            if (changed > 0) {
                text.append(CLIMATE[f]).append(' ').append(changed).append(" of 6400 columns, up to ").append(most).append(' ');
            }
        }
        return text.isEmpty() ? "same" : text.toString();
    }

    private static String spawnerMobs(CompoundTag chunk) throws Exception {
        StringBuilder mobs = new StringBuilder();
        for (Tag tag : chunk.getList("block_entities", Tag.TAG_COMPOUND)) {
            CompoundTag entity = (CompoundTag) tag;
            if (entity.getString("id").equals("minecraft:mob_spawner")) {
                mobs.append(entity.get("SpawnData")).append(';');
                entity.remove("SpawnData");
            }
        }
        return hashText(mobs.toString());
    }

    private static String name(Holder<Biome> biome) {
        return biome.unwrapKey().map(k -> k.location().toString()).orElse("?");
    }

    /** CPU time of the server thread and the generation workers, and of the whole process. */
    private static long[] cpu() {
        long sum = 0;
        for (ThreadInfo info : THREADS.getThreadInfo(THREADS.getAllThreadIds())) {
            if (info != null && (info.getThreadName().startsWith("Worker-") || info.getThreadName().equals("Server thread"))) {
                sum += Math.max(0, THREADS.getThreadCpuTime(info.getThreadId()));
            }
        }
        long process = ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
        return new long[] {sum, process};
    }

    /** Every block state in every section, whatever its palette looks like. */
    private static String blocks(ChunkAccess chunk) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        DataOutputStream out = new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest));
        for (LevelChunkSection section : chunk.getSections()) {
            for (int i = 0; i < 4096; i++) {
                out.writeInt(Block.getId(section.getBlockState(i & 15, i >> 8, (i >> 4) & 15)));
            }
        }
        return shorten(digest);
    }

    /** Block ids as "id*count" runs, sections bottom up, x fastest, then z, then y. */
    private static String runs(ChunkAccess chunk) {
        StringBuilder text = new StringBuilder();
        int last = -1;
        int count = 0;
        for (LevelChunkSection section : chunk.getSections()) {
            for (int i = 0; i < 4096; i++) {
                int id = Block.getId(section.getBlockState(i & 15, i >> 8, (i >> 4) & 15));
                if (id != last && count > 0) {
                    text.append(last).append('*').append(count).append(' ');
                    count = 0;
                }
                last = id;
                count++;
            }
        }
        return text.append(last).append('*').append(count).toString();
    }

    private static String biomes(ChunkAccess chunk, int minY, Map<String, Integer> band) throws Exception {
        StringBuilder text = new StringBuilder();
        LevelChunkSection[] sections = chunk.getSections();
        for (int s = 0; s < sections.length; s++) {
            for (int i = 0; i < 64; i++) {
                Holder<Biome> biome = sections[s].getNoiseBiome(i & 3, i >> 4, (i >> 2) & 3);
                String name = biome.unwrapKey().map(k -> k.location().toString()).orElse("?");
                text.append(name).append(';');
                if (s < 4) {
                    band.merge(name, 1, Integer::sum);
                }
            }
        }
        return hashText(text.toString());
    }

    private static String hash(Tag tag) throws Exception {
        CompoundTag root;
        if (tag instanceof CompoundTag compound) {
            root = compound;
        } else {
            root = new CompoundTag();
            root.put("v", tag);
        }
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        NbtIo.write(root, new DataOutputStream(new DigestOutputStream(OutputStream.nullOutputStream(), digest)));
        return shorten(digest);
    }

    private static String hashText(String text) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        digest.update(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return shorten(digest);
    }

    private static String shorten(MessageDigest digest) {
        return HexFormat.of().formatHex(digest.digest()).substring(0, 24);
    }
}
