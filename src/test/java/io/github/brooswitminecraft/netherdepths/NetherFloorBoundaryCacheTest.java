package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks of the shared boundary cache: whatever it holds, it answers exactly what its source answers. */
class NetherFloorBoundaryCacheTest {

    private static final int STEP = 4;

    private static boolean deepDark(int qx, int qy, int qz) {
        int h = qx * 0x9E3779B1 + qy * 0x2C1B3C6D + qz * 0x85EBCA77;
        return ((h ^ (h >>> 15)) & 3) == 0;
    }

    private static double seam(int x, int z) {
        return Math.sin(x * 0.013) * 9.0 + Math.cos(z * 0.017) * 7.0;
    }

    private static void assertColumn(NetherFloorBoundaryCache cache, int qx, int qz, int originY, int rows) {
        for (boolean own : new boolean[] {false, true, false}) {
            long[] bits = cache.deepDarkColumn(qx, qz, originY, rows, own, qy -> deepDark(qx, qy, qz));
            for (int row = 0; row < rows; row++) {
                assertEquals(deepDark(qx, originY + row, qz), NetherFloorBoundaryCache.bit(bits, row),
                        "column " + qx + ", " + qz + " row " + (originY + row));
            }
        }
    }

    private static void assertSeam(NetherFloorBoundaryCache cache, int x, int z) {
        for (boolean own : new boolean[] {false, true, false}) {
            assertEquals(Double.doubleToRawLongBits(seam(x, z)),
                    Double.doubleToRawLongBits(cache.seam(x, z, STEP, own, NetherFloorBoundaryCacheTest::seam)), x + ", " + z);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void answersMatchTheSourceForOverlappingChunksAndNegativeCoordinates(boolean steady) {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache(steady);
        for (int chunkX = -9; chunkX <= 9; chunkX++) {
            for (int chunkZ = -9; chunkZ <= 9; chunkZ++) {
                for (int i = -3; i < 7; i++) {
                    for (int j = -3; j < 7; j++) {
                        assertColumn(cache, chunkX * 4 + i, chunkZ * 4 + j, -19, 22);
                        assertSeam(cache, (chunkX * 4 + i) * STEP, (chunkZ * 4 + j) * STEP);
                    }
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void positionsSharingASlotNeverAnswerForEachOther(boolean steady) {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache(steady);
        int far = NetherFloorBoundaryCache.SIDE;
        for (int round = 0; round < 2; round++) {
            for (int a = -2; a <= 2; a++) {
                for (int b = -2; b <= 2; b++) {
                    assertColumn(cache, 5 + a * far, -7 + b * far, -19, 22);
                    assertSeam(cache, (5 + a * far) * STEP, (-7 + b * far) * STEP);
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anotherRowRangeIsAnotherAnswer(boolean steady) {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache(steady);
        assertColumn(cache, 3, 4, -19, 22);
        assertColumn(cache, 3, 4, -18, 22);
        assertColumn(cache, 3, 4, -18, 150);
        assertColumn(cache, 3, 4, -19, 64);
        assertColumn(cache, 3, 4, -19, 65);
    }

    @Test
    void whereTheClimateIsSteadyEveryPositionIsSampledOnce() {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache(true);
        AtomicInteger rows = new AtomicInteger();
        AtomicInteger seams = new AtomicInteger();
        for (int i = 0; i < 5; i++) {
            boolean own = i == 2;
            cache.deepDarkColumn(11, -12, -19, 22, own, qy -> rows.incrementAndGet() < 0);
            cache.seam(44, -48, STEP, own, (x, z) -> seams.incrementAndGet());
        }
        assertEquals(22, rows.get());
        assertEquals(1, seams.get());
    }

    /** FreeTerraForged's climate changes once an area's terrain exists; the settled answer must always win. */
    @Test
    void whereTheClimateChangesTheOwningChunkAsksForItselfAndItsAnswerStays() {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache(false);
        // Neighbours ask before the owning chunk's terrain exists: seams each for themselves, Deep Dark once.
        assertEquals(10.0, cache.seam(44, -48, STEP, false, (x, z) -> 10.0));
        assertEquals(11.0, cache.seam(44, -48, STEP, false, (x, z) -> 11.0));
        assertFalse(NetherFloorBoundaryCache.bit(cache.deepDarkColumn(11, -12, -19, 22, false, qy -> false), 5));
        assertFalse(NetherFloorBoundaryCache.bit(cache.deepDarkColumn(11, -12, -19, 22, false, qy -> true), 5));
        // The owner asks for itself, and what it got is what neighbours get from then on.
        assertEquals(12.0, cache.seam(44, -48, STEP, true, (x, z) -> 12.0));
        assertTrue(NetherFloorBoundaryCache.bit(cache.deepDarkColumn(11, -12, -19, 22, true, qy -> true), 5));
        assertEquals(12.0, cache.seam(44, -48, STEP, false, (x, z) -> 10.0));
        assertTrue(NetherFloorBoundaryCache.bit(cache.deepDarkColumn(11, -12, -19, 22, false, qy -> false), 5));
        assertEquals(13.0, cache.seam(44, -48, STEP, true, (x, z) -> 13.0));
    }

    /** A neighbour that started asking before the owner answered must not write over the owner's answer afterwards. */
    @Test
    void aLateNeighbourNeverReplacesTheOwnersAnswer() {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache(false);
        boolean[] answered = {false};
        cache.deepDarkColumn(11, -12, -19, 22, false, qy -> {
            if (!answered[0]) {
                answered[0] = true;
                cache.deepDarkColumn(11, -12, -19, 22, true, inner -> true);
            }
            return false;
        });
        assertTrue(NetherFloorBoundaryCache.bit(cache.deepDarkColumn(11, -12, -19, 22, false, qy -> false), 5));
        // Nor does one that asks for another row range.
        cache.deepDarkColumn(11, -12, -18, 22, false, qy -> false);
        assertTrue(NetherFloorBoundaryCache.bit(cache.deepDarkColumn(11, -12, -19, 22, false, qy -> false), 5));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void severalWorkersAtOnceGetTheSameAnswers(boolean steady) throws Exception {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache(steady);
        ExecutorService workers = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> running = new ArrayList<>();
            for (int worker = 0; worker < 4; worker++) {
                int start = worker * 37;
                running.add(workers.submit(() -> {
                    // 200 columns across, so workers keep replacing each other's slots.
                    for (int i = 0; i < 60_000; i++) {
                        int at = (start + i * 7919) % 40_000;
                        assertColumn(cache, at % 200 - 100, at / 200 - 100, -19, 22);
                        assertSeam(cache, (at % 200 - 100) * STEP, (at / 200 - 100) * STEP);
                    }
                }));
            }
            for (Future<?> worker : running) {
                worker.get();
            }
        } finally {
            workers.shutdownNow();
        }
        assertTrue(workers.isShutdown());
    }
}
