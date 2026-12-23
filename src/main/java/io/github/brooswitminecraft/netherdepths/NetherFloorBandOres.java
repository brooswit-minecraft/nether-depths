package io.github.brooswitminecraft.netherdepths;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The Overworld deepslate ore deposits the overlay adds to its Nether band. Pure data, no Minecraft imports;
 * the deposits themselves are data-driven: one configured feature ({@code netherdepths:band_ore_<ore>}) and two
 * placed features per ore in the mod's data, which this table describes and {@code NetherFloorBandOresDataTest}
 * checks the files against.
 *
 * <ul>
 *   <li>{@code netherdepths:band_ore_<ore>}: the base deposit, in all five Nether biomes.</li>
 *   <li>{@code netherdepths:band_ore_<ore>_basalt_deltas}: an extra deposit of the same ore in Basalt Deltas only,
 *       so Basalt Deltas are the richest biome.</li>
 * </ul>
 *
 * <p>Each vein's biome is the biome at its own position ({@code netherdepths:band_biome} filter), not the
 * chunk's. Veins replace only {@link #SUBSTRATE}, the Nether stone the overlay generated (block tag
 * {@code netherdepths:band_ore_replaceable}), and every block also passes the band's write guard, so they stay in
 * the carved band, out of Deep Dark, bedrock rows and overlay structures. They run after every other band
 * feature, in feature-seed slots of their own ({@link #SEED_SLOT} on), so the Nether's own ores (Nether gold,
 * quartz, ancient debris) and every other feature keep their exact positions and counts.
 */
public final class NetherFloorBandOres {

    /**
     * Decoration step whose feature seeds the deposits use: underground ores. The five Nether biomes place no
     * feature in this step, and the deposits use slots far past any step's feature count anyway.
     */
    public static final int SEED_STEP = 6;

    /** First feature-seed slot of the deposits; the i-th entry of {@link #placedFeaturePaths()} uses {@code SEED_SLOT + i}. */
    public static final int SEED_SLOT = 2000;

    /** The biome that gets the extra deposits. */
    public static final String RICHEST_BIOME = "basalt_deltas";

    /** The five Nether biomes, by {@code minecraft:} path. */
    public static final List<String> BIOMES =
            List.of("nether_wastes", "soul_sand_valley", "basalt_deltas", "crimson_forest", "warped_forest");

    /**
     * The blocks a deposit may replace: the overlay band's generated Nether stone, and soul soil, which makes up
     * most of a soul sand valley's solid ground in the band (soul sand, the loose floor, is left alone). Not
     * bedrock, deepslate or sculk (the floor rows and Deep Dark), not air or fluids, and not structure blocks
     * (polished, brick, gilded and chiseled blackstone, bone blocks, obsidian). Plain blackstone and basalt also
     * appear in overlay structures, which the write guard keeps out separately.
     */
    public static final Set<String> SUBSTRATE =
            Set.of("minecraft:netherrack", "minecraft:basalt", "minecraft:blackstone", "minecraft:soul_soil");

    /** Block tag holding {@link #SUBSTRATE}. */
    public static final String SUBSTRATE_TAG = "netherdepths:band_ore_replaceable";

    /**
     * One ore's deposits.
     *
     * @param name          short name, used in the feature ids
     * @param block         the deepslate ore block id
     * @param size          vein size (vanilla {@code OreConfiguration#size})
     * @param count         base veins per chunk, all five biomes
     * @param chance        base veins run in one chunk out of {@code chance} (1 = every chunk)
     * @param deltasCount   extra veins per chunk in Basalt Deltas
     * @param deltasChance  extra veins run in one chunk out of {@code deltasChance}
     */
    public record Ore(String name, String block, int size, int count, int chance, int deltasCount, int deltasChance) {

        /** Expected veins per chunk in {@code biome}. */
        public double veinsPerChunk(String biome) {
            double base = (double) count / chance;
            return RICHEST_BIOME.equals(biome) ? base + (double) deltasCount / deltasChance : base;
        }

        /** Expected ore blocks attempted per chunk in {@code biome}: veins times vein size. */
        public double blocksPerChunk(String biome) {
            return veinsPerChunk(biome) * size;
        }

        public String baseFeature() {
            return "band_ore_" + name;
        }

        public String deltasFeature() {
            return "band_ore_" + name + "_" + RICHEST_BIOME;
        }
    }

    /**
     * The deposits, common to rare: per chunk eight veins each of coal, copper and iron, two or three of gold,
     * redstone and lapis, one diamond vein and an emerald vein in one chunk of three; Basalt Deltas add as much
     * again (a little more redstone and lapis), three times the diamonds and four times the emeralds. The band is mostly open, so a vein places far
     * fewer blocks than its size; diamond and emerald veins are bigger than vanilla's so they still show.
     */
    public static final List<Ore> ORES = List.of(
            new Ore("coal", "minecraft:deepslate_coal_ore", 17, 8, 1, 8, 1),
            new Ore("copper", "minecraft:deepslate_copper_ore", 10, 8, 1, 8, 1),
            new Ore("iron", "minecraft:deepslate_iron_ore", 9, 8, 1, 8, 1),
            new Ore("gold", "minecraft:deepslate_gold_ore", 9, 3, 1, 3, 1),
            new Ore("redstone", "minecraft:deepslate_redstone_ore", 8, 3, 1, 4, 1),
            new Ore("lapis", "minecraft:deepslate_lapis_ore", 7, 2, 1, 3, 1),
            new Ore("diamond", "minecraft:deepslate_diamond_ore", 10, 1, 1, 2, 1),
            new Ore("emerald", "minecraft:deepslate_emerald_ore", 6, 1, 3, 1, 1));

    private NetherFloorBandOres() {
    }

    /** Whether a deposit may replace this block (by id): the band's generated Nether stone only. */
    public static boolean replaceable(String blockId) {
        return SUBSTRATE.contains(blockId);
    }

    /**
     * The placed features the band pass runs, in seed-slot order: each ore's base deposit, then each ore's Basalt
     * Deltas deposit. All in the {@code netherdepths} namespace.
     */
    public static List<String> placedFeaturePaths() {
        List<String> out = new ArrayList<>();
        for (Ore ore : ORES) {
            out.add(ore.baseFeature());
        }
        for (Ore ore : ORES) {
            out.add(ore.deltasFeature());
        }
        return out;
    }

    /** Expected ore blocks attempted per chunk in {@code biome}, all ores together. */
    public static double blocksPerChunk(String biome) {
        double total = 0;
        for (Ore ore : ORES) {
            total += ore.blocksPerChunk(biome);
        }
        return total;
    }
}
