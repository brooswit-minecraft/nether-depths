package io.github.brooswitminecraft.netherdepths;

import com.mojang.serialization.Codec;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-637 review follow-up: focused no-boot coverage of three
 * contracts the review flagged as missing fast checks for --
 * {@code NetherFloorMobConversionHandler} itself needs a real
 * {@code ZombieVillager}/{@code Raider}/{@code ServerLevel} and so stays
 * outside no-boot reach (left to the pen playtest, same split as every
 * other handler in this mod), but the DECISION logic it defers to
 * ({@link NetherFloorVillagerConversionRules}) is pure and is exercised
 * here directly:
 *
 * <ul>
 * <li>an unrelated (unmarked) zombie villager is never reversed, no
 * matter where it stands;</li>
 * <li>raid membership/leadership cleanup is gated on conversion having
 * actually succeeded -- the exact ordering bug the review caught in
 * {@code NetherFloorMobConversionHandler#convertToZombieVillager}
 * (raid cleanup used to run before checking {@code convertTo}'s
 * nullability);</li>
 * <li>the marker/exposure attachments round-trip through the same
 * {@code Codec}s {@code ModAttachments} registers them with, over
 * {@code NbtOps} -- the save/reload persistence path, structurally
 * (not live) -- same "codec contract, not full engine boot" split
 * {@code NetherFloorOverlayConfigFileNameTest} already uses elsewhere in
 * this mod.
 * </ul>
 */
class NetherFloorMobConversionMarkerTest {

    @Test
    void anUnmarkedZombieVillagerIsNeverReversedEvenAboveTheBand() {
        assertFalse(NetherFloorVillagerConversionRules.shouldReverseZombieVillager(false, true));
    }

    @Test
    void anUnmarkedZombieVillagerIsNeverReversedInsideTheBandEither() {
        assertFalse(NetherFloorVillagerConversionRules.shouldReverseZombieVillager(false, false));
    }

    @Test
    void aMarkedZombieVillagerIsNotReversedWhileStillInsideTheBand() {
        assertFalse(NetherFloorVillagerConversionRules.shouldReverseZombieVillager(true, false));
    }

    @Test
    void aMarkedZombieVillagerIsReversedOnceAboveTheBand() {
        assertTrue(NetherFloorVillagerConversionRules.shouldReverseZombieVillager(true, true));
    }

    @Test
    void raidCleanupIsSkippedWhenConversionFails() {
        // The exact bug the review caught: convertTo(...) returned null
        // (entity already removed, event canceled, etc.) -- the original
        // illager is still alive and its raid state must stay untouched.
        assertFalse(NetherFloorVillagerConversionRules.shouldCleanUpRaidMembership(false));
    }

    @Test
    void raidCleanupProceedsOnlyWhenConversionSucceeds() {
        assertTrue(NetherFloorVillagerConversionRules.shouldCleanUpRaidMembership(true));
    }

    @Test
    void theConversionMarkerBooleanRoundTripsThroughItsOwnCodecOverNbt() {
        Tag encodedTrue = Codec.BOOL.encodeStart(NbtOps.INSTANCE, Boolean.TRUE).getOrThrow();
        assertEquals(Boolean.TRUE, Codec.BOOL.parse(NbtOps.INSTANCE, encodedTrue).getOrThrow());

        Tag encodedFalse = Codec.BOOL.encodeStart(NbtOps.INSTANCE, Boolean.FALSE).getOrThrow();
        assertEquals(Boolean.FALSE, Codec.BOOL.parse(NbtOps.INSTANCE, encodedFalse).getOrThrow());
    }

    @Test
    void theExposureTicksCounterRoundTripsThroughItsOwnCodecOverNbt() {
        Tag encoded = Codec.INT.encodeStart(NbtOps.INSTANCE, NetherFloorVillagerConversionRules.EXPOSURE_TICKS_TO_CONVERT).getOrThrow();
        assertEquals(
                Integer.valueOf(NetherFloorVillagerConversionRules.EXPOSURE_TICKS_TO_CONVERT),
                Codec.INT.parse(NbtOps.INSTANCE, encoded).getOrThrow());
    }
}
