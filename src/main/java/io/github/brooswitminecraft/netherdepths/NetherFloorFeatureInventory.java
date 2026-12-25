package io.github.brooswitminecraft.netherdepths;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What happens to each vanilla 1.21.1 placed feature of the five Nether biomes in the
 * Overworld overlay's band. Pure data, no Minecraft imports.
 *
 * <p>Every feature listed in the vanilla biome files ({@code worldgen/biome/<biome>.json})
 * is accounted for exactly once:
 * <ul>
 *   <li>{@link Handling#PLACED_HERE}: placed by {@code NetherFloorBandFeatures}, band-relative.</li>
 *   <li>{@link Handling#LAVA_WORK}: lava springs and the delta lava pools. They are lava, not
 *       decoration, and are handled by the separate lava work.</li>
 *   <li>{@link Handling#EXISTING_QUARTZ_PASS}: already placed by {@code NetherFloorOverlayFeatures}.</li>
 *   <li>{@link Handling#GLOWSTONE}: placed by {@code NetherFloorBandFeatures} too, band-relative, but after the
 *       other features of its step and with seed slots of its own ({@link #GLOWSTONE_SEED_SLOT}), so that adding it
 *       did not move any other feature. It used to come from {@code NetherFloorGlowstoneHandler}, which now only
 *       does this for the preset and for overlay worlds with the band feature pass switched off.</li>
 * </ul>
 */
public final class NetherFloorFeatureInventory {

    public enum Handling {
        PLACED_HERE,
        LAVA_WORK,
        EXISTING_QUARTZ_PASS,
        GLOWSTONE
    }

    /**
     * First feature-seed slot of the glowstone features in their decoration step. The other features of a step use
     * slots 0, 1, 2, ... in order; glowstone uses this slot and the next, far past any step's feature count.
     */
    public static final int GLOWSTONE_SEED_SLOT = 1000;

    /**
     * The vanilla 1.21.1 feature lists of the five Nether biomes, by decoration step index
     * (2 local modifications, 4 surface structures, 7 underground decoration, 9 vegetal
     * decoration), copied from the biome files.
     */
    public static final Map<String, Map<Integer, List<String>>> VANILLA = Map.of(
            "nether_wastes", Map.of(
                    7, List.of("spring_open", "patch_fire", "patch_soul_fire", "glowstone_extra", "glowstone",
                            "brown_mushroom_nether", "red_mushroom_nether", "ore_magma", "spring_closed",
                            "ore_gravel_nether", "ore_blackstone", "ore_gold_nether", "ore_quartz_nether",
                            "ore_ancient_debris_large", "ore_debris_small"),
                    9, List.of("spring_lava", "brown_mushroom_normal", "red_mushroom_normal")),
            "soul_sand_valley", Map.of(
                    2, List.of("basalt_pillar"),
                    7, List.of("spring_open", "patch_fire", "patch_soul_fire", "glowstone_extra", "glowstone",
                            "patch_crimson_roots", "ore_magma", "spring_closed", "ore_soul_sand", "ore_gravel_nether",
                            "ore_blackstone", "ore_gold_nether", "ore_quartz_nether", "ore_ancient_debris_large",
                            "ore_debris_small"),
                    9, List.of("spring_lava")),
            "basalt_deltas", Map.of(
                    4, List.of("delta", "small_basalt_columns", "large_basalt_columns"),
                    7, List.of("basalt_blobs", "blackstone_blobs", "spring_delta", "patch_fire", "patch_soul_fire",
                            "glowstone_extra", "glowstone", "brown_mushroom_nether", "red_mushroom_nether", "ore_magma",
                            "spring_closed_double", "ore_gold_deltas", "ore_quartz_deltas", "ore_ancient_debris_large",
                            "ore_debris_small")),
            "crimson_forest", Map.of(
                    7, List.of("spring_open", "patch_fire", "glowstone_extra", "glowstone", "ore_magma", "spring_closed",
                            "ore_gravel_nether", "ore_blackstone", "ore_gold_nether", "ore_quartz_nether",
                            "ore_ancient_debris_large", "ore_debris_small"),
                    9, List.of("spring_lava", "brown_mushroom_normal", "red_mushroom_normal", "weeping_vines",
                            "crimson_fungi", "crimson_forest_vegetation")),
            "warped_forest", Map.of(
                    7, List.of("spring_open", "patch_fire", "patch_soul_fire", "glowstone_extra", "glowstone", "ore_magma",
                            "spring_closed", "ore_gravel_nether", "ore_blackstone", "ore_gold_nether", "ore_quartz_nether",
                            "ore_ancient_debris_large", "ore_debris_small"),
                    9, List.of("spring_lava", "brown_mushroom_normal", "red_mushroom_normal", "warped_fungi",
                            "warped_forest_vegetation", "nether_sprouts", "twisting_vines")));

    /** The features that make each biome recognisable, all {@link Handling#PLACED_HERE}. */
    public static final Map<String, List<String>> CHARACTERISTIC = Map.of(
            "nether_wastes", List.of("brown_mushroom_nether", "red_mushroom_nether", "patch_fire", "ore_magma", "ore_gold_nether"),
            "soul_sand_valley", List.of("basalt_pillar", "patch_soul_fire", "ore_soul_sand", "patch_crimson_roots"),
            "basalt_deltas", List.of("small_basalt_columns", "large_basalt_columns", "basalt_blobs", "blackstone_blobs"),
            "crimson_forest", List.of("crimson_fungi", "weeping_vines", "crimson_forest_vegetation"),
            "warped_forest", List.of("warped_fungi", "twisting_vines", "nether_sprouts", "warped_forest_vegetation"));

    private NetherFloorFeatureInventory() {
    }

    /** How the overlay handles the vanilla placed feature with this {@code minecraft:} path. */
    public static Handling classify(String featurePath) {
        return switch (featurePath) {
            case "spring_open", "spring_closed", "spring_closed_double", "spring_delta", "spring_lava", "delta" ->
                    Handling.LAVA_WORK;
            case "ore_quartz_nether" -> Handling.EXISTING_QUARTZ_PASS;
            case "glowstone", "glowstone_extra" -> Handling.GLOWSTONE;
            default -> Handling.PLACED_HERE;
        };
    }

    /** True when the band pass should place this feature itself (decorations only). */
    public static boolean placedHere(String namespace, String featurePath) {
        return placedHere(namespace, featurePath, false);
    }

    /**
     * True when the band pass should place this feature itself: decorations always, and the lava features
     * (springs, delta pools) only while native lava is on.
     */
    public static boolean placedHere(String namespace, String featurePath, boolean nativeLava) {
        if (!"minecraft".equals(namespace)) {
            return false;
        }
        Handling handling = classify(featurePath);
        return handling == Handling.PLACED_HERE || (nativeLava && handling == Handling.LAVA_WORK);
    }

    /**
     * Features that hang from a ceiling and only accept a Nether block above them (glowstone: netherrack, basalt or
     * blackstone; weeping vines: netherrack or nether wart block). Where the band is open up to the seam, its
     * ceiling is the original Overworld stone kept by the boundary blend, so these features see that stone as
     * netherrack when they check what is above. Only that read changes; what they may write does not.
     */
    public static final Set<String> CEILING_FEATURES = Set.of("glowstone_extra", "glowstone", "weeping_vines");

    /** True when this feature should see the band's original stone ceiling as netherrack. */
    public static boolean readsStoneCeilingAsNetherrack(String namespace, String featurePath) {
        return "minecraft".equals(namespace) && CEILING_FEATURES.contains(featurePath);
    }

    /** Discrete rooted growth or formations, not ore/rock blobs, lava, or the terrain overlay itself. */
    public static boolean mayGrowAboveBand(String namespace, String featurePath) {
        return "minecraft".equals(namespace) && switch (featurePath) {
            case "crimson_fungi", "warped_fungi", "twisting_vines", "weeping_vines",
                    "crimson_forest_vegetation", "warped_forest_vegetation", "nether_sprouts",
                    "brown_mushroom_nether", "red_mushroom_nether", "brown_mushroom_normal",
                    "red_mushroom_normal", "patch_crimson_roots", "basalt_pillar",
                    "small_basalt_columns", "large_basalt_columns" -> true;
            default -> false;
        };
    }

    /** The only additional write permission for a rooted growth run; existing chunk and Deep Dark guards still apply. */
    public static boolean allowGrowthWrite(int chunkDistance, boolean neighbourDone, int y, int firstCarvedY,
            int carveTopFloor, boolean deepDark, boolean rooted, int worldMaxY, boolean replaceable) {
        if (y >= worldMaxY || carveTopFloor == Integer.MIN_VALUE) {
            return false;
        }
        if (allowWrite(chunkDistance, neighbourDone, y, firstCarvedY, carveTopFloor, deepDark)) {
            return true;
        }
        return rooted && replaceable && !deepDark && y >= firstCarvedY
                && chunkDistance <= 1 && (chunkDistance == 0 || neighbourDone) && y >= carveTopFloor;
    }

    /** True when the band pass places this feature in its own glowstone slots, after the step's other features. */
    public static boolean placedAsGlowstone(String namespace, String featurePath) {
        return "minecraft".equals(namespace) && classify(featurePath) == Handling.GLOWSTONE;
    }

    /** Overlay band coordinate ("Nether Y") to world Y: the inverse of {@code y - offset}. */
    public static int worldY(int netherY, int bandOffset) {
        return netherY + bandOffset;
    }

    /**
     * Index in the real chunk's section array of the section holding band Y {@code bandY}, for features that write
     * through section access (vanilla's ore feature). Section-local coordinates are {@code bandY & 15}, which only
     * match the real block when the band's offset is a whole number of sections; otherwise -1 (no section), so such
     * features place nothing rather than in the wrong block.
     */
    public static int realSectionIndex(int bandY, int bandOffset, int realMinSection) {
        if (Math.floorMod(bandOffset, 16) != 0) {
            return -1;
        }
        return Math.floorDiv(worldY(bandY, bandOffset), 16) - realMinSection;
    }

    /** World Y to the band coordinate features see. */
    public static int netherY(int worldY, int bandOffset) {
        return worldY - bandOffset;
    }

    /** Height of the band as features see it: from Nether Y 0 to the band's top, at least one section. */
    public static int bandHeight(int bandOffset, double bandUpperY) {
        return Math.max(16, (int) Math.ceil(bandUpperY) - bandOffset);
    }

    /**
     * A column's carve top from a chunk's recorded carve tops ({@code relZ * 16 + relX}), or
     * {@link Integer#MIN_VALUE} when the chunk has no recorded bound, which {@link #allowWrite} always refuses.
     */
    public static int carveTopAt(int[] carveTops, int relX, int relZ) {
        if (carveTops == null || carveTops.length != 256) {
            return Integer.MIN_VALUE;
        }
        return carveTops[relZ * 16 + relX];
    }

    /** Whether block column {@code x, z} lies in chunk {@code chunkX, chunkZ}. */
    public static boolean inChunk(int x, int z, int chunkX, int chunkZ) {
        return (x >> 4) == chunkX && (z >> 4) == chunkZ;
    }

    /**
     * Whether a band feature may write a block.
     *
     * @param chunkDistance  Chebyshev distance in chunks from the chunk being decorated
     * @param neighbourDone  for another chunk: it has finished its own decoration (and so its carve)
     * @param y              the write's world Y
     * @param firstCarvedY   lowest carved Y (the floor rows below it keep the original bedrock)
     * @param carveTopFloor  first Y above the carved range in that column
     * @param deepDark       the destination is a preserved Deep Dark cell
     */
    public static boolean allowWrite(
            int chunkDistance, boolean neighbourDone, int y, int firstCarvedY, int carveTopFloor, boolean deepDark) {
        if (chunkDistance > 1 || (chunkDistance == 1 && !neighbourDone)) {
            return false;
        }
        return !deepDark && y >= firstCarvedY && y < carveTopFloor;
    }
}
