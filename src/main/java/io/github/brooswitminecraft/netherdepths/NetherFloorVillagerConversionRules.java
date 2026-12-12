package io.github.brooswitminecraft.netherdepths;

/**
 * MINECRAFT-637: pure arithmetic for the villager/illager sustained-exposure
 * conversion rule -- deliberately engine-free (no {@code Entity}/
 * {@code ServerLevel} dependency at all), same motivation and shape as
 * {@link NetherFloorOverworldPreset}'s own pure seam/band arithmetic (see
 * that class's Javadoc for why this preset can be unit-tested with zero
 * engine/registry bootstrap), so this rule's own threshold/reset/repeated-
 * crossing behavior is covered by a fast no-boot test rather than needing a
 * real {@code Villager} entity.
 *
 * <p>The ticket does not specify an exact exposure duration ("after
 * sustained exposure"); {@link #EXPOSURE_TICKS_TO_CONVERT} is this slice's
 * own chosen default (30 real-time seconds), not a transcribed requirement.
 *
 * <p>The live wiring that actually ticks {@link ModAttachments#NETHER_FLOOR_VILLAGER_EXPOSURE_TICKS}
 * against a real {@code Villager}/{@code AbstractIllager} and performs the
 * conversion lives in {@code NetherFloorMobConversionHandler} -- the one
 * call site that already has a real entity and level, mirroring how
 * {@link NetherFloorOverworldPreset#seamHeight(net.minecraft.server.level.ServerLevel, int, int)}
 * delegates to this class's pure sibling arithmetic.
 */
public final class NetherFloorVillagerConversionRules {

    /** Consecutive in-band ticks required before a villager/illager zombifies without a zombie attack. */
    public static final int EXPOSURE_TICKS_TO_CONVERT = 600;

    private NetherFloorVillagerConversionRules() {
    }

    /**
     * The next exposure-tick count given the current one and whether the
     * entity is in the active band THIS tick. Resets to 0 the instant
     * {@code inBand} is false, so only genuinely sustained (uninterrupted)
     * exposure ever reaches {@link #EXPOSURE_TICKS_TO_CONVERT} -- a mob
     * that leaves and re-enters restarts from zero rather than
     * accumulating cumulative, non-contiguous exposure.
     */
    public static int nextExposureTicks(int currentExposureTicks, boolean inBand) {
        return inBand ? currentExposureTicks + 1 : 0;
    }

    /** True once {@code exposureTicks} has reached {@link #EXPOSURE_TICKS_TO_CONVERT}. */
    public static boolean shouldConvert(int exposureTicks) {
        return exposureTicks >= EXPOSURE_TICKS_TO_CONVERT;
    }

    /**
     * True only when BOTH this zombie villager was itself produced by this
     * mod's own sustained-exposure conversion ({@code markedAsNetherFloorConversion})
     * AND it has actually risen above the active band. Either condition
     * alone is not enough: an ordinary, normally-infected or naturally
     * spawned zombie villager (never marked) must never be auto-cured no
     * matter where it stands, and a marked one must never be touched while
     * still inside the band.
     */
    public static boolean shouldReverseZombieVillager(boolean markedAsNetherFloorConversion, boolean aboveBand) {
        return markedAsNetherFloorConversion && aboveBand;
    }

    /**
     * MINECRAFT-637 review follow-up: raid membership/leadership must only
     * be torn down once the villager/illager->zombie-villager conversion
     * has actually happened. {@code Mob#convertTo} can return {@code null}
     * (the entity was already removed), in which case the original illager
     * is still alive and its raid state must stay exactly as it was --
     * {@code conversionSucceeded} is simply {@code convertTo(...) != null}
     * at the real call site.
     */
    public static boolean shouldCleanUpRaidMembership(boolean conversionSucceeded) {
        return conversionSucceeded;
    }
}
