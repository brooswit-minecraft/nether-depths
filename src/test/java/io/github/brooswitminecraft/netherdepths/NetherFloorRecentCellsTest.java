package io.github.brooswitminecraft.netherdepths;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * No-boot checks of a worker's Deep Dark memory. With FreeTerraForged the source's answer for a cell can change, so
 * when a cell is asked again decides what generates: that has to stay what it was in v0.5.1.
 */
class NetherFloorRecentCellsTest {

    /** v0.5.1's cache, as it was. */
    private static final class Before {
        private final LinkedHashMap<Long, Boolean> cells = new LinkedHashMap<>(NetherFloorRecentCells.CELLS * 4 / 3, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<Long, Boolean> eldest) {
                return size() > NetherFloorRecentCells.CELLS;
            }
        };

        boolean isDeepDark(int qx, int qy, int qz, NetherFloorRecentCells.Cell cell) {
            long key = ((long) (qx & 0xFFFFFF) << 40) | ((long) (qz & 0xFFFFFF) << 16) | (qy & 0xFFFF);
            Boolean cached = cells.get(key);
            if (cached != null) {
                return cached;
            }
            boolean result = cell.isDeepDark(qx, qy, qz);
            cells.put(key, result);
            return result;
        }
    }

    /** A source that never gives a settled answer: each ask counts, so one ask more or less changes every later one. */
    private static final class Restless implements NetherFloorRecentCells.Cell {
        private int asked;

        @Override
        public boolean isDeepDark(int qx, int qy, int qz) {
            asked++;
            int h = asked * 0x9E3779B1;
            return ((h ^ (h >>> 15)) & 1) == 0;
        }
    }

    @Test
    void remembersAndForgetsExactlyAsV051EvenWhenTheSourceKeepsChanging() {
        NetherFloorRecentCells now = new NetherFloorRecentCells();
        Before before = new Before();
        Restless nowSource = new Restless();
        Restless beforeSource = new Restless();
        Random random = new Random(51);
        Object world = new Object();
        // A worker's chunks: padded 10 x 22 x 10 grids, near each other, now and then the same one again.
        for (int chunk = 0; chunk < 600; chunk++) {
            int ox = (random.nextInt(9) - 4) * 4 - 3;
            int oz = (random.nextInt(9) - 4) * 4 - 3;
            now.from(world, world);
            for (int z = 0; z < 10; z++) {
                for (int y = 0; y < 22; y++) {
                    for (int x = 0; x < 10; x++) {
                        assertEquals(before.isDeepDark(ox + x, y - 19, oz + z, beforeSource),
                                now.isDeepDark(ox + x, y - 19, oz + z, nowSource));
                    }
                }
            }
            assertEquals(beforeSource.asked, nowSource.asked);
        }
        // The memory was full many times over, and still answered most asks.
        assertTrue(nowSource.asked > 4 * NetherFloorRecentCells.CELLS, "asked " + nowSource.asked);
        assertTrue(nowSource.asked < 600 * 2200, "asked " + nowSource.asked);
    }

    @Test
    void anotherSourceOrSamplerStartsEmpty() {
        NetherFloorRecentCells cells = new NetherFloorRecentCells();
        Object source = new Object();
        Object sampler = new Object();
        cells.from(source, sampler);
        assertTrue(cells.isDeepDark(1, 2, 3, (x, y, z) -> true));
        cells.from(source, sampler);
        assertTrue(cells.isDeepDark(1, 2, 3, (x, y, z) -> false));
        cells.from(source, new Object());
        assertFalse(cells.isDeepDark(1, 2, 3, (x, y, z) -> false));
        cells.from(new Object(), sampler);
        assertTrue(cells.isDeepDark(1, 2, 3, (x, y, z) -> true));
    }
}
