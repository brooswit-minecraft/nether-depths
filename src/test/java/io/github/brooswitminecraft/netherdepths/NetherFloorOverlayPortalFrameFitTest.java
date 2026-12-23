package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.Box;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.CarveTops;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayPortalFrameFit.Layout;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayPortalFrameFit.Part;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks for the overlay portal frames' layout, site and rarity rules. */
class NetherFloorOverlayPortalFrameFitTest {

    private static final int FIRST_CARVED_Y = -59;
    private static final Path STRUCTURE_SETS = Path.of("src/main/resources/data/netherdepths/worldgen/structure_set");

    private static int[] u() {
        return range(-NetherFloorOverlayPortalFrameFit.POCKET_SIDE - NetherFloorOverlayPortalFrameFit.SHELL - 1,
                NetherFloorOverlayPortalFrameFit.FRAME_WIDTH + NetherFloorOverlayPortalFrameFit.POCKET_SIDE + NetherFloorOverlayPortalFrameFit.SHELL);
    }

    private static int[] range(int from, int to) {
        int[] values = new int[to - from + 1];
        for (int i = 0; i < values.length; i++) {
            values[i] = from + i;
        }
        return values;
    }

    private static int count(Part wanted) {
        int n = 0;
        for (int uu : u()) {
            for (int v = -3; v <= 10; v++) {
                for (int w = -6; w <= 6; w++) {
                    if (NetherFloorOverlayPortalFrameFit.partAt(uu, v, w) == wanted) {
                        n++;
                    }
                }
            }
        }
        return n;
    }

    @Test
    void theFrameIsAStandardCompleteFrame() {
        assertEquals(14, NetherFloorOverlayPortalFrameFit.OBSIDIAN_BLOCKS);
        assertEquals(6, NetherFloorOverlayPortalFrameFit.PORTAL_BLOCKS);
        assertEquals(14, count(Part.FRAME));
        assertEquals(6, count(Part.INTERIOR));
        for (int corner : new int[] {0, 3}) {
            assertEquals(Part.FRAME, NetherFloorOverlayPortalFrameFit.partAt(corner, 0, 0));
            assertEquals(Part.FRAME, NetherFloorOverlayPortalFrameFit.partAt(corner, 4, 0));
        }
        for (int uu = 1; uu <= 2; uu++) {
            for (int v = 1; v <= 3; v++) {
                assertEquals(Part.INTERIOR, NetherFloorOverlayPortalFrameFit.partAt(uu, v, 0));
            }
        }
    }

    @Test
    void thePocketGivesTwoClearBlocksFrontAndBackAndFiveOfHeadroomOnASolidFloor() {
        for (int uu = -1; uu <= 4; uu++) {
            for (int w = -2; w <= 2; w++) {
                if (w == 0 && uu >= 0 && uu <= 3) {
                    continue;
                }
                assertEquals(Part.FLOOR, NetherFloorOverlayPortalFrameFit.partAt(uu, 0, w), "floor " + uu + "," + w);
                for (int v = 1; v <= 5; v++) {
                    assertEquals(Part.AIR, NetherFloorOverlayPortalFrameFit.partAt(uu, v, w), "air " + uu + "," + v + "," + w);
                }
            }
        }
        for (int uu = 0; uu <= 3; uu++) {
            assertEquals(Part.AIR, NetherFloorOverlayPortalFrameFit.partAt(uu, 5, 0), "headroom over the frame");
        }
    }

    @Test
    void theShellClosesThePocketOnEverySide() {
        int[][] faces = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int uu : u()) {
            for (int v = -2; v <= 8; v++) {
                for (int w = -5; w <= 5; w++) {
                    Part part = NetherFloorOverlayPortalFrameFit.partAt(uu, v, w);
                    if (part == Part.OUTSIDE || part == Part.SHELL) {
                        continue;
                    }
                    for (int[] f : faces) {
                        assertFalse(NetherFloorOverlayPortalFrameFit.partAt(uu + f[0], v + f[1], w + f[2]) == Part.OUTSIDE,
                                "pocket block " + uu + "," + v + "," + w + " touches the outside");
                    }
                }
            }
        }
        assertTrue(NetherFloorOverlayPortalFrameFit.shellOverPocket(1, NetherFloorOverlayPortalFrameFit.WRITE_TOP, -2));
        assertFalse(NetherFloorOverlayPortalFrameFit.shellOverPocket(-2, NetherFloorOverlayPortalFrameFit.WRITE_TOP, 0));
        assertFalse(NetherFloorOverlayPortalFrameFit.shellOverPocket(1, -1, 1));
    }

    @Test
    void everyLayoutInAChunkKeepsItsWholeWriteBoxInThatChunk() {
        for (boolean alongX : new boolean[] {true, false}) {
            for (int along = 0; along <= NetherFloorOverlayPortalFrameFit.ALONG_SLACK; along++) {
                for (int across = 0; across <= NetherFloorOverlayPortalFrameFit.ACROSS_SLACK; across++) {
                    Layout layout = Layout.inChunk(-32, 48, along, across, -20, alongX);
                    assertTrue(layout.insideChunk(-32, 48), layout.toString());
                    Box write = layout.writeBox();
                    assertTrue(contains(write, layout.pocketBox()) && contains(layout.pocketBox(), layout.frameBox()));
                    assertEquals(alongX ? 8 : 7, write.maxX() - write.minX() + 1);
                    assertEquals(alongX ? 7 : 8, write.maxZ() - write.minZ() + 1);
                }
            }
        }
        Layout last = Layout.inChunk(0, 0, NetherFloorOverlayPortalFrameFit.ALONG_SLACK + 1, 0, -20, true);
        assertFalse(last.insideChunk(0, 0), "one more block along would leave the chunk");
    }

    @Test
    void theFrameRunsAlongItsAxisAndTheSameInputsGiveTheSameLayout() {
        Layout x = Layout.inChunk(16, 16, 3, 4, -20, true);
        Layout z = Layout.inChunk(16, 16, 3, 4, -20, false);
        assertEquals(4, x.frameBox().maxX() - x.frameBox().minX() + 1);
        assertEquals(1, x.frameBox().maxZ() - x.frameBox().minZ() + 1);
        assertEquals(1, z.frameBox().maxX() - z.frameBox().minX() + 1);
        assertEquals(4, z.frameBox().maxZ() - z.frameBox().minZ() + 1);
        assertEquals(x, Layout.inChunk(16, 16, 3, 4, -20, true));
    }

    @Test
    void everyWriteStaysBelowTheOverworldPortalLimit() {
        int highest = NetherFloorOverlayPortalFrameFit.highestFloorY();
        Layout top = Layout.inChunk(0, 0, 0, 0, highest, true);
        assertTrue(top.belowPortalLimit());
        assertEquals(-1, top.writeBox().maxY());
        assertFalse(top.atFloor(highest + 1).belowPortalLimit());
        // The portal blocks and a player's feet in them are below 0, which NetherPortalRestrictionHandler needs.
        assertTrue(top.frameBox().maxY() < 0);
        assertTrue(top.standY() < 0);
        assertEquals(top.y() + 1, top.standY());
        assertTrue(NetherFloorOverlayPortalFrameFit.floorSearchStart(40, 8) <= highest + 1);
        assertEquals(-12 - 8 - NetherFloorOverlayPortalFrameFit.WRITE_TOP,
                NetherFloorOverlayPortalFrameFit.floorSearchStart(-12, 8));
        assertEquals(FIRST_CARVED_Y + 1, NetherFloorOverlayPortalFrameFit.lowestFloorY(FIRST_CARVED_Y));
    }

    @Test
    void aSiteOnAFlatFloorFitsTheUnblendedBandBelowZero() {
        // Seam at -4, so the unblended rows stop at -12; a solid floor at -25 and below.
        CarveTops tops = CarveTops.over(0, 0, 15, 15, (x, z) -> -4.0);
        NetherFloorOverlayStructureFit.SolidAt terrain = (x, y, z) -> y <= -25;
        Layout probe = Layout.inChunk(0, 0, 4, 4, 0, false);
        int start = NetherFloorOverlayPortalFrameFit.floorSearchStart(-4, NetherFloorBoundarySmoothing.SEAM_TAPER_BLOCKS);
        int floor = NetherFloorOverlayStructureFit.fossilFloor(probe.floorColumnX(), probe.floorColumnZ(), start,
                NetherFloorOverlayPortalFrameFit.lowestFloorY(FIRST_CARVED_Y) - 1, terrain);
        assertEquals(-25, floor);
        Layout layout = probe.atFloor(floor);
        assertTrue(layout.belowPortalLimit());
        assertTrue(NetherFloorOverlayStructureFit.everyInsideUnblended(List.of(layout.writeBox()), tops, FIRST_CARVED_Y));
        // A floor right under the taper is turned down by the band rule.
        Layout high = probe.atFloor(-14);
        assertFalse(NetherFloorOverlayStructureFit.everyInsideUnblended(List.of(high.writeBox()), tops, FIRST_CARVED_Y));
        // No floor in reach: nothing to stand on.
        assertEquals(Integer.MIN_VALUE, NetherFloorOverlayStructureFit.fossilFloor(probe.floorColumnX(), probe.floorColumnZ(), start,
                NetherFloorOverlayPortalFrameFit.lowestFloorY(FIRST_CARVED_Y) - 1, (x, y, z) -> false));
    }

    @Test
    void theStructureSetsMatchTheRaisedRarityAndTheLitPortalIsLessCommonButNotUltraRare() throws IOException {
        int[] unlit = placement("nether_floor_overlay_portal_frame.json");
        int[] lit = placement("nether_floor_overlay_lit_portal.json");
        assertEquals(NetherFloorOverlayPortalFrameFit.UNLIT_SALT, unlit[0]);
        assertEquals(NetherFloorOverlayPortalFrameFit.UNLIT_SEPARATION, unlit[1]);
        assertEquals(NetherFloorOverlayPortalFrameFit.UNLIT_SPACING, unlit[2]);
        assertEquals(NetherFloorOverlayPortalFrameFit.LIT_SALT, lit[0]);
        assertEquals(NetherFloorOverlayPortalFrameFit.LIT_SEPARATION, lit[1]);
        assertEquals(NetherFloorOverlayPortalFrameFit.LIT_SPACING, lit[2]);
        assertTrue(unlit[1] < unlit[2] && lit[1] < lit[2]);
        // Lit attempts are between a third and a half of the unlit frame's: less common, not ultra-rare.
        double litShare = NetherFloorOverlayPortalFrameFit.attemptsPerSquareKilometre(lit[2])
                / NetherFloorOverlayPortalFrameFit.attemptsPerSquareKilometre(unlit[2]);
        assertTrue(litShare >= 1.0 / 3.0 && litShare <= 0.5, "lit share " + litShare);
        assertEquals(256.0 / 576.0, litShare, 1e-9);
        Set<Integer> salts = new HashSet<>();
        try (Stream<Path> files = Files.list(STRUCTURE_SETS)) {
            for (Path file : (Iterable<Path>) files::iterator) {
                Matcher m = Pattern.compile("\"salt\"\\s*:\\s*(\\d+)").matcher(Files.readString(file));
                if (m.find()) {
                    assertTrue(salts.add(Integer.parseInt(m.group(1))), "salt reused in " + file.getFileName());
                }
            }
        }
    }

    @Test
    void theRatesAreMateriallyHigherThanBefore() {
        // Attempts per 1000 by 1000 blocks: (62.5 chunks)^2 / spacing^2.
        double oldUnlit = NetherFloorOverlayPortalFrameFit.attemptsPerSquareKilometre(NetherFloorOverlayPortalFrameFit.OLD_UNLIT_SPACING);
        double newUnlit = NetherFloorOverlayPortalFrameFit.attemptsPerSquareKilometre(NetherFloorOverlayPortalFrameFit.UNLIT_SPACING);
        double oldLit = NetherFloorOverlayPortalFrameFit.attemptsPerSquareKilometre(NetherFloorOverlayPortalFrameFit.OLD_LIT_SPACING);
        double newLit = NetherFloorOverlayPortalFrameFit.attemptsPerSquareKilometre(NetherFloorOverlayPortalFrameFit.LIT_SPACING);
        assertEquals(3.815, oldUnlit, 0.001);
        assertEquals(15.259, newUnlit, 0.001);
        assertEquals(0.954, oldLit, 0.001);
        assertEquals(6.782, newLit, 0.001);
        assertEquals(4.0, newUnlit / oldUnlit, 1e-9);
        assertEquals(64.0 / 9.0, newLit / oldLit, 1e-9);
        // With the same per-site pass chance, more tries per attempt never lowers the expected count, and one try
        // is the old rule exactly.
        for (double pass : new double[] {0.05, 0.2, 0.5}) {
            double before = NetherFloorOverlayPortalFrameFit.expectedPerSquareKilometre(
                    NetherFloorOverlayPortalFrameFit.OLD_UNLIT_SPACING, 0.6, pass, NetherFloorOverlayPortalFrameFit.OLD_SITE_TRIES);
            double after = NetherFloorOverlayPortalFrameFit.expectedPerSquareKilometre(
                    NetherFloorOverlayPortalFrameFit.UNLIT_SPACING, 0.6, pass, NetherFloorOverlayPortalFrameFit.SITE_TRIES);
            assertEquals(oldUnlit * 0.6 * pass, before, 1e-9);
            assertTrue(after >= 4.0 * before, pass + ": " + before + " -> " + after);
        }
        assertEquals(1, NetherFloorOverlayPortalFrameFit.OLD_SITE_TRIES);
        assertTrue(NetherFloorOverlayPortalFrameFit.SITE_TRIES > 1 && NetherFloorOverlayPortalFrameFit.SITE_TRIES <= 8,
                "a bounded number of tries");
    }

    private static int[] placement(String file) throws IOException {
        String json = Files.readString(STRUCTURE_SETS.resolve(file));
        return new int[] {field(json, "salt"), field(json, "separation"), field(json, "spacing")};
    }

    private static int field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*(\\d+)").matcher(json);
        assertTrue(m.find(), name);
        return Integer.parseInt(m.group(1));
    }

    private static boolean contains(Box outer, Box inner) {
        return outer.minX() <= inner.minX() && outer.minY() <= inner.minY() && outer.minZ() <= inner.minZ()
                && outer.maxX() >= inner.maxX() && outer.maxY() >= inner.maxY() && outer.maxZ() >= inner.maxZ();
    }
}
