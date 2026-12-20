package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorLavaPools.Box;
import io.github.brooswitminecraft.netherdepths.NetherFloorLavaPools.Cell;
import io.github.brooswitminecraft.netherdepths.NetherFloorLavaPools.Grid;
import io.github.brooswitminecraft.netherdepths.NetherFloorLavaPools.Mode;
import io.github.brooswitminecraft.netherdepths.NetherFloorLavaPools.PoolPlan;
import io.github.brooswitminecraft.netherdepths.NetherFloorLavaPools.Rates;
import io.github.brooswitminecraft.netherdepths.NetherFloorLavaPools.SpringKind;
import io.github.brooswitminecraft.netherdepths.NetherFloorSurfaceRules.NetherBiome;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks of the band's natural lava rules: rates, config resolution, clearance, pool sealing, spring flow. */
class NetherFloorLavaPoolsTest {

    // ---- Rates ----

    @Test
    void basaltDeltasGetTheMostOfEveryKind() {
        Rates bd = NetherFloorLavaPools.rates(NetherBiome.BASALT_DELTAS);
        for (NetherBiome biome : NetherBiome.values()) {
            if (biome == NetherBiome.BASALT_DELTAS) {
                continue;
            }
            Rates r = NetherFloorLavaPools.rates(biome);
            assertTrue(bd.pools() > r.pools(), biome + " pools");
            assertTrue(bd.poolRadius() > r.poolRadius(), biome + " radius");
            assertTrue(bd.wallSprings() > r.wallSprings(), biome + " springs");
            assertTrue(bd.ceilingFalls() > r.ceilingFalls(), biome + " falls");
            assertTrue(bd.deepPoolPct() > r.deepPoolPct(), biome + " deep pools");
            assertEquals(0, r.magmaRimPct(), "only basalt deltas get delta magma rims");
        }
        assertTrue(bd.magmaRimPct() > 0);
    }

    @Test
    void everyBiomeGetsSomeLavaAndTheAttemptLoopsCoverEveryRate() {
        int maxPools = 0;
        int maxSprings = 0;
        int maxFalls = 0;
        for (NetherBiome biome : NetherBiome.values()) {
            Rates r = NetherFloorLavaPools.rates(biome);
            assertTrue(r.pools() > 0 && r.wallSprings() > 0, biome.name());
            assertTrue(r.poolRadius() >= 1 && r.poolRadius() <= 4, "pools must fit inside one chunk with their rim");
            maxPools = Math.max(maxPools, r.pools());
            maxSprings = Math.max(maxSprings, r.wallSprings());
            maxFalls = Math.max(maxFalls, r.ceilingFalls());
        }
        assertEquals(maxPools, NetherFloorLavaPools.MAX_POOLS);
        assertEquals(maxSprings, NetherFloorLavaPools.MAX_SPRINGS);
        assertEquals(maxFalls, NetherFloorLavaPools.MAX_FALLS);
    }

    @Test
    void seedSlotsAreTheirOwn() {
        // Band features use slots 0.. and glowstone 1000.. in the biomes' own steps (2, 4, 7, 9).
        assertFalse(List.of(2, 4, 7, 9).contains(NetherFloorLavaPools.SEED_STEP));
        assertTrue(NetherFloorLavaPools.POOL_SLOT >= NetherFloorFeatureInventory.GLOWSTONE_SEED_SLOT + 100);
        assertTrue(NetherFloorLavaPools.POOL_SLOT + NetherFloorLavaPools.MAX_POOLS <= NetherFloorLavaPools.SPRING_SLOT);
        assertTrue(NetherFloorLavaPools.SPRING_SLOT + NetherFloorLavaPools.MAX_SPRINGS <= NetherFloorLavaPools.FALL_SLOT);
    }

    // ---- Config resolution ----

    @Test
    void defaultIsOnOnlyForWorldsCreatedWithThePass() {
        assertTrue(NetherFloorLavaPools.enabled(Mode.NEW_WORLDS, true));
        assertFalse(NetherFloorLavaPools.enabled(Mode.NEW_WORLDS, false));
        assertTrue(NetherFloorLavaPools.enabled(Mode.ON, false));
        assertTrue(NetherFloorLavaPools.enabled(Mode.ON, true));
        assertFalse(NetherFloorLavaPools.enabled(Mode.OFF, true));
        assertFalse(NetherFloorLavaPools.enabled(Mode.OFF, false));
    }

    @Test
    void onlyABrandNewOrAlreadyMarkedWorldCountsAsCreatedWithThePass() {
        assertTrue(NetherFloorLavaPools.createdWithPools(false, false), "brand-new world");
        assertTrue(NetherFloorLavaPools.createdWithPools(true, true), "marked world, later loads");
        assertFalse(NetherFloorLavaPools.createdWithPools(false, true), "world from before this version");
    }

    // ---- Clearance ----

    @Test
    void structureClearanceCoversThePieceAndItsMargin() {
        Box piece = new Box(10, -200, 10, 20, -190, 20);
        Box clear = NetherFloorLavaPools.clearance(piece);
        int m = NetherFloorLavaPools.STRUCTURE_MARGIN_XZ;
        int v = NetherFloorLavaPools.STRUCTURE_MARGIN_Y;
        assertTrue(m >= 4 && v >= 3, "a real margin, not just the piece");
        List<Box> boxes = List.of(clear);
        assertFalse(NetherFloorLavaPools.clearOf(boxes, 15, -195, 15));
        assertFalse(NetherFloorLavaPools.clearOf(boxes, 10 - m, -195, 15));
        assertTrue(NetherFloorLavaPools.clearOf(boxes, 10 - m - 1, -195, 15));
        assertFalse(NetherFloorLavaPools.clearOf(boxes, 15, -200 - v, 15));
        assertTrue(NetherFloorLavaPools.clearOf(boxes, 15, -200 - v - 1, 15));
        assertTrue(clear.touchesChunk(0, 0));
        assertTrue(clear.touchesChunk(1, 1));
        assertFalse(clear.touchesChunk(2, 0));
        assertTrue(NetherFloorLavaPools.clearOf(List.of(), 0, 0, 0));
    }

    // ---- Pools ----

    /** A test world: chunk 0,0 is home; a per-block function says what each block is. */
    private static class TestGrid implements Grid {
        final Map<List<Integer>, Cell> blocks = new HashMap<>();
        final int floorY;
        Predicate<int[]> allowed = p -> true;

        TestGrid(int floorY) {
            this.floorY = floorY;
        }

        void set(int x, int y, int z, Cell c) {
            blocks.put(List.of(x, y, z), c);
        }

        @Override
        public Cell cell(int x, int y, int z) {
            Cell c = blocks.get(List.of(x, y, z));
            if (c != null) {
                return c;
            }
            return y < floorY ? Cell.SUBSTRATE : Cell.AIR;
        }

        @Override
        public boolean lavaAllowed(int x, int y, int z) {
            return inHome(x, z) && allowed.test(new int[] {x, y, z});
        }

        @Override
        public boolean inHome(int x, int z) {
            return x >= 0 && x < 16 && z >= 0 && z < 16;
        }
    }

    private static void assertSealed(TestGrid grid, PoolPlan plan) {
        Set<List<Integer>> lava = new HashSet<>();
        for (int[] p : plan.lava()) {
            lava.add(List.of(p[0], p[1], p[2]));
        }
        for (int[] p : plan.lava()) {
            assertTrue(grid.inHome(p[0], p[2]) && grid.lavaAllowed(p[0], p[1], p[2]), "lava inside the allowed area");
            Cell was = grid.cell(p[0], p[1], p[2]);
            assertTrue(was == Cell.SUBSTRATE || was == Cell.AIR, "only substrate or a dip's air becomes lava: " + was);
            int[][] around = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, -1, 0}};
            for (int[] d : around) {
                int x = p[0] + d[0];
                int y = p[1] + d[1];
                int z = p[2] + d[2];
                if (lava.contains(List.of(x, y, z))) {
                    continue;
                }
                assertTrue(grid.inHome(x, z), "pool reads and seals inside its chunk");
                Cell c = grid.cell(x, y, z);
                assertTrue(c == Cell.SUBSTRATE || c == Cell.SOLID, "lava at " + List.of(p[0], p[1], p[2]) + " open to " + c);
            }
        }
    }

    @Test
    void flatFloorGetsARoundSealedPool() {
        TestGrid grid = new TestGrid(10);
        PoolPlan plan = NetherFloorLavaPools.planPool(grid, 8, 10, 8, 2, false, 2, 0, () -> 0);
        assertNotNull(plan);
        assertEquals(21, plan.lava().size(), "disc of radius 2");
        for (int[] p : plan.lava()) {
            assertEquals(9, p[1], "set into the floor, top flush with it");
        }
        assertTrue(plan.magma().isEmpty());
        assertSealed(grid, plan);
    }

    @Test
    void deepPoolsGetASecondLayerOnlyUnderFullySurroundedCells() {
        TestGrid grid = new TestGrid(10);
        PoolPlan plan = NetherFloorLavaPools.planPool(grid, 8, 10, 8, 2, true, 2, 0, () -> 0);
        assertNotNull(plan);
        long deep = plan.lava().stream().filter(p -> p[1] == 8).count();
        assertEquals(9, deep, "the 3x3 middle of a radius-2 disc");
        assertSealed(grid, plan);
    }

    @Test
    void poolStopsAtALedgeInsteadOfSpilling() {
        TestGrid grid = new TestGrid(10);
        // Floor drops by two at x >= 10: those columns are air at y 9 and 8.
        for (int x = 10; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                grid.set(x, 9, z, Cell.AIR);
                grid.set(x, 8, z, Cell.AIR);
            }
        }
        PoolPlan plan = NetherFloorLavaPools.planPool(grid, 8, 10, 8, 3, true, 2, 0, () -> 0);
        assertNotNull(plan);
        for (int[] p : plan.lava()) {
            assertTrue(p[0] <= 8, "a cell next to the drop would pour over it: " + p[0]);
        }
        assertSealed(grid, plan);
    }

    @Test
    void poolNeverEntersAProtectedArea() {
        TestGrid grid = new TestGrid(10);
        grid.allowed = p -> p[2] < 8; // e.g. a fortress corridor's clearance from z 8 on
        assertNull(NetherFloorLavaPools.planPool(grid, 8, 10, 9, 2, false, 2, 0, () -> 0), "centre protected: no pool");
        PoolPlan plan = NetherFloorLavaPools.planPool(grid, 8, 10, 6, 2, false, 2, 0, () -> 0);
        assertNotNull(plan);
        for (int[] p : plan.lava()) {
            assertTrue(p[2] < 8);
        }
        assertSealed(grid, plan);
    }

    @Test
    void poolNextToWaterPlantsOrFireIsCutBack() {
        TestGrid grid = new TestGrid(10);
        grid.set(10, 9, 8, Cell.FLUID);
        grid.set(6, 9, 8, Cell.OPEN);
        PoolPlan plan = NetherFloorLavaPools.planPool(grid, 8, 10, 8, 2, false, 2, 0, () -> 0);
        assertNotNull(plan);
        for (int[] p : plan.lava()) {
            assertFalse(p[0] >= 9 && p[2] == 8, "cells next to water lose their lava");
            assertFalse(p[0] <= 7 && p[2] == 8, "cells next to an open block lose their lava");
        }
        assertSealed(grid, plan);
    }

    @Test
    void poolFillsAShallowDipUpToItsLevelSurface() {
        TestGrid grid = new TestGrid(10);
        grid.set(9, 9, 8, Cell.AIR); // a dip one block deep next to the centre
        grid.set(8, 9, 10, Cell.AIR); // and one two deep
        grid.set(8, 8, 10, Cell.AIR);
        PoolPlan plan = NetherFloorLavaPools.planPool(grid, 8, 10, 8, 2, false, 2, 0, () -> 0);
        assertNotNull(plan);
        assertTrue(plan.lava().stream().anyMatch(p -> p[0] == 9 && p[1] == 9 && p[2] == 8));
        assertTrue(plan.lava().stream().anyMatch(p -> p[0] == 8 && p[1] == 8 && p[2] == 10), "filled to its bottom");
        assertEquals(22, plan.lava().size(), "21 surface blocks and one more in the deeper dip");
        for (int[] p : plan.lava()) {
            assertTrue(p[1] <= 9, "never above the level surface");
        }
        assertSealed(grid, plan);
    }

    @Test
    void aPitDeeperThanTheFillLimitStaysDryAndSoDoItsNeighbours() {
        TestGrid grid = new TestGrid(10);
        for (int y = 5; y <= 9; y++) {
            grid.set(10, y, 8, Cell.AIR); // a pit five deep at the disc's edge
        }
        PoolPlan plan = NetherFloorLavaPools.planPool(grid, 8, 10, 8, 2, false, 2, 0, () -> 0);
        assertNotNull(plan);
        for (int[] p : plan.lava()) {
            assertFalse(p[0] == 10 && p[2] == 8, "the pit itself");
            assertFalse(p[0] == 9 && p[2] == 8, "next to the open pit");
        }
        assertSealed(grid, plan);
    }

    @Test
    void unevenFloorOrTinyFitGivesNoPool() {
        TestGrid grid = new TestGrid(10);
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                if ((x + z) % 2 == 0) {
                    grid.set(x, 10, z, Cell.SUBSTRATE); // a checkerboard of steps
                }
            }
        }
        assertNull(NetherFloorLavaPools.planPool(grid, 8, 10, 7, 2, false, 2, 0, () -> 0));
    }

    @Test
    void basaltDeltaPoolsGetAMagmaRimOnSubstrate() {
        TestGrid grid = new TestGrid(10);
        PoolPlan plan = NetherFloorLavaPools.planPool(grid, 8, 10, 8, 1, false, 2, 100, () -> 0);
        assertNotNull(plan);
        assertEquals(9, plan.lava().size(), "a radius-1 disc is 3x3");
        assertEquals(12, plan.magma().size(), "every block around it");
        for (int[] p : plan.magma()) {
            assertEquals(9, p[1]);
        }
    }

    // ---- Springs ----

    /** A room in chunk 0,0: air from x 4..11, z 4..11, y 10..19, substrate everywhere else. */
    private static TestGrid room() {
        TestGrid grid = new TestGrid(Integer.MIN_VALUE) {
            @Override
            public Cell cell(int x, int y, int z) {
                Cell c = blocks.get(List.of(x, y, z));
                if (c != null) {
                    return c;
                }
                boolean air = x >= 4 && x <= 11 && z >= 4 && z <= 11 && y >= 10 && y <= 19;
                return air ? Cell.AIR : Cell.SUBSTRATE;
            }
        };
        return grid;
    }

    @Test
    void wallSpringInsideARoomIsKept() {
        TestGrid grid = room();
        int reach = NetherFloorLavaPools.checkSpring(grid, SpringKind.WALL, 3, 15, 8);
        assertTrue(reach > 5, "falls to the floor and spreads: " + reach);
    }

    @Test
    void ceilingFallInsideARoomIsKept() {
        TestGrid grid = room();
        assertTrue(NetherFloorLavaPools.checkSpring(grid, SpringKind.CEILING, 8, 20, 8) > 5);
    }

    @Test
    void springWhoseLavaCouldLeaveTheChunkIsRefused() {
        TestGrid grid = room();
        // A corridor from the room to the chunk edge, with a one-block drop at x 13 that renews the flow.
        for (int x = 12; x < 16; x++) {
            grid.set(x, 10, 8, Cell.AIR);
            if (x >= 13) {
                grid.set(x, 9, 8, Cell.AIR);
            }
        }
        assertEquals(-1, NetherFloorLavaPools.checkSpring(grid, SpringKind.CEILING, 11, 20, 8));
    }

    @Test
    void springWhoseLavaCouldReachAProtectedBlockIsRefused() {
        TestGrid grid = room();
        grid.allowed = p -> !(p[0] == 4 && p[1] == 10 && p[2] == 8); // a clearance box corner on the floor
        assertEquals(-1, NetherFloorLavaPools.checkSpring(grid, SpringKind.WALL, 3, 15, 8));
    }

    @Test
    void springNextToOtherFluidOrWithTwoOpeningsIsRefused() {
        TestGrid water = room();
        water.set(6, 10, 8, Cell.FLUID);
        assertEquals(-1, NetherFloorLavaPools.checkSpring(water, SpringKind.WALL, 3, 15, 8));

        TestGrid twoHoles = room();
        twoHoles.set(3, 15, 7, Cell.AIR);
        assertEquals(-1, NetherFloorLavaPools.checkSpring(twoHoles, SpringKind.WALL, 3, 15, 8));

        TestGrid notSubstrate = room();
        notSubstrate.set(3, 15, 8, Cell.SOLID);
        assertEquals(-1, NetherFloorLavaPools.checkSpring(notSubstrate, SpringKind.WALL, 3, 15, 8), "only substrate becomes a spring");
    }

    @Test
    void springOnTheChunkEdgeIsRefusedWithoutReadingTheNeighbour() {
        TestGrid grid = room();
        assertEquals(-1, NetherFloorLavaPools.checkSpring(grid, SpringKind.WALL, 15, 15, 8));
        assertEquals(-1, NetherFloorLavaPools.checkSpring(grid, SpringKind.WALL, 16, 15, 8));
    }
}
