package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.Box;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressPortal.Choice;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressPortal.Kind;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayPortalFrameFit.Layout;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayPortalFrameFit.Part;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks for where an overlay fortress puts its one portal frame. */
class NetherFloorOverlayFortressPortalTest {

    /** A bridge crossing start piece, 19 by 10 by 19, deep in a -256 floor world's band. */
    private static final Box START = new Box(100, -230, 200, 118, -221, 218);
    /** Two more fortress pieces, so the whole footprint is wider than the start. */
    private static final List<Box> PIECES = List.of(START, new Box(119, -230, 205, 140, -222, 213), new Box(60, -232, 204, 99, -224, 214));

    private static final NetherFloorOverlayFortressPortal.LandingSite NO_LANDING = (probe, from, to) -> OptionalInt.empty();
    private static final NetherFloorOverlayFortressPortal.AlcoveCheck ANY_ALCOVE = layout -> true;
    /** Every landing that fits has a 12-step route from the walkway. */
    private static final NetherFloorOverlayFortressPortal.RouteCheck ROUTED = (layout, lit) -> OptionalInt.of(12);
    private static final NetherFloorOverlayFortressPortal.RouteCheck NO_ROUTE = (layout, lit) -> OptionalInt.empty();

    private static boolean between(int value, int low, int high) {
        return value >= low && value <= high;
    }

    @Test
    void everyAlcoveStandsInAnOpenCornerLevelWithTheWalkwayAndOpensTheRailing() {
        List<Layout> alcoves = NetherFloorOverlayFortressPortal.alcoveCandidates(START);
        assertEquals(NetherFloorOverlayFortressPortal.ALCOVE_CANDIDATES, alcoves.size());
        assertEquals(8, new HashSet<>(alcoves).size(), "eight different options");
        int walkwayFloor = START.minY() + NetherFloorOverlayFortressPortal.WALKWAY_FLOOR;
        for (Layout layout : alcoves) {
            assertEquals(walkwayFloor, layout.y(), "pocket floor level with the walkway floor: " + layout);
            Box write = layout.writeBox();
            assertTrue(write.minX() >= START.minX() && write.maxX() <= START.maxX()
                    && write.minZ() >= START.minZ() && write.maxZ() <= START.maxZ(), "write box inside the crossing: " + layout);
            assertTrue(write.minY() >= START.minY(), "nothing below the crossing");
            assertEquals(START.maxY() + 1, write.maxY(), "only the shell's top row is above the crossing");
            // The frame itself is in one open corner: never on an arm, never over the walkway.
            Box frame = layout.frameBox();
            boolean lowX = frame.maxX() <= START.minX() + NetherFloorOverlayFortressPortal.ARM_LOW - 1;
            boolean highX = frame.minX() >= START.maxX() - NetherFloorOverlayFortressPortal.ARM_LOW + 1;
            boolean lowZ = frame.maxZ() <= START.minZ() + NetherFloorOverlayFortressPortal.ARM_LOW - 1;
            boolean highZ = frame.minZ() >= START.maxZ() - NetherFloorOverlayFortressPortal.ARM_LOW + 1;
            assertTrue((lowX || highX) && (lowZ || highZ), "frame in a corner: " + frame);
            // Pocket air lies on the arm's railing row (piece row 5) for at least three blocks: the doorway.
            int doorway = 0;
            for (int u = -1; u <= 4; u++) {
                for (int w = -2; w <= 2; w++) {
                    if (NetherFloorOverlayPortalFrameFit.partAt(u, 1, w) != Part.AIR) {
                        continue;
                    }
                    int x = layout.worldX(u, w) - START.minX();
                    int z = layout.worldZ(u, w) - START.minZ();
                    boolean railing = ((x == 7 || x == 11) && (between(z, 0, 7) || between(z, 11, 18)))
                            || ((z == 7 || z == 11) && (between(x, 0, 7) || between(x, 11, 18)));
                    assertEquals(walkwayFloor + 1, layout.worldY(1));
                    if (railing) {
                        doorway++;
                        // Right behind the railing, toward the crossing's middle, is the arm's walkway.
                        assertTrue(between(x, 7, 11) || between(z, 7, 11), "railing next to an arm");
                    }
                }
            }
            assertTrue(doorway >= 3, "the pocket opens the railing onto the walkway: " + doorway + " for " + layout);
        }
    }

    @Test
    void theBaseCapKeepsTheAlcovesEveryWriteBelowYZero() {
        for (int startAboveBase : new int[] {0, 3, 9}) {
            int cap = NetherFloorOverlayFortressPortal.highestBaseForAlcove(startAboveBase);
            Box start = new Box(0, cap + startAboveBase, 0, 18, cap + startAboveBase + 9, 18);
            for (Layout layout : NetherFloorOverlayFortressPortal.alcoveCandidates(start)) {
                assertEquals(-1, layout.writeBox().maxY());
                assertTrue(layout.belowPortalLimit());
            }
            Box higher = new Box(0, cap + startAboveBase + 1, 0, 18, cap + startAboveBase + 10, 18);
            assertFalse(NetherFloorOverlayFortressPortal.alcoveCandidates(higher).get(0).belowPortalLimit());
        }
        assertEquals(-11, NetherFloorOverlayFortressPortal.highestBaseForAlcove(0));
    }

    @Test
    void everyLandingIsJustOutsideTheFootprintAndRunsAlongItsSide() {
        Box footprint = NetherFloorOverlayFortressPortal.union(PIECES);
        assertEquals(new Box(60, -232, 200, 140, -221, 218), footprint);
        List<Layout> landings = NetherFloorOverlayFortressPortal.landingCandidates(footprint);
        assertEquals(NetherFloorOverlayFortressPortal.LANDING_CANDIDATES, landings.size());
        assertEquals(12, new HashSet<>(landings).size());
        int gap = NetherFloorOverlayFortressPortal.LANDING_GAP;
        for (Layout layout : landings) {
            Box write = layout.writeBox();
            assertFalse(NetherFloorOverlayFortressPortal.nearHorizontally(write, footprint, gap), "keeps the gap: " + layout);
            assertTrue(NetherFloorOverlayFortressPortal.nearHorizontally(write, footprint, gap + 1), "just outside: " + layout);
            boolean northOrSouth = write.maxZ() < footprint.minZ() || write.minZ() > footprint.maxZ();
            assertEquals(northOrSouth, layout.alongX(), "the frame runs along its side: " + layout);
            for (Box piece : PIECES) {
                assertFalse(NetherFloorOverlayFortressPortal.nearHorizontally(write, piece, 1));
            }
        }
    }

    @Test
    void aLandingThatPassesIsPreferredAndUsesTheWalkwayWindow() {
        int walkway = START.minY() + NetherFloorOverlayFortressPortal.WALKWAY_FLOOR;
        List<int[]> windows = new ArrayList<>();
        NetherFloorOverlayFortressPortal.LandingSite landing = (probe, from, to) -> {
            windows.add(new int[] {from, to});
            return windows.size() == 3 ? OptionalInt.of(walkway - 2) : OptionalInt.empty();
        };
        Choice choice = NetherFloorOverlayFortressPortal.choose(PIECES, START, 42L, 0.25, landing, ROUTED, ANY_ALCOVE).orElseThrow();
        assertEquals(Kind.LANDING, choice.kind());
        assertEquals(3, choice.landingsChecked());
        assertEquals(walkway - 2, choice.layout().y());
        assertEquals(12, choice.routeSteps());
        assertEquals(0, choice.landingsWithoutRoute());
        for (int[] window : windows) {
            assertEquals(walkway + NetherFloorOverlayFortressPortal.LANDING_WINDOW, window[0]);
            assertEquals(walkway - NetherFloorOverlayFortressPortal.LANDING_WINDOW, window[1]);
        }
        assertTrue(NetherFloorOverlayFortressPortal.landingCandidates(NetherFloorOverlayFortressPortal.union(PIECES))
                .contains(choice.layout().atFloor(0)), "one of the fixed landing places");
    }

    @Test
    void withNoLandingTheAlcoveIsTheGuaranteedFallbackAndTheSearchIsBounded() {
        AtomicInteger landingCalls = new AtomicInteger();
        AtomicInteger alcoveCalls = new AtomicInteger();
        Optional<Choice> choice = NetherFloorOverlayFortressPortal.choose(PIECES, START, 7L, 0.25,
                (probe, from, to) -> {
                    landingCalls.incrementAndGet();
                    return OptionalInt.empty();
                },
                ROUTED,
                layout -> alcoveCalls.incrementAndGet() >= 3);
        assertTrue(choice.isPresent());
        assertEquals(Kind.ALCOVE, choice.get().kind());
        assertEquals(NetherFloorOverlayFortressPortal.LANDING_CANDIDATES, landingCalls.get());
        assertEquals(NetherFloorOverlayFortressPortal.LANDING_CANDIDATES, choice.get().landingsChecked());
        assertEquals(3, alcoveCalls.get(), "stops at the first alcove that passes");
        assertTrue(NetherFloorOverlayFortressPortal.alcoveCandidates(START).contains(choice.get().layout()));

        // Nothing passes at all: the search still ends, after every option once, and the fortress would not start.
        AtomicInteger calls = new AtomicInteger();
        Optional<Choice> none = NetherFloorOverlayFortressPortal.choose(PIECES, START, 7L, 0.25,
                (probe, from, to) -> {
                    calls.incrementAndGet();
                    return OptionalInt.empty();
                },
                ROUTED,
                layout -> {
                    calls.incrementAndGet();
                    return false;
                });
        assertTrue(none.isEmpty());
        assertEquals(NetherFloorOverlayFortressPortal.LANDING_CANDIDATES + NetherFloorOverlayFortressPortal.ALCOVE_CANDIDATES, calls.get());

        // A start piece that is not a crossing gets no alcove options.
        Box odd = new Box(0, -230, 0, 12, -221, 12);
        assertTrue(NetherFloorOverlayFortressPortal.choose(List.of(odd), odd, 7L, 0.25, NO_LANDING, ROUTED, ANY_ALCOVE).isEmpty());
    }

    @Test
    void aLandingThatFitsButHasNoRouteLosesToTheAlcove() {
        // Every landing fits geometrically, none can be walked to: the connected alcove wins.
        AtomicInteger routeCalls = new AtomicInteger();
        Choice choice = NetherFloorOverlayFortressPortal.choose(PIECES, START, 11L, 0.25,
                (probe, from, to) -> OptionalInt.of(from - 4),
                (layout, lit) -> {
                    routeCalls.incrementAndGet();
                    return OptionalInt.empty();
                },
                ANY_ALCOVE).orElseThrow();
        assertEquals(Kind.ALCOVE, choice.kind());
        assertEquals(-1, choice.routeSteps());
        assertEquals(choice.landingsChecked(), choice.landingsWithoutRoute(), "every fitting landing was turned down");
        assertEquals(choice.landingsChecked(), routeCalls.get(), "one route search per fitting landing, no more");
        assertTrue(NetherFloorOverlayFortressPortal.alcoveCandidates(START).contains(choice.layout()));

        // Only the third fitting landing can be walked to: it wins, after two turned down.
        AtomicInteger calls = new AtomicInteger();
        Choice third = NetherFloorOverlayFortressPortal.choose(PIECES, START, 11L, 0.25,
                (probe, from, to) -> OptionalInt.of(from - 4),
                (layout, lit) -> calls.incrementAndGet() == 3 ? OptionalInt.of(31) : OptionalInt.empty(),
                ANY_ALCOVE).orElseThrow();
        assertEquals(Kind.LANDING, third.kind());
        assertEquals(31, third.routeSteps());
        assertEquals(2, third.landingsWithoutRoute());

        // A landing whose site fails is never route-searched.
        AtomicInteger never = new AtomicInteger();
        NetherFloorOverlayFortressPortal.choose(PIECES, START, 11L, 0.25, NO_LANDING,
                (layout, lit) -> {
                    never.incrementAndGet();
                    return OptionalInt.of(1);
                }, ANY_ALCOVE);
        assertEquals(0, never.get());
        assertEquals(Kind.ALCOVE, NetherFloorOverlayFortressPortal.choose(PIECES, START, 11L, 0.25,
                (probe, from, to) -> OptionalInt.of(from - 4), NO_ROUTE, ANY_ALCOVE).orElseThrow().kind());
    }

    @Test
    void theChoiceIsDeterministicPerSeedAndVariesAcrossSeeds() {
        Set<Layout> alcovesSeen = new HashSet<>();
        Set<Layout> firstLandingsSeen = new HashSet<>();
        for (long seed = 0; seed < 400; seed++) {
            Choice a = NetherFloorOverlayFortressPortal.choose(PIECES, START, seed, 0.25, NO_LANDING, ROUTED, ANY_ALCOVE).orElseThrow();
            Choice b = NetherFloorOverlayFortressPortal.choose(PIECES, START, seed, 0.25, NO_LANDING, ROUTED, ANY_ALCOVE).orElseThrow();
            assertEquals(a, b, "same seed, same frame");
            alcovesSeen.add(a.layout());
            List<Layout> first = new ArrayList<>();
            NetherFloorOverlayFortressPortal.choose(PIECES, START, seed, 0.25, (probe, from, to) -> {
                first.add(probe);
                return OptionalInt.of(from - 3);
            }, ROUTED, ANY_ALCOVE);
            assertEquals(1, first.size());
            firstLandingsSeen.add(first.get(0));
        }
        assertEquals(8, alcovesSeen.size(), "every alcove option is used by some seed");
        assertEquals(12, firstLandingsSeen.size(), "every landing place comes first for some seed");
    }

    @Test
    void unlitIsPreferredAndTheLitShareFollowsTheChance() {
        int lit = 0;
        int n = 20000;
        for (long seed = 0; seed < n; seed++) {
            boolean roll = NetherFloorOverlayFortressPortal.lit(seed * 0x9E3779B97F4A7C15L, NetherFloorOverlayFortressPortal.DEFAULT_LIT_CHANCE);
            Choice choice = NetherFloorOverlayFortressPortal.choose(PIECES, START, seed * 0x9E3779B97F4A7C15L,
                    NetherFloorOverlayFortressPortal.DEFAULT_LIT_CHANCE, NO_LANDING, ROUTED, ANY_ALCOVE).orElseThrow();
            assertEquals(roll, choice.lit());
            if (roll) {
                lit++;
            }
        }
        double share = lit / (double) n;
        assertTrue(share > 0.23 && share < 0.27, "lit share " + share);
        assertTrue(NetherFloorOverlayFortressPortal.DEFAULT_LIT_CHANCE < 0.5, "unlit preferred");
        for (long seed = 0; seed < 100; seed++) {
            assertFalse(NetherFloorOverlayFortressPortal.lit(seed, 0.0));
            assertTrue(NetherFloorOverlayFortressPortal.lit(seed, 1.0));
        }
    }

    @Test
    void aFrameAcrossChunkSeamsIsWrittenOnceWhateverOrderItsChunksGenerateIn() {
        // An alcove whose write box crosses a chunk corner: x 15/16 and z 15/16 seams.
        Box start = new Box(9, -230, 9, 27, -221, 27);
        Layout layout = NetherFloorOverlayFortressPortal.alcoveCandidates(start).get(0);
        Box write = layout.writeBox();
        List<int[]> chunks = new ArrayList<>();
        for (int cx = write.minX() >> 4; cx <= write.maxX() >> 4; cx++) {
            for (int cz = write.minZ() >> 4; cz <= write.maxZ() >> 4; cz++) {
                chunks.add(new int[] {cx, cz});
            }
        }
        assertTrue(chunks.size() >= 2, "the layout spans chunks");
        Map<Long, Part> reference = null;
        for (List<int[]> order : permutations(chunks)) {
            Map<Long, Part> world = new HashMap<>();
            Map<Long, Integer> writes = new HashMap<>();
            for (int[] chunk : order) {
                // What the piece does for one chunk: every layout block inside that chunk's box, nothing else.
                for (int u = -2; u <= 5; u++) {
                    for (int w = -3; w <= 3; w++) {
                        for (int v = -1; v <= NetherFloorOverlayPortalFrameFit.WRITE_TOP; v++) {
                            Part part = NetherFloorOverlayPortalFrameFit.partAt(u, v, w);
                            int x = layout.worldX(u, w);
                            int z = layout.worldZ(u, w);
                            if (part == Part.OUTSIDE || x >> 4 != chunk[0] || z >> 4 != chunk[1]) {
                                continue;
                            }
                            long key = ((long) x << 40) ^ ((long) layout.worldY(v) << 20) ^ (z & 0xFFFFF);
                            world.put(key, part);
                            writes.merge(key, 1, Integer::sum);
                        }
                    }
                }
            }
            for (int count : writes.values()) {
                assertEquals(1, count, "each block written once");
            }
            assertEquals(8 * 7 * (NetherFloorOverlayPortalFrameFit.WRITE_TOP + 2), world.size(), "the whole write box");
            assertEquals(14, world.values().stream().filter(p -> p == Part.FRAME).count());
            assertEquals(6, world.values().stream().filter(p -> p == Part.INTERIOR).count());
            if (reference == null) {
                reference = world;
            } else {
                assertEquals(reference, world, "the same frame in every chunk order");
            }
        }
        // The choice itself depends on the fortress and its seed only, never on a chunk.
        assertEquals(NetherFloorOverlayFortressPortal.choose(PIECES, START, 99L, 0.25, NO_LANDING, ROUTED, ANY_ALCOVE),
                NetherFloorOverlayFortressPortal.choose(new ArrayList<>(PIECES), START, 99L, 0.25, NO_LANDING, ROUTED, ANY_ALCOVE));
    }

    private static List<List<int[]>> permutations(List<int[]> items) {
        List<List<int[]>> out = new ArrayList<>();
        permute(new ArrayList<>(items), 0, out);
        return out;
    }

    private static void permute(List<int[]> items, int k, List<List<int[]>> out) {
        if (k == items.size()) {
            out.add(new ArrayList<>(items));
            return;
        }
        for (int i = k; i < items.size(); i++) {
            java.util.Collections.swap(items, k, i);
            permute(items, k + 1, out);
            java.util.Collections.swap(items, k, i);
        }
    }
}
