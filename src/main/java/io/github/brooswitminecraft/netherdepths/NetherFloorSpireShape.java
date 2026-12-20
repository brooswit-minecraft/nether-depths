package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.List;

/**
 * The Nether Spire's shape and block pattern, as a pure function of the site, a seed and (for the dungeon tower)
 * its {@link Tower} layout, so every chunk the spire crosses works out exactly the same blocks for its own
 * columns without reading its neighbours.
 *
 * <p>Silhouette, bottom to top:
 * <ul>
 *   <li>a basalt and magma footing that flares out over the band's floor, from the band's first carved row;</li>
 *   <li>a thick, slightly tapering shaft through the rest of the band and the Overworld rock up to the natural
 *       surface;</li>
 *   <li>above the surface, a cone up to a single-block crying obsidian tip at the top Y, with an obsidian and
 *       crying obsidian crown on its last rows.</li>
 * </ul>
 * The outline carries twisting ribs (polished basalt crests, blackstone between them), two glowing magma
 * spirals winding opposite ways, crimson and warped wart bands every 12 rows, and the odd shroomlight in the
 * grooves. The rest of the shell is polished blackstone bricks with blackstone, cracked bricks and gilded
 * blackstone.
 *
 * <p><b>Dungeon tower</b> (every spire generated now; {@code tower != null}). The shell is hollow: inside it
 * stack storeys of {@value #STOREY_HEIGHT} rows (a floor and five rows of air), anchored on the surface
 * entrance's floor. A newel runs up the centre column from the root to the top, and a spiral stair winds
 * round it in the eight columns next to it, a stair block then a landing on each side of the newel, rising
 * {@value #HELIX_RISE} rows per turn, so every tread has exactly three rows of air above it. Every storey
 * floor meets a landing of that stair flush, so each storey is walkable up and down. A storey is climbable
 * while the interior radius over all of its rows stays at least {@value #MIN_STOREY_RADIUS} (the stair plus a
 * one-block walkway round it); the top storey is the last climbable one, and everything above its ceiling
 * stays solid. Storeys wide enough get optional side rooms: a wall ring three blocks out with a doorway on
 * each axis, walls along the diagonals, and on wide storeys a second ring with an off-axis doorway. None of
 * them ever stands on the walkway round the stair or on a corridor. A doorway at the entrance floor crosses
 * the shell to an apron outside. Some storeys below the entrance get one side branch ({@link Branch}): a
 * corridor out from the walkway that either opens onto natural cave floor just outside the shell (with at most
 * {@link NetherFloorSpireTower#BRANCH_MAX_STEPS} stairs), or stops inside the shell as a closed dead end in
 * front of a gilded blackstone door block. A tower needs no branch at all; the stair runs unbroken from the
 * entrance down to the lowest storey either way.
 *
 * <p>Without a layout ({@code tower == null} and not a tower profile, only for pieces saved before the tower
 * existed) the shape is the original solid spire, unchanged.
 *
 * <p>The body is continuous by construction: the centre column is part of the spire on every row from the
 * root to the top, and the outline never grows with height, so each vertical segment's box (its widest row is
 * its lowest) bounds everything above it in that segment. Every trigonometric call uses {@link StrictMath} so
 * the result is bit-identical whichever chunk, thread or JIT state evaluates it.
 */
public final class NetherFloorSpireShape {

    /** The blocks the spire is made of; the piece maps each to a block state. {@link #AIR} clears a block. */
    public enum Material {
        BLACKSTONE,
        POLISHED_BLACKSTONE,
        POLISHED_BLACKSTONE_BRICKS,
        CRACKED_POLISHED_BLACKSTONE_BRICKS,
        GILDED_BLACKSTONE,
        BASALT,
        MAGMA,
        SHROOMLIGHT,
        NETHER_WART_BLOCK,
        WARPED_WART_BLOCK,
        OBSIDIAN,
        CRYING_OBSIDIAN,
        AIR,
        /** Polished blackstone brick stairs, bottom half, straight, walked up towards the named side. */
        STAIRS_NORTH,
        STAIRS_EAST,
        STAIRS_SOUTH,
        STAIRS_WEST;

        /** Whether this is a stair block. */
        public boolean isStair() {
            return this == STAIRS_NORTH || this == STAIRS_EAST || this == STAIRS_SOUTH || this == STAIRS_WEST;
        }

        /** The direction a stair is walked up towards ({@link #EAST} and so on), or {@code -1}. */
        public int stairDir() {
            return switch (this) {
                case STAIRS_EAST -> EAST;
                case STAIRS_SOUTH -> SOUTH;
                case STAIRS_WEST -> WEST;
                case STAIRS_NORTH -> NORTH;
                default -> -1;
            };
        }
    }

    /** Horizontal directions by index; {@link #DX} and {@link #DZ} give the unit step (south is +z). */
    public static final int EAST = 0;
    public static final int SOUTH = 1;
    public static final int WEST = 2;
    public static final int NORTH = 3;
    public static final int[] DX = {1, 0, -1, 0};
    public static final int[] DZ = {0, 1, 0, -1};

    /** Rows per piece; each piece's box is as wide as its lowest row. */
    public static final int SEGMENT_HEIGHT = 24;
    /** Rows at the top built as the obsidian crown. */
    public static final int CROWN_ROWS = 8;
    /** Rows at the root that flare out into the footing. */
    public static final int FLARE_ROWS = 8;
    /** Floor to floor; each storey is one floor row and {@code STOREY_HEIGHT - 1} rows of air. */
    public static final int STOREY_HEIGHT = 6;
    /** Rows the spiral stair rises per turn round the newel, so each tread has this minus one rows of air. */
    public static final int HELIX_RISE = 4;
    /** Clear rows above every tread of the route. */
    public static final int HEADROOM = 3;
    /** Smallest interior radius over a storey's rows that still holds the stair and its walkway. */
    public static final double MIN_STOREY_RADIUS = 3.0;
    /** The least shell thickness kept round the interior. */
    public static final double WALL = 2.0;
    /** Half the width of the entrance corridor and the side branches (they are three blocks wide). */
    public static final int CORRIDOR_HALF_WIDTH = 1;
    /** Furthest any corridor block is from the centre column along its axis, so it stays next to the start chunk. */
    public static final int MAX_REACH = 23;
    /** Chebyshev half-width of the protected core: newel, stair and the walkway round it. */
    public static final int TOWER_CORE_HALF_WIDTH = 2;
    /** Storeys at least this wide get the inner side-room ring. */
    public static final double ROOM_RADIUS = 5.0;
    /** Storeys at least this wide also get the outer side-room ring. */
    public static final double OUTER_ROOM_RADIUS = 8.5;
    static final int ROOM_RING = 3;
    static final int OUTER_ROOM_RING = 6;

    static final double FLARE_EXTRA = 4.0;
    static final double TIP_RADIUS = 0.75;
    static final double TAPER_EXPONENT = 1.4;
    /** The tower's above-ground taper: below 1, so it keeps its width longer and narrows towards the crown. */
    static final double TOWER_TAPER_EXPONENT = 0.55;
    static final double SURFACE_RADIUS_FRACTION = 0.8;
    static final double RIB_FRACTION = 0.22;
    static final double RIB_MAX = 2.5;
    static final double NOISE_AMPLITUDE = 0.7;
    static final int NOISE_ANGLE_CELLS = 12;
    static final int NOISE_ROW_CELL = 3;
    static final int BAND_SPACING = 12;
    static final double SHELL_DEPTH = 1.6;
    static final double HELIX_HALF_WIDTH_BLOCKS = 0.9;

    /** Ring offsets round the newel by {@link #ringIndex}: east first, then on round through south. */
    public static final int[][] RING = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};

    /**
     * One side branch off a storey below the entrance. Corridor cells are named by their distance {@code major}
     * from the centre column along the branch's direction and their offset {@code minor} across it
     * ({@code |minor| <= 1}). A level branch has {@code landingY == floorY}.
     *
     * @param floorY the floor of the storey the branch leaves from
     * @param dir the direction it runs
     * @param stairStart the first column where any stairs start (outside the shell)
     * @param landingY the row it ends on: for an open branch, a full block with open cave above it
     * @param end the last corridor column
     * @param open whether it opens onto natural floor (else it is a dead end that stays inside the shell)
     * @param guarded whether another structure across it rejects the whole spire (only the lower exit of towers
     *     saved by the first tower build, which needed it; new branches are never guarded)
     */
    public record Branch(int floorY, int dir, int stairStart, int landingY, int end, boolean open, boolean guarded) {
    }

    /**
     * The tower's layout, from {@link NetherFloorSpireTower#plan}: the surface entrance and the side branches.
     *
     * @param entranceY the entrance floor's row; storeys are anchored on it
     * @param entranceDir the direction the entrance faces
     * @param entranceEnd the last apron column (its natural ground is at {@code entranceY})
     * @param branches the side branches, lowest storey first; may be empty
     */
    public record Tower(int entranceY, int entranceDir, int entranceEnd, List<Branch> branches) {
        public Tower {
            branches = List.copyOf(branches);
        }

        /** The layout saved by the first tower build: its one lower exit becomes a guarded open branch. */
        public static Tower legacy(int entranceY, int entranceDir, int entranceEnd, int exitFloorY, int exitDir,
                int exitStairStart, int exitLandingY, int exitEnd) {
            return new Tower(entranceY, entranceDir, entranceEnd,
                    List.of(new Branch(exitFloorY, exitDir, exitStairStart, exitLandingY, exitEnd, true, true)));
        }

        /** As saved in a piece: entrance, then six numbers per branch (open and guarded as 0/1 flags). */
        public int[] toArray() {
            int[] a = new int[4 + 6 * branches.size()];
            a[0] = entranceY;
            a[1] = entranceDir;
            a[2] = entranceEnd;
            a[3] = branches.size();
            for (int i = 0; i < branches.size(); i++) {
                Branch b = branches.get(i);
                int o = 4 + 6 * i;
                a[o] = b.floorY();
                a[o + 1] = b.dir() | (b.open() ? 4 : 0) | (b.guarded() ? 8 : 0);
                a[o + 2] = b.stairStart();
                a[o + 3] = b.landingY();
                a[o + 4] = b.end();
                a[o + 5] = 0;
            }
            return a;
        }

        /** Reads {@link #toArray()}, or the first tower build's eight numbers; {@code null} for anything else. */
        public static Tower fromArray(int[] a) {
            if (a.length == 8) {
                return legacy(a[0], a[1], a[2], a[3], a[4], a[5], a[6], a[7]);
            }
            if (a.length < 4 || a.length != 4 + 6 * a[3]) {
                return null;
            }
            List<Branch> branches = new ArrayList<>();
            for (int i = 0; i < a[3]; i++) {
                int o = 4 + 6 * i;
                branches.add(new Branch(a[o], a[o + 1] & 3, a[o + 2], a[o + 3], a[o + 4], (a[o + 1] & 4) != 0, (a[o + 1] & 8) != 0));
            }
            return new Tower(a[0], a[1], a[2], branches);
        }
    }

    private final int centerX;
    private final int centerZ;
    private final int rootY;
    private final int surfaceY;
    private final int topY;
    private final long seed;
    private final boolean towerProfile;
    private final Tower tower;
    private final double baseRadius;
    private final double surfaceRadius;
    private final int ribs;
    private final double twistPerRow;
    private final double ribPhase;
    private final double helixPerRow;
    private final double helixPhase;
    private final int lowestStorey;
    private final int highestStorey;
    private final double[] storeyRadius;
    private final List<int[]> protectedBoxes;

    /**
     * The original solid spire (no tower), whose centre column is ({@code centerX}, {@code centerZ}), rooted at
     * {@code rootY}, crossing the natural surface at {@code surfaceY} and topped at {@code topY}; requires
     * {@code rootY < surfaceY < topY}. Only pieces saved before the tower existed use it.
     */
    public NetherFloorSpireShape(int centerX, int centerZ, int rootY, int surfaceY, int topY, long seed) {
        this(centerX, centerZ, rootY, surfaceY, topY, seed, false, null);
    }

    private NetherFloorSpireShape(int centerX, int centerZ, int rootY, int surfaceY, int topY, long seed, boolean towerProfile,
            Tower tower) {
        if (!(rootY < surfaceY && surfaceY < topY)) {
            throw new IllegalArgumentException("spire needs rootY < surfaceY < topY: " + rootY + ", " + surfaceY + ", " + topY);
        }
        this.centerX = centerX;
        this.centerZ = centerZ;
        this.rootY = rootY;
        this.surfaceY = surfaceY;
        this.topY = topY;
        this.seed = seed;
        this.towerProfile = towerProfile;
        this.tower = tower;
        this.baseRadius = 10.0 + 3.0 * NetherFloorSpireMath.hash01(seed, 1, 0, 0);
        this.surfaceRadius = baseRadius * SURFACE_RADIUS_FRACTION;
        this.ribs = 5 + (int) (3 * NetherFloorSpireMath.hash01(seed, 2, 0, 0));
        double twistPeriod = 80.0 + 60.0 * NetherFloorSpireMath.hash01(seed, 3, 0, 0);
        this.twistPerRow = (NetherFloorSpireMath.hash01(seed, 4, 0, 0) < 0.5 ? -1 : 1) * 2 * Math.PI / twistPeriod;
        this.ribPhase = 2 * Math.PI * NetherFloorSpireMath.hash01(seed, 5, 0, 0);
        double helixPeriod = 40.0 + 30.0 * NetherFloorSpireMath.hash01(seed, 6, 0, 0);
        this.helixPerRow = -Math.signum(twistPerRow) * 2 * Math.PI / helixPeriod;
        this.helixPhase = 2 * Math.PI * NetherFloorSpireMath.hash01(seed, 7, 0, 0);
        if (tower == null) {
            this.lowestStorey = 0;
            this.highestStorey = -1;
            this.storeyRadius = new double[0];
        } else {
            int[] range = storeyRange(tower.entranceY());
            if (range == null) {
                throw new IllegalArgumentException("no climbable storey at entrance y " + tower.entranceY());
            }
            this.lowestStorey = range[0];
            this.highestStorey = range[1];
            this.storeyRadius = new double[highestStorey - lowestStorey + 1];
            for (int j = lowestStorey; j <= highestStorey; j++) {
                int floor = tower.entranceY() + j * STOREY_HEIGHT;
                storeyRadius[j - lowestStorey] = minInteriorRadius(floor, floor + STOREY_HEIGHT);
            }
            for (Branch branch : tower.branches()) {
                int j = Math.floorDiv(branch.floorY() - tower.entranceY(), STOREY_HEIGHT);
                if (tower.entranceY() + j * STOREY_HEIGHT != branch.floorY() || j < lowestStorey || j >= 0) {
                    throw new IllegalArgumentException("branch floor y " + branch.floorY() + " is not a storey below the entrance");
                }
            }
        }
        List<int[]> boxes = new ArrayList<>();
        int h = tower == null ? NetherFloorSpireConflicts.CORE_HALF_WIDTH : TOWER_CORE_HALF_WIDTH;
        boxes.add(new int[] {centerX - h, rootY, centerZ - h, centerX + h, topY, centerZ + h});
        if (tower != null) {
            boxes.add(entranceBox());
            for (Branch branch : tower.branches()) {
                if (branch.guarded()) {
                    boxes.add(branchBox(branch));
                }
            }
        }
        this.protectedBoxes = List.copyOf(boxes);
    }

    /** The tower's outline with no layout yet, for planning the layout ({@link NetherFloorSpireTower#plan}). */
    public static NetherFloorSpireShape towerProfile(int centerX, int centerZ, int rootY, int surfaceY, int topY, long seed) {
        return new NetherFloorSpireShape(centerX, centerZ, rootY, surfaceY, topY, seed, true, null);
    }

    /** The dungeon tower with this layout. */
    public static NetherFloorSpireShape tower(int centerX, int centerZ, int rootY, int surfaceY, int topY, long seed, Tower tower) {
        return new NetherFloorSpireShape(centerX, centerZ, rootY, surfaceY, topY, seed, true, tower);
    }

    /** This outline with {@code layout}. */
    public NetherFloorSpireShape withTower(Tower layout) {
        return tower(centerX, centerZ, rootY, surfaceY, topY, seed, layout);
    }

    public int centerX() {
        return centerX;
    }

    public int centerZ() {
        return centerZ;
    }

    public int rootY() {
        return rootY;
    }

    public int surfaceY() {
        return surfaceY;
    }

    public int topY() {
        return topY;
    }

    public long seed() {
        return seed;
    }

    /** The layout, or {@code null} for the original solid spire and for a profile without a layout. */
    public Tower tower() {
        return tower;
    }

    /** Whether the outline is the tower's (outward ribs, longer taper). */
    public boolean isTowerProfile() {
        return towerProfile;
    }

    /** The core radius at row {@code y}, before ribs and noise; negative outside {@code [rootY, topY]}. */
    public double coreRadius(int y) {
        if (y < rootY || y > topY) {
            return -1.0;
        }
        if (y <= surfaceY) {
            double u = (y - rootY) / (double) (surfaceY - rootY);
            double r = surfaceRadius + (baseRadius - surfaceRadius) * (1.0 - u);
            int k = y - rootY;
            if (k < FLARE_ROWS) {
                double f = 1.0 - k / (double) FLARE_ROWS;
                r += FLARE_EXTRA * f * f;
            }
            return r;
        }
        double v = (y - surfaceY) / (double) (topY - surfaceY);
        return TIP_RADIUS + (surfaceRadius - TIP_RADIUS)
                * StrictMath.pow(1.0 - v, towerProfile ? TOWER_TAPER_EXPONENT : TAPER_EXPONENT);
    }

    private static double ribAmplitude(double coreRadius) {
        return Math.min(RIB_MAX, RIB_FRACTION * coreRadius);
    }

    /** The furthest any block of row {@code y} can be from the centre column; negative outside the spire. */
    public double maxRadius(int y) {
        double r = coreRadius(y);
        return r < 0 ? r : r + ribAmplitude(r) + NOISE_AMPLITUDE;
    }

    /** The whole-block half-width a box needs to hold row {@code y}. */
    public int halfWidth(int y) {
        return Math.max(0, (int) Math.ceil(maxRadius(y)));
    }

    /**
     * The radius inside which the tower may be hollow at row {@code y}: its shell is at least {@link #WALL}
     * thick round it, since the tower's ribs only ever add to the core radius.
     */
    public double interiorRadius(int y) {
        double r = coreRadius(y);
        return r < 0 ? r : r - NOISE_AMPLITUDE - WALL;
    }

    double minInteriorRadius(int y0, int y1) {
        double min = Double.MAX_VALUE;
        for (int y = y0; y <= y1; y++) {
            double r = interiorRadius(y);
            min = Math.min(min, r < 0 ? -1.0 : r);
        }
        return min;
    }

    // ---------------------------------------------------------------- storeys

    /**
     * The storeys a tower anchored on {@code entranceY} gets: {@code {lowest, highest}} storey index, storey
     * {@code j} having its floor at {@code entranceY + j * STOREY_HEIGHT}; {@code null} when the entrance storey
     * itself is not climbable. The lowest floor is the lowest at or above the root; the highest storey is the
     * last whose interior radius over all its rows (floor to ceiling) is at least {@link #MIN_STOREY_RADIUS}
     * and whose ceiling is below the crown.
     */
    public int[] storeyRange(int entranceY) {
        if (entranceY < rootY + STOREY_HEIGHT || entranceY > topY) {
            return null;
        }
        int lowest = -Math.floorDiv(entranceY - rootY, STOREY_HEIGHT);
        int highest = -1;
        for (int j = 0; ; j++) {
            int floor = entranceY + j * STOREY_HEIGHT;
            if (floor + STOREY_HEIGHT > topY - CROWN_ROWS
                    || minInteriorRadius(floor, floor + STOREY_HEIGHT) < MIN_STOREY_RADIUS) {
                break;
            }
            highest = j;
        }
        if (highest < 0) {
            return null;
        }
        for (int j = lowest; j < 0; j++) {
            int floor = entranceY + j * STOREY_HEIGHT;
            if (minInteriorRadius(floor, floor + STOREY_HEIGHT) < MIN_STOREY_RADIUS) {
                return null; // cannot happen with a radius that never grows upwards, but never build a pinch
            }
        }
        return new int[] {lowest, highest};
    }

    /** The floor row of storey {@code j} (needs a layout). */
    public int storeyFloor(int j) {
        return tower.entranceY() + j * STOREY_HEIGHT;
    }

    /** The lowest storey index (needs a layout). */
    public int lowestStorey() {
        return lowestStorey;
    }

    /** The highest climbable storey index (needs a layout). */
    public int highestStorey() {
        return highestStorey;
    }

    /** The radius of storey {@code j}'s floor and air: cells nearer the centre than this are inside the storey. */
    public double storeyRadius(int j) {
        return storeyRadius[j - lowestStorey];
    }

    /** The storey index a branch leaves from (needs a layout). */
    public int storeyOf(Branch branch) {
        return Math.floorDiv(branch.floorY() - tower.entranceY(), STOREY_HEIGHT);
    }

    /** The lowest floor row (needs a layout). */
    public int lowestFloorY() {
        return storeyFloor(lowestStorey);
    }

    /** The ceiling row of the highest storey; the tower is solid inside from here up (needs a layout). */
    public int ceilingY() {
        return storeyFloor(highestStorey) + STOREY_HEIGHT;
    }

    /** Index round the newel of a column next to it ({@link #RING}). */
    public static int ringIndex(int dx, int dz) {
        for (int t = 0; t < RING.length; t++) {
            if (RING[t][0] == dx && RING[t][1] == dz) {
                return t;
            }
        }
        throw new IllegalArgumentException("not next to the newel: " + dx + ", " + dz);
    }

    /**
     * Whether ring column {@code t} has a stair tread at row {@code y}, before the bottom and top cut-offs: every
     * {@link #HELIX_RISE} rows, one stair column and the landing after it per row, so one landing on every
     * storey floor is flush with it.
     */
    boolean helixTreadRow(int t, int y) {
        return Math.floorMod(y - tower.entranceY() - t / 2, HELIX_RISE) == 0;
    }

    /** The stair block for side column {@code t} (even), climbing round the newel in ring-index order. */
    static Material helixStair(int t) {
        return switch (t) {
            case 0 -> Material.STAIRS_SOUTH;
            case 2 -> Material.STAIRS_WEST;
            case 4 -> Material.STAIRS_NORTH;
            case 6 -> Material.STAIRS_EAST;
            default -> throw new IllegalArgumentException("not a side column: " + t);
        };
    }

    /** The ring column whose landing is flush with storey floor {@code floorY} (needs a layout). */
    public int flushLanding(int floorY) {
        for (int t = 1; t < 8; t += 2) {
            if (helixTreadRow(t, floorY)) {
                return t;
            }
        }
        throw new IllegalStateException("no landing at " + floorY);
    }

    /** Whether storey {@code j}'s cell at offset (dx, dz) is a side-room wall on that storey's air rows. */
    public boolean sideRoomWall(int j, int dx, int dz) {
        double radius = storeyRadius(j);
        if (radius < ROOM_RADIUS) {
            return false;
        }
        int ax = Math.abs(dx);
        int az = Math.abs(dz);
        int c = Math.max(ax, az);
        if (c < ROOM_RING) {
            return false;
        }
        if (ax == az) {
            return true; // diagonal walls split the four rooms
        }
        int room = ax > az ? (dx > 0 ? EAST : WEST) : (dz > 0 ? SOUTH : NORTH);
        int minor = ax > az ? dz : dx;
        if (c == ROOM_RING) {
            return Math.abs(minor) > CORRIDOR_HALF_WIDTH;
        }
        if (c == OUTER_ROOM_RING && radius >= OUTER_ROOM_RADIUS) {
            if (isRouteRoom(j, room)) {
                return Math.abs(minor) > CORRIDOR_HALF_WIDTH;
            }
            int gap = -(OUTER_ROOM_RING - 1)
                    + (int) Math.floor(NetherFloorSpireMath.hash01(seed, 0x500, j, room) * (2 * OUTER_ROOM_RING - 2));
            return minor != gap && minor != gap + 1;
        }
        return false;
    }

    private boolean isRouteRoom(int j, int room) {
        if (j == 0 && room == tower.entranceDir()) {
            return true;
        }
        for (Branch branch : tower.branches()) {
            if (branch.dir() == room && storeyOf(branch) == j) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- corridors

    /**
     * The entrance's tread at distance {@code major} along it: {@code {treadY, materialOrdinal}}, or {@code null}
     * outside its length (needs a layout).
     */
    public int[] entranceTread(int major) {
        if (major < TOWER_CORE_HALF_WIDTH || major > tower.entranceEnd()) {
            return null;
        }
        return new int[] {tower.entranceY(), Material.POLISHED_BLACKSTONE_BRICKS.ordinal()};
    }

    /**
     * A branch's tread at distance {@code major} along it: {@code {treadY, materialOrdinal}}, or {@code null}
     * outside its length. Level from the walkway to {@code stairStart}, then one stair per column to the landing
     * row, then level to the end.
     */
    public static int[] branchTread(Branch branch, int major) {
        if (major < TOWER_CORE_HALF_WIDTH || major > branch.end()) {
            return null;
        }
        int x = branch.floorY();
        int landing = branch.landingY();
        int steps = Math.abs(landing - x);
        int k = major - branch.stairStart();
        if (k < 0) {
            return new int[] {x, Material.POLISHED_BLACKSTONE_BRICKS.ordinal()};
        }
        if (k >= steps) {
            return new int[] {landing, Material.POLISHED_BLACKSTONE_BRICKS.ordinal()};
        }
        if (landing > x) {
            // Climbing outwards: stair blocks at x+1..landing, walked up away from the tower.
            return new int[] {x + 1 + k, stairFacing(branch.dir()).ordinal()};
        }
        // Going down outwards: stair blocks at x..landing+1, walked up back towards the tower.
        return new int[] {x - k, stairFacing(branch.dir() + 2).ordinal()};
    }

    /** The stair block walked up towards direction {@code dir}. */
    public static Material stairFacing(int dir) {
        return switch (dir & 3) {
            case EAST -> Material.STAIRS_EAST;
            case SOUTH -> Material.STAIRS_SOUTH;
            case WEST -> Material.STAIRS_WEST;
            default -> Material.STAIRS_NORTH;
        };
    }

    private static Material corridorCell(int[] tread, int y) {
        if (tread == null) {
            return null;
        }
        if (y == tread[0]) {
            return Material.values()[tread[1]];
        }
        if (y > tread[0] && y <= tread[0] + HEADROOM) {
            return Material.AIR;
        }
        return null;
    }

    private Material corridorAt(int dx, int dz, int y) {
        int dir = tower.entranceDir();
        if (Math.abs(dx * DX[(dir + 1) & 3] + dz * DZ[(dir + 1) & 3]) <= CORRIDOR_HALF_WIDTH) {
            Material m = corridorCell(entranceTread(dx * DX[dir] + dz * DZ[dir]), y);
            if (m != null) {
                return m;
            }
        }
        for (Branch branch : tower.branches()) {
            dir = branch.dir();
            if (Math.abs(dx * DX[(dir + 1) & 3] + dz * DZ[(dir + 1) & 3]) <= CORRIDOR_HALF_WIDTH) {
                Material m = corridorCell(branchTread(branch, dx * DX[dir] + dz * DZ[dir]), y);
                if (m != null) {
                    return m;
                }
            }
        }
        return null;
    }

    /** Whether a block is the door block closing a dead-end branch: one column past its end, on its axis. */
    private boolean deadEndDoor(int dx, int dz, int y) {
        for (Branch branch : tower.branches()) {
            if (branch.open() || y < branch.floorY() + 1 || y > branch.floorY() + 2) {
                continue;
            }
            int dir = branch.dir();
            if (dx * DX[(dir + 1) & 3] + dz * DZ[(dir + 1) & 3] == 0 && dx * DX[dir] + dz * DZ[dir] == branch.end() + 1) {
                return true;
            }
        }
        return false;
    }

    /**
     * The corridor boxes, {@code {minX, minY, minZ, maxX, maxY, maxZ}} inclusive: the entrance's (its floor row
     * and the clear rows above, from the walkway out to the apron's end), then each branch's (from the walkway
     * out to its end, over every tread row and the clear rows above). Empty without a layout.
     */
    public List<int[]> corridorBoxes() {
        List<int[]> boxes = new ArrayList<>();
        if (tower == null) {
            return boxes;
        }
        boxes.add(entranceBox());
        for (Branch branch : tower.branches()) {
            boxes.add(branchBox(branch));
        }
        return boxes;
    }

    /** The entrance corridor's box (needs a layout). */
    public int[] entranceBox() {
        return corridorBox(centerX, centerZ, tower.entranceDir(), tower.entranceEnd(), tower.entranceY(),
                tower.entranceY() + HEADROOM);
    }

    /** A branch's box. */
    public int[] branchBox(Branch branch) {
        return branchBox(centerX, centerZ, branch);
    }

    /** A branch's box round centre column ({@code cx}, {@code cz}). */
    public static int[] branchBox(int cx, int cz, Branch branch) {
        int low = Math.min(branch.floorY(), branch.landingY());
        int high = Math.max(branch.floorY(), branch.landingY());
        return corridorBox(cx, cz, branch.dir(), branch.end(), low, high + HEADROOM);
    }

    private static int[] corridorBox(int cx, int cz, int dir, int end, int y0, int y1) {
        int ax = cx + DX[dir] * TOWER_CORE_HALF_WIDTH;
        int az = cz + DZ[dir] * TOWER_CORE_HALF_WIDTH;
        int bx = cx + DX[dir] * end;
        int bz = cz + DZ[dir] * end;
        int px = Math.abs(DX[(dir + 1) & 3]) * CORRIDOR_HALF_WIDTH;
        int pz = Math.abs(DZ[(dir + 1) & 3]) * CORRIDOR_HALF_WIDTH;
        return new int[] {Math.min(ax, bx) - px, y0, Math.min(az, bz) - pz, Math.max(ax, bx) + px, y1, Math.max(az, bz) + pz};
    }

    /** Whether a block is inside any corridor box. */
    public boolean inCorridor(int x, int y, int z) {
        return NetherFloorSpireConflicts.insideAny(corridorBoxes(), x, y, z);
    }

    /**
     * The boxes another structure must not touch, or the spire is not built at all: the core (newel, stair and
     * walkway, {@link #TOWER_CORE_HALF_WIDTH} each side of the centre, root to top) and the entrance corridor
     * (plus the lower exit of a tower saved by the first tower build). Side branches are not among them: another
     * structure across a branch only stops the branch's writes inside its boxes. For the original solid spire,
     * the 3x3 core.
     */
    public List<int[]> protectedBoxes() {
        return protectedBoxes;
    }

    /** Whether a block is inside {@link #protectedBoxes()}. */
    public boolean isProtected(int x, int y, int z) {
        return NetherFloorSpireConflicts.insideAny(protectedBoxes, x, y, z);
    }

    // ---------------------------------------------------------------- boxes

    /**
     * The shell's boxes, bottom to top, each {@code {minX, minY, minZ, maxX, maxY, maxZ}} inclusive: one per
     * {@link #SEGMENT_HEIGHT} rows, as wide as its lowest row.
     */
    public List<int[]> segments() {
        List<int[]> boxes = new ArrayList<>();
        for (int y0 = rootY; y0 <= topY; y0 += SEGMENT_HEIGHT) {
            int y1 = Math.min(topY, y0 + SEGMENT_HEIGHT - 1);
            int h = halfWidth(y0);
            boxes.add(new int[] {centerX - h, y0, centerZ - h, centerX + h, y1, centerZ + h});
        }
        return boxes;
    }

    /** Every piece's box: the shell's segments, then the corridors'. */
    public List<int[]> pieceBoxes() {
        List<int[]> boxes = segments();
        boxes.addAll(corridorBoxes());
        return boxes;
    }

    /**
     * The index in {@code boxes} of the first box holding a block, or {@code -1}: that piece alone writes the
     * block, so a block in two boxes is still written once.
     */
    public static int owner(List<int[]> boxes, int x, int y, int z) {
        for (int i = 0; i < boxes.size(); i++) {
            int[] b = boxes.get(i);
            if (x >= b[0] && x <= b[3] && y >= b[1] && y <= b[4] && z >= b[2] && z <= b[5]) {
                return i;
            }
        }
        return -1;
    }

    // ---------------------------------------------------------------- blocks

    /** Whether a block lies inside the outline (shell or interior); the centre column always does. */
    public boolean insideOutline(int x, int y, int z) {
        if (y < rootY || y > topY) {
            return false;
        }
        int dx = x - centerX;
        int dz = z - centerZ;
        if (dx == 0 && dz == 0) {
            return true;
        }
        double r = coreRadius(y);
        double distSq = (double) dx * dx + (double) dz * dz;
        double max = r + ribAmplitude(r) + NOISE_AMPLITUDE;
        if (distSq > max * max) {
            return false;
        }
        double theta = StrictMath.atan2(dz, dx);
        return Math.sqrt(distSq) <= boundary(r, theta, y);
    }

    private double ribWave(double theta, int y) {
        return StrictMath.cos(ribs * theta + twistPerRow * (y - rootY) + ribPhase);
    }

    private double boundary(double r, double theta, int y) {
        double wave = ribWave(theta, y);
        double rib = towerProfile ? ribAmplitude(r) * 0.5 * (1.0 + wave) : ribAmplitude(r) * wave;
        return r + rib + noise(theta, y);
    }

    /** The material at a block, or {@code null} where the spire has no block (and leaves the world alone). */
    public Material materialAt(int x, int y, int z) {
        if (y < rootY || y > topY) {
            return null;
        }
        int dx = x - centerX;
        int dz = z - centerZ;
        if (tower != null) {
            Material corridor = corridorAt(dx, dz, y);
            if (corridor != null) {
                return corridor;
            }
        }
        if (!insideOutline(x, y, z)) {
            return null;
        }
        if (tower != null) {
            if (deadEndDoor(dx, dz, y)) {
                return Material.GILDED_BLACKSTONE;
            }
            Material inside = towerInterior(x, y, z, dx, dz);
            if (inside != null) {
                return inside;
            }
        }
        return solidMaterial(x, y, z, dx, dz);
    }

    /** The tower's interior block, or {@code null} where the tower is solid there. */
    private Material towerInterior(int x, int y, int z, int dx, int dz) {
        int lowestFloor = lowestFloorY();
        int ceiling = ceilingY();
        if (y < lowestFloor || y > ceiling) {
            return null;
        }
        int ax = Math.abs(dx);
        int az = Math.abs(dz);
        int c = Math.max(ax, az);
        int local = Math.floorMod(y - tower.entranceY(), STOREY_HEIGHT);
        if (c == 0) {
            return local == 3 ? Material.SHROOMLIGHT : Material.BASALT; // the newel, lit on every storey
        }
        if (y == ceiling) {
            return null;
        }
        if (c == 1) {
            if (y == lowestFloor) {
                return Material.POLISHED_BLACKSTONE;
            }
            int t = ringIndex(dx, dz);
            if (y <= storeyFloor(highestStorey) && helixTreadRow(t, y)) {
                return (t & 1) == 1 ? Material.POLISHED_BLACKSTONE : helixStair(t);
            }
            return Material.AIR;
        }
        int j = Math.floorDiv(y - tower.entranceY(), STOREY_HEIGHT);
        double dist = Math.sqrt((double) dx * dx + (double) dz * dz);
        if (dist >= storeyRadius(j)) {
            if (local >= 2 && local <= 3 && window(j, dx, dz)) {
                return Material.AIR;
            }
            return null;
        }
        double h = NetherFloorSpireMath.hash01(seed, x, y, z);
        if (local == 0) {
            if (c == 4 && Math.min(ax, az) == 0) {
                return Material.SHROOMLIGHT;
            }
            return h < 0.15 ? Material.CRACKED_POLISHED_BLACKSTONE_BRICKS : Material.POLISHED_BLACKSTONE_BRICKS;
        }
        if (sideRoomWall(j, dx, dz)) {
            return h < 0.2 ? Material.CRACKED_POLISHED_BLACKSTONE_BRICKS
                    : h < 0.6 ? Material.POLISHED_BLACKSTONE_BRICKS : Material.BLACKSTONE;
        }
        return Material.AIR;
    }

    /** A 1x2 window through the shell on one axis of each storey above the surface, turning a quarter each storey. */
    private boolean window(int j, int dx, int dz) {
        if (storeyFloor(j) <= surfaceY + 1) {
            return false;
        }
        int dir = Math.floorMod(j, 4);
        int major = dx * DX[dir] + dz * DZ[dir];
        int minor = dx * DX[(dir + 1) & 3] + dz * DZ[(dir + 1) & 3];
        return minor == 0 && major > 0;
    }

    /** The original spire's solid block pattern: crown, footing, ribs, spirals, wart bands, shell and core. */
    private Material solidMaterial(int x, int y, int z, int dx, int dz) {
        boolean center = dx == 0 && dz == 0;
        double r = coreRadius(y);
        double dist = Math.sqrt((double) dx * dx + (double) dz * dz);
        double theta = center ? 0.0 : StrictMath.atan2(dz, dx);
        int k = y - rootY;
        double wave = ribWave(theta, y);
        double boundary = boundary(r, theta, y);
        double h = NetherFloorSpireMath.hash01(seed, x, y, z);
        if (y == topY) {
            return Material.CRYING_OBSIDIAN;
        }
        if (y > topY - CROWN_ROWS) {
            return wave > 0.3 || h < 0.25 ? Material.CRYING_OBSIDIAN : Material.OBSIDIAN;
        }
        boolean shell = boundary - dist < SHELL_DEPTH;
        if (!shell) {
            return Material.BLACKSTONE;
        }
        if (k < FLARE_ROWS) {
            return h < 0.2 ? Material.MAGMA : Material.BASALT;
        }
        if (k % BAND_SPACING == 0) {
            return (k / BAND_SPACING) % 2 == 0 ? Material.NETHER_WART_BLOCK : Material.WARPED_WART_BLOCK;
        }
        if (!center && onHelix(theta, k, dist)) {
            return Material.MAGMA;
        }
        if (wave > 0.6) {
            return Material.BASALT;
        }
        if (wave < -0.75 && h < 0.10) {
            return Material.SHROOMLIGHT;
        }
        if (h < 0.55) {
            return Material.POLISHED_BLACKSTONE_BRICKS;
        }
        if (h < 0.75) {
            return Material.BLACKSTONE;
        }
        if (h < 0.88) {
            return Material.CRACKED_POLISHED_BLACKSTONE_BRICKS;
        }
        if (h < 0.95) {
            return Material.POLISHED_BLACKSTONE;
        }
        return Material.GILDED_BLACKSTONE;
    }

    /** Whether a shell block lies on one of the two magma spirals (half a turn apart). */
    private boolean onHelix(double theta, int k, double dist) {
        double a = theta - (helixPhase + helixPerRow * k);
        double d = Math.abs(a - Math.PI * Math.floor(a / Math.PI + 0.5)); // distance to the nearest multiple of pi
        return d * dist < HELIX_HALF_WIDTH_BLOCKS;
    }

    /** Smooth outline noise in [-NOISE_AMPLITUDE, NOISE_AMPLITUDE], wrapped around the spire. */
    double noise(double theta, int y) {
        double a = (theta / (2 * Math.PI) + 1.0) * NOISE_ANGLE_CELLS;
        int a0 = (int) Math.floor(a);
        double fa = a - a0;
        int cy = Math.floorDiv(y, NOISE_ROW_CELL);
        double fy = (y - cy * NOISE_ROW_CELL) / (double) NOISE_ROW_CELL;
        double n00 = cell(a0, cy);
        double n10 = cell(a0 + 1, cy);
        double n01 = cell(a0, cy + 1);
        double n11 = cell(a0 + 1, cy + 1);
        double n0 = n00 + (n10 - n00) * fa;
        double n1 = n01 + (n11 - n01) * fa;
        return (n0 + (n1 - n0) * fy) * NOISE_AMPLITUDE;
    }

    private double cell(int angleCell, int rowCell) {
        return 2.0 * NetherFloorSpireMath.hash01(seed, 0x5EED, Math.floorMod(angleCell, NOISE_ANGLE_CELLS), rowCell) - 1.0;
    }
}
