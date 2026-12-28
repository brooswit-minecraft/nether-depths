package io.github.brooswitminecraft.netherdepths;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.configurations.FeatureConfiguration;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Natural glowstone clusters below this column's local seam
 * ({@link NetherFloorOverworldPreset#seamHeight}, MINECRAFT-608) in the
 * opt-in {@code nether_floor_overworld} preset ({@link NetherFloorOverworldPreset}),
 * placed by directly invoking vanilla's own {@link Feature#GLOWSTONE_BLOB}
 * (the real feature {@code minecraft:nether_wastes} decorates with) instead
 * of reimplementing cluster growth. A datapack biome-feature addition was
 * not an option: this preset's Overworld dimension reuses vanilla
 * Overworld biome IDs, so adding the feature to any of those biomes would
 * leak glowstone into every normal Overworld world sharing them.
 *
 * <p>Decoration is deferred from {@link ChunkEvent.Load} to a later
 * {@link LevelTickEvent.Post} for that level: NeoForge's own Javadoc on
 * {@code ChunkEvent.Load} warns the backing chunk may not yet be promoted
 * to {@code ChunkStatus.FULL} when that event fires, and placing blocks
 * immediately risks a chunk-loading deadlock.
 *
 * <p>Review follow-up (comment 57332): an earlier head tracked pending
 * decoration purely in a volatile, in-memory queue keyed off
 * {@code ChunkEvent.Load#isNewChunk()}. Since vanilla only ever reports a
 * chunk as new the one time it's first generated, a chunk that unloaded
 * (or a server that stopped) before its turn in the one-per-tick drain
 * came up would never be reconsidered -- permanently skipping required
 * decoration, and the GameTest coverage at the time force-drained the
 * queue synchronously, so it never exercised that gap. The in-memory
 * per-level queue below still exists -- it is still needed to defer the
 * actual block placement safely past the chunk-load-deadlock window.
 *
 * <p>Further review follow-up (comment 58151, MINECRAFT-632): the fix
 * above for THAT gap introduced a different one. Re-checking a plain
 * "undecorated" attachment (default {@code false}) on every load cannot
 * tell a genuinely new, mod-owned chunk apart from an OLD chunk that
 * predates this handler/overlay ever being active on its dimension --
 * both read back {@code false}, since that attachment's default applies
 * equally to a chunk that was never touched at all. That made this
 * handler a retrofit violation: an old chunk got enqueued, had its
 * decorated-flag attachment written, and had {@code setUnsaved} called on
 * it, purely because this attachment happened to default to {@code false}
 * for it too. The fix follows {@link NetherFloorBedrockFloorHandler}'s own
 * already-reviewed fix for this exact class of bug: durable state is now
 * {@link ModAttachments#NETHER_FLOOR_GLOWSTONE_PENDING}, with the OPPOSITE
 * default polarity ({@code false} means "nothing to do", not "not yet
 * done"). Only an actual {@code ChunkEvent.Load} with {@code isNewChunk()
 * == true} ever sets it {@code true} in the first place ({@link
 * #shouldMarkPendingAndQueue}, the exact pure decision {@link
 * NetherFloorBedrockFloorHandler#shouldMarkPendingAndQueue} already
 * established); {@code onChunkLoad} then re-queues a chunk whose durable
 * flag is ALREADY {@code true} on any subsequent load (new or not) -- but
 * never a chunk whose flag is still at its default {@code false}. A
 * single flag replaces the old separate "decorated" attachment entirely:
 * re-running {@code decorate} on an already-decorated chunk was always
 * otherwise harmless (placement attempts aren't tracked per-spot), so the
 * only state actually needed is "is a decoration attempt owed", exactly
 * what the bedrock handler's own single pending flag already captures --
 * no second "is this done" flag is needed here either. The flag flips
 * back to {@code false} only once decoration has actually been applied.
 *
 * <p>Pending chunks (and the durable-flag re-check above) are tracked
 * per-{@link ServerLevel}, not as a single shared structure of bare
 * positions: the GameTest fixtures for this slice run a throwaway dynamic
 * dimension on our registered settings alongside the real game's own
 * Overworld in the same server, and two different levels can easily share
 * the same chunk coordinates.
 */
public final class NetherFloorGlowstoneHandler {

    /** Keeps generated positions off the world's bottom few layers, same margin vanilla's own placement windows use. */
    private static final int MIN_Y_MARGIN = 4;
    private static final int MAX_ATTEMPTS_PER_CHUNK = 10;

    private static final Map<ServerLevel, Queue<ChunkPos>> PENDING = new ConcurrentHashMap<>();
    /** Guards against queuing the same not-yet-decorated chunk twice while it is already pending in {@link #PENDING}. */
    private static final Map<ServerLevel, Set<ChunkPos>> QUEUED = new ConcurrentHashMap<>();

    private NetherFloorGlowstoneHandler() {
    }

    /**
     * MINECRAFT-632 review follow-up (comment 58151): pure state-transition
     * core of {@link #onChunkLoad}, with no {@code ChunkAccess}/registry/
     * engine dependency at all -- lets the durable pending state machine be
     * unit tested with injected booleans (no server/GameTestServer boot).
     * Identical decision to {@link NetherFloorBedrockFloorHandler#shouldMarkPendingAndQueue}
     * -- this handler reuses that exact gate rather than a second,
     * independently-maintained one. See {@code NetherFloorGlowstoneGatingTest}
     * for the full new/pending/already-sealed/no-retrofit matrix,
     * especially the old-chunk (not new, pending false) case that must
     * never enqueue.
     *
     * @param isNewChunk       {@code ChunkEvent.Load#isNewChunk()} -- true only the one time this chunk is first generated.
     * @param currentlyPending the chunk's current {@link ModAttachments#NETHER_FLOOR_GLOWSTONE_PENDING} value.
     * @return whether this load should mark the durable flag pending (iff {@code isNewChunk}) and (re-)queue a decoration attempt -- always identical: queue iff the flag ends up true.
     */
    public static boolean shouldMarkPendingAndQueue(boolean isNewChunk, boolean currentlyPending) {
        return isNewChunk || currentlyPending;
    }

    /**
     * Whether this handler places glowstone in newly generated chunks of a level. Not in an overlay world whose band
     * feature pass is on: there {@link NetherFloorBandFeatures} places vanilla's own {@code glowstone_extra} and
     * {@code glowstone}, seeded, at generation time. The preset, the generic biome-source route and an overlay world
     * with the band feature pass switched off keep this handler. Chunks already marked pending before that change
     * are still finished, so no promised decoration is lost.
     *
     * @param presetOrBiomeSource the level is the preset or uses this mod's biome source
     * @param overlayActive       the Mixin-wired overlay is active for the level
     * @param bandFeaturesOn      {@code netherFloorOverlayNativeFeatures} is on
     */
    public static boolean placesInNewChunks(boolean presetOrBiomeSource, boolean overlayActive, boolean bandFeaturesOn) {
        return presetOrBiomeSource || !(overlayActive && bandFeaturesOn);
    }

    private static boolean placesInNewChunks(ServerLevel level) {
        return placesInNewChunks(
                NetherFloorOverworldPreset.isNetherFloorOverworld(level)
                        || NetherFloorOverworldPreset.isGenericNetherFloorBiomeSource(level),
                NetherFloorOverworldPreset.isGenericOverlayActive(level),
                NetherFloorOverlayConfig.nativeFeatures());
    }

    @SubscribeEvent
    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !NetherFloorOverworldPreset.isNetherFloorActive(level)) {
            return;
        }
        ChunkAccess chunk = event.getChunk();
        boolean currentlyPending = chunk.getData(ModAttachments.NETHER_FLOOR_GLOWSTONE_PENDING);
        // A new chunk of an overlay world whose band pass placed vanilla glowstone at generation is not ours.
        boolean newAndOurs = event.isNewChunk() && placesInNewChunks(level);
        boolean shouldQueue = shouldMarkPendingAndQueue(newAndOurs, currentlyPending);
        if (!shouldQueue) {
            // Neither a first-time generation event nor an already-pending
            // retry: an old, pre-existing chunk this handler has never
            // owned. No enqueue, no attachment write, no setUnsaved --
            // this chunk is never touched at all (MINECRAFT-632, comment
            // 58151 retrofit fix).
            return;
        }
        if (newAndOurs) {
            // The only moment a chunk is ever marked pending: never on an
            // ordinary later load of an already-existing (pre-feature or
            // already-decorated) chunk.
            chunk.setData(ModAttachments.NETHER_FLOOR_GLOWSTONE_PENDING, Boolean.TRUE);
        }
        ChunkPos pos = chunk.getPos();
        Set<ChunkPos> queued = QUEUED.computeIfAbsent(level, l -> ConcurrentHashMap.newKeySet());
        if (queued.add(pos)) {
            PENDING.computeIfAbsent(level, l -> new ConcurrentLinkedQueue<>()).add(pos);
        }
    }

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !NetherFloorOverworldPreset.isNetherFloorActive(level)) {
            return;
        }
        Queue<ChunkPos> queue = PENDING.get(level);
        ChunkPos pos = queue == null ? null : queue.poll();
        if (pos == null) {
            return;
        }
        Set<ChunkPos> queued = QUEUED.get(level);
        if (queued != null) {
            queued.remove(pos);
        }
        // The chunk may have unloaded again since it was queued: its durable flag is still
        // true, so the next real load re-queues it rather than losing the decoration silently.
        LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x, pos.z);
        if (chunk != null && chunk.getData(ModAttachments.NETHER_FLOOR_GLOWSTONE_PENDING)) {
            decorate(level, chunk);
        }
    }

    /**
     * MINECRAFT-608: the exclusive Y ceiling a glowstone attempt at this
     * column may land below -- this column's own local seam, not a fixed
     * Y=0 (see {@link NetherFloorOverworldPreset#seamHeight}). Returned as
     * the number of candidate Y values in {@code [minY, seamY)}, i.e. 0 or
     * negative means no eligible Y at all at this column.
     *
     * <p>Public and separated from the per-chunk random attempt loop
     * specifically so a GameTest can assert this exact computation tracks
     * a raised/lowered local seam deterministically, without depending on
     * {@code decorate}'s own per-attempt random draws actually landing in
     * the (sometimes very narrow) eligible band -- see
     * {@code NetherFloorSpawnsGameTests#glowstoneCeilingRangeTracksLocalSeamDeterministically}.
     */
    public static int belowSeamRange(ServerLevel level, int x, int z, int minY) {
        int seamY = (int) Math.floor(NetherFloorOverworldPreset.seamHeight(level, x, z));
        return seamY - minY;
    }

    /**
     * MINECRAFT-612 review follow-up (John, comments 57522/57525/57526/
     * 57536; Wroosbit 57534; opus self-review 57533): glowstone above a
     * column's own local seam can come from TWO distinct routes. (1)
     * This handler's own {@link Feature#GLOWSTONE_BLOB} call: vanilla's
     * {@code GlowstoneFeature} grows a cluster at offsets {@code dx,dz =
     * nextInt(8) - nextInt(8)} (range [-7, 7]) and {@code dy = -nextInt(12)}
     * (range [-11, 0] -- never upward), so a block up to 7 blocks away
     * from an origin that was safely below ITS OWN column's seam can
     * still land at/above a DIFFERENT, nearby (possibly cross-chunk)
     * column's seam. (2) Real vanilla Nether biomes decorate themselves
     * with their OWN registered {@code glowstone_extra} placed feature
     * during ordinary chunk generation, entirely independent of this
     * handler; confirmed from the real registered vanilla data that
     * feature's own {@code height_range} placement modifier spans nearly
     * this dimension's entire height before its own zoomed/blended biome
     * filter narrows it down, so there is no fixed margin above the seam
     * that bounds where it can land.
     *
     * <p>John's scope decision (comment 57536) rejected deleting glowstone
     * after the fact entirely -- a bounding-box or full-chunk scan can
     * still misattribute a write, and a persistent cleanup flag is extra
     * state to get wrong. Route (1) is now write-time PREVENTION instead
     * of write-then-clean: {@link #placeGlowstoneBelowSeam} passes
     * {@link Feature#GLOWSTONE_BLOB} a {@link #seamGuardedLevel}-wrapped
     * {@code WorldGenLevel} whose every {@code setBlock} call -- the
     * origin's own write AND each grown cell, vanilla's {@code GlowstoneFeature}
     * never calls anything else to place a block -- is checked against
     * that exact destination column's own seam before being allowed
     * through at all. A rejected write is never written in the first
     * place, so there is nothing to ever delete, no bounding box, no
     * flag, and a cross-chunk destination is covered automatically (the
     * wrapper has no notion of chunk boundaries at all, it only ever
     * checks the literal destination position against its own column).
     *
     * <p>Route (2) needed a different call site entirely, since real
     * vanilla Nether biomes' own {@code glowstone_extra} decoration runs
     * inside vanilla's own chunk-generation pipeline, which builds and
     * passes its OWN {@code WorldGenRegion} -- this handler has no call
     * site here to substitute a guarded level into. {@link ChunkGenerator#applyBiomeDecoration}
     * is the actual entry point vanilla's decoration pipeline calls with
     * that {@code WorldGenLevel}, and it is a plain overridable method,
     * not Mixin-only: {@link NetherFloorNoiseChunkGenerator}, this
     * preset's own registered generator type, overrides it to wrap that
     * level with this SAME {@link #seamGuardedLevel} before delegating
     * to vanilla's own implementation -- so route (2)'s writes are
     * guarded exactly like route (1)'s, with no scan, no bounding box,
     * and no persistent flag either.
     */
    private static void decorate(ServerLevel level, LevelChunk chunk) {
        ChunkPos chunkPos = chunk.getPos();
        RandomSource random = RandomSource.create();
        int minY = level.getMinBuildHeight() + MIN_Y_MARGIN;
        int attempts = random.nextInt(MAX_ATTEMPTS_PER_CHUNK);
        for (int i = 0; i < attempts; i++) {
            int x = chunkPos.getMinBlockX() + random.nextInt(16);
            int z = chunkPos.getMinBlockZ() + random.nextInt(16);
            int belowSeamRange = belowSeamRange(level, x, z, minY);
            if (belowSeamRange <= 0) {
                continue;
            }
            int y = minY + random.nextInt(belowSeamRange);
            BlockPos origin = new BlockPos(x, y, z);
            placeGlowstoneBelowSeam(level, origin, random);
        }
        chunk.setData(ModAttachments.NETHER_FLOOR_GLOWSTONE_PENDING, Boolean.FALSE);
        chunk.setUnsaved(true);
    }

    /**
     * Route (1) fix: invokes {@link Feature#GLOWSTONE_BLOB} through
     * {@link #seamGuardedLevel}, so every block it writes -- the origin
     * and each grown cell -- is checked against its own destination
     * column's seam at the moment of the write, never after. Nothing
     * this call did not itself just decide to write is ever touched.
     */
    private static void placeGlowstoneBelowSeam(ServerLevel level, BlockPos origin, RandomSource random) {
        WorldGenLevel guarded = seamGuardedLevel(level);
        Feature.GLOWSTONE_BLOB.place(FeatureConfiguration.NONE, guarded, level.getChunkSource().getGenerator(), random, origin);
    }

    /**
     * A {@link WorldGenLevel} that delegates every call to {@code level}
     * unchanged except {@code setBlock}: a write whose target block state
     * is glowstone and whose destination position is at/above that exact
     * column's own {@link NetherFloorOverworldPreset#seamHeight} is
     * silently dropped (returns {@code false}, matching
     * {@code LevelWriter#setBlock}'s own "did not place" contract)
     * instead of being delegated. A {@link Proxy} over the interface --
     * not a hand-written delegate -- because {@code WorldGenLevel}'s own
     * supertype chain ({@code ServerLevelAccessor}, {@code LevelAccessor},
     * etc.) is dozens of methods; every one of them still reaches the
     * real {@code level}'s own concrete implementation via reflection,
     * only {@code setBlock} is ever actually intercepted. Package-visible
     * (not {@code private}) so {@link NetherFloorNoiseChunkGenerator} can
     * reuse this exact same guard for route (2) -- one definition of
     * "what's a safe glowstone write" for both routes.
     *
     * <p>MINECRAFT-632 review follow-up (58151): resolves its bounds via
     * {@link NetherFloorOverworldPreset#liveBoundsFor(WorldGenLevel)} --
     * John's comment 58151 found this call site still re-deriving bounds
     * via {@code bandBoundsFor(level.getMinBuildHeight())}, silently
     * assuming the default 64-block depth even when a non-default-depth
     * overlay is actually active for {@code level}.
     */
    public static WorldGenLevel seamGuardedLevel(WorldGenLevel level) {
        return seamGuardedLevel(level, NetherFloorOverworldPreset.liveBoundsFor(level));
    }

    /**
     * MINECRAFT-632 (John's follow-up, comment 58136): same guard as
     * {@link #seamGuardedLevel(WorldGenLevel)}, but taking the active
     * seam's {@code (lowerY, upperY)} bounds explicitly instead of
     * re-deriving them from {@code level.getMinBuildHeight()} with the
     * ticket's default 64-block depth -- needed by
     * {@code ChunkGeneratorDecorationGuardMixin}'s route-2 guard for the
     * new, Mixin-wired overlay, whose configured band depth
     * ({@link NetherFloorOverlayConfig#depth()}) is not always the
     * default. {@link #seamGuardedLevel(WorldGenLevel)} now supplies its
     * own LIVE, validated bounds (via {@link NetherFloorOverworldPreset#liveBoundsFor(WorldGenLevel)})
     * to this, rather than a hardcoded default-depth derivation.
     */
    public static WorldGenLevel seamGuardedLevel(WorldGenLevel level, NetherFloorOverworldPreset.Bounds bounds) {
        return interceptingProxy(WorldGenLevel.class, level, "setBlock", args -> rejectsWrite(level, bounds, args));
    }

    /**
     * The decision of {@link #seamGuardedLevel(WorldGenLevel, NetherFloorOverworldPreset.Bounds)} for one
     * {@code setBlock} call's arguments: true for glowstone at or above its column's seam. Shared with
     * {@link NetherFloorSpireReservation}, whose guard applies this rule itself.
     */
    static boolean rejectsWrite(WorldGenLevel level, NetherFloorOverworldPreset.Bounds bounds, Object[] args) {
        // MINECRAFT-612 review follow-up (John, comment 57551): checked
        // in this exact order deliberately -- state.is(GLOWSTONE) is a
        // cheap identity check, NetherFloorOverworldPreset#seamHeight
        // samples a real density function. An earlier head computed the
        // seam unconditionally before checking the block type, so every
        // unrelated feature/vanilla write during decoration paid for a
        // noise sample it never needed. Short-circuiting on
        // non-glowstone first means only an actual glowstone candidate
        // ever reaches the density function at all.
        if (!(args.length >= 2 && args[0] instanceof BlockPos pos && args[1] instanceof BlockState state)) {
            return false;
        }
        if (!state.is(Blocks.GLOWSTONE)) {
            return false;
        }
        double seam = NetherFloorOverworldPreset.seamHeight(
                ((net.minecraft.server.level.ServerChunkCache) level.getChunkSource()).randomState(),
                pos.getX(), pos.getZ(), bounds);
        return shouldRejectWrite(true, pos.getY(), seam);
    }

    /**
     * MINECRAFT-612 review follow-up (John, comment 57551): the reusable
     * {@link Proxy} machinery behind {@link #seamGuardedLevel}, pulled out
     * so {@code NetherFloorGlowstoneGuardTest} can drive this EXACT
     * mechanism -- not a reimplementation of it -- against a throwaway,
     * non-Minecraft interface with a recording delegate and an injected
     * rejection predicate, confirming a rejected call never reaches the
     * delegate and an allowed one does, with zero engine/registry
     * dependency.
     *
     * @param type             the interface to proxy.
     * @param delegate         the real instance every non-rejected call is forwarded to, via reflection (so its own concrete override always runs, default-interface-method or not).
     * @param interceptedMethod only a call to a method with this exact name is ever considered for rejection; every other method always forwards.
     * @param shouldReject     given that intercepted method's arguments, whether to reject (return {@code false}, never forwarding) this specific call.
     */
    static <T> T interceptingProxy(Class<T> type, T delegate, String interceptedMethod, java.util.function.Predicate<Object[]> shouldReject) {
        InvocationHandler handler = (proxy, method, args) -> {
            if (method.getName().equals(interceptedMethod) && args != null && shouldReject.test(args)) {
                return false;
            }
            return NetherFloorLevelCalls.forward(delegate, method, args);
        };
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    /**
     * Pure decision core of {@link #seamGuardedLevel}'s {@code setBlock}
     * guard, with no {@code BlockPos}/{@code BlockState}/engine
     * dependency at all -- lets the exact accept/reject logic be unit
     * tested with injected values (no server/GameTestServer boot). Both
     * route (1)'s {@code ServerLevel}-based call and route (2)'s
     * {@code WorldGenRegion}-based one (via {@link NetherFloorNoiseChunkGenerator})
     * funnel through this exact same decision -- there is only ever one
     * definition of "reject this write" for both paths, not two to keep
     * in sync. Takes no chunk-relative information at all (only the raw
     * destination Y and that destination column's own seam), so it
     * behaves identically regardless of which chunk the write's
     * destination falls in -- see {@code NetherFloorGlowstoneGuardTest}'s
     * cross-chunk-destination case.
     *
     * @param isGlowstoneWrite whether the write's target block state is glowstone -- anything else is never rejected (unrelated features/blocks are always preserved).
     * @param destinationY     the write's own destination Y.
     * @param destinationSeam  {@link NetherFloorOverworldPreset#seamHeight} at the write's own destination column (x, z) -- never the origin's.
     */
    public static boolean shouldRejectWrite(boolean isGlowstoneWrite, int destinationY, double destinationSeam) {
        return isGlowstoneWrite && destinationY >= destinationSeam;
    }
}
