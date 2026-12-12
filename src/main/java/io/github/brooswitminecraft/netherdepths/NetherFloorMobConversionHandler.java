package io.github.brooswitminecraft.netherdepths;

import com.mojang.logging.LogUtils;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.AbstractIllager;
import net.minecraft.world.entity.monster.ZombieVillager;
import net.minecraft.world.entity.monster.Zoglin;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import net.minecraft.world.entity.monster.piglin.PiglinBrute;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.raid.Raid;
import net.minecraft.world.entity.raid.Raider;
import net.minecraft.world.item.trading.MerchantOffers;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import org.slf4j.Logger;

/**
 * MINECRAFT-637: the reversible Nether-floor mob-conversion rules, sharing
 * {@link NetherFloorOverworldPreset#isActiveInBand}/{@link NetherFloorOverworldPreset#isActiveAboveBand}
 * (the flat {@code [minY, minY + depth)} band, NOT the variable terrain
 * seam {@link NetherFloorZombificationHandler} used to -- and no longer
 * does, see that class's own Javadoc) across every rule here:
 *
 * <ul>
 * <li>Piglin/hoglin zombification is already prevented in-band by
 * {@link NetherFloorZombificationHandler}. This class additionally
 * reverses an already-zombified piglin/zoglin back to a living
 * piglin/hoglin the moment it is observed inside the band (e.g. it
 * zombified above the band, then wandered down), preserving a piglin's
 * brute/non-brute subtype where it is actually known ({@link ModAttachments#NETHER_FLOOR_PIGLIN_WAS_BRUTE},
 * tagged by {@link #onLivingConversionPost} at the moment a real
 * {@code PiglinBrute} converts -- vanilla's own conversion target is the
 * single {@code EntityType.ZOMBIFIED_PIGLIN} for both, so this is the only
 * point that distinction can be captured at all).</li>
 * <li>A {@code Villager}/illager ({@code Pillager}, {@code Vindicator},
 * {@code Evoker}, {@code Illusioner}) sustains {@link ModAttachments#NETHER_FLOOR_VILLAGER_EXPOSURE_TICKS}
 * while in-band and converts to a {@code ZombieVillager} once
 * {@link NetherFloorVillagerConversionRules#shouldConvert} -- no zombie
 * attack required. The resulting zombie is marked
 * ({@link ModAttachments#NETHER_FLOOR_VILLAGER_CONVERSION_MARKER}) so only
 * THIS mod's own conversions are ever auto-reversed; an ordinary,
 * normally-infected or naturally spawned zombie villager is untouched.
 * When a marked zombie villager rises above the band, it is restored to a
 * plain {@code Villager} -- even if it started as an illager, since
 * {@code ZombieVillager} has no illager-shaped data to restore in the
 * first place.</li>
 * <li>An illager mid-conversion that is also an active {@link Raid}
 * participant has its raid membership/leadership cleaned up the same way
 * {@link Raider#die} already does ({@code raid.removeLeader}/
 * {@code raid.removeFromRaid}), since converting via {@code convertTo}
 * (unlike dying) never calls {@code die} itself.</li>
 * </ul>
 */
public final class NetherFloorMobConversionHandler {

    private static final Logger LOGGER = LogUtils.getLogger();

    private NetherFloorMobConversionHandler() {
    }

    /**
     * Not band-gated (a piglin naturally zombifies above the band, inside
     * the same active dimension this mod's reversal cares about), but IS
     * gated on {@link NetherFloorOverworldPreset#isNetherFloorActive} --
     * review follow-up (MINECRAFT-637): an earlier version tagged every
     * such conversion in any dimension at all, including the real Nether
     * and ordinary, unrelated worlds, writing a durable attachment there
     * for no reason and violating the ticket's "no change in other
     * dimensions or when the overlay is disabled". Capturing only in the
     * active dimension still covers every case this attachment is ever
     * read back for -- {@link #onEntityTickPost} only ever consults it for
     * a {@code ZombifiedPiglin} it has already gated on
     * {@link NetherFloorOverworldPreset#isActiveInBand}, which implies the
     * same active-dimension check.
     */
    @SubscribeEvent
    public static void onLivingConversionPost(LivingConversionEvent.Post event) {
        if (event.getEntity() instanceof PiglinBrute piglinBrute
                && event.getOutcome() instanceof ZombifiedPiglin zombifiedPiglin
                && piglinBrute.level() instanceof ServerLevel level
                && shouldCapturePiglinSubtypeProvenance(true, true, NetherFloorOverworldPreset.isNetherFloorActive(level))) {
            zombifiedPiglin.setData(ModAttachments.NETHER_FLOOR_PIGLIN_WAS_BRUTE, Boolean.TRUE);
        }
    }

    /**
     * Pure decision {@link #onLivingConversionPost} delegates to -- no-boot
     * testable (see {@code NetherFloorMobConversionMarkerTest}), unlike the
     * real instanceof/{@code ServerLevel} checks around it. Captures
     * exactly the review-caught regression: {@code isNetherFloorActiveLevel}
     * must be true, not merely the source/outcome entity types.
     */
    static boolean shouldCapturePiglinSubtypeProvenance(
            boolean isPiglinBruteSource, boolean isZombifiedPiglinOutcome, boolean isNetherFloorActiveLevel) {
        return isPiglinBruteSource && isZombifiedPiglinOutcome && isNetherFloorActiveLevel;
    }

    @SubscribeEvent
    public static void onEntityTickPost(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (!(entity.level() instanceof ServerLevel level)) {
            return;
        }

        if (entity instanceof ZombifiedPiglin zombifiedPiglin) {
            if (NetherFloorOverworldPreset.isActiveInBand(level, entity.getBlockY())) {
                revertZombifiedPiglin(zombifiedPiglin);
            }
        } else if (entity instanceof Zoglin zoglin) {
            if (NetherFloorOverworldPreset.isActiveInBand(level, entity.getBlockY())) {
                zoglin.convertTo(EntityType.HOGLIN, true);
            }
        } else if (entity instanceof ZombieVillager zombieVillager) {
            boolean marked = zombieVillager.getData(ModAttachments.NETHER_FLOOR_VILLAGER_CONVERSION_MARKER);
            boolean aboveBand = NetherFloorOverworldPreset.isActiveAboveBand(level, entity.getBlockY());
            if (NetherFloorVillagerConversionRules.shouldReverseZombieVillager(marked, aboveBand)) {
                revertZombieVillager(level, zombieVillager);
            }
        } else if (entity instanceof Villager || entity instanceof AbstractIllager) {
            onPotentialExposureConversion(level, (Mob) entity);
        }
    }

    private static void revertZombifiedPiglin(ZombifiedPiglin zombifiedPiglin) {
        boolean wasBrute = zombifiedPiglin.getData(ModAttachments.NETHER_FLOOR_PIGLIN_WAS_BRUTE);
        if (wasBrute) {
            zombifiedPiglin.convertTo(EntityType.PIGLIN_BRUTE, true);
        } else {
            zombifiedPiglin.convertTo(EntityType.PIGLIN, true);
        }
    }

    private static void onPotentialExposureConversion(ServerLevel level, Mob mob) {
        boolean inBand = NetherFloorOverworldPreset.isActiveInBand(level, mob.getBlockY());
        int currentTicks = mob.getData(ModAttachments.NETHER_FLOOR_VILLAGER_EXPOSURE_TICKS);
        int nextTicks = NetherFloorVillagerConversionRules.nextExposureTicks(currentTicks, inBand);
        if (nextTicks != currentTicks) {
            mob.setData(ModAttachments.NETHER_FLOOR_VILLAGER_EXPOSURE_TICKS, nextTicks);
        }
        if (NetherFloorVillagerConversionRules.shouldConvert(nextTicks)) {
            convertToZombieVillager(level, mob);
        }
    }

    /**
     * MINECRAFT-637 review follow-up: raid membership/leadership must only
     * ever be torn down once the conversion has actually happened --
     * {@link net.minecraft.world.entity.Mob#convertTo} can return
     * {@code null} (e.g. the entity was already removed), in which case
     * the original illager is still alive and must keep its raid state
     * untouched. The raider/raid/leader facts are captured up front
     * (pure reads, no mutation), but the actual mutating cleanup
     * ({@code removeLeader}/{@code removeFromRaid}) only runs after
     * {@link NetherFloorVillagerConversionRules#shouldCleanUpRaidMembership}
     * confirms {@code convertTo} produced a real {@code ZombieVillager} --
     * see {@code NetherFloorMobConversionMarkerTest} for the no-boot
     * coverage of that gating decision.
     */
    private static void convertToZombieVillager(ServerLevel level, Mob mob) {
        Raider raider = mob instanceof Raider r ? r : null;
        Raid raid = raider != null ? raider.getCurrentRaid() : null;
        boolean wasPatrolLeader = raider != null && raider.isPatrolLeader();
        int wave = raider != null ? raider.getWave() : 0;

        ZombieVillager zombieVillager = mob.convertTo(EntityType.ZOMBIE_VILLAGER, true);
        if (!NetherFloorVillagerConversionRules.shouldCleanUpRaidMembership(zombieVillager != null)) {
            return;
        }

        if (raid != null) {
            if (wasPatrolLeader) {
                raid.removeLeader(wave);
            }
            raid.removeFromRaid(raider, false);
        }

        // MINECRAFT-637 review follow-up: ZombieVillager#finalizeSpawn
        // unconditionally overwrites VillagerData's type from the current
        // biome (unlike Villager#finalizeSpawn, which only does that for a
        // handful of non-CONVERSION spawn types) -- finalizeSpawn must run
        // BEFORE the real source data is copied over it, exactly the order
        // vanilla's own Villager->ZombieVillager conversion
        // (Zombie#killedEntity) uses, or the copied data is immediately
        // clobbered.
        zombieVillager.finalizeSpawn(level, level.getCurrentDifficultyAt(zombieVillager.blockPosition()), MobSpawnType.CONVERSION, null);
        zombieVillager.setData(ModAttachments.NETHER_FLOOR_VILLAGER_CONVERSION_MARKER, Boolean.TRUE);
        if (mob instanceof Villager villager) {
            zombieVillager.setVillagerData(villager.getVillagerData());
            zombieVillager.setGossips(villager.getGossips().store(NbtOps.INSTANCE));
            zombieVillager.setTradeOffers(villager.getOffers().copy());
            zombieVillager.setVillagerXp(villager.getVillagerXp());
        }
    }

    private static void revertZombieVillager(ServerLevel level, ZombieVillager zombieVillager) {
        Villager villager = zombieVillager.convertTo(EntityType.VILLAGER, true);
        if (villager == null) {
            return;
        }
        villager.setVillagerData(zombieVillager.getVillagerData());
        villager.setVillagerXp(zombieVillager.getVillagerXp());
        copyOffersAndGossips(level, zombieVillager, villager);
        villager.finalizeSpawn(level, level.getCurrentDifficultyAt(villager.blockPosition()), MobSpawnType.CONVERSION, null);
        villager.refreshBrain(level);
    }

    /**
     * {@code ZombieVillager} exposes its stored trade offers/gossips to
     * NBT ({@code addAdditionalSaveData} is public) but not through any
     * public getter -- round-tripping through the same NBT keys/codec its
     * own {@code readAdditionalSaveData} already decodes is the only
     * externally-reachable way to carry them over to the restored
     * {@code Villager}, same {@code MerchantOffers.CODEC}/registry-context
     * idiom vanilla's own conversion code uses in both directions.
     */
    private static void copyOffersAndGossips(ServerLevel level, ZombieVillager zombieVillager, Villager villager) {
        CompoundTag savedData = new CompoundTag();
        zombieVillager.addAdditionalSaveData(savedData);
        if (savedData.contains("Offers")) {
            MerchantOffers.CODEC
                    .parse(level.registryAccess().createSerializationContext(NbtOps.INSTANCE), savedData.get("Offers"))
                    .resultOrPartial(LOGGER::error)
                    .ifPresent(villager::setOffers);
        }
        if (savedData.contains("Gossips")) {
            villager.setGossips(savedData.get("Gossips"));
        }
    }
}
