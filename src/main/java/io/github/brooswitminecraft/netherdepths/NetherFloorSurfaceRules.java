package io.github.brooswitminecraft.netherdepths;

/**
 * Pure, no-boot copy of vanilla 1.21.1's Nether {@code surface_rule}
 * ({@code data/minecraft/worldgen/noise_settings/nether.json}) for the five
 * Nether biomes, evaluated in band-relative Nether coordinates.
 *
 * <p>Each condition keeps vanilla's meaning:
 * <ul>
 *   <li>{@code stone_depth floor}: {@code stoneAbove <= 1 (+ surfaceDepth)}; {@code ceiling}: the same with
 *       {@code stoneBelow}.</li>
 *   <li>{@code y_above absolute N (add_stone_depth)}: {@code netherY (+ stoneAbove) >= N}, where
 *       {@code netherY} is the block's Y minus the band's lower Y, so vanilla's absolute heights (30, 31, 32,
 *       35) land at the same height above the band's floor as above the Nether's floor.</li>
 *   <li>{@code noise_threshold}: the noise sampled at {@code (x, 0, z)} is at least the minimum.</li>
 *   <li>{@code hole}: {@code surfaceDepth <= 0}.</li>
 * </ul>
 *
 * <p>Left out on purpose: the bedrock floor and roof gradients and the
 * "netherrack near the roof" rule, which describe the Nether's own floor and
 * ceiling, not the band (the band keeps the Overworld's own bedrock), and the
 * floor lava holes below Nether Y 32, which are reported as
 * {@link Material#LAVA_HOLE} so the caller can account for them separately
 * instead of placing lava.
 *
 * <p>One deliberate change, only without a lava sea: vanilla puts crimson and warped nylium only on
 * floors at Nether Y 31 and above, because everything below is its lava sea. The band has no lava sea
 * unless native lava is on, and its floors sit far below 31, so with {@code lavaSea} false the forests
 * get nylium (and wart blocks) at any height. The {@code nether_floor_overworld} preset's own surface
 * rule drops that gate for the same reason.
 */
public final class NetherFloorSurfaceRules {

    public enum NetherBiome {
        NETHER_WASTES,
        SOUL_SAND_VALLEY,
        BASALT_DELTAS,
        CRIMSON_FOREST,
        WARPED_FOREST
    }

    public enum Material {
        NETHERRACK,
        BASALT,
        BLACKSTONE,
        GRAVEL,
        SOUL_SAND,
        SOUL_SOIL,
        CRIMSON_NYLIUM,
        WARPED_NYLIUM,
        NETHER_WART_BLOCK,
        WARPED_WART_BLOCK,
        /** Vanilla would place a lava source here (floor hole below Nether Y 32). Not placed by this pass. */
        LAVA_HOLE
    }

    /** Everything the rule reads for one block. Noises are sampled at {@code (x, 0, z)}. */
    public record Sample(
            int netherY, int stoneAbove, int stoneBelow, int surfaceDepth,
            double patch, double stateSelector, double netherrackNoise, double netherWart,
            double soulSandLayer, double gravelLayer) {
    }

    private static final double SURFACE_NOISE_MIN = -0.012;

    private NetherFloorSurfaceRules() {
    }

    /** Vanilla's per-column surface depth from the {@code surface} noise and a positional random in [0, 1). */
    public static int surfaceDepth(double surfaceNoise, double random) {
        return (int) (surfaceNoise * 2.75 + 3.0 + random * 0.25);
    }

    /** Vanilla's rule, with the lava sea below Nether Y 32 that vanilla assumes. */
    public static Material apply(NetherBiome biome, Sample s) {
        return apply(biome, s, true);
    }

    /**
     * The rule for the band.
     *
     * @param lavaSea true when carved air below Nether Y 32 is a lava sea (native lava on); false keeps nylium off
     *                no floor for being low
     */
    public static Material apply(NetherBiome biome, Sample s, boolean lavaSea) {
        boolean nyliumHeight = !lavaSea || s.netherY() >= 31;
        boolean floorWithDepth = s.stoneAbove() <= 1 + s.surfaceDepth();
        boolean ceilingWithDepth = s.stoneBelow() <= 1 + s.surfaceDepth();
        boolean floorTop = s.stoneAbove() <= 1;
        boolean hole = s.surfaceDepth() <= 0;
        int yWithStone = s.netherY() + s.stoneAbove();

        if (biome == NetherBiome.BASALT_DELTAS) {
            if (ceilingWithDepth) {
                return Material.BASALT;
            }
            if (floorWithDepth) {
                if (s.patch() >= SURFACE_NOISE_MIN && yWithStone >= 30 && yWithStone < 35) {
                    return Material.GRAVEL;
                }
                return s.stateSelector() >= 0.0 ? Material.BASALT : Material.BLACKSTONE;
            }
        }
        if (biome == NetherBiome.SOUL_SAND_VALLEY) {
            if (ceilingWithDepth) {
                return s.stateSelector() >= 0.0 ? Material.SOUL_SAND : Material.SOUL_SOIL;
            }
            if (floorWithDepth) {
                if (s.patch() >= SURFACE_NOISE_MIN && yWithStone >= 30 && yWithStone < 35) {
                    return Material.GRAVEL;
                }
                return s.stateSelector() >= 0.0 ? Material.SOUL_SAND : Material.SOUL_SOIL;
            }
        }
        if (floorTop) {
            if (s.netherY() < 32 && hole) {
                return Material.LAVA_HOLE;
            }
            if (biome == NetherBiome.WARPED_FOREST && s.netherrackNoise() < 0.54 && nyliumHeight) {
                return s.netherWart() >= 1.17 ? Material.WARPED_WART_BLOCK : Material.WARPED_NYLIUM;
            }
            if (biome == NetherBiome.CRIMSON_FOREST && s.netherrackNoise() < 0.54 && nyliumHeight) {
                return s.netherWart() >= 1.17 ? Material.NETHER_WART_BLOCK : Material.CRIMSON_NYLIUM;
            }
        }
        if (biome == NetherBiome.NETHER_WASTES) {
            if (floorWithDepth && s.soulSandLayer() >= SURFACE_NOISE_MIN) {
                if (!hole && yWithStone >= 30 && yWithStone < 35) {
                    return Material.SOUL_SAND;
                }
                return Material.NETHERRACK;
            }
            if (floorTop && s.netherY() >= 31 && yWithStone < 35 && s.gravelLayer() >= SURFACE_NOISE_MIN) {
                if (s.netherY() >= 32 || !hole) {
                    return Material.GRAVEL;
                }
            }
        }
        return Material.NETHERRACK;
    }
}
