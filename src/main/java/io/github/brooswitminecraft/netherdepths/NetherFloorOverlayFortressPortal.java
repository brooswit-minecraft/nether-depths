package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.Box;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayPortalFrameFit.Layout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.SplittableRandom;

/**
 * Where an overlay fortress ({@link NetherFloorOverlayFortressStructure}) puts its one complete portal frame. Pure
 * rules, no Minecraft types, so every choice is checked by plain unit tests.
 *
 * <p>Every fortress that starts gets exactly one frame, the same {@link NetherFloorOverlayPortalFramePiece} as the
 * stand-alone frames (14 obsidian around a 2 by 3 interior, in a blackstone-floored landing pocket with its shell),
 * added to the fortress's own start, so it is written by the fortress start exactly once whatever order the chunks
 * generate in, and recorded like the fortress's other blocks. The choice reads only the fortress's own pieces,
 * a seed drawn from the fortress's own random and noise, so it is the same for every chunk:
 * <ol>
 *   <li><b>A landing just outside the footprint, reachable on foot from the fortress.</b> {@value #LANDING_CANDIDATES}
 *       fixed places around the fortress's whole box (three on each side, {@value #LANDING_GAP} blocks out, facing
 *       along that side), tried in an order shuffled by the seed. A place is taken only when both hold:
 *       <ul>
 *         <li>the stand-alone site rule passes there with the floor no more than {@value #LANDING_WINDOW} rows above
 *             or below the start crossing's walkway: a real floor on the band's pure Nether terrain, every write
 *             below Y 0, inside the band's unblended rows and clear of Deep Dark;</li>
 *         <li>a walkable route leads from the start crossing's walkway out through one of its openings to the
 *             frame's pocket ({@link NetherFloorOverlayFortressRoute}): steps of at most one block up or down, two
 *             clear blocks for feet and head, never through fluid or a block not known at generation time, inside a
 *             small search box and a fixed limit of standing places. A pocket that fits but is sealed behind rock, or
 *             a ledge with no way to it, fails here.</li>
 *       </ul></li>
 *   <li><b>The guaranteed fallback: an alcove in the start crossing.</b> The fortress's start piece is always
 *       vanilla's bridge crossing, a plus-shaped bridge 19 by 19 with open corners. The frame stands in one of
 *       its four open corners with its pocket floor level with the walkway (piece row {@value #WALKWAY_FLOOR}). One
 *       column of the pocket replaces a stretch of the arm's one-block brick railing, so the pocket opens straight
 *       onto the walkway. The eight corner and facing options are tried in an order shuffled by the seed; the
 *       fortress's own fit already keeps the crossing in the band and clear of Deep Dark, and the fortress base is
 *       capped ({@link #highestBaseForAlcove}) so the alcove's every write is below Y 0, so the first option passes.
 *       The alcove's connection is part of its layout: its pocket floor is the walkway's floor row and its doorway
 *       is the railing it replaces.</li>
 * </ol>
 * The frame is unlit unless the seed's lit roll falls under the lit chance (and lit portals are switched on).
 */
public final class NetherFloorOverlayFortressPortal {

    /** Width and depth of vanilla's bridge crossing, the fortress start piece. */
    public static final int START_PIECE_SIZE = 19;
    /** The crossing's walkway floor row above the piece's lowest row: bricks at rows 3 and 4, walkway air from 5. */
    public static final int WALKWAY_FLOOR = 4;
    /** The crossing's arms run between these piece columns; the railing stands on the outer ones at row 5. */
    public static final int ARM_LOW = 7;
    public static final int ARM_HIGH = 11;
    /** Blocks between a landing's write box and the fortress's whole box. */
    public static final int LANDING_GAP = 2;
    /** How far a landing's floor may sit above or below the start crossing's walkway floor. */
    public static final int LANDING_WINDOW = 6;
    public static final int LANDING_PLACES_PER_SIDE = 3;
    public static final int LANDING_CANDIDATES = 4 * LANDING_PLACES_PER_SIDE;
    public static final int ALCOVE_CANDIDATES = 8;
    /** Share of fortress frames that generate lit by default: unlit is preferred. */
    public static final double DEFAULT_LIT_CHANCE = 0.25;

    private NetherFloorOverlayFortressPortal() {
    }

    /** Which kind of place the frame went to. */
    public enum Kind {
        LANDING, ALCOVE
    }

    /**
     * The chosen frame: where, which kind of place, lit or not, how many landing places were checked, how many of
     * those fitted but had no walkable route from the fortress, and the route's length in steps for a landing
     * ({@code -1} for an alcove, whose connection is its layout).
     */
    public record Choice(Layout layout, Kind kind, boolean lit, int landingsChecked, int landingsWithoutRoute,
            int routeSteps) {
    }

    /**
     * The stand-alone site rule at a landing place: the floor row for {@code probe}'s columns found walking down
     * from {@code fromY} to no lower than {@code downToY}, if every check passes there, or empty.
     */
    @FunctionalInterface
    public interface LandingSite {
        OptionalInt floor(Layout probe, int fromY, int downToY);
    }

    /**
     * The walkable route from the start crossing's walkway to a landing's pocket ({@link NetherFloorOverlayFortressRoute#find}):
     * its length in steps, or empty when there is none.
     */
    @FunctionalInterface
    public interface RouteCheck {
        OptionalInt steps(Layout landing, boolean lit);
    }

    /** Whether an alcove layout passes its checks (every write below Y 0, clear of Deep Dark). */
    @FunctionalInterface
    public interface AlcoveCheck {
        boolean passes(Layout layout);
    }

    /** The alcove's floor row: level with the start crossing's walkway floor. */
    public static int alcoveFloorY(Box start) {
        return start.minY() + WALKWAY_FLOOR;
    }

    /**
     * The highest fortress base (its lowest piece row) at which the alcove's every write stays below
     * {@link NetherFloorOverlayPortalFrameFit#PORTAL_LIMIT_Y}, for a start piece whose lowest row is
     * {@code startAboveBase} rows above the fortress base.
     */
    public static int highestBaseForAlcove(int startAboveBase) {
        return NetherFloorOverlayPortalFrameFit.PORTAL_LIMIT_Y - 1 - startAboveBase - WALKWAY_FLOOR
                - NetherFloorOverlayPortalFrameFit.WRITE_TOP;
    }

    /** Whether the start piece has the bridge crossing's footprint, which the alcove is laid out for. */
    public static boolean isCrossing(Box start) {
        return start.maxX() - start.minX() + 1 == START_PIECE_SIZE && start.maxZ() - start.minZ() + 1 == START_PIECE_SIZE;
    }

    /**
     * The eight alcove options in a fixed order: each open corner of the crossing, with the frame along X or along Z.
     * The pocket's column next to the arm lies on the arm's railing column, which opens the railing.
     */
    public static List<Layout> alcoveCandidates(Box start) {
        int y = alcoveFloorY(start);
        List<Layout> out = new ArrayList<>(ALCOVE_CANDIDATES);
        for (int hx = 0; hx <= 1; hx++) {
            for (int hz = 0; hz <= 1; hz++) {
                // Along X: pocket columns u -1..4 run from the corner's inner edge to the railing column.
                int xAlong = hx == 0 ? start.minX() + ARM_LOW - 4 : start.maxX() - ARM_LOW + 1;
                int zAcross = hz == 0 ? start.minZ() + 3 : start.maxZ() - 3;
                out.add(new Layout(xAlong, y, zAcross, true));
                int zAlong = hz == 0 ? start.minZ() + ARM_LOW - 4 : start.maxZ() - ARM_LOW + 1;
                int xAcross = hx == 0 ? start.minX() + 3 : start.maxX() - 3;
                out.add(new Layout(xAcross, y, zAlong, false));
            }
        }
        return out;
    }

    /**
     * The twelve landing places in a fixed order, floor row not set yet ({@code y} 0): three on each side of
     * {@code footprint}, each write box {@value #LANDING_GAP} blocks outside it and running along that side.
     */
    public static List<Layout> landingCandidates(Box footprint) {
        List<Layout> out = new ArrayList<>(LANDING_CANDIDATES);
        int width = footprint.maxX() - footprint.minX() + 1;
        int depth = footprint.maxZ() - footprint.minZ() + 1;
        int reachAcross = NetherFloorOverlayPortalFrameFit.POCKET_DEPTH + NetherFloorOverlayPortalFrameFit.SHELL;
        for (int k = 1; k <= LANDING_PLACES_PER_SIDE; k++) {
            int x = footprint.minX() + width * k / (LANDING_PLACES_PER_SIDE + 1) - 1;
            int z = footprint.minZ() + depth * k / (LANDING_PLACES_PER_SIDE + 1) - 1;
            out.add(new Layout(x, 0, footprint.minZ() - 1 - LANDING_GAP - reachAcross, true));
            out.add(new Layout(x, 0, footprint.maxZ() + 1 + LANDING_GAP + reachAcross, true));
            out.add(new Layout(footprint.minX() - 1 - LANDING_GAP - reachAcross, 0, z, false));
            out.add(new Layout(footprint.maxX() + 1 + LANDING_GAP + reachAcross, 0, z, false));
        }
        return out;
    }

    /** The smallest box holding every box. */
    public static Box union(List<Box> boxes) {
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Box box : boxes) {
            minX = Math.min(minX, box.minX());
            minY = Math.min(minY, box.minY());
            minZ = Math.min(minZ, box.minZ());
            maxX = Math.max(maxX, box.maxX());
            maxY = Math.max(maxY, box.maxY());
            maxZ = Math.max(maxZ, box.maxZ());
        }
        return new Box(minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** Whether {@code a} comes within {@code margin} blocks of {@code b} horizontally (any overlap in Y ignored). */
    public static boolean nearHorizontally(Box a, Box b, int margin) {
        return a.minX() <= b.maxX() + margin && a.maxX() >= b.minX() - margin
                && a.minZ() <= b.maxZ() + margin && a.maxZ() >= b.minZ() - margin;
    }

    /** Whether the seed's lit roll falls under {@code litChance}. The roll is the seed's first draw. */
    public static boolean lit(long seed, double litChance) {
        return new SplittableRandom(seed).nextDouble() < litChance;
    }

    /**
     * The fortress's frame: the first landing place that passes its site rule and has a walkable route from the
     * fortress, else the first alcove option that passes, both in orders shuffled by {@code seed}. At most
     * {@value #LANDING_CANDIDATES} landing checks (each with at most one route search, only once its site passes)
     * and {@value #ALCOVE_CANDIDATES} alcove checks are made. Empty only when no alcove option passes, which the
     * fortress's fit and base cap rule out for a crossing start piece; the fortress then does not start, so every
     * fortress that generates has its frame. A landing never wins without a route: with a start piece that is not
     * the crossing there is no walkway to start from, so no landing is taken either.
     *
     * @param pieces the fortress's placed piece boxes, the frame not among them
     * @param start  the start piece's box (the bridge crossing)
     */
    public static Optional<Choice> choose(List<Box> pieces, Box start, long seed, double litChance,
            LandingSite landing, RouteCheck route, AlcoveCheck alcove) {
        SplittableRandom random = new SplittableRandom(seed);
        boolean lit = random.nextDouble() < litChance;
        List<Layout> landings = landingCandidates(union(pieces));
        shuffle(landings, random);
        List<Layout> alcoves = isCrossing(start) ? alcoveCandidates(start) : new ArrayList<>();
        shuffle(alcoves, random);
        int walkway = alcoveFloorY(start);
        boolean crossing = isCrossing(start);
        int checked = 0;
        int withoutRoute = 0;
        for (Layout probe : landings) {
            if (touchesAny(probe.writeBox(), pieces)) {
                continue;
            }
            checked++;
            OptionalInt floor = landing.floor(probe, walkway + LANDING_WINDOW, walkway - LANDING_WINDOW);
            if (floor.isEmpty()) {
                continue;
            }
            Layout placed = probe.atFloor(floor.getAsInt());
            OptionalInt steps = crossing ? route.steps(placed, lit) : OptionalInt.empty();
            if (steps.isPresent()) {
                return Optional.of(new Choice(placed, Kind.LANDING, lit, checked, withoutRoute, steps.getAsInt()));
            }
            withoutRoute++;
        }
        for (Layout option : alcoves) {
            if (alcove.passes(option)) {
                return Optional.of(new Choice(option, Kind.ALCOVE, lit, checked, withoutRoute, -1));
            }
        }
        return Optional.empty();
    }

    private static boolean touchesAny(Box write, List<Box> pieces) {
        for (Box piece : pieces) {
            if (nearHorizontally(write, piece, 1)) {
                return true;
            }
        }
        return false;
    }

    private static void shuffle(List<Layout> list, SplittableRandom random) {
        for (int i = list.size() - 1; i > 0; i--) {
            Collections.swap(list, i, random.nextInt(i + 1));
        }
    }
}
