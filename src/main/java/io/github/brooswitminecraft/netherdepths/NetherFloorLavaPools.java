package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorSurfaceRules.NetherBiome;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * The pure rules of the band's natural lava pass (lava pools and springs, {@code NetherFloorBandLava}). No
 * Minecraft imports, so every rule here is checked without booting the game.
 *
 * <p>The pass is not the old native lava switch: it places no lava sea and changes no terrain density. It sets
 * small lava pools into band floors, wall springs and ceiling lava falls, home chunk only, and only where the lava
 * provably stays inside the carved band, away from Deep Dark, structures and their exits.
 */
public final class NetherFloorLavaPools {

    /** How the {@code netherFloorOverlayLavaPools} setting decides whether the pass runs. */
    public enum Mode {
        /** On in worlds created with this version or later, off in worlds that existed before it (the default). */
        NEW_WORLDS,
        /** Always on, also in worlds created before this version (new chunks only). */
        ON,
        /** Always off: no lava from this pass anywhere. */
        OFF
    }

    /**
     * Decoration step whose feature seeds the pass uses ({@code GenerationStep.Decoration.LAKES}). No band feature
     * uses this step, and the slots below are far past any step's feature count, so the pass never moves another
     * feature.
     */
    public static final int SEED_STEP = 1;
    /** First feature-seed slot of pool attempts. */
    public static final int POOL_SLOT = 2000;
    /** First feature-seed slot of wall spring attempts. */
    public static final int SPRING_SLOT = 2100;
    /** First feature-seed slot of ceiling lava fall attempts. */
    public static final int FALL_SLOT = 2200;

    /** Horizontal clearance kept around every structure piece (fortress corridors, portal landings, ...). */
    public static final int STRUCTURE_MARGIN_XZ = 6;
    /** Vertical clearance kept around every structure piece. */
    public static final int STRUCTURE_MARGIN_Y = 4;
    /** Lava stays this many quart cells (4 blocks each) away from any Deep Dark cell, past its blend. */
    public static final int DEEP_DARK_CLEARANCE_QUARTS = 3;
    /** Smallest pool worth placing, in surface cells. */
    public static final int MIN_POOL_CELLS = 3;
    /** Most blocks a spring's flow may reach before the spring is refused. */
    public static final int MAX_FLOW_CELLS = 256;

    /**
     * Attempts per chunk and pool size for one biome.
     *
     * @param pools         pool attempts per chunk
     * @param poolRadius    largest pool radius in blocks
     * @param maxFill       deepest dip below a pool's surface that it fills with lava
     * @param deepPoolPct   chance in percent that a pool is two blocks deep in the middle
     * @param magmaRimPct   chance in percent per rim block that it turns to magma (basalt deltas' delta pools)
     * @param wallSprings   wall spring attempts per chunk
     * @param ceilingFalls  ceiling lava fall attempts per chunk
     */
    public record Rates(int pools, int poolRadius, int maxFill, int deepPoolPct, int magmaRimPct, int wallSprings,
                        int ceilingFalls) {
    }

    private static final Rates BASALT_DELTAS = new Rates(32, 4, 3, 60, 70, 12, 8);
    private static final Rates NETHER_WASTES = new Rates(3, 3, 2, 40, 0, 3, 1);
    private static final Rates SOUL_SAND_VALLEY = new Rates(1, 2, 2, 25, 0, 2, 1);
    private static final Rates CRIMSON_FOREST = new Rates(1, 2, 2, 25, 0, 2, 1);
    private static final Rates WARPED_FOREST = new Rates(1, 2, 2, 25, 0, 2, 1);

    /** Most attempts of each kind any biome makes; attempt {@code i} counts only where {@code i < rate}. */
    public static final int MAX_POOLS = 32;
    public static final int MAX_SPRINGS = 12;
    public static final int MAX_FALLS = 8;

    private NetherFloorLavaPools() {
    }

    /** Attempts per chunk for a Nether biome. Basalt deltas get by far the most of every kind. */
    public static Rates rates(NetherBiome biome) {
        return switch (biome) {
            case BASALT_DELTAS -> BASALT_DELTAS;
            case NETHER_WASTES -> NETHER_WASTES;
            case SOUL_SAND_VALLEY -> SOUL_SAND_VALLEY;
            case CRIMSON_FOREST -> CRIMSON_FOREST;
            case WARPED_FOREST -> WARPED_FOREST;
        };
    }

    // ---- Config resolution -------------------------------------------------------------------------------------

    /** Whether the pass runs, given the setting and whether this world was created with the pass available. */
    public static boolean enabled(Mode mode, boolean worldCreatedWithPools) {
        return switch (mode) {
            case ON -> true;
            case OFF -> false;
            case NEW_WORLDS -> worldCreatedWithPools;
        };
    }

    /**
     * Whether a world counts as created with the pass available, when its Overworld loads: it already carries the
     * marker, or it has never been initialised (a brand-new world, loading for the first time). A world that
     * existed before this version is initialised and carries no marker, so it stays without the pass under
     * {@link Mode#NEW_WORLDS}; nothing is written into it.
     */
    public static boolean createdWithPools(boolean alreadyMarked, boolean levelInitialized) {
        return alreadyMarked || !levelInitialized;
    }

    // ---- Clearance ---------------------------------------------------------------------------------------------

    /** An inclusive block box, like vanilla's {@code BoundingBox}. */
    public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

        /** This box grown by {@code xz} blocks sideways and {@code y} blocks up and down. */
        public Box inflate(int xz, int y) {
            return new Box(minX - xz, minY - y, minZ - xz, maxX + xz, maxY + y, maxZ + xz);
        }

        public boolean contains(int x, int y, int z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }

        /** Whether this box touches the columns of chunk {@code chunkX, chunkZ}. */
        public boolean touchesChunk(int chunkX, int chunkZ) {
            int x0 = chunkX << 4;
            int z0 = chunkZ << 4;
            return maxX >= x0 && minX <= x0 + 15 && maxZ >= z0 && minZ <= z0 + 15;
        }
    }

    /** A structure piece's protected area: the piece plus the structure margin. */
    public static Box clearance(Box piece) {
        return piece.inflate(STRUCTURE_MARGIN_XZ, STRUCTURE_MARGIN_Y);
    }

    /** Whether no clearance box holds the block. */
    public static boolean clearOf(List<Box> clearances, int x, int y, int z) {
        for (Box box : clearances) {
            if (box.contains(x, y, z)) {
                return false;
            }
        }
        return true;
    }

    // ---- What a block is, as far as lava is concerned ----------------------------------------------------------

    public enum Cell {
        /** Air or cave air: lava flows into it. */
        AIR,
        /** Generated band substrate (netherrack, basalt, blackstone, soul soil, ...): seals, and may become lava. */
        SUBSTRATE,
        /** Any other solid block: seals, never replaced. */
        SOLID,
        /** A block lava can pass (plants, fire, vines): never seals. */
        OPEN,
        /** Lava already there. */
        LAVA,
        /** Water or another fluid. */
        FLUID
    }

    /** The blocks around a candidate, in world coordinates. */
    public interface Grid {
        Cell cell(int x, int y, int z);

        /**
         * Whether this pass may have lava (or a pool's rim) in this block: inside the decorated chunk, inside its
         * carved band and write guard, clear of Deep Dark and of every structure's clearance.
         */
        boolean lavaAllowed(int x, int y, int z);

        /** Whether the block lies in the decorated chunk; nothing outside it is ever read by a flow check. */
        boolean inHome(int x, int z);
    }

    static boolean seals(Cell cell) {
        return cell == Cell.SUBSTRATE || cell == Cell.SOLID;
    }

    static boolean flowsInto(Cell cell) {
        return cell == Cell.AIR || cell == Cell.OPEN;
    }

    /** A planned pool: lava blocks and magma rim blocks, each {@code {x, y, z}}. */
    public record PoolPlan(List<int[]> lava, List<int[]> magma) {
    }

    /**
     * Plans a lava pool with a level surface one block below {@code floorY}, the first air above the floor at the
     * centre, in a rounded disc of {@code radius} around {@code cx, cz}.
     *
     * <p>In each column of the disc that is open band air just above the surface: floor substrate at the surface
     * becomes lava (and, with {@code deep}, the block below it too where all four sides are pool), and a dip below
     * the surface is filled with lava down to its solid bottom, at most {@code maxFill} blocks. A column with a
     * solid bump at the surface, a deeper pit, plants, fluid or a protected block takes no part. Then every lava
     * block must be sealed: another lava block of the pool, or a solid block, on every side and below. A column
     * that fails is dropped whole (its blocks stay as they were, so a dropped dip is air again) and its
     * neighbours are checked again, until nothing changes. The pool is the part connected to the centre and needs
     * {@link #MIN_POOL_CELLS} columns. So a pool always sits in a sealed basin and never flows.
     *
     * @return the plan, or {@code null} when no pool fits
     */
    public static PoolPlan planPool(Grid grid, int cx, int floorY, int cz, int radius, boolean deep, int maxFill,
                                    int magmaRimPct, java.util.function.IntSupplier percentRoll) {
        int surface = floorY - 1;
        Map<Long, int[]> columns = new java.util.TreeMap<>(); // column -> {lowest lava y}; lava from lowest to surface
        for (int x = cx - radius; x <= cx + radius; x++) {
            for (int z = cz - radius; z <= cz + radius; z++) {
                int dx = x - cx;
                int dz = z - cz;
                if (dx * dx + dz * dz > radius * radius + radius || !grid.inHome(x, z)) {
                    continue;
                }
                if (grid.cell(x, floorY, z) != Cell.AIR || !grid.lavaAllowed(x, floorY, z)) {
                    continue;
                }
                Cell top = grid.cell(x, surface, z);
                if (top == Cell.SUBSTRATE && grid.lavaAllowed(x, surface, z)) {
                    columns.put(key(x, z), new int[] {surface});
                } else if (top == Cell.AIR) {
                    int y = surface;
                    while (y > surface - maxFill && grid.cell(x, y, z) == Cell.AIR && grid.lavaAllowed(x, y, z)) {
                        y--;
                    }
                    if (seals(grid.cell(x, y, z))) {
                        columns.put(key(x, z), new int[] {y + 1});
                    }
                }
            }
        }
        if (!columns.containsKey(key(cx, cz))) {
            return null;
        }
        if (deep) {
            for (Map.Entry<Long, int[]> e : columns.entrySet()) {
                int x = keyX(e.getKey());
                int z = keyZ(e.getKey());
                boolean dug = e.getValue()[0] == surface && grid.cell(x, surface, z) == Cell.SUBSTRATE;
                if (dug && columns.containsKey(key(x + 1, z)) && columns.containsKey(key(x - 1, z))
                        && columns.containsKey(key(x, z + 1)) && columns.containsKey(key(x, z - 1))
                        && grid.cell(x, surface - 1, z) == Cell.SUBSTRATE && grid.lavaAllowed(x, surface - 1, z)) {
                    e.getValue()[0] = surface - 1;
                }
            }
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            java.util.Iterator<Map.Entry<Long, int[]>> it = columns.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<Long, int[]> e = it.next();
                if (!columnSealed(grid, columns, keyX(e.getKey()), keyZ(e.getKey()), e.getValue()[0], surface)) {
                    it.remove();
                    changed = true;
                }
            }
        }
        TreeSet<Long> connected = connected(new TreeSet<>(columns.keySet()), key(cx, cz));
        if (connected.size() < MIN_POOL_CELLS) {
            return null;
        }
        List<int[]> lava = new ArrayList<>();
        for (long k : connected) {
            for (int y = columns.get(k)[0]; y <= surface; y++) {
                lava.add(new int[] {keyX(k), y, keyZ(k)});
            }
        }
        List<int[]> magma = new ArrayList<>();
        if (magmaRimPct > 0) {
            TreeSet<Long> rim = new TreeSet<>();
            for (long k : connected) {
                for (int[] d : SIDES) {
                    long n = key(keyX(k) + d[0], keyZ(k) + d[1]);
                    if (!connected.contains(n)) {
                        rim.add(n);
                    }
                }
            }
            for (long k : rim) {
                int x = keyX(k);
                int z = keyZ(k);
                boolean roll = percentRoll.getAsInt() < magmaRimPct;
                if (roll && grid.inHome(x, z) && grid.cell(x, surface, z) == Cell.SUBSTRATE && grid.lavaAllowed(x, surface, z)) {
                    magma.add(new int[] {x, surface, z});
                }
            }
        }
        return new PoolPlan(lava, magma);
    }

    /** Whether every lava block of a pool column has pool lava or a solid block on each side and below. */
    private static boolean columnSealed(Grid grid, Map<Long, int[]> columns, int x, int z, int lowest, int surface) {
        if (!seals(grid.cell(x, lowest - 1, z))) {
            return false;
        }
        for (int y = lowest; y <= surface; y++) {
            for (int[] d : SIDES) {
                int nx = x + d[0];
                int nz = z + d[1];
                int[] other = columns.get(key(nx, nz));
                if (other != null && y >= other[0]) {
                    continue; // pool lava there at this height
                }
                if (!grid.inHome(nx, nz) || !seals(grid.cell(nx, y, nz))) {
                    return false;
                }
            }
        }
        return true;
    }

    private static TreeSet<Long> connected(TreeSet<Long> cells, long start) {
        TreeSet<Long> out = new TreeSet<>();
        if (!cells.contains(start)) {
            return out;
        }
        ArrayDeque<Long> queue = new ArrayDeque<>();
        queue.add(start);
        out.add(start);
        while (!queue.isEmpty()) {
            long k = queue.poll();
            for (int[] d : SIDES) {
                long n = key(keyX(k) + d[0], keyZ(k) + d[1]);
                if (cells.contains(n) && out.add(n)) {
                    queue.add(n);
                }
            }
        }
        return out;
    }

    // ---- Springs -----------------------------------------------------------------------------------------------

    public enum SpringKind {
        /** A lava source in a wall with one open side; it pours out and falls to the floor. */
        WALL,
        /** A lava source in a ceiling with open air below; a lava fall to the floor. */
        CEILING
    }

    /**
     * Checks a spring at {@code x, y, z} and simulates where its lava can go, as a superset of vanilla's lava flow
     * outside the Nether (drop-off 2 per block; a falling column lands with 7 and spreads 7, 5, 3, 1; a block that
     * can fall does not spread sideways). The spring is refused unless every block the flow can reach is
     * {@link Grid#lavaAllowed} and inside the decorated chunk, no flow touches another fluid, and the flow stays
     * within {@link #MAX_FLOW_CELLS}.
     *
     * @return the number of blocks the flow can reach, or -1 when the spring is refused
     */
    public static int checkSpring(Grid grid, SpringKind kind, int x, int y, int z) {
        if (!grid.inHome(x, z) || grid.cell(x, y, z) != Cell.SUBSTRATE || !grid.lavaAllowed(x, y, z)) {
            return -1;
        }
        int[] start;
        int startAmount;
        boolean startFalling;
        if (kind == SpringKind.WALL) {
            if (!seals(grid.cell(x, y + 1, z)) || !seals(grid.cell(x, y - 1, z))) {
                return -1;
            }
            int[] open = null;
            for (int[] d : SIDES) {
                int nx = x + d[0];
                int nz = z + d[1];
                if (!grid.inHome(nx, nz)) {
                    return -1;
                }
                Cell c = grid.cell(nx, y, nz);
                if (c == Cell.AIR) {
                    if (open != null) {
                        return -1; // exactly one open side
                    }
                    open = new int[] {nx, y, nz};
                } else if (!seals(c)) {
                    return -1;
                }
            }
            if (open == null) {
                return -1;
            }
            start = open;
            startAmount = 6;
            startFalling = false;
        } else {
            if (!seals(grid.cell(x, y + 1, z)) || grid.cell(x, y - 1, z) != Cell.AIR) {
                return -1;
            }
            for (int[] d : SIDES) {
                int nx = x + d[0];
                int nz = z + d[1];
                if (!grid.inHome(nx, nz) || !seals(grid.cell(nx, y, nz))) {
                    return -1;
                }
            }
            start = new int[] {x, y - 1, z};
            startAmount = 8;
            startFalling = true;
        }
        return simulateFlow(grid, start, startAmount, startFalling);
    }

    private static int simulateFlow(Grid grid, int[] start, int startAmount, boolean startFalling) {
        Map<Long, Integer> best = new HashMap<>();
        ArrayDeque<int[]> queue = new ArrayDeque<>();
        queue.add(new int[] {start[0], start[1], start[2], startAmount, startFalling ? 1 : 0});
        while (!queue.isEmpty()) {
            int[] s = queue.poll();
            int x = s[0];
            int y = s[1];
            int z = s[2];
            int amount = s[3];
            boolean falling = s[4] == 1;
            if (!grid.inHome(x, z) || !grid.lavaAllowed(x, y, z)) {
                return -1;
            }
            long k = key3(x, y, z);
            int strength = falling ? 9 : amount;
            Integer seen = best.get(k);
            if (seen != null && seen >= strength) {
                continue;
            }
            best.put(k, strength);
            if (best.size() > MAX_FLOW_CELLS) {
                return -1;
            }
            Cell below = grid.cell(x, y - 1, z);
            if (below == Cell.FLUID || below == Cell.LAVA) {
                return -1;
            }
            if (flowsInto(below)) {
                queue.add(new int[] {x, y - 1, z, 8, 1});
                continue;
            }
            int side = falling ? 7 : amount - 2;
            if (side <= 0) {
                continue;
            }
            for (int[] d : SIDES) {
                int nx = x + d[0];
                int nz = z + d[1];
                if (!grid.inHome(nx, nz)) {
                    return -1; // never read or reach past the decorated chunk
                }
                Cell c = grid.cell(nx, y, nz);
                if (c == Cell.FLUID || c == Cell.LAVA) {
                    return -1;
                }
                if (flowsInto(c)) {
                    queue.add(new int[] {nx, y, nz, side, 0});
                }
            }
        }
        return best.size();
    }

    // ---- Helpers -----------------------------------------------------------------------------------------------

    static final int[][] SIDES = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};

    static long key(int x, int z) {
        return ((long) x << 32) ^ (z & 0xffffffffL);
    }

    static int keyX(long key) {
        return (int) (key >> 32);
    }

    static int keyZ(long key) {
        return (int) key;
    }

    private static long key3(int x, int y, int z) {
        return ((long) (x & 0x3ffffff) << 38) | ((long) (z & 0x3ffffff) << 12) | (y & 0xfff);
    }
}
