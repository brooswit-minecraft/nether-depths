package io.github.brooswitminecraft.netherdepths;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * MINECRAFT-637: a "no-boot" check of {@link NetherFloorVillagerConversionRules}'
 * pure exposure-counter arithmetic -- no {@code Villager}/{@code ServerLevel}
 * at all, same shape as {@code NetherFloorMobConversionBandTest}.
 */
class NetherFloorVillagerConversionRulesTest {

    @Test
    void exposureTicksAccumulateByOneEachTickWhileInBand() {
        int ticks = 0;
        for (int i = 1; i <= 5; i++) {
            ticks = NetherFloorVillagerConversionRules.nextExposureTicks(ticks, true);
            assertEquals(i, ticks);
        }
    }

    @Test
    void exposureTicksResetToZeroTheInstantNotInBand() {
        int ticks = NetherFloorVillagerConversionRules.nextExposureTicks(500, false);
        assertEquals(0, ticks);
    }

    @Test
    void repeatedCrossingsNeverAccumulatePastAnExit() {
        int ticks = 0;
        for (int i = 0; i < 400; i++) {
            ticks = NetherFloorVillagerConversionRules.nextExposureTicks(ticks, true);
        }
        assertEquals(400, ticks);

        // One tick outside the band wipes the sustained-exposure progress.
        ticks = NetherFloorVillagerConversionRules.nextExposureTicks(ticks, false);
        assertEquals(0, ticks);

        // Re-entering starts over from zero, not from 400 -- "sustained"
        // exposure, not cumulative total time ever spent in the band.
        for (int i = 0; i < 400; i++) {
            ticks = NetherFloorVillagerConversionRules.nextExposureTicks(ticks, true);
        }
        assertEquals(400, ticks);
        assertFalse(NetherFloorVillagerConversionRules.shouldConvert(ticks));
    }

    @Test
    void shouldConvertIsFalseJustBelowTheThreshold() {
        assertFalse(NetherFloorVillagerConversionRules.shouldConvert(
                NetherFloorVillagerConversionRules.EXPOSURE_TICKS_TO_CONVERT - 1));
    }

    @Test
    void shouldConvertIsTrueExactlyAtTheThreshold() {
        assertTrue(NetherFloorVillagerConversionRules.shouldConvert(
                NetherFloorVillagerConversionRules.EXPOSURE_TICKS_TO_CONVERT));
    }

    @Test
    void shouldConvertStaysTruePastTheThreshold() {
        assertTrue(NetherFloorVillagerConversionRules.shouldConvert(
                NetherFloorVillagerConversionRules.EXPOSURE_TICKS_TO_CONVERT + 1000));
    }

    @Test
    void shouldConvertIsFalseAtZero() {
        assertFalse(NetherFloorVillagerConversionRules.shouldConvert(0));
    }
}
