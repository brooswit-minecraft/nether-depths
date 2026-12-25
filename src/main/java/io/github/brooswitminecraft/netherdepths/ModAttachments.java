package io.github.brooswitminecraft.netherdepths;

import com.mojang.serialization.Codec;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/**
 * Durable, per-chunk decoration markers, backed by NeoForge's own data
 * attachment system rather than in-memory state. A chunk's attachment is
 * serialized with the chunk itself (and copied from {@code ProtoChunk} to
 * {@code LevelChunk} on promotion), so it survives a server restart.
 *
 * <p>Review follow-up (comment 57332): {@link NetherFloorGlowstoneHandler}
 * originally tracked pending decoration purely in a volatile, in-memory
 * per-level queue, keyed off {@code ChunkEvent.Load#isNewChunk()}. Since
 * vanilla only ever reports a chunk as new the one time it's first
 * generated, a chunk that unloaded (or a server that stopped) before its
 * turn in the one-per-tick drain came up would never be reconsidered --
 * permanently skipping required decoration. Keying "does this chunk still
 * need decorating" off a durable attachment instead of the one-shot
 * "is this new" event flag means every future load of a still-pending
 * chunk re-queues it, so a lost or delayed decoration is always retried,
 * never silently dropped.
 *
 * <p>Further review follow-up (comment 58151, MINECRAFT-632): the original
 * {@code NETHER_FLOOR_GLOWSTONE_DECORATED} attachment used an "undecorated"
 * default polarity ({@code false} meaning "not yet done"), which could not
 * distinguish a genuinely new, mod-owned chunk from an old chunk that
 * simply predates this handler ever being active -- both read back
 * {@code false}. It has been replaced by {@link #NETHER_FLOOR_GLOWSTONE_PENDING},
 * using the opposite, retrofit-safe polarity {@link #NETHER_FLOOR_BEDROCK_SEAL_PENDING}
 * already established for exactly this problem.
 */
public final class ModAttachments {

    private static final DeferredRegister<AttachmentType<?>> ATTACHMENT_TYPES =
            DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, NetherDepthsMod.MODID);

    /**
     * MINECRAFT-632 review follow-up (comment 58151): retrofit violation
     * fix. {@code false} ("nothing pending") by default -- same polarity
     * and reasoning as {@link #NETHER_FLOOR_BEDROCK_SEAL_PENDING} below --
     * so a chunk that predates this handler/overlay ever being active on
     * its dimension, which never has this attachment explicitly set to
     * anything, is never enqueued, decorated-flag-written, or
     * {@code setUnsaved} by {@link NetherFloorGlowstoneHandler}, no matter
     * how many times it is reloaded. Only an actual {@code ChunkEvent.Load}
     * with {@code isNewChunk() == true} ever sets this {@code true} ("pending")
     * in the first place; {@code onChunkLoad} re-queues any chunk whose
     * durable flag is already {@code true} on every subsequent load too
     * (new or not), so a decoration that was queued but lost before its
     * tick turn (chunk unload, server stop) is retried the next time that
     * same chunk loads, rather than silently dropped. The flag flips back
     * to {@code false} only once decoration has actually been applied --
     * this single flag replaces the old {@code NETHER_FLOOR_GLOWSTONE_DECORATED}
     * attachment entirely (see {@link NetherFloorGlowstoneHandler}'s class
     * Javadoc for why one flag, exactly mirroring {@link #NETHER_FLOOR_BEDROCK_SEAL_PENDING}'s
     * own single-flag design, is sufficient here too).
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> NETHER_FLOOR_GLOWSTONE_PENDING =
            ATTACHMENT_TYPES.register(
                    "nether_floor_glowstone_pending",
                    () -> AttachmentType.builder(() -> Boolean.FALSE).serialize(Codec.BOOL).build());

    /**
     * MINECRAFT-612 review follow-up: {@code false} ("no seal pending") by
     * default so a chunk generated before this feature existed -- which
     * never has this attachment explicitly set -- is never touched; only
     * {@link NetherFloorBedrockFloorHandler#onChunkLoad} setting this
     * {@code true} at an actual {@code isNewChunk()} generation event ever
     * marks a chunk as needing the bedrock-floor seal. This default must
     * never cause a retrofit onto an existing save, so it is deliberately
     * the "nothing pending" polarity: {@code false} means nothing to do,
     * not "not yet done". {@link #NETHER_FLOOR_GLOWSTONE_PENDING} above now
     * uses this SAME polarity, for the same no-retrofit reason.
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> NETHER_FLOOR_BEDROCK_SEAL_PENDING =
            ATTACHMENT_TYPES.register(
                    "nether_floor_bedrock_seal_pending",
                    () -> AttachmentType.builder(() -> Boolean.FALSE).serialize(Codec.BOOL).build());

    /**
     * MINECRAFT-637: {@code false} by default so an ordinary
     * {@code minecraft:zombified_piglin} (monster-spawned, or converted
     * before this attachment existed) reverts to a plain {@code Piglin} --
     * the "where known" fallback the ticket calls for. Set {@code true}
     * only by {@code NetherFloorMobConversionHandler}'s own
     * {@code LivingConversionEvent.Post} listener, at the moment a real
     * {@code PiglinBrute} converts, since vanilla's own conversion target
     * ({@code EntityType.ZOMBIFIED_PIGLIN}) is the same single type for
     * both {@code Piglin} and {@code PiglinBrute} and otherwise loses that
     * distinction entirely. Serialized, so it survives save/reload.
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> NETHER_FLOOR_PIGLIN_WAS_BRUTE =
            ATTACHMENT_TYPES.register(
                    "nether_floor_piglin_was_brute",
                    () -> AttachmentType.builder(() -> Boolean.FALSE).serialize(Codec.BOOL).build());

    /**
     * MINECRAFT-637: consecutive-tick counter of a {@code Villager}/
     * {@code AbstractIllager}'s sustained exposure inside the active
     * Nether-floor band, maintained by
     * {@code NetherFloorMobConversionHandler}. Reset to 0 the moment the
     * entity is not in the band, so only genuinely sustained (uninterrupted)
     * exposure ever reaches the conversion threshold -- a mob that ducks
     * out and back in restarts from zero. Not meaningful once the entity
     * has actually converted (the resulting {@code ZombieVillager} has its
     * own {@link #NETHER_FLOOR_VILLAGER_CONVERSION_MARKER} instead).
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Integer>> NETHER_FLOOR_VILLAGER_EXPOSURE_TICKS =
            ATTACHMENT_TYPES.register(
                    "nether_floor_villager_exposure_ticks",
                    () -> AttachmentType.builder(() -> Integer.valueOf(0)).serialize(Codec.INT).build());

    /**
     * MINECRAFT-637: {@code false} by default so an ordinary,
     * normally-infected or naturally spawned {@code ZombieVillager} is
     * never auto-cured by this mod's own reversal handler -- only a
     * {@code ZombieVillager} this mod itself produced via sustained
     * in-band exposure (from either a {@code Villager} or an illager) is
     * ever marked {@code true}, by {@code NetherFloorMobConversionHandler}
     * at the moment of that conversion. Serialized, so the distinction
     * (ticket: "preserve that distinction across save/reload") survives a
     * server restart.
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> NETHER_FLOOR_VILLAGER_CONVERSION_MARKER =
            ATTACHMENT_TYPES.register(
                    "nether_floor_villager_conversion_marker",
                    () -> AttachmentType.builder(() -> Boolean.FALSE).serialize(Codec.BOOL).build());

    /**
     * Edge blocks of a chunk that the overlay carve turned from non-air into air
     * ({@code NetherFloorFluidExposure#edgeIndex} bits), kept from the deep carve (noise time) to decoration
     * time, when neighbouring fluids across the edge get their tick. Removed once used.
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<long[]>> NETHER_FLOOR_NEW_EDGE_AIR =
            ATTACHMENT_TYPES.register(
                    "nether_floor_new_edge_air",
                    () -> AttachmentType.builder(() -> new long[0])
                            .serialize(Codec.LONG_STREAM.xmap(java.util.stream.LongStream::toArray, java.util.Arrays::stream))
                            .build());

    /**
     * A new chunk's boundary data from the deep carve, whose own columns the near-seam carve uses once more
     * ({@link NetherFloorBoundaryField#forPass}), which removes it. In memory only, never saved.
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<NetherFloorBoundaryField>> NETHER_FLOOR_BOUNDARY_FIELD =
            ATTACHMENT_TYPES.register(
                    "nether_floor_boundary_field",
                    () -> AttachmentType.builder(NetherFloorBoundaryField::none).build());

    /**
     * The decorated chunk's final carve tops (first Y above the carved range, per column, index
     * {@code relZ * 16 + relX}), set once the near-seam carve is done. A neighbour's band features read it so
     * they never write between this chunk's smoothed carve top and its raw seam. Not serialized: it is only
     * needed while neighbours decorate, and a chunk without it simply refuses cross-chunk feature writes.
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<int[]>> NETHER_FLOOR_CARVE_TOPS =
            ATTACHMENT_TYPES.register(
                    "nether_floor_carve_tops",
                    () -> AttachmentType.builder(() -> new int[0]).build());

    /**
     * Blocks the overlay fortress wrote in a chunk while generating it ({@link NetherFloorFortressWrites}), so
     * the overlay's later passes in that chunk and its neighbours' band features leave them alone. In memory
     * only, never saved: it is only read while the chunk and its neighbours finish generating.
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<java.util.BitSet>> NETHER_FLOOR_FORTRESS_WRITES =
            ATTACHMENT_TYPES.register(
                    "nether_floor_fortress_writes",
                    () -> AttachmentType.builder(() -> new java.util.BitSet()).build());

    /**
     * Portal blocks a generated lit portal frame wrote in this chunk ({@code BlockPos#asLong}), waiting to be
     * registered as portal points of interest when the chunk first loads as a full chunk
     * ({@link NetherFloorOverlayPortalFramePoi}). Vanilla does not register portal blocks that world generation
     * places. Saved with the chunk (and copied from {@code ProtoChunk} to {@code LevelChunk} on promotion), so a
     * frame split across chunks, like an overlay fortress's, is registered whichever chunk loads first; removed
     * once used. Only set while a chunk generates, so an existing chunk never carries it.
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<long[]>> NETHER_FLOOR_PENDING_PORTAL_POI =
            ATTACHMENT_TYPES.register(
                    "nether_floor_pending_portal_poi",
                    () -> AttachmentType.builder(() -> new long[0])
                            .serialize(Codec.LONG_STREAM.xmap(java.util.stream.LongStream::toArray, java.util.Arrays::stream))
                            .build());

    /**
     * Set on the Overworld (a level attachment, saved with the world) when a brand-new world first loads with the
     * band's natural lava pass available ({@link NetherFloorBandLava#onLevelLoad}). Under the default
     * {@code netherFloorOverlayLavaPools = "NEW_WORLDS"} only a world with this marker gets the pass, so a world
     * made before this version keeps generating new chunks without it. Never written into an existing world.
     */
    public static final DeferredHolder<AttachmentType<?>, AttachmentType<Boolean>> NETHER_FLOOR_LAVA_POOLS_WORLD =
            ATTACHMENT_TYPES.register(
                    "nether_floor_lava_pools_world",
                    () -> AttachmentType.builder(() -> Boolean.FALSE).serialize(Codec.BOOL).build());

    private ModAttachments() {
    }

    public static void register(IEventBus modEventBus) {
        ATTACHMENT_TYPES.register(modEventBus);
    }
}
