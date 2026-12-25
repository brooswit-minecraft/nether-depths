package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks: a settled cell answers for itself or not at all. */
class NetherFloorSettledCellsTest {

    private static boolean deepDark(int qx, int qy, int qz) {
        int h = qx * 0x9E3779B1 + qy * 0x2C1B3C6D + qz * 0x85EBCA77;
        return ((h ^ (h >>> 15)) & 3) == 0;
    }

    @Test
    void anEmptyTableKnowsNothing() {
        NetherFloorSettledCells cells = new NetherFloorSettledCells();
        for (int[] at : new int[][] {{0, 0, 0}, {-1, -1, -1}, {128, 32, 128}, {-7500000, -508, 7500000}}) {
            assertEquals(NetherFloorSettledCells.UNKNOWN, cells.answer(at[0], at[1], at[2]));
        }
    }

    @Test
    void cellsSharingASlotNeverAnswerForEachOther() {
        int side = NetherFloorSettledCells.SIDE;
        int rows = NetherFloorSettledCells.ROWS;
        for (boolean deepDark : new boolean[] {true, false}) {
            NetherFloorSettledCells cells = new NetherFloorSettledCells();
            cells.settle(-5, -3, 7, deepDark);
            for (int x = -2; x <= 2; x++) {
                for (int y = -2; y <= 2; y++) {
                    for (int z = -2; z <= 2; z++) {
                        byte expected = x == 0 && y == 0 && z == 0 ? (byte) (deepDark ? 1 : 0) : NetherFloorSettledCells.UNKNOWN;
                        assertEquals(expected, cells.answer(-5 + x * side, -3 + y * rows, 7 + z * side), x + " " + y + " " + z);
                    }
                }
            }
            cells.settle(-5 + side, -3, 7, !deepDark);
            assertEquals(NetherFloorSettledCells.UNKNOWN, cells.answer(-5, -3, 7));
        }
    }

    @Test
    void aWholeAreaIsRememberedAtOnce() {
        NetherFloorSettledCells cells = new NetherFloorSettledCells();
        for (int pass = 0; pass < 2; pass++) {
            for (int qx = -64; qx < 64; qx++) {
                for (int qz = -64; qz < 64; qz++) {
                    for (int qy = -19; qy < 3; qy++) {
                        if (pass == 0) {
                            cells.settle(qx, qy, qz, deepDark(qx, qy, qz));
                        } else {
                            assertEquals(deepDark(qx, qy, qz) ? 1 : 0, cells.answer(qx, qy, qz));
                        }
                    }
                }
            }
        }
    }

    @Test
    void severalWorkersAtOnceNeverSeeAnotherCellsAnswer() throws Exception {
        NetherFloorSettledCells cells = new NetherFloorSettledCells();
        ExecutorService workers = Executors.newFixedThreadPool(4);
        try {
            List<Future<Integer>> running = new ArrayList<>();
            for (int worker = 0; worker < 4; worker++) {
                int start = worker * 7001;
                running.add(workers.submit(() -> {
                    int known = 0;
                    for (int i = 0; i < 400_000; i++) {
                        int at = (start + i * 7919) % 90_000;
                        // 300 columns across, so workers keep replacing each other's cells.
                        int qx = at % 300 - 150;
                        int qz = at / 300 - 150;
                        int qy = i % 3 - 19;
                        byte answer = cells.answer(qx, qy, qz);
                        if (answer != NetherFloorSettledCells.UNKNOWN) {
                            known++;
                            assertEquals(deepDark(qx, qy, qz) ? 1 : 0, answer);
                        }
                        cells.settle(qx, qy, qz, deepDark(qx, qy, qz));
                    }
                    return known;
                }));
            }
            int known = 0;
            for (Future<Integer> worker : running) {
                known += worker.get();
            }
            assertTrue(known > 0);
        } finally {
            workers.shutdownNow();
        }
    }
}
