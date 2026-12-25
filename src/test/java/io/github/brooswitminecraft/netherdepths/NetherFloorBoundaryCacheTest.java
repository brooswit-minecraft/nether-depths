package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        for (int again = 0; again < 2; again++) {
            long[] bits = cache.deepDarkRow(qx, 1, qz, originY, rows, NetherFloorBoundaryCacheTest::deepDark)[0];
            for (int row = 0; row < rows; row++) {
                assertEquals(deepDark(qx, originY + row, qz), NetherFloorBoundaryCache.bit(bits, row),
                        "column " + qx + ", " + qz + " row " + (originY + row));
            }
        }
    }

    private static void assertSeam(NetherFloorBoundaryCache cache, int x, int z) {
        for (int again = 0; again < 2; again++) {
            assertEquals(Double.doubleToRawLongBits(seam(x, z)),
                    Double.doubleToRawLongBits(cache.seam(x, z, STEP, NetherFloorBoundaryCacheTest::seam)), x + ", " + z);
        }
    }

    @Test
    void answersMatchTheSourceForOverlappingChunksAndNegativeCoordinates() {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache();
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

    @Test
    void positionsSharingASlotNeverAnswerForEachOther() {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache();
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

    @Test
    void anotherRowRangeIsAnotherAnswer() {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache();
        assertColumn(cache, 3, 4, -19, 22);
        assertColumn(cache, 3, 4, -18, 22);
        assertColumn(cache, 3, 4, -18, 150);
        assertColumn(cache, 3, 4, -19, 64);
        assertColumn(cache, 3, 4, -19, 65);
    }

    @Test
    void everyPositionIsSampledOnce() {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache();
        AtomicInteger cells = new AtomicInteger();
        AtomicInteger seams = new AtomicInteger();
        for (int i = 0; i < 5; i++) {
            cache.deepDarkRow(11, 10, -12, -19, 22, (qx, qy, qz) -> cells.incrementAndGet() < 0);
            cache.seam(44, -48, STEP, (x, z) -> seams.incrementAndGet());
        }
        // Ten columns, and the unknown one to their west, asked first for the sake of ties.
        assertEquals(11 * 22, cells.get());
        // The four columns further east only ask for themselves: nothing differs from the held column beside them.
        cache.deepDarkRow(15, 10, -12, -19, 22, (qx, qy, qz) -> cells.incrementAndGet() < 0);
        assertEquals(15 * 22, cells.get());
        assertEquals(1, seams.get());
    }

    /** Like Minecraft's search: at a tie the biome found last stays. A tie is settled by the cell asked before. */
    private static final class TyingSource implements NetherFloorRecentCells.Cell {
        private boolean last;

        /** 0: not Deep Dark, 1: Deep Dark, 2: a tie. */
        static int kind(int qx, int qy, int qz) {
            int h = qx * 0x9E3779B1 + qy * 0x2C1B3C6D + qz * 0x85EBCA77;
            int k = (h ^ (h >>> 15)) & 15;
            // Up to three tied cells in a row.
            return (qx & 3) != 0 && k < 9 ? 2 : k & 1;
        }

        @Override
        public boolean isDeepDark(int qx, int qy, int qz) {
            int kind = kind(qx, qy, qz);
            last = kind == 2 ? last : kind == 1;
            return last;
        }
    }

    @Test
    void aTieIsSettledByTheCellToTheWestWhateverIsHeld() {
        for (int seed = 0; seed < 40; seed++) {
            Random random = new Random(seed);
            NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache();
            TyingSource source = new TyingSource();
            for (int chunk = 0; chunk < 300; chunk++) {
                int originX = random.nextInt(12) * 4 - 27;
                int qz = random.nextInt(8);
                // Something else this thread looked up in between.
                source.last = random.nextBoolean();
                long[][] columns = cache.deepDarkRow(originX, 10, qz, -19, 22, source);
                for (int i = 0; i < 10; i++) {
                    for (int row = 0; row < 22; row++) {
                        int qx = originX + i;
                        int settledBy = qx;
                        while (TyingSource.kind(settledBy, -19 + row, qz) == 2) {
                            settledBy--;
                        }
                        assertEquals(TyingSource.kind(settledBy, -19 + row, qz) == 1, NetherFloorBoundaryCache.bit(columns[i], row), qx + ", " + row + ", " + qz);
                    }
                }
            }
        }
    }

    @Test
    void severalWorkersAtOnceGetTheSameAnswers() throws Exception {
        NetherFloorBoundaryCache cache = new NetherFloorBoundaryCache();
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
