package io.github.brooswitminecraft.netherdepths;

import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.Box;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.CarveTops;
import io.github.brooswitminecraft.netherdepths.NetherFloorOverlayFortressFit.SeamSampler;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static io.github.brooswitminecraft.netherdepths.NetherFloorBoundarySmoothing.SEAM_GRID_STEP;
import static io.github.brooswitminecraft.netherdepths.NetherFloorBoundarySmoothing.SEAM_SMOOTH_SAMPLES;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** No-boot checks that every overlay fortress piece, not just the start, fits the carved band and avoids Deep Dark. */
class NetherFloorOverlayFortressFitTest {

    private static final int FIRST_CARVED_Y = -59;

    /** A bumpy seam with a sharp step, between the band's bottom (-64) and top (0). */
    private static final SeamSampler SEAM = (x, z) -> {
        double s = -18 + 9 * Math.sin(x * 0.07) + 7 * Math.cos(z * 0.05) + (x > 37 ? -12 : 0);
        return Math.max(-64, Math.min(0, s));
    };

    /** The same carve-top arithmetic as NetherFloorBoundaryField#build and #carveTop, for one chunk. */
    private static int chunkCarveTopFloor(SeamSampler seam, int chunkMinX, int chunkMinZ, int x, int z) {
        int margin = 2 * SEAM_SMOOTH_SAMPLES;
        int n = 16 / SEAM_GRID_STEP + 1 + 2 * margin;
        int ox = chunkMinX - margin * SEAM_GRID_STEP;
        int oz = chunkMinZ - margin * SEAM_GRID_STEP;
        double[] raw = new double[n * n];
        for (int iz = 0; iz < n; iz++) {
            for (int ix = 0; ix < n; ix++) {
                raw[iz * n + ix] = seam.seam(ox + ix * SEAM_GRID_STEP, oz + iz * SEAM_GRID_STEP);
            }
        }
        double[] smooth = NetherFloorBoundarySmoothing.boxBlur2D(
                NetherFloorBoundarySmoothing.minFilter2D(raw, n, n, SEAM_SMOOTH_SAMPLES), n, n, SEAM_SMOOTH_SAMPLES);
        double rawSeam = seam.seam(x, z);
        double carveTop = Math.min(rawSeam, NetherFloorBoundarySmoothing.bilinear(smooth, n, n,
                (x - ox) / (double) SEAM_GRID_STEP, (z - oz) / (double) SEAM_GRID_STEP));
        return Math.min((int) Math.floor(rawSeam), (int) Math.floor(carveTop));
    }

    @Test
    void carveTopsEqualTheTerrainsOwnCarveTopForEveryColumn() {
        CarveTops tops = CarveTops.over(-45, -30, 70, 52, SEAM);
        for (int[] chunk : new int[][] {{-48, -32}, {-16, -32}, {0, 0}, {16, 16}, {32, 32}, {48, 0}}) {
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    int x = chunk[0] + dx;
                    int z = chunk[1] + dz;
                    if (x < -45 || x > 70 || z < -30 || z > 52) {
                        continue;
                    }
                    assertEquals(chunkCarveTopFloor(SEAM, chunk[0], chunk[1], x, z), tops.carveTopFloor(x, z),
                            "column " + x + ", " + z);
                }
            }
        }
    }

    @Test
    void theLowestColumnUnderAnyPieceSetsTheHighestBase() {
        SeamSampler flat = (x, z) -> x >= 100 ? -40.0 : -10.0;
        Box start = new Box(0, 64, 0, 18, 73, 18);
        Box farTall = new Box(110, 60, 0, 114, 73, 4); // 4 below the start's floor, top at the start's top
        CarveTops tops = CarveTops.over(List.of(start, farTall), flat);
        int highest = NetherFloorOverlayFortressFit.highestBase(List.of(start, farTall), tops, FIRST_CARVED_Y);
        // farTall's top is 13 above the base (60): 13 + base must stay below -40, so base <= -54.
        assertEquals(-54, highest);
        assertTrue(highest >= FIRST_CARVED_Y);
    }

    @Test
    void aStartThatFitsDoesNotSaveAFortressWhoseFarPieceDoesNot() {
        SeamSampler dip = (x, z) -> x >= 100 ? -52.0 : -10.0;
        Box start = new Box(0, 64, 0, 18, 73, 18);
        Box farPiece = new Box(110, 64, 0, 114, 73, 4);
        CarveTops startOnly = CarveTops.over(List.of(start), dip);
        assertTrue(NetherFloorOverlayFortressFit.highestBase(List.of(start), startOnly, FIRST_CARVED_Y) >= FIRST_CARVED_Y,
                "the start alone fits");
        CarveTops both = CarveTops.over(List.of(start, farPiece), dip);
        assertTrue(NetherFloorOverlayFortressFit.highestBase(List.of(start, farPiece), both, FIRST_CARVED_Y) < FIRST_CARVED_Y,
                "the far piece over the dip rejects the whole fortress");
    }

    @Test
    void aFortressTallerThanTheBandIsRejected() {
        SeamSampler inland = (x, z) -> 0.0;
        Box tall = new Box(0, 30, 0, 6, 30 + 60, 6); // 61 rows; the band carves -59..-1, 59 rows
        CarveTops tops = CarveTops.over(List.of(tall), inland);
        assertTrue(NetherFloorOverlayFortressFit.highestBase(List.of(tall), tops, FIRST_CARVED_Y) < FIRST_CARVED_Y);
    }

    @Test
    void everyPieceFitsAtEveryAllowedBase() {
        Random random = new Random(500500500L);
        List<Box> boxes = new ArrayList<>();
        for (int i = 0; i < 40; i++) {
            int x = random.nextInt(120) - 60;
            int z = random.nextInt(120) - 60;
            int y = 60 + random.nextInt(8);
            boxes.add(new Box(x, y, z, x + 4 + random.nextInt(14), y + 5 + random.nextInt(8), z + 4 + random.nextInt(14)));
        }
        SeamSampler high = (x, z) -> SEAM.seam(x, z) + 14; // keep the band roomy enough to fit
        CarveTops tops = CarveTops.over(boxes, high);
        int highest = NetherFloorOverlayFortressFit.highestBase(boxes, tops, FIRST_CARVED_Y);
        assertTrue(highest >= FIRST_CARVED_Y, "this layout fits somewhere");
        int base = NetherFloorOverlayFortressFit.baseOf(boxes);
        for (int chosen = FIRST_CARVED_Y; chosen <= highest; chosen++) {
            int dy = chosen - base;
            List<Box> placed = boxes.stream().map(b -> b.moved(dy)).toList();
            assertTrue(NetherFloorOverlayFortressFit.everyPieceInsideBand(placed, tops, FIRST_CARVED_Y), "base " + chosen);
        }
        int dy = highest + 1 - base;
        List<Box> tooHigh = boxes.stream().map(b -> b.moved(dy)).toList();
        assertFalse(NetherFloorOverlayFortressFit.everyPieceInsideBand(tooHigh, tops, FIRST_CARVED_Y),
                "one row higher pokes a piece out of the band");
    }

    @Test
    void deepDarkUnderInsideOrBesideAPieceRejectsIt() {
        Box piece = new Box(16, -40, 16, 23, -30, 23); // quart cells x 4..5, z 4..5, y -10..-8
        int r = NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS;
        // Inside the piece.
        assertFalse(NetherFloorOverlayFortressFit.pieceAvoidsDeepDark(piece, FIRST_CARVED_Y, r,
                (qx, qy, qz) -> qx == 5 && qy == -9 && qz == 4));
        // Under it, in the column a pillar would fill down to the floor.
        assertFalse(NetherFloorOverlayFortressFit.pieceAvoidsDeepDark(piece, FIRST_CARVED_Y, r,
                (qx, qy, qz) -> qx == 4 && qy == Math.floorDiv(FIRST_CARVED_Y, 4) && qz == 5));
        // Beside it, inside the blend radius.
        assertFalse(NetherFloorOverlayFortressFit.pieceAvoidsDeepDark(piece, FIRST_CARVED_Y, r,
                (qx, qy, qz) -> qx == 5 + r && qy == -9 && qz == 4));
        // Just past the blend radius.
        assertTrue(NetherFloorOverlayFortressFit.pieceAvoidsDeepDark(piece, FIRST_CARVED_Y, r,
                (qx, qy, qz) -> qx == 5 + r + 1 && qy == -9 && qz == 4));
        // Well above the piece's top.
        assertTrue(NetherFloorOverlayFortressFit.pieceAvoidsDeepDark(piece, FIRST_CARVED_Y, r,
                (qx, qy, qz) -> qx == 4 && qy == -8 + r + 1 && qz == 4));
    }

    @Test
    void oneDeepDarkCellNearAnyPieceRejectsTheFortressAndEachCellIsAskedOnce() {
        Box a = new Box(0, -40, 0, 18, -31, 18);
        Box b = new Box(19, -40, 6, 37, -31, 12);
        Box far = new Box(200, -40, 200, 204, -31, 204);
        int r = NetherFloorBoundarySmoothing.DEEP_DARK_BLUR_CELLS;
        java.util.Set<Long> seen = new java.util.HashSet<>();
        int[] repeats = {0};
        assertTrue(NetherFloorOverlayFortressFit.avoidsDeepDark(List.of(a, b), FIRST_CARVED_Y, r, (qx, qy, qz) -> {
            long key = ((long) qx << 40) ^ ((long) qz << 16) ^ (qy & 0xFFFF);
            if (!seen.add(key)) {
                repeats[0]++;
            }
            return false;
        }));
        assertEquals(0, repeats[0], "overlapping pieces share cells, asked once");
        assertFalse(NetherFloorOverlayFortressFit.avoidsDeepDark(List.of(a, b, far), FIRST_CARVED_Y, r,
                (qx, qy, qz) -> qx == 51 && qz == 51));
    }

    @Test
    void rootFitsButWholeFortressMaySpanTheSeam() {
        var root = new NetherFloorOverlayFortressFit.Box(0, 5, 0, 8, 20, 8);
        var tower = new NetherFloorOverlayFortressFit.Box(8, 20, 0, 12, 60, 8);
        var boxes = java.util.List.of(root, tower);
        var tops = NetherFloorOverlayFortressFit.CarveTops.over(boxes, (x, z) -> -10);
        int first = -59;
        int base = NetherFloorOverlayFortressFit.highestRootedBase(boxes, root, tops, first, 320);
        assertEquals(-11, base);
        assertTrue(NetherFloorOverlayFortressFit.highestBase(boxes, tops, first) < first);
        assertFalse(NetherFloorOverlayFortressFit.everyPieceInsideBand(
                boxes.stream().map(b -> b.moved(base - root.minY())).toList(), tops, first));
        assertEquals(-36, NetherFloorOverlayFortressFit.highestRootedBase(boxes, root, tops, first, 20));
        var blocked = NetherFloorOverlayFortressFit.CarveTops.over(boxes, (x, z) -> -70);
        assertTrue(NetherFloorOverlayFortressFit.highestRootedBase(boxes, root, blocked, first, 320) < first);
    }
}
